package com.eternal.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.eternal.app.ai.LinaEngine
import com.eternal.app.data.*
import com.eternal.app.security.ApiKeyVault
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale

private val Night = Color(0xFF141018)
private val Panel = Color(0xFF241B2B)
private val Lilac = Color(0xFFF4A9D1)

class MainActivity : ComponentActivity() {
    private var speaker: TextToSpeech? = null
    private var webViewRef: WebView? = null
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null

    private val vrmPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        fileUploadCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        fileUploadCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        speaker = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                speaker?.language = Locale("ar")
                speaker?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        runOnUiThread { webViewRef?.evaluateJavascript("window.setSpeaking(true)", null) }
                    }
                    override fun onDone(utteranceId: String?) {
                        runOnUiThread { webViewRef?.evaluateJavascript("window.setSpeaking(false)", null) }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        runOnUiThread { webViewRef?.evaluateJavascript("window.setSpeaking(false)", null) }
                    }
                })
            }
        }

        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    EternalRoot(
                        database = EternalDatabase.get(applicationContext),
                        onWebViewCreated = { wv -> webViewRef = wv },
                        onFileChooser = { cb ->
                            fileUploadCallback?.onReceiveValue(null)
                            fileUploadCallback = cb
                            vrmPicker.launch("*/*")
                        },
                        speak = { text ->
                            speaker?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lina-${System.currentTimeMillis()}")
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        speaker?.stop()
        speaker?.shutdown()
        LinaEngine.close()
        super.onDestroy()
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EternalRoot(
    database: EternalDatabase,
    onWebViewCreated: (WebView) -> Unit,
    onFileChooser: (ValueCallback<Array<Uri>>) -> Unit,
    speak: (String) -> Unit
) {
    val context = LocalContext.current
    val dao = database.dao()
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("eternal_settings", Context.MODE_PRIVATE) }

    val memories by dao.observeMemories().collectAsState(initial = emptyList())
    var screen by remember { mutableStateOf("scene") }
    var webView by remember { mutableStateOf<WebView?>(null) }

    var mode by remember { mutableStateOf(prefs.getString("ai_mode", "online") ?: "online") }
    var modelPath by remember { mutableStateOf(prefs.getString("model_path", "") ?: "") }
    var endpoint by remember { mutableStateOf(prefs.getString("api_endpoint", "https://openai.com") ?: "") }
    var modelName by remember { mutableStateOf(prefs.getString("api_model", "gpt-4o-mini") ?: "") }
    var apiKey by remember { mutableStateOf(ApiKeyVault.read(context)) }
    var statusMsg by remember { mutableStateOf("") }

    var memoryTitle by remember { mutableStateOf("") }
    var memoryContent by remember { mutableStateOf("") }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val destination = File(context.filesDir, "lina-model.task")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        destination.outputStream().use { output -> input.copyTo(output) }
                    }
                    modelPath = destination.absolutePath
                    prefs.edit().putString("model_path", modelPath).apply()
                    statusMsg = "تم حفظ النموذج بنجاح"
                } catch (e: Exception) {
                    statusMsg = e.message ?: "فشل الاستيراد"
                }
            }
        }
    }

    fun handleUserMessage(text: String) {
        scope.launch {
            try {
                webView?.evaluateJavascript("window.setStatus('لينا تفكر...')", null)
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
                        trust = (relationship.trust + 2).coerceAtMost(100),
                        closeness = (relationship.closeness + 2).coerceAtMost(100),
                        updatedAt = System.currentTimeMillis()
                    )
                )
                val safeReply = JSONObject.quote(reply)
                webView?.evaluateJavascript("window.addBubble('لينا', $safeReply); window.setStatus('لينا معك الآن ♥');", null)
                speak(reply)
            } catch (e: Exception) {
                val err = JSONObject.quote(e.message ?: "خطأ في الاتصال بالذكاء الاصطناعي")
                webView?.evaluateJavascript("window.addBubble('تنبيه', $err); window.setStatus('اضغطي ⚙️ لضبط الذكاء');", null)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = true
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    webViewClient = WebViewClient()
                    webChromeClient = object : WebChromeClient() {
                        override fun onShowFileChooser(
                            webView: WebView?,
                            filePathCallback: ValueCallback<Array<Uri>>,
                            fileChooserParams: FileChooserParams?
                        ): Boolean {
                            onFileChooser(filePathCallback)
                            return true
                        }
                    }
                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun sendMessage(msg: String) {
                            post { handleUserMessage(msg) }
                        }
                        @JavascriptInterface
                        fun openTabs() {
                            post { screen = "settings" }
                        }
                    }, "AndroidBridge")
                    loadUrl("file:///android_asset/scene/index.html")
                    webView = this
                    onWebViewCreated(this)
                }
            }
        )

        if (screen != "scene") {
            Surface(modifier = Modifier.fillMaxSize(), color = Night.copy(alpha = 0.96f)) {
                Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { screen = "scene" }, colors = ButtonDefaults.buttonColors(containerColor = Lilac, contentColor = Night)) {
                            Text("العودة للغرفة 3D")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { screen = "settings" }, colors = ButtonDefaults.buttonColors(containerColor = if (screen == "settings") Lilac else Panel)) {
                            Text("الإعدادات")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { screen = "memory" }, colors = ButtonDefaults.buttonColors(containerColor = if (screen == "memory") Lilac else Panel)) {
                            Text("الذاكرة")
                        }
                    }
                    Spacer(Modifier.height(14.dp))

                    if (screen == "settings") {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("إعدادات عقل لينا", color = Lilac, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { mode = "online"; prefs.edit().putString("ai_mode", "online").apply() }, modifier = Modifier.weight(1f)) { Text("سحابي (API)") }
                                Button(onClick = { mode = "local"; prefs.edit().putString("ai_mode", "local").apply() }, modifier = Modifier.weight(1f)) { Text("محلي (Offline)") }
                            }
                            if (mode == "online") {
                                OutlinedTextField(value = endpoint, onValueChange = { endpoint = it; prefs.edit().putString("api_endpoint", it).apply() }, label = { Text("رابط API", color = Color.White) }, textStyle = LocalTextStyle.current.copy(color = Color.White), modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(value = modelName, onValueChange = { modelName = it; prefs.edit().putString("api_model", it).apply() }, label = { Text("اسم النموذج", color = Color.White) }, textStyle = LocalTextStyle.current.copy(color = Color.White), modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it; ApiKeyVault.save(context, it) }, label = { Text("مفتاح API", color = Color.White) }, textStyle = LocalTextStyle.current.copy(color = Color.White), modifier = Modifier.fillMaxWidth())
                            } else {
                                Button(onClick = { modelPicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("اختيار ملف نموذج .task من الهاتف")
                                }
                                Text(if (modelPath.isBlank()) "لم يتم اختيار نموذج محلي بعد" else "المسار: $modelPath", color = Color.LightGray, fontSize = 12.sp)
                            }
                            if (statusMsg.isNotBlank()) Text(statusMsg, color = Lilac)
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("ذكريات لينا عنك", color = Lilac, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            OutlinedTextField(value = memoryTitle, onValueChange = { memoryTitle = it }, label = { Text("العنوان (مثلاً: اسمي)", color = Color.White) }, textStyle = LocalTextStyle.current.copy(color = Color.White), modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = memoryContent, onValueChange = { memoryContent = it }, label = { Text("التفاصيل", color = Color.White) }, textStyle = LocalTextStyle.current.copy(color = Color.White), modifier = Modifier.fillMaxWidth())
                            Button(onClick = {
                                if (memoryTitle.isNotBlank() && memoryContent.isNotBlank()) {
                                    scope.launch {
                                        dao.insertMemory(MemoryEntity(title = memoryTitle.trim(), content = memoryContent.trim()))
                                        memoryTitle = ""; memoryContent = ""
                                    }
                                }
                            }) { Text("حفظ الذكرى") }
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(memories, key = { it.id }) { m ->
                                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(12.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(m.title, color = Lilac, fontWeight = FontWeight.Bold)
                                                Text(m.content, color = Color.White, fontSize = 13.sp)
                                            }
                                            TextButton(onClick = { scope.launch { dao.deleteMemory(m.id) } }) { Text("حذف", color = Color(0xFFFF8A8A)) }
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
