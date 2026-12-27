package com.click.lightmemo.network

import kotlinx.serialization.json.*
import okio.BufferedSource

internal class StreamInterrupted : Exception("回复中断，请重试")

/** Consume each event as it arrives. Only the top-level reply string is previewable. */
internal class ChatStreamParser(private val preview: (String) -> Unit) {
    private val content = StringBuilder()
    private val reply = ReplyStringReader()
    private var finished = false

    fun read(source: BufferedSource): String {
        val data = mutableListOf<String>()
        while (!finished) {
            val line = source.readUtf8Line()?.removePrefix("\uFEFF")
            if (line.isNullOrEmpty()) {
                if (data.isNotEmpty()) {
                    event(data.joinToString("\n"))
                    data.clear()
                }
                if (line == null) break
            } else if (line.startsWith("data:")) {
                data += line.substring(5).removePrefix(" ")
            }
        }
        if (!finished) throw RecognitionException("回复中断，请重试", StreamInterrupted())
        if (content.isBlank()) throw RecognitionException("对话回复为空，请重试", StreamInterrupted())
        return content.toString()
    }

    private fun event(data: String) {
        if (data.trim() == "[DONE]") {
            finished = true
            return
        }
        try {
            val root = Json.parseToJsonElement(data).jsonObject
            if ("error" in root) throw RecognitionException("服务返回错误，请重试")
            val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: return
            val part = (choice["delta"] as? JsonObject)?.get("content") as? JsonPrimitive
            if (part != null && part.isString) {
                content.append(part.content)
                reply.append(part.content)?.let(preview)
            }
            when (choice["finish_reason"]?.jsonPrimitive?.contentOrNull) {
                null, "" -> Unit
                "stop" -> finished = true
                "length" -> throw RecognitionException("回复达到模型长度限制，请重试或缩短计划日期范围")
                else -> throw RecognitionException("回复未完成，请重试")
            }
        } catch (error: IllegalArgumentException) {
            throw RecognitionException("流式回复格式异常，请重试", error)
        }
    }
}

// The provider's JSON can split inside any escape, including a UTF-16 surrogate pair.
// Scan once, skipping nested payloads, and leave final validation to the business parsers.
private class ReplyStringReader {
    private enum class Token { Outside, Key, Colon, Value, Other, Reply, Done }
    private var token = Token.Outside
    private var depth = 0
    private var quoted = false
    private var escaped = false
    private var unicode = 0
    private var remaining = 0
    private val key = StringBuilder()
    private val text = StringBuilder()
    private var published = 0

    fun append(part: String): String? {
        for (c in part) {
            if (token == Token.Done) break
            if (quoted) {
                when {
                    remaining > 0 -> {
                        val digit = c.digitToIntOrNull(16) ?: return invalid()
                        unicode = unicode * 16 + digit
                        if (--remaining == 0) accept(unicode.toChar())
                    }
                    escaped -> {
                        escaped = false
                        when (c) {
                            'u' -> { unicode = 0; remaining = 4 }
                            '"', '\\', '/' -> accept(c)
                            'b' -> accept('\b')
                            'f' -> accept('\u000c')
                            'n' -> accept('\n')
                            'r' -> accept('\r')
                            't' -> accept('\t')
                            else -> return invalid()
                        }
                    }
                    c == '\\' -> escaped = true
                    c == '"' -> {
                        quoted = false
                        token = when (token) {
                            Token.Key -> Token.Colon
                            Token.Reply -> Token.Done
                            else -> Token.Other
                        }
                    }
                    else -> accept(c)
                }
                continue
            }
            when {
                c == '{' || c == '[' -> {
                    depth++
                    token = if (depth == 1 && c == '{') Token.Key else Token.Other
                }
                depth == 0 -> continue
                c == '}' || c == ']' -> if (--depth == 0) token = Token.Done
                c == '"' -> {
                    quoted = true
                    token = when {
                        depth != 1 -> Token.Other
                        token == Token.Key -> { key.clear(); Token.Key }
                        token == Token.Value && key.toString() == "reply" -> Token.Reply
                        else -> Token.Other
                    }
                }
                depth == 1 && c == ',' -> token = Token.Key
                token == Token.Colon && c == ':' -> token = Token.Value
                !c.isWhitespace() -> token = Token.Other
            }
        }
        val length = text.length - if (text.lastOrNull()?.isHighSurrogate() == true) 1 else 0
        if (length <= published) return null
        published = length
        return text.substring(0, length)
    }

    private fun accept(c: Char) {
        when (token) {
            Token.Key -> key.append(c)
            Token.Reply -> text.append(c)
            else -> Unit
        }
    }

    private fun invalid(): String? {
        token = Token.Done
        return null
    }
}
