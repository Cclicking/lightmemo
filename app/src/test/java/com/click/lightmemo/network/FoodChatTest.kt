package com.click.lightmemo.network

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodChatTest {
    @Test fun photoThenTextRetriesWithoutImageAndAcceptsNullOptionalLists() = runBlocking {
        val requests = mutableListOf<String>()
        val replies = listOf(
            """{"is_food_image":false}""",
            """{"dishes":[{"components":[]}]}""",
            """{"is_food_image":true,"meal_name":"米饭","image_quality_issues":null,"dishes":[{"dish_name":"米饭","children":null}]}""",
        )
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer()
            chain.request().body!!.writeTo(buffer)
            requests.add(buffer.readUtf8())
            val content = kotlinx.serialization.json.JsonPrimitive(replies[requests.lastIndex])
            val body = """{"choices":[{"message":{"content":$content}}]}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val client = FoodRecognitionClient(httpClient = http)
        val url = "https://example.test/v1"
        client.recognize(url, "key", "photo", "YWJj", userDescription = "旧描述")
        val meal = client.recognizeFromText(url, "key", "text", "米饭一碗")
        assertEquals("米饭", meal.mealName)
        assertEquals(3, requests.size)
        assertTrue(requests.first().contains("data:image"))
        assertTrue(requests.drop(1).all {
            it.contains("米饭一碗") && !it.contains("data:image") && !it.contains("旧描述")
        })
    }

    @Test fun stripsDuplicateAndBuiltInOptions() {
        val result = FoodRecognitionClient().parseFoodChatReply(
            """{"reply":"确认一下","summary":"米饭","ready":false,"question":{"prompt":"多少？","options":[" 半碗 ","半碗","","一碗","自行输入","记不清，按常见份量估算"]}}"""
        )
        assertEquals(listOf("半碗", "一碗", "记不清，按常见份量估算"), result.question!!.answerOptions)
    }

    @Test fun sendsConversationInOrderAndReturnsSeparateMealSummary() = runBlocking {
        var requestBody = ""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer()
            chain.request().body!!.writeTo(buffer)
            requestBody = buffer.readUtf8()
            val reply = """{"reply":"已整理牛肉和土豆的份量。","summary":"牛肉十片，土豆五片","ready":false,"question":{"prompt":"蘸料是什么？","options":["油碟","麻酱","没有蘸料"]}}"""
            val body = kotlinx.serialization.json.buildJsonObject {
                put("choices", kotlinx.serialization.json.buildJsonArray {
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("message", kotlinx.serialization.json.buildJsonObject {
                            put("content", kotlinx.serialization.json.JsonPrimitive(reply))
                        })
                    })
                })
            }.toString()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val result = FoodRecognitionClient(httpClient = http).continueFoodChat(
            "https://example.test/v1", "test", "test", listOf(
                FoodChatMessage("吃了牛肉和土豆", true),
                FoodChatMessage("先确认份量。", false,
                    FoodChatQuestion("各吃了多少？", listOf("各五片", "各十片"))),
                FoodChatMessage("牛肉十片，土豆五片", true),
            ), "晚餐",
        )
        val messages = kotlinx.serialization.json.Json.parseToJsonElement(requestBody)
            .jsonObject["messages"]!!.jsonArray
        assertEquals(listOf("system", "user", "assistant", "user"),
            messages.map { it.jsonObject["role"]!!.jsonPrimitive.content })
        assertEquals("蘸料是什么？", result.question!!.prompt)
        assertEquals(listOf("油碟", "麻酱", "没有蘸料", "记不清，按常见份量估算"), result.question.answerOptions)
        assertEquals("牛肉十片，土豆五片", result.summary)
        assertTrue(messages[2].jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!
            .jsonPrimitive.content.contains("各吃了多少？"))
    }

    @Test fun breakfastDoesNotInheritLunchOrRequireOptions() = runBlocking {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = okio.Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            val system = kotlinx.serialization.json.Json.parseToJsonElement(request)
                .jsonObject["messages"]!!.jsonArray.first().jsonObject["content"]!!.toString()
            assertTrue(system.contains("用户描述的餐次为早餐"))
            assertFalse(system.contains("午餐"))
            val result = kotlinx.serialization.json.JsonPrimitive(
                """{"reply":"已整理早餐","summary":"鸡蛋两个","ready":true,"question":{"options":[]}}"""
            )
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"choices":[{"message":{"content":$result}}]}""".toResponseBody()).build()
        }.build()
        val reply = FoodRecognitionClient(httpClient = http).continueFoodChat(
            "https://example.test/v1", "test", "test", listOf(FoodChatMessage("早餐吃了两个蛋", true)), "午餐",
        )
        assertTrue(reply.ready)
        assertEquals("鸡蛋两个", reply.summary)
        assertEquals(null, reply.question)
    }

    @Test fun incompleteChoicesBecomeFreeTextQuestions() {
        val client = FoodRecognitionClient()
        for (options in listOf("null", "[]", """["半碗","半碗"]""", """["其他","记不清"]""")) {
            val result = client.parseFoodChatReply(
                """{"reply":"米饭","summary":"米饭","ready":false,"question":{"prompt":"多少？","options":$options}}"""
            )
            assertEquals(null, result.question)
            assertEquals("米饭\n多少？", result.reply)
            assertFalse(result.ready)
        }
        assertTrue(client.parseFoodChatReply(
            """{"reply":"已整理","summary":"鸡蛋两个","ready":true,"question":{"prompt":"","options":[]}}"""
        ).ready)
    }

    @Test fun statedMealFollowsTheUserAcrossTurns() {
        val history = listOf(FoodChatMessage("早餐吃了两个蛋", true),
            FoodChatMessage("中午吃了什么？", false), FoodChatMessage("水煮的", true))
        assertEquals("早餐", history.statedMeal()?.label)
        assertEquals("晚餐", (history + FoodChatMessage("改成晚餐", true)).statedMeal()?.label)
        assertEquals(null, listOf(FoodChatMessage("两个鸡蛋", true)).statedMeal())
    }

    @Test fun invalidRepliesCannotBecomeMealDrafts() {
        val client = FoodRecognitionClient()
        listOf("{}", "不是 JSON", """{"reply":" ","summary":"米饭","ready":true}""").forEach {
            assertTrue(runCatching { client.parseFoodChatReply(it) }.exceptionOrNull() is RecognitionException)
        }
        assertEquals("", client.parseFoodChatReply("""{"reply":"先描述这餐。","summary":"","ready":false,"question":{"prompt":"吃了哪类食物？","options":["米饭和菜","火锅","面食"]}}""").summary)
    }

    @Test fun finalConfirmationRequiresFoodAndNoUnansweredQuestion() {
        val client = FoodRecognitionClient()
        val ready = client.parseFoodChatReply("""{"reply":"已整理这餐。","summary":"牛肉约200克（估算），米饭半碗","ready":true}""")
        assertTrue(ready.ready)
        assertEquals(null, ready.question)
        val ordinary = client.parseFoodChatReply("""{"reply":"继续","summary":"米饭","ready":false}""")
        assertEquals(null, ordinary.question)
        assertFalse(ordinary.ready)
        listOf(
            """{"reply":"好了","summary":"","ready":true}""",
            """{"reply":"好了","summary":"米饭半碗","ready":true,"question":{"prompt":"多少？","options":["半碗","一碗"]}}""",
        ).forEach { assertTrue(runCatching { client.parseFoodChatReply(it) }.isFailure) }
    }
}
