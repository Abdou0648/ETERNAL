package com.eternal.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.lifecycleScope
import com.eternal.app.ai.LinaEngine
import com.eternal.app.data.*
import com.eternal.app.security.ApiKeyVault
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private val Night = Color(0xFF111318)
private val Panel = Color(0xFF20232B)
private val Lilac = Color(0xFFD8CDEB)

class MainActivity : ComponentActivity() {
    private var speaker: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        speaker = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                speaker?.language = Locale("ar")
            }
        }

        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    EternalRoot(
                        database = EternalDatabase.get(applicationContext),
                        speak = { text ->
                            speaker?.speak(
                                text,
                                TextToSpeech.QUEUE_FLUSH,
                                null,
                                "lina-${System.currentTimeMillis()}"
                            )
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        speaker?.stop()
        speaker?.shutdown()
        speaker = null
        LinaEngine.close()
        super.onDestroy()
    }
}

@Composable
private fun EternalRoot(
    database: EternalDatabase,
    speak: (String) -> Unit
) {
    val context = LocalContext.current
    val dao = database.dao()
    val scope = rememberCoroutineScope()
    val prefs = remember {
        context.getSharedPreferences("eternal_settings", Context.MODE_PRIVATE)
    }

    val messages by dao.observeMessages().collectAsState(initial = emptyList())
    val memories by dao.observeMemories().collectAsState(initial = emptyList())

    var tab by remember { mutableStateOf("chat") }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("لينا جاهزة للمحادثة") }
    var thinking by remember { mutableStateOf(false) }

    var mode by remember { mutableStateOf(prefs.getString("ai_mode", "local") ?: "local") }
    var modelPath by remember { mutableStateOf(prefs.getString("model_path", "") ?: "") }
    var endpoint by remember {
        mutableStateOf(
            prefs.getString("api_endpoint", "https://api.openai.com/v1/chat/completions") ?: ""
        )
    }
    var modelName by remember {
        mutableStateOf(prefs.getString("api_model", "gpt-4o-mini") ?: "")
    }
    var apiKey by remember { mutableStateOf(ApiKeyVault.read(context)) }

    var memoryTitle by remember { mutableStateOf("") }
    var memoryContent by remember { mutableStateOf("") }
    var editingMemoryId by remember { mutableStateOf(0L) }

    val modelPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val displayName = context.contentResolver.query(
                        uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else "lina-model.task"
                    } ?: "lina-model.task"

                    require(displayName.endsWith(".task", true)) {
                        "في هذا الإصدار اختر نموذج MediaPipe بصيغة .task فقط."
                    }

                    val destination = File(context.filesDir, "lina-model.task")
                    context.contentResolver.openInputStream(uri).use { input ->
                        requireNotNull(input) { "تعذر فتح ملف النموذج." }
                        destination.outputStream().use { output -> input.copyTo(output) }
                    }

                    modelPath = destination.absolutePath
                    prefs.edit().putString("model_path", modelPath).apply()
                    status = "تم استيراد النموذج. سيُحمّل عند أول رسالة."
                } catch (error: Exception) {
                    status = error.message ?: "تعذر استيراد النموذج."
                }
            }
        }
    }

    fun sendMessage() {
        val text = draft.trim()
        if (text.isBlank() || thinking) return

        draft = ""
        thinking = true
        status = "لينا تفكر..."

        scope.launch {
            try {
                dao.insertMessage(MessageEntity(role = "user", content = text))

                val history = dao.recentMessages()
                val savedMemories = dao.getMemories()
                val relationship = dao.getRelationship() ?: RelationshipEntity()

                val reply = LinaEngine.reply(
                    context = context,
                    mode = mode,
                    modelPath = modelPath,
                    endpoint = endpoint,
                    modelName = modelName,
                    apiKey = apiKey,
                    memories = savedMemories,
                    relationship = relationship,
                    history = history.filter { it.role != "user" || it.content != text },
                    userMessage = text
                )

                dao.insertMessage(MessageEntity(role = "assistant", content = reply))

                dao.saveRelationship(
                    relationship.copy(
                        trust = (relationship.trust + 1).coerceAtMost(100),
                        closeness = (relationship.closeness + 1).coerceAtMost(100),
                        updatedAt = System.currentTimeMillis()
                    )
                )

                status = "لينا ردّت"
                speak(reply)
            } catch (error: Exception) {
                status = error.message ?: "حدث خطأ أثناء توليد الرد."
            } finally {
                thinking = false
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Night) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "ETERNAL",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(12.dp))
                Text("Lina", color = Lilac, fontSize = 18.sp)
                Spacer(Modifier.weight(1f))
                Text(
                    if (mode == "local") "LOCAL" else "ONLINE",
                    color = Color(0xFF9DD6B0),
                    fontSize = 11.sp
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("chat" to "المحادثة", "memory" to "الذاكرة", "settings" to "الإعدادات")
                    .forEach { (key, label) ->
                        Button(
                            onClick = { tab = key },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (tab == key) Lilac else Panel,
                                contentColor = if (tab == key) Night else Color.White
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(label, fontSize = 12.sp)
                        }
                    }
            }

            Spacer(Modifier.height(10.dp))

            when (tab) {
                "chat" -> {
                    Text(
                        status,
                        color = if (thinking) Lilac else Color(0xFF9DD6B0),
                        fontSize = 12.sp
                    )

                    Spacer(Modifier.height(8.dp))

                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        items(messages, key = { it.id }) { message ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(15.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (message.role == "user") {
                                        Color(0xFF303744)
                                    } else Panel
                                )
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(
                                        if (message.role == "user") "أنت" else "لينا",
                                        color = Lilac,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        message.content,
                                        color = Color.White,
                                        fontSize = 15.sp
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("اكتب رسالة للينا...") },
                            maxLines = 3,
                            enabled = !thinking
                        )
                        Spacer(Modifier.width(7.dp))
                        Button(
                            onClick = { sendMessage() },
                            enabled = draft.isNotBlank() && !thinking,
                            colors = ButtonDefaults.buttonColors(containerColor = Lilac)
                        ) {
                            Text("إرسال", color = Night)
                        }
                    }

                    Spacer(Modifier.height(5.dp))

                    Text(
                        "الصوت الحالي يستخدم محرك Android TTS. التعرف الصوتي المتقدم قيد التطوير.",
                        color = Color.Gray,
                        fontSize = 10.sp
                    )
                }

                "settings" -> {
                    Column(
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("إعدادات الذكاء الاصطناعي", color = Lilac, fontSize = 19.sp)

                        Text("محرك التشغيل", color = Color.White)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    mode = "local"
                                    prefs.edit().putString("ai_mode", mode).apply()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (mode == "local") Lilac else Panel
                                )
                            ) {
                                Text("محلي Offline", color = if (mode == "local") Night else Color.White)
                            }

                            Button(
                                onClick = {
                                    mode = "cloud"
                                    prefs.edit().putString("ai_mode", mode).apply()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (mode == "cloud") Lilac else Panel
                                )
                            ) {
                                Text("API سحابي", color = if (mode == "cloud") Night else Color.White)
                            }
                        }

                        Divider(color = Color.DarkGray)

                        Text("النموذج المحلي", color = Lilac)
                        Text(
                            if (modelPath.isBlank()) "لم يتم اختيار نموذج بعد"
                            else "النموذج: ${File(modelPath).name}",
                            color = Color.White,
                            fontSize = 12.sp
                        )
                        Button(
                            onClick = { modelPicker.launch(arrayOf("*/*")) },
                            colors = ButtonDefaults.buttonColors(containerColor = Lilac)
                        ) {
                            Text("اختيار ملف نموذج .task", color = Night)
                        }

                        Text(
                            "اختر نموذجاً متوافقاً مع MediaPipe LLM Inference. يجب أن يكون الملف محوّلاً ومهيأً لهذا المحرك.",
                            color = Color.Gray,
                            fontSize = 11.sp
                        )

                        Divider(color = Color.DarkGray)

                        Text("إعدادات API الاختيارية", color = Lilac)
                        OutlinedTextField(
                            value = endpoint,
                            onValueChange = { endpoint = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("رابط Chat Completions") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = modelName,
                            onValueChange = { modelName = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("اسم النموذج") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("API Key") },
                            singleLine = true
                        )

                        Button(
                            onClick = {
                                ApiKeyVault.save(context, apiKey)
                                prefs.edit()
                                    .putString("api_endpoint", endpoint)
                                    .putString("api_model", modelName)
                                    .apply()
                                status = "تم حفظ إعدادات API محلياً."
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Lilac)
                        ) {
                            Text("حفظ الإعدادات", color = Night)
                        }

                        Text(
                            "مفتاح API يُشفّر باستخدام Android Keystore ولا يُحفظ داخل ملفات المشروع.",
                            color = Color.Gray,
                            fontSize = 11.sp
                        )

                        Divider(color = Color.DarkGray)
                        Text("الصوت والخصوصية", color = Lilac)
                        Text(
                            "الصوت في هذه النسخة يستخدم TTS الموجود في Android. لا يتم تشغيل الميكروفون تلقائياً. اختيار API السحابي يرسل نص المحادثة إلى مزود الخدمة المختار.",
                            color = Color.White,
                            fontSize = 12.sp
                        )
                    }
                }

                "memory" -> {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Text("إدارة ذاكرة لينا", color = Lilac, fontSize = 19.sp)

                        OutlinedTextField(
                            value = memoryTitle,
                            onValueChange = { memoryTitle = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("عنوان الذكرى") },
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = memoryContent,
                            onValueChange = { memoryContent = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("محتوى الذكرى") },
                            minLines = 2
                        )

                        Button(
                            onClick = {
                                if (memoryTitle.isNotBlank() && memoryContent.isNotBlank()) {
                                    scope.launch {
                                        val item = MemoryEntity(
                                            id = editingMemoryId,
                                            title = memoryTitle.trim(),
                                            content = memoryContent.trim()
                                        )
                                        if (editingMemoryId == 0L) dao.insertMemory(item)
                                        else dao.updateMemory(item)

                                        memoryTitle = ""
                                        memoryContent = ""
                                        editingMemoryId = 0L
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Lilac)
                        ) {
                            Text(
                                if (editingMemoryId == 0L) "إضافة ذكرى" else "حفظ التعديل",
                                color = Night
                            )
                        }

                        Divider(color = Color.DarkGray)

                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            items(memories, key = { it.id }) { memory ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Panel)
                                ) {
                                    Column(Modifier.padding(11.dp)) {
                                        Text(memory.title, color = Lilac, fontWeight = FontWeight.Bold)
                                        Text(memory.content, color = Color.White, fontSize = 13.sp)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(
                                                onClick = {
                                                    editingMemoryId = memory.id
                                                    memoryTitle = memory.title
                                                    memoryContent = memory.content
                                                }
                                            ) {
                                                Text("تعديل")
                                            }
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        dao.deleteMemory(memory.id)
                                                        if (editingMemoryId == memory.id) {
                                                            editingMemoryId = 0L
                                                            memoryTitle = ""
                                                            memoryContent = ""
                                                        }
                                                    }
                                                }
                                            ) {
                                                Text("حذف", color = Color(0xFFFF8A8A))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
