package com.click.lightmemo.network

import android.util.Xml
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import okio.GzipSource
import okio.buffer
import okio.source
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

internal class WebDavConfig private constructor(
    val directory: HttpUrl,
    val username: String,
    val password: String,
) {
    fun sameFolderAs(other: WebDavConfig?): Boolean =
        other != null && directory == other.directory && username == other.username

    companion object {
        fun create(address: String, username: String, password: String): WebDavConfig {
            val url = address.trim().toHttpUrlOrNull()
            if (url == null || !url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
                url.query != null || url.fragment != null
            ) {
                throw WebDavException(WebDavProblem.ADDRESS)
            }
            val account = username.trim()
            if (account.isEmpty() || ':' in account || account.any(Char::isISOControl) || password.isEmpty()) {
                throw WebDavException(WebDavProblem.CREDENTIALS)
            }
            val directory = if (url.encodedPath.endsWith('/')) url else url.newBuilder().addPathSegment("").build()
            return WebDavConfig(directory, account, password)
        }
    }
}

internal data class WebDavVersion(val filename: String, val createdAt: Instant) {
    val isCompressed: Boolean get() = filename.endsWith(".json.gz")

    companion object {
        private val filenamePattern = Regex("lightmemo-backup-([0-9]{13})-[a-f0-9]{32}\\.json(?:\\.gz)?")

        fun fromFilename(filename: String): WebDavVersion? {
            val match = filenamePattern.matchEntire(filename) ?: return null
            return WebDavVersion(filename, Instant.ofEpochMilli(match.groupValues[1].toLong()))
        }
    }
}

internal const val BACKUP_MAX_BYTES = 20 * 1024 * 1024
// Allow deflate overhead for files near the limit while bounding the downloaded bytes too.
private const val BACKUP_MAX_GZIP_BYTES = BACKUP_MAX_BYTES + 64 * 1024
internal const val WEBDAV_VERSION_RETENTION = 7

internal enum class WebDavProblem { ADDRESS, CREDENTIALS, STATUS, DIRECTORY, BACKUP_SIZE, BACKUP_FORMAT }

internal class WebDavException(val problem: WebDavProblem, val status: Int? = null) : IOException()

internal class WebDavBackupClient(
    transport: OkHttpClient = OkHttpClient(),
) {
    private val http = transport.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun list(config: WebDavConfig): List<WebDavVersion> {
        val request = request(config, config.directory)
            .header("Depth", "1")
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML))
            .build()
        return http.newCall(request).awaitResponse { response ->
            response.expect(207)
            val bytes = response.readBounded(2 * 1024 * 1024, WebDavProblem.DIRECTORY)
            parseListing(config.directory, bytes)
        }
    }

    suspend fun upload(
        config: WebDavConfig,
        createdAt: Instant,
        backup: ByteArray,
        onPublished: (WebDavVersion) -> Unit = {},
    ): WebDavVersion {
        if (backup.size > BACKUP_MAX_BYTES) throw WebDavException(WebDavProblem.BACKUP_SIZE)
        val compressed = ByteArrayOutputStream().let { output ->
            GZIPOutputStream(output).use { it.write(backup) }
            output.toByteArray()
        }
        currentCoroutineContext().ensureActive()
        val id = UUID.randomUUID().toString().replace("-", "")
        val version = WebDavVersion("lightmemo-backup-${createdAt.toEpochMilli().toString().padStart(13, '0')}-$id.json.gz", createdAt)
        val destination = fileUrl(config, version.filename)
        val staged = fileUrl(config, "${version.filename}.uploading")
        try {
            val upload = request(config, staged)
                .header("If-None-Match", "*")
                .put(compressed.toRequestBody(GZIP))
                .build()
            http.newCall(upload).awaitResponse { it.expect(200, 201, 204) }
            val move = request(config, staged)
                .header("Destination", destination.toString())
                .header("Overwrite", "F")
                .method("MOVE", null)
                .build()
            http.newCall(move).awaitResponse {
                it.expect(201)
                onPublished(version)
            }
        } catch (error: IOException) {
            runCatching { delete(config, staged) }
            throw error
        }
        return version
    }

    suspend fun prune(config: WebDavConfig, uploaded: WebDavVersion): List<WebDavVersion> {
        val versions = (list(config) + uploaded).distinctBy { it.filename }.sortedByDescending { it.filename }
        val expired = versions.drop(WEBDAV_VERSION_RETENTION)
            .filterNot { it.filename == uploaded.filename }
        expired.forEach { delete(config, fileUrl(config, it.filename)) }
        return if (expired.isEmpty()) versions else versions - expired.toSet()
    }

    suspend fun download(config: WebDavConfig, version: WebDavVersion): ByteArray {
        require(WebDavVersion.fromFilename(version.filename) != null)
        val request = request(config, fileUrl(config, version.filename))
            .header("Accept-Encoding", "identity")
            .get()
            .build()
        return http.newCall(request).awaitResponse { response ->
            response.expect(200)
            if (!version.isCompressed) {
                response.readBounded(BACKUP_MAX_BYTES, WebDavProblem.BACKUP_SIZE)
            } else {
                val compressed = response.readBounded(BACKUP_MAX_GZIP_BYTES, WebDavProblem.BACKUP_SIZE)
                try {
                    GzipSource(compressed.inputStream().source()).buffer().use {
                        it.readBounded(BACKUP_MAX_BYTES, WebDavProblem.BACKUP_SIZE)
                    }
                } catch (error: WebDavException) {
                    throw error
                } catch (_: IOException) {
                    throw WebDavException(WebDavProblem.BACKUP_FORMAT)
                }
            }
        }
    }

    private suspend fun delete(config: WebDavConfig, url: HttpUrl) {
        http.newCall(request(config, url).delete().build()).awaitResponse {
            it.expect(200, 204, 404)
        }
    }

    private fun fileUrl(config: WebDavConfig, filename: String): HttpUrl =
        config.directory.newBuilder().addPathSegment(filename).build()

    private fun request(config: WebDavConfig, url: HttpUrl): Request.Builder = Request.Builder()
        .url(url)
        .header("Authorization", Credentials.basic(config.username, config.password, Charsets.UTF_8))

    private fun Response.expect(vararg statuses: Int) {
        if (code !in statuses) throw WebDavException(WebDavProblem.STATUS, code)
    }

    private fun Response.readBounded(limit: Int, problem: WebDavProblem): ByteArray {
        val content = body ?: throw WebDavException(problem)
        if (content.contentLength() > limit) throw WebDavException(problem)
        return content.source().readBounded(limit, problem)
    }

    private fun BufferedSource.readBounded(limit: Int, problem: WebDavProblem): ByteArray {
        if (request(limit.toLong() + 1)) throw WebDavException(problem)
        return readByteArray()
    }

    companion object {
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private val GZIP = "application/gzip".toMediaType()
        private const val PROPFIND_BODY = """<propfind xmlns="DAV:"><prop><resourcetype/></prop></propfind>"""
    }
}

private fun parseListing(directory: HttpUrl, bytes: ByteArray): List<WebDavVersion> {
    try {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            setInput(ByteArrayInputStream(bytes), null)
        }
        do {
            val event = parser.nextToken()
            require(event != XmlPullParser.DOCDECL && event != XmlPullParser.END_DOCUMENT)
        } while (event != XmlPullParser.START_TAG)
        require(parser.isDav("multistatus"))
        var isDirectory = false
        val folder = directory.pathSegments.dropLast(1)
        val versions = buildList {
            parser.children {
                if (!isDav("response")) return@children skipElement()
                var href: String? = null
                var resourceType: Boolean? = null
                children {
                    when {
                        isDav("href") -> href = nextText().trim()
                        isDav("propstat") -> readResourceType()?.let { resourceType = it }
                        else -> skipElement()
                    }
                }
                val url = href?.let(directory::resolve) ?: return@children
                if (url.scheme != directory.scheme || url.host != directory.host || url.port != directory.port ||
                    url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null
                ) return@children
                val path = url.pathSegments
                if (resourceType == true && (path == directory.pathSegments || path == folder)) isDirectory = true
                if (resourceType == false && path.dropLast(1) == folder) {
                    WebDavVersion.fromFilename(path.last())?.let(::add)
                }
            }
        }
        require(isDirectory)
        return versions.distinctBy { it.filename }.sortedByDescending { it.filename }
    } catch (_: Exception) {
        throw WebDavException(WebDavProblem.DIRECTORY)
    }
}

private fun XmlPullParser.readResourceType(): Boolean? {
    var status: Int? = null
    var collection: Boolean? = null
    children {
        when {
            isDav("status") -> status = nextText().trim().split(Regex("\\s+"), limit = 3).getOrNull(1)?.toIntOrNull()
            isDav("prop") -> children {
                if (isDav("resourcetype")) {
                    collection = false
                    children {
                        if (isDav("collection")) collection = true
                        skipElement()
                    }
                } else {
                    skipElement()
                }
            }
            else -> skipElement()
        }
    }
    return collection.takeIf { status in 200..299 }
}

private fun XmlPullParser.isDav(tag: String): Boolean = namespace == "DAV:" && name == tag

private inline fun XmlPullParser.children(read: XmlPullParser.() -> Unit) {
    while (nextTag() == XmlPullParser.START_TAG) read()
}

private fun XmlPullParser.skipElement() {
    val startDepth = depth
    do {
        require(next() != XmlPullParser.END_DOCUMENT)
    } while (eventType != XmlPullParser.END_TAG || depth != startDepth)
}
