package com.click.lightmemo.network

import com.click.lightmemo.data.ApiPreset
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Pipe
import okio.buffer
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class ChatStreamParserTest {
    private fun event(part: String) =
        "data: {\"choices\":[{\"delta\":{\"content\":" + JsonPrimitive(part) + "}}]}\r\n\r\n"
    private val done = "data: [DONE]\n\n"
    private val sse = "text/event-stream".toMediaType()
    private val meal = """{"reply":"吃了鸡蛋","ready":true,"summary":"鸡蛋"}"""

    private fun client(response: (Request) -> Pair<Int, ResponseBody>) =
        FoodRecognitionClient(httpClient = OkHttpClient.Builder().addInterceptor { chain ->
            val (code, body) = response(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("test").body(body).build()
        }.build())

    private suspend fun FoodRecognitionClient.meal(preview: (String) -> Unit) =
        continueFoodChat("https://example.test", "key", "model",
            listOf(FoodChatMessage("一个鸡蛋", true)), "早餐", onPreview = preview)

    @Test fun readsOnlyTopLevelReplyAcrossEscapesAndNestedPayloads() {
        val payload = """{"draft":{"reply":"hidden","x":["abc}"]},"reply":"你\n好\"\\\uD83D\uDE00","summary":"secret"}"""
        val source = Buffer().writeUtf8(": ping\n\ndata: {\"choices\":[{\"delta\":{\"reasoning_content\":\"hidden\"}}]}\n\n")
        payload.forEach { source.writeUtf8(event(it.toString())) }
        source.writeUtf8(done)
        val seen = mutableListOf<String>()
        assertEquals(payload, ChatStreamParser { seen += it }.read(source))
        assertEquals("你\n好\"\\😀", seen.last())
        assertTrue(seen.all { seen.last().startsWith(it) && !it.last().isHighSurrogate() })
    }

    @Test fun rejectsTruncationAndErrorsEvenIfPartialTextLooksComplete() {
        listOf("", "data: {\"error\":{}}\n\n", "data: {\"choices\":[{\"finish_reason\":\"length\"}]}\n\n",
            "data: bad\n\n").forEach { tail ->
            assertThrows(RecognitionException::class.java) {
                ChatStreamParser {}.read(Buffer().writeUtf8(event(meal) + tail))
            }
        }
    }

    @Test fun previewsBeforeEndOfNetworkResponseAndSupportsBothChatKinds() = runBlocking {
        for (plan in listOf(false, true)) {
            val pipe = Pipe(4096)
            pipe.source.timeout().timeout(6, TimeUnit.SECONDS)
            val preview = CompletableDeferred<String>()
            val client = client { request ->
                val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                assertTrue(Json.parseToJsonElement(body).jsonObject.getValue("stream").jsonPrimitive.boolean)
                200 to object : ResponseBody() {
                    override fun contentLength() = -1L
                    override fun contentType() = sse
                    private val input = pipe.source.buffer()
                    override fun source() = input
                }
            }
            val callback: (String) -> Unit = { preview.complete(it) }
            val pending = async {
                if (plan) client.completeTargetPlanChat(ApiPreset(baseUrl = "https://example.test", apiKey = "key"),
                    "资料", listOf(true to "计划"), 1, callback)
                else client.meal(callback).reply
            }
            pipe.sink.buffer().use { output ->
                output.writeUtf8(event(meal.substringBefore("鸡蛋"))).flush()
                assertEquals("吃了", withTimeout(5000) { preview.await() })
                assertFalse(pending.isCompleted)
                output.writeUtf8(event(meal.substring(meal.indexOf("鸡蛋"))) + done)
            }
            assertEquals(if (plan) meal else "吃了鸡蛋", pending.await())
        }
    }

    @Test fun ordinaryGreetingNeedsNoOptions() {
        val greeting = FoodRecognitionClient().parseFoodChatReply("""{"reply":"你好","ready":false,"summary":"","question":null}""")
        assertNull(greeting.question)
        assertFalse(greeting.ready)
    }

    @Test fun supplementRecoversEmptyStreamAndRetainsPriorMeal() = runBlocking {
        val requests = mutableListOf<JsonObject>()
        val updated = """{"reply":"","ready":true,"summary":"鸡蛋两个，牛奶250毫升","question":{"options":[]}}"""
        val client = client { request ->
            requests += Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
            if (requests.size == 1) 200 to done.toResponseBody(sse)
            else 200 to """{"choices":[{"message":{"content":${JsonPrimitive(updated)}}}]}""".toResponseBody()
        }
        val answer = client.continueFoodChat("https://example.test", "key", "model", listOf(
            FoodChatMessage("早餐两个鸡蛋", true),
            FoodChatMessage("已整理早餐。", false),
            FoodChatMessage(SUPPLEMENT_PROMPT, false),
            FoodChatMessage("还有牛奶250毫升", true),
        ), previousSummary = "鸡蛋两个") {}
        assertEquals(2, requests.size)
        assertFalse("stream" in requests.last())
        val messages = requests.last().getValue("messages").jsonArray
        assertEquals(listOf("system", "user", "assistant", "user"),
            messages.map { it.jsonObject.getValue("role").jsonPrimitive.content })
        val last = messages.last().toString()
        assertTrue(last.contains("鸡蛋两个") && last.contains("牛奶250毫升"))
        assertTrue(answer.ready && answer.reply.isNotBlank())
        assertEquals("鸡蛋两个，牛奶250毫升", answer.summary)
    }

    @Test fun supplementKeepsSummaryWhileWaitingForQuantity() {
        val client = FoodRecognitionClient()
        val reply = client.parseFoodChatReply(
            """{"reply":"","ready":false,"summary":"","question":{"prompt":"牛奶多少？","options":["100毫升","250毫升"]}}""",
            previousSummary = "鸡蛋两个",
        )
        assertEquals("鸡蛋两个", reply.summary)
        assertEquals("牛奶多少？", reply.question?.prompt)
        assertFalse(reply.ready)
        assertThrows(RecognitionException::class.java) {
            client.parseFoodChatReply("""{"reply":"","summary":"鸡蛋两个","ready":true}""", "鸡蛋两个")
        }
    }

    @Test fun interruptedStreamRetriesWithoutStreamingOnce() = runBlocking {
        var calls = 0
        val client = client { request ->
            if (++calls == 1) 200 to event(meal).toResponseBody(sse)
            else {
                assertFalse(Buffer().also { request.body!!.writeTo(it) }.readUtf8().contains("\"stream\""))
                200 to """{"choices":[{"message":{"content":${JsonPrimitive(meal)}}}]}""".toResponseBody()
            }
        }
        assertEquals("吃了鸡蛋", client.meal {}.reply)
        assertEquals(2, calls)
    }

    @Test fun explicitUnsupportedStreamFallsBackOnceButAuthFailureDoesNot() = runBlocking {
        val requests = mutableListOf<JsonObject>()
        val client = client { request ->
            requests += Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
            when (requests.size) {
                1 -> 400 to "stream is not supported".toResponseBody()
                2 -> 200 to """{"choices":[{"message":{"content":${JsonPrimitive(meal)}}}]}""".toResponseBody()
                else -> 401 to "stream is not supported".toResponseBody()
            }
        }
        assertEquals("吃了鸡蛋", client.meal {}.reply)
        assertTrue("stream" in requests.first())
        assertFalse("stream" in requests.last())
        assertTrue(runCatching { client.meal {} }.exceptionOrNull() is RecognitionException)
        assertEquals(3, requests.size)
    }

    @Test fun cancellationCancelsTheActiveCallWithoutRetry() = runBlocking {
        val call = CompletableDeferred<Call>()
        val client = FoodRecognitionClient(httpClient = OkHttpClient.Builder().addInterceptor { chain ->
            call.complete(chain.call())
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.sleep(5)
            throw java.io.IOException("cancelled")
        }.build())
        val pending = launch { client.meal {} }
        val active = withTimeout(5000) { call.await() }
        pending.cancelAndJoin()
        assertTrue(active.isCanceled())
    }
}
