package com.click.lightmemo.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Buffer
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebDavBackupClientTest {
    private val config = WebDavConfig.create("https://dav.example/Lightmemo%20Backups", "user", "app-password")
    private val folder = "/Lightmemo%20Backups/"
    private val requests = mutableListOf<Request>()

    @Test
    fun leavingTheForegroundCancelsTheInFlightUploadBeforePublishing() = runBlocking {
        val sending = CompletableDeferred<Call>()
        val finishRequest = CountDownLatch(1)
        val methods = mutableListOf<String>()
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            methods.add(chain.request().method)
            sending.complete(chain.call())
            finishRequest.await(5, TimeUnit.SECONDS)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(201).message("test").body("".toResponseBody()).build()
        }.build()
        val backup = launch(Dispatchers.IO) {
            WebDavBackupClient(transport).upload(config, Instant.ofEpochMilli(1_800_000_000_000), byteArrayOf(1))
        }
        val request = withTimeout(5_000) { sending.await() }
        try {
            backup.cancel()
            assertTrue("Leaving the foreground must cancel the active HTTP call", request.isCanceled())
        } finally {
            finishRequest.countDown()
            backup.join()
        }
        assertEquals(listOf("PUT"), methods)
    }

    @Test
    fun listsAndPrunesOnlyRecognizedBackupsInTheConfiguredDirectory() = runBlocking {
        val versions = (0..8).map { filename(it, compressed = it % 2 == 1) }
        val responses = versions.map { resource(folder + it) } + listOf(
            resource(folder, "<d:collection/>"),
            resource(folder + versions.last()),
            resource(folder + "${filename(9, compressed = true)}.uploading"),
            resource(folder + "${filename(9)}.gz.extra"),
            resource(folder + "unrelated.json"),
            resource("/other/${filename(9)}"),
            resource("https://other.example$folder${filename(9)}"),
            resource(folder + filename(10), status = 404),
            resource(folder + filename(11) + "/", "<d:collection/>"),
        )
        val client = client { request ->
            when (request.method) {
                "PROPFIND" -> 207 to listing(responses)
                "DELETE" -> 204 to ""
                else -> error(request.method)
            }
        }

        assertEquals(versions.reversed(), client.list(config).map { it.filename })
        client.prune(config, WebDavVersion.fromFilename(versions.last())!!)

        assertEquals(listOf("PROPFIND", "PROPFIND", "DELETE", "DELETE"), requests.map { it.method })
        assertEquals(listOf(versions[1], versions[0]), requests.drop(2).map { it.url.pathSegments.last() })
        assertEquals("1", requests.first().header("Depth"))
        assertTrue(requests.all { it.url.encodedPath.startsWith(folder) })
    }

    @Test
    fun uploadsToAStagedFileAndPublishesWithoutOverwriting() = runBlocking {
        val client = client { request ->
            assertEquals("Basic dXNlcjphcHAtcGFzc3dvcmQ=", request.header("Authorization"))
            201 to ""
        }
        val payload = """{"records":[{"name":"rice","kcal":120}]}""".encodeToByteArray()
        val version = client.upload(config, Instant.ofEpochMilli(1_800_000_000_000), payload)

        assertEquals(listOf("PUT", "MOVE"), requests.map { it.method })
        assertTrue(version.filename.endsWith(".json.gz"))
        val requestBody = requireNotNull(requests[0].body)
        assertEquals("application/gzip", requestBody.contentType().toString())
        val buffer = Buffer()
        requestBody.writeTo(buffer)
        val compressed = buffer.readByteArray()
        assertEquals(requests[0].url, requests[1].url)
        assertEquals(version.filename + ".uploading", requests[0].url.pathSegments.last())
        assertEquals("F", requests[1].header("Overwrite"))
        assertEquals("https://dav.example$folder${version.filename}", requests[1].header("Destination"))
        assertEquals(version, WebDavVersion.fromFilename(version.filename))
        val restoreClient = binaryClient { 200 to compressed }
        assertArrayEquals(payload, restoreClient.download(config, version))
    }

    @Test
    fun failedMoveOnlyCleansUpItsStagedUpload() = runBlocking {
        val client = client { request ->
            when (request.method) {
                "PUT" -> 201 to ""
                "MOVE" -> 403 to ""
                "DELETE" -> 204 to ""
                else -> error(request.method)
            }
        }
        val exception = webDavFailure {
            client.upload(config, Instant.ofEpochMilli(1_800_000_000_000), byteArrayOf(1))
        }
        assertEquals(403, exception.status)
        assertEquals(listOf("PUT", "MOVE", "DELETE"), requests.map { it.method })
        assertEquals(requests[0].url, requests[2].url)
    }

    @Test
    fun downloadsOnlyACompleteBackupFromTheConfiguredDirectory() = runBlocking {
        val version = WebDavVersion.fromFilename(filename(1))!!
        val client = client { 200 to "{\"version\":1}" }
        assertEquals("{\"version\":1}", client.download(config, version).decodeToString())
        assertEquals("GET", requests.single().method)
        assertEquals(folder + version.filename, requests.single().url.encodedPath)
        val partial = client { 206 to "{\"version\":1}" }
        assertEquals(206, webDavFailure { partial.download(config, version) }.status)
    }

    @Test
    fun rejectsCorruptAndTruncatedGzipWithoutReturningPartialData() = runBlocking {
        val version = WebDavVersion.fromFilename(filename(1, compressed = true))!!
        val valid = gzip("""{"version":1}""".encodeToByteArray())
        for (broken in listOf(byteArrayOf(0, 1, 2), valid.copyOf(valid.size - 3), valid + byteArrayOf(0))) {
            val client = binaryClient { 200 to broken }
            assertEquals(WebDavProblem.BACKUP_FORMAT, webDavFailure { client.download(config, version) }.problem)
        }
    }

    @Test
    fun boundsDecompressedBytesEvenWhenTheDownloadIsSmall() = runBlocking {
        val version = WebDavVersion.fromFilename(filename(1, compressed = true))!!
        val compressed = gzip(ByteArray(BACKUP_MAX_BYTES + 1))
        assertTrue(compressed.size < BACKUP_MAX_BYTES)
        val client = binaryClient { 200 to compressed }
        assertEquals(WebDavProblem.BACKUP_SIZE, webDavFailure { client.download(config, version) }.problem)
    }

    @Test
    fun rejectsPlainHttpEmbeddedCredentialsAndInvalidCollectionReplies() = runBlocking {
        for (address in listOf("http://dav.example/backups", "https://user:pw@dav.example/backups",
            "https://dav.example/backups?token=sensitive")) {
            assertThrows(WebDavException::class.java) { WebDavConfig.create(address, "user", "password") }
        }
        val xml = listing(listOf(resource(folder + filename(1))))
        val missingCollection = client { 207 to xml }
        assertEquals(WebDavProblem.DIRECTORY,
            webDavFailure { missingCollection.list(config) }.problem)
        val doctype = client { 207 to "<!DOCTYPE multistatus []>" + listing(listOf(resource(folder, "<d:collection/>"))) }
        assertEquals(WebDavProblem.DIRECTORY,
            webDavFailure { doctype.list(config) }.problem)
        assertFalse(requests.any { it.url.host != "dav.example" })
    }

    private suspend fun webDavFailure(action: suspend () -> Unit): WebDavException {
        val error = runCatching { action() }.exceptionOrNull()
        return error as? WebDavException ?: throw AssertionError("Expected a WebDAV failure", error)
    }

    private fun client(reply: (Request) -> Pair<Int, String>): WebDavBackupClient = WebDavBackupClient(
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            val (status, body) = reply(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(status).message("test").body(body.toResponseBody()).build()
        }.build(),
    )

    private fun binaryClient(reply: (Request) -> Pair<Int, ByteArray>): WebDavBackupClient = WebDavBackupClient(
        OkHttpClient.Builder().addInterceptor { chain ->
            val (status, body) = reply(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(status).message("test").body(body.toResponseBody()).build()
        }.build(),
    )

    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().let { output ->
        GZIPOutputStream(output).use { it.write(bytes) }
        output.toByteArray()
    }

    private fun listing(resources: List<String>) =
        """<d:multistatus xmlns:d="DAV:">${resources.joinToString("")}</d:multistatus>"""

    private fun resource(href: String, type: String = "", status: Int = 200) =
        """<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype>$type</d:resourcetype></d:prop>
           <d:status>HTTP/1.1 $status Test</d:status></d:propstat></d:response>"""

    private fun filename(index: Int, compressed: Boolean = false) =
        "lightmemo-backup-${1_800_000_000_000 + index}-00000000000000000000000000000000.json" +
            if (compressed) ".gz" else ""
}
