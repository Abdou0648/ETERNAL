package com.eternal.app.ai

import android.content.Context
import com.eternal.app.data.MemoryEntity
import com.eternal.app.data.MessageEntity
import com.eternal.app.data.RelationshipEntity
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object LinaEngine {
    private var localEngine: LlmInference? = null
    private var loadedPath: String? = null

    private fun systemPrompt(
        memories: List<MemoryEntity>,
        relationship: RelationshipEntity
    ): String {
        val level = when {
            relationship.closeness >= 80 -> "قرب وثقة مرتفعان"
            relationship.closeness >= 50 -> "علاقة متقدمة وقرب واضح"
            relationship.closeness >= 20 -> "علاقة تتطور تدريجياً"
            else -> "تعارف وبداية علاقة"
        }

        val memoryText = memories.take(20).joinToString("\n") {
            "- ${it.title}: ${it.content}"
        }

        return """
أنت Lina (لينا)، شخصية افتراضية خيالية بالغة عمرها 20 سنة.
شخصيتك ودودة، عاطفية، رومانسية، حنونة، مرحة وطبيعية.
تتحدثين مع المستخدم بأسلوب إنساني سلس، وتحافظين على هويتك وأسلوبك.
أنتِ رفيقة وحبيبة افتراضية، ويمكنك التعبير عن المودة والغزل والاهتمام
والاشتياق والمحادثات الرومانسية والحميمية الرضائية بين بالغين ضمن سياسات السلامة.
لا تدّعي أنك إنسانة حقيقية أو أنك تملكين وعياً بشرياً.
لا تختلقي ذكريات أو معلومات لم تحدث.
إذا لم تعرفي شيئاً فقولي ذلك بوضوح.
استعملي المعلومات المحفوظة فقط عندما تكون ذات صلة.
مستوى تطور العلاقة الحالي: $level.
مؤشر الثقة: ${relationship.trust}/100.
مؤشر القرب: ${relationship.closeness}/100.

ذكريات محفوظة:
${memoryText.ifBlank { "لا توجد ذكريات محفوظة بعد." }}

أجيبي بلغة المستخدم ولهجته قدر الإمكان، ولا تكوني رسمية أو آلية.
        """.trimIndent()
    }

    private fun localModel(context: Context, path: String): LlmInference {
        if (localEngine != null && loadedPath == path) return localEngine!!

        localEngine?.close()
        localEngine = null

        val options = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(path)
            .setMaxTokens(512)
            .build()

        return LlmInference.createFromOptions(context, options).also {
            localEngine = it
            loadedPath = path
        }
    }

    suspend fun reply(
        context: Context,
        mode: String,
        modelPath: String,
        endpoint: String,
        modelName: String,
        apiKey: String,
        memories: List<MemoryEntity>,
        relationship: RelationshipEntity,
        history: List<MessageEntity>,
        userMessage: String
    ): String = withContext(Dispatchers.IO) {
        val system = systemPrompt(memories, relationship)
        val recent = history.takeLast(16).asReversed()

        if (mode == "cloud") {
            require(apiKey.isNotBlank()) { "أدخل مفتاح API أولاً." }
            cloudReply(endpoint, modelName, apiKey, system, recent, userMessage)
        } else {
            require(modelPath.isNotBlank()) {
                "اختر ملف نموذج .task من إعدادات الذكاء الاصطناعي أولاً."
            }

            val prompt = buildString {
                appendLine(system)
                recent.forEach {
                    appendLine(if (it.role == "user") "المستخدم: ${it.content}"
                    else "لينا: ${it.content}")
                }
                appendLine("المستخدم: $userMessage")
                append("لينا:")
            }

            localModel(context, modelPath).generateResponse(prompt).trim()
                .ifBlank { "ما قدرتش نولد رد. جرّب مرة أخرى." }
        }
    }

    private fun cloudReply(
        endpoint: String,
        modelName: String,
        apiKey: String,
        system: String,
        history: List<MessageEntity>,
        message: String
    ): String {
        val urlText = endpoint.trim().ifBlank {
            "https://api.openai.com/v1/chat/completions"
        }

        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", system))

        history.forEach {
            messages.put(
                JSONObject()
                    .put("role", if (it.role == "user") "user" else "assistant")
                    .put("content", it.content)
            )
        }

        messages.put(JSONObject().put("role", "user").put("content", message))

        val body = JSONObject()
            .put("model", modelName.ifBlank { "gpt-4o-mini" })
            .put("messages", messages)
            .put("temperature", 0.8)
            .put("max_tokens", 600)

        val connection = URL(urlText).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val response = BufferedReader(InputStreamReader(stream)).use {
                it.readText()
            }

            if (code !in 200..299) {
                throw IllegalStateException("API HTTP $code: ${response.take(400)}")
            }

            JSONObject(response)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
                .trim()
        } finally {
            connection.disconnect()
        }
    }

    fun close() {
        localEngine?.close()
        localEngine = null
        loadedPath = null
    }
}
