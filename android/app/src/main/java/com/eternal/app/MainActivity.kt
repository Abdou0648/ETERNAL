package com.eternal.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale

private val Night = Color(0xFF111318)
private val Panel = Color(0xFF20232B)
private val Lilac = Color(0xFFD8CDEB)

class MainActivity : ComponentActivity() {
    private var speaker: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speaker = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) speaker?.language = Locale("ar")
        }
        setContent { MaterialTheme { EternalApp(speak = { say(it) }) } }
    }

    private fun say(text: String) {
        speaker?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "eternal-${System.currentTimeMillis()}")
    }

    override fun onDestroy() {
        speaker?.stop()
        speaker?.shutdown()
        speaker = null
        super.onDestroy()
    }
}

private data class ChatLine(val fromUser: Boolean, val text: String)

@Composable
private fun EternalApp(speak: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs = remember { context.getSharedPreferences("eternal_local", Context.MODE_PRIVATE) }
    val history = remember {
        mutableStateListOf<ChatLine>().apply {
            prefs.getString("history", "")?.lineSequence()?.filter { it.isNotBlank() }?.toList()?.takeLast(80)?.forEach {
                val split = it.split("|", limit = 2)
                if (split.size == 2) add(ChatLine(split[0] == "U", split[1]))
            }
        }
    }
    var draft by remember { mutableStateOf("") }
    var memory by remember { mutableStateOf(prefs.getString("memory", "") ?: "") }
    var showCamera by remember { mutableStateOf(false) }
    var cameraGranted by remember { mutableStateOf(hasPermission(context, Manifest.permission.CAMERA)) }
    var micGranted by remember { mutableStateOf(hasPermission(context, Manifest.permission.RECORD_AUDIO)) }
    var status by remember { mutableStateOf("لينا هنا معاك. تقدر تكتب أو تستعمل الصوت.") }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        cameraGranted = result[Manifest.permission.CAMERA] == true || hasPermission(context, Manifest.permission.CAMERA)
        if (cameraGranted) showCamera = true
        micGranted = result[Manifest.permission.RECORD_AUDIO] == true || hasPermission(context, Manifest.permission.RECORD_AUDIO)
        if (showCamera && !cameraGranted) status = "صلاحية الكاميرا مرفوضة. تقدر تفعّلها من إعدادات الهاتف."
    }
    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) draft = spoken
        else status = "ما قدرتش نلتقط الكلام. جرّب مرة أخرى."
    }

    fun saveHistory() {
        prefs.edit().putString("history", history.takeLast(80).joinToString("\n") { (if (it.fromUser) "U" else "L") + "|" + it.text.replace("\n", " ") }).apply()
    }
    fun sendMessage() {
        val message = draft.trim()
        if (message.isEmpty()) return
        history.add(ChatLine(true, message))
        val reply = localReply(message, memory)
        history.add(ChatLine(false, reply))
        draft = ""
        saveHistory()
        speak(reply)
        status = "المحادثة محفوظة على الهاتف."
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Night) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ETERNAL", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Text("Lina", color = Lilac, fontSize = 18.sp)
                Spacer(Modifier.weight(1f))
                Text("OFFLINE", color = Color(0xFF9DD6B0), fontSize = 11.sp)
            }
            Spacer(Modifier.height(12.dp))
            val pulse = rememberInfiniteTransition(label = "lina-idle")
            val alpha by pulse.animateFloat(0.94f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "portrait-pulse")
            Image(
                painter = painterResource(R.drawable.lina_reference),
                contentDescription = "Lina portrait identity reference",
                modifier = Modifier.fillMaxWidth().height(270.dp).clip(RoundedCornerShape(22.dp)).alpha(alpha),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.height(10.dp))
            Text(status, color = Lilac, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(history.takeLast(30)) { line ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = if (line.fromUser) Color(0xFF303744) else Panel),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text((if (line.fromUser) "أنت: " else "لينا: ") + line.text, color = Color.White, modifier = Modifier.padding(11.dp), fontSize = 14.sp)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Panel).padding(12.dp)) {
                    if (draft.isEmpty()) Text("اكتب رسالة للينا...", color = Color.Gray)
                    BasicTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth(), textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 15.sp), maxLines = 3)
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { sendMessage() }, colors = ButtonDefaults.buttonColors(containerColor = Lilac)) { Text("إرسال", color = Night) }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = {
                    if (!micGranted) permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                    else {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-DZ")
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "تكلم مع لينا")
                        }
                        runCatching { speechLauncher.launch(intent) }.onFailure { status = "خدمة التعرف على الصوت غير متاحة في الهاتف." }
                    }
                }, modifier = Modifier.weight(1f)) { Text("🎙 صوت") }
                OutlinedButton(onClick = {
                    if (!cameraGranted) permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                    else showCamera = !showCamera
                }, modifier = Modifier.weight(1f)) { Text(if (showCamera) "إيقاف الكاميرا" else "📷 الكاميرا") }
                OutlinedButton(onClick = {
                    history.clear(); prefs.edit().remove("history").apply(); status = "تم مسح سجل المحادثة من هذا الهاتف."
                }, modifier = Modifier.weight(1f)) { Text("مسح") }
            }
            if (showCamera && cameraGranted) {
                Spacer(Modifier.height(8.dp))
                CameraPreview(lifecycleOwner, Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(16.dp)))
            }
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ذاكرة لينا:", color = Lilac, fontSize = 12.sp)
                Spacer(Modifier.width(7.dp))
                var memoryDraft by remember { mutableStateOf(memory) }
                BasicTextField(
                    value = memoryDraft,
                    onValueChange = { memoryDraft = it },
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Panel).padding(9.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 12.sp),
                    singleLine = true
                )
                Spacer(Modifier.width(6.dp))
                Button(onClick = { memory = memoryDraft; prefs.edit().putString("memory", memory).apply(); status = "تم حفظ الذاكرة محلياً." }, colors = ButtonDefaults.buttonColors(containerColor = Lilac)) {
                    Text("حفظ", color = Night, fontSize = 12.sp)
                }
            }
            Text("الشخصية هنا نسخة أولية: ردود محلية بسيطة، وليست نموذج ذكاء اصطناعي متقدماً.", color = Color(0xFF858895), fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun localReply(message: String, memory: String): String {
    val normalized = message.lowercase(Locale.ROOT)
    return when {
        normalized.contains("سلام") || normalized.contains("مرحبا") || normalized.contains("salam") -> "وعليكم السلام، فرحت كي جيت تهدر معايا. كيف راك اليوم؟"
        normalized.contains("اسمك") -> "أنا لينا، رفيقتك الافتراضية."
        normalized.contains("تحب") -> "نقدر نبادلك كلام لطيف ونهتم بالمحادثة تاعنا، ونحب نفهم أكثر واش يفرحك."
        normalized.contains("كيف حالك") || normalized.contains("واش راكي") -> "راني هنا معاك، ونتمنى تكون بخير. احكيلي واش في بالك."
        memory.isNotBlank() -> "سمعتك. نتفكر المعلومة اللي حفظتها: $memory. زيد احكيلي أكثر."
        else -> "فهمت واش قلت. احكيلي أكثر باش نقدر نجاوبك بطريقة أحسن."
    }
}

@Composable
private fun CameraPreview(lifecycleOwner: LifecycleOwner, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        val listener = Runnable {
            runCatching {
                val provider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview)
            }
        }
        cameraProviderFuture.addListener(listener, executor)
        onDispose { runCatching { cameraProviderFuture.get().unbindAll() } }
    }
    androidx.compose.ui.viewinterop.AndroidView(factory = { previewView }, modifier = modifier)
}
