package com.genio.assistant

import android.os.Bundle
import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.provider.CallLog
import android.view.KeyEvent
import android.media.AudioManager
import java.text.SimpleDateFormat
import java.util.Date
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun findActivity(context: Context): Activity? {
    var current: Context? = context
    while (current is android.content.ContextWrapper) {
        if (current is Activity) return current
        val next = current.baseContext
        if (next === current) break
        current = next
    }
    return current as? Activity
}

private val Night = Color(0xFF07111F)
private val Panel = Color(0xFF101F32)
private val Accent = Color(0xFF42D6C5)
private val SoftText = Color(0xFFB7C5D6)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Accent,
                background = Night,
                surface = Panel,
                onPrimary = Night,
                onBackground = Color.White,
                onSurface = Color.White
            )) {
                GenioApp(initialRecoveryToken = extractRecoveryToken(intent))
            }
        }
    }
}

private fun extractRecoveryToken(intent: Intent?): String? {
    val fragment = intent?.data?.fragment ?: return null
    val values = fragment.split("&").mapNotNull { part ->
        val pair = part.split("=", limit = 2)
        if (pair.size == 2) pair[0] to Uri.decode(pair[1]) else null
    }.toMap()
    return if (values["type"] == "recovery") values["access_token"] else null
}

private fun engineLanguageSetup(engine: TextToSpeech?): Boolean {
    if (engine == null) return false
    val result = engine.setLanguage(Locale.forLanguageTag("pt-PT"))
    return result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
}

private data class ChatMessage(val text: String, val fromUser: Boolean)

private data class MissedCall(val number: String, val date: String, val name: String)

private fun loadMissedCalls(context: Context): List<MissedCall> {
    if (context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return emptyList()
    val result = mutableListOf<MissedCall>()
    val projection = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.CACHED_NAME)
    try {
        context.contentResolver.query(CallLog.Calls.CONTENT_URI, projection,
            "${CallLog.Calls.TYPE} = ?", arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
            "${CallLog.Calls.DATE} DESC")?.use { cursor ->
            val numberIndex = cursor.getColumnIndex(CallLog.Calls.NUMBER)
            val dateIndex = cursor.getColumnIndex(CallLog.Calls.DATE)
            val nameIndex = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
            while (cursor.moveToNext() && result.size < 20) {
                val number = if (numberIndex >= 0) cursor.getString(numberIndex).orEmpty() else ""
                val timestamp = if (dateIndex >= 0) cursor.getLong(dateIndex) else 0L
                val name = if (nameIndex >= 0) cursor.getString(nameIndex).orEmpty() else ""
                result.add(MissedCall(number.ifBlank { "Número privado/desconhecido" }, SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(timestamp)), name))
            }
        }
    } catch (error: Exception) { android.util.Log.e("GENIO", "Falha ao consultar chamadas perdidas", error) }
    return result
}

private fun openInstalledApp(context: Context, spoken: String): String? {
    val command = spoken.lowercase(Locale.ROOT).trim()
    val prefixes = listOf("genio abre ", "genio abrir ", "abre a aplicação ", "abrir a aplicação ", "abre aplicação ", "abrir aplicação ", "abre o ", "abre a ", "abrir o ", "abrir a ")
    val requested = prefixes.firstOrNull { command.startsWith(it) }?.let { command.removePrefix(it).trim() } ?: return null
    if (requested.isBlank()) return null
    val manager = context.packageManager
    val apps = manager.getInstalledApplications(PackageManager.GET_META_DATA)
    val match = apps.firstOrNull { app ->
        val label = manager.getApplicationLabel(app).toString().lowercase(Locale.ROOT)
        label == requested || label.contains(requested)
    } ?: return "Não encontrei a aplicação $requested instalada neste telemóvel."
    val launch = manager.getLaunchIntentForPackage(match.packageName)
        ?: return "A aplicação encontrada não permite abertura directa."
    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(launch)
    return "A abrir " + manager.getApplicationLabel(match) + "."
}

private fun findAndOpenLocalAudio(context: Context, spoken: String): String {
    val permission = if (android.os.Build.VERSION.SDK_INT >= 33) {
        "android.permission.READ_MEDIA_AUDIO"
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
        return "Preciso de autorização para procurar músicas no telemóvel. Autoriza o acesso aos ficheiros de áudio e repete o comando."
    }

    val requestedTitle = spoken.lowercase(Locale.ROOT)
        .replace("genio", "")
        .replace("reproduz", "")
        .replace("toca", "")
        .replace("procura", "")
        .replace("a música", "")
        .replace("a musica", "")
        .replace("música", "")
        .replace("musica", "")
        .trim()

    val projection = arrayOf(
        android.provider.MediaStore.Audio.Media._ID,
        android.provider.MediaStore.Audio.Media.TITLE,
        android.provider.MediaStore.Audio.Media.ARTIST
    )
    val collection = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val selection = if (requestedTitle.isNotBlank()) "${android.provider.MediaStore.Audio.Media.TITLE} LIKE ?" else null
    val selectionArgs = if (requestedTitle.isNotBlank()) arrayOf("%$requestedTitle%") else null

    context.contentResolver.query(
        collection, projection, selection, selectionArgs,
        "${android.provider.MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val id = cursor.getLong(cursor.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media._ID))
            val title = cursor.getString(cursor.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media.TITLE)) ?: "Música"
            val artistIndex = cursor.getColumnIndex(android.provider.MediaStore.Audio.Media.ARTIST)
            val artist = if (artistIndex >= 0) cursor.getString(artistIndex).orEmpty() else ""
            val uri = Uri.withAppendedPath(collection, id.toString())
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "audio/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            return if (artist.isBlank()) "A abrir $title." else "A abrir $title, de $artist."
        }
    }
    return if (requestedTitle.isBlank()) "Não encontrei músicas no armazenamento partilhado do telemóvel." else "Não encontrei uma música com o nome $requestedTitle."
}

private fun readGenioNotifications(context: Context): String {
    if (!GenioNotificationListenerService.isEnabled(context)) {
        context.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Ainda não tenho autorização para ler notificações. Activa o acesso de notificações para GENIO e repete «ler notificações»."
    }
    val items = GenioNotificationListenerService.latest()
    if (items.isEmpty()) return "Não encontrei notificações recentes com conteúdo disponível. Confirma se existem notificações e se a pré-visualização está activa."
    return "Notificações recentes: " + items.joinToString(". ") { item ->
        val content = listOf(item.title, item.text).filter { it.isNotBlank() }.distinct().joinToString(": ")
        item.app + ": " + content
    }
}

private fun runVoiceMediaCommand(context: Context, spoken: String): String? {
    val command = spoken.lowercase(Locale.ROOT).trim()
    return try {
        openInstalledApp(context, command)?.let { return it }
        if (command.contains("ler notificações") || command.contains("lê as notificações") || command.contains("ler mensagens recentes") || command.contains("há mensagens")) return readGenioNotifications(context)
        when {
            command.contains("acessibilidade") && (command.contains("activar") || command.contains("ativar") || command.contains("abrir") || command.contains("abre")) -> {
                context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Abri as definições de acessibilidade. Selecciona GENIO e activa o serviço manualmente."
            }
            command == "voltar" || command == "genio voltar" -> {
                if (GenioAccessibilityService.perform(context, android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)) "A voltar." else "Activa primeiro o serviço de acessibilidade do GENIO nas definições do Android."
            }
            command == "ir para o início" || command == "ecrã inicial" || command == "tela inicial" || command == "genio início" -> {
                if (GenioAccessibilityService.perform(context, android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)) "A abrir o ecrã inicial." else "Activa primeiro o serviço de acessibilidade do GENIO nas definições do Android."
            }
            command.contains("mostrar notificações") || command == "abrir notificações" -> {
                if (GenioAccessibilityService.perform(context, android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)) "A abrir as notificações." else "Activa primeiro o serviço de acessibilidade do GENIO nas definições do Android."
            }
            command.contains("definições rápidas") || command.contains("painel rápido") || command.contains("painel de controlo") -> {
                if (GenioAccessibilityService.perform(context, android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) "A abrir as definições rápidas." else "Activa primeiro o serviço de acessibilidade do GENIO nas definições do Android."
            }
            command == "abrir definições" || command == "abre definições" || command == "abre as definições" -> {
                context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "A abrir as definições do telemóvel."
            }
            command.contains("bluetooth") && (command.contains("abrir") || command.contains("abre") || command.contains("definições")) -> {
                context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "A abrir as definições de Bluetooth. A activação final depende do Android."
            }
            command.contains("wi-fi") || command.contains("wifi") -> {
                context.startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "A abrir as definições de Wi-Fi."
            }
            command.contains("abrir pasta") || command.contains("abre pasta") || command.contains("abrir ficheiros") || command.contains("abre ficheiros") || command.contains("gestor de ficheiros") || command.contains("downloads") || command.contains("documentos") -> {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                context.startActivity(intent)
                "Abri o selector de pastas. Escolhe a pasta que queres consultar."
            }
            command.contains("reproduz") && (command.contains("vídeo") || command.contains("video")) || command.contains("abrir vídeo") || command.contains("abre vídeo") -> {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "video/*"; addCategory(Intent.CATEGORY_OPENABLE); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                context.startActivity(intent)
                "Escolhe o vídeo. O Android vai abri-lo no leitor disponível."
            }
            command.contains("reproduz") && (command.contains("áudio") || command.contains("audio") || command.contains("música") || command.contains("musica")) ||
                command.startsWith("toca ") || command == "reproduz música" || command == "reproduz musica" ->
                findAndOpenLocalAudio(context, command)
            command.contains("abrir áudio") || command.contains("abre música") -> {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "audio/*"; addCategory(Intent.CATEGORY_OPENABLE); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                context.startActivity(intent)
                "Escolhe o áudio. O Android vai abri-lo no leitor disponível."
            }
            command.contains("pausa") || command.contains("pausar") -> {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
                "Comando de pausa enviado ao leitor activo."
            }
            command.contains("continua") || command.contains("retoma") || command.contains("reproduzir") || command == "play" -> {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
                "Comando de reprodução enviado ao leitor activo."
            }
            command.contains("próxima música") || command.contains("proxima musica") || command.contains("seguinte") -> {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT))
                "Comando para a próxima faixa enviado."
            }
            command.contains("parar música") || command.contains("parar a música") || command.contains("pára a música") || command.contains("stop") -> {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_STOP))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_STOP))
                "Comando para parar a reprodução enviado."
            }
            else -> null
        }
    } catch (error: Exception) {
        android.util.Log.e("GENIO", "Falha ao executar comando multimédia", error)
        "Não consegui abrir essa opção. Verifica se existe uma aplicação compatível instalada."
    }
}

@Composable
private fun GenioApp(initialRecoveryToken: String? = null) {
    var accessToken by remember { mutableStateOf<String?>(null) }
    var recoveryToken by remember { mutableStateOf(initialRecoveryToken) }
    var newPassword by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isSignUp by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("A tua inteligência pessoal começa aqui.") }

    if (accessToken == null) {
        AuthScreen(
            email = email,
            onEmailChange = { email = it },
            password = password,
            onPasswordChange = { password = it },
            isSignUp = isSignUp,
            recoveryToken = recoveryToken,
            newPassword = newPassword,
            onNewPasswordChange = { newPassword = it },
            onForgotPassword = {
                val cleanEmail = email.trim()
                if (cleanEmail.isBlank()) status = "Introduz primeiro o teu email." else {
                    busy = true
                    Thread {
                        try {
                            val message = SupabaseApi.requestPasswordReset(cleanEmail)
                            android.os.Handler(android.os.Looper.getMainLooper()).post { status = message; busy = false }
                        } catch (error: Exception) {
                            android.os.Handler(android.os.Looper.getMainLooper()).post { status = error.message ?: "Falha ao solicitar recuperação."; busy = false }
                        }
                    }.start()
                }
            },
            onToggleMode = {
                isSignUp = !isSignUp
                status = if (isSignUp) "Inicia sessão na tua conta." else "Cria a tua conta GENIO."
            },
            busy = busy,
            status = status,
            onSubmit = {
                val cleanEmail = email.trim()
                if (recoveryToken != null) {
                    if (newPassword.length < 6) status = "A nova palavra-passe deve ter pelo menos 6 caracteres." else {
                        busy = true
                        Thread {
                            try {
                                SupabaseApi.updatePassword(recoveryToken!!, newPassword)
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    recoveryToken = null
                                    password = newPassword
                                    newPassword = ""
                                    status = "Palavra-passe actualizada. Inicia sessão com a nova palavra-passe."
                                    busy = false
                                }
                            } catch (error: Exception) {
                                android.os.Handler(android.os.Looper.getMainLooper()).post { status = error.message ?: "Falha ao actualizar palavra-passe."; busy = false }
                            }
                        }.start()
                    }
                } else if (cleanEmail.isBlank() || password.length < 6) {
                    status = "Introduz um email válido e uma palavra-passe com pelo menos 6 caracteres."
                } else {
                    busy = true
                    status = if (isSignUp) "A criar a tua conta..." else "A iniciar sessão..."
                    Thread {
                        try {
                            val result = if (isSignUp) {
                                SupabaseApi.signUp(cleanEmail, password)
                            } else {
                                SupabaseApi.signIn(cleanEmail, password)
                            }
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                accessToken = result.accessToken
                                status = result.message
                                busy = false
                            }
                        } catch (error: Exception) {
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                status = error.message ?: "Não foi possível concluir o pedido."
                                busy = false
                            }
                        }
                    }.start()
                }
            }
        )
    } else {
        ChatScreen(
            accessToken = accessToken!!,
            onSignOut = {
                accessToken = null
                password = ""
                status = "Sessão terminada neste dispositivo."
            }
        )
    }
}

@Composable
private fun AuthScreen(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    isSignUp: Boolean,
    recoveryToken: String?,
    newPassword: String,
    onNewPasswordChange: (String) -> Unit,
    onForgotPassword: () -> Unit,
    onToggleMode: () -> Unit,
    busy: Boolean,
    status: String,
    onSubmit: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxSize(), color = Night) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(62.dp).background(Accent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("G", color = Night, fontSize = 34.sp, fontWeight = FontWeight.Black)
            }
            Spacer(modifier = Modifier.height(20.dp))
            Text("GENIO", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("ASSISTENTE PESSOAL INTELIGENTE", color = Accent, fontSize = 10.sp, letterSpacing = 2.sp)
            Spacer(modifier = Modifier.height(30.dp))
            Text(if (recoveryToken != null) "Definir nova palavra-passe" else if (isSignUp) "Criar conta" else "Bem-vindo de volta", fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(18.dp))
            AuthField(value = email, onValueChange = onEmailChange, placeholder = "Email", secret = false)
            Spacer(modifier = Modifier.height(12.dp))
            if (recoveryToken != null) AuthField(value = newPassword, onValueChange = onNewPasswordChange, placeholder = "Nova palavra-passe", secret = true) else AuthField(value = password, onValueChange = onPasswordChange, placeholder = "Palavra-passe (mínimo 6 caracteres)", secret = true)
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onSubmit,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(if (busy) "Aguarda..." else if (recoveryToken != null) "Guardar nova palavra-passe" else if (isSignUp) "Criar conta" else "Iniciar sessão", color = Night, fontWeight = FontWeight.Bold)
            }
            if (recoveryToken == null && !isSignUp) TextButton(onClick = onForgotPassword, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Esqueci-me da palavra-passe", color = Accent) }
            if (recoveryToken == null) TextButton(onClick = onToggleMode, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(if (isSignUp) "Já tenho conta — iniciar sessão" else "Ainda não tenho conta — criar", color = Accent)
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(status, color = SoftText, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(18.dp))
            Text("A tua sessão é mantida apenas enquanto a aplicação estiver aberta nesta versão.", color = SoftText, fontSize = 10.sp)
        }
    }
}

@Composable
private fun AuthField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    secret: Boolean
) {
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(placeholder) },
        singleLine = true,
        visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Accent,
            focusedLabelColor = Accent,
            cursorColor = Accent
        )
    )
}

@Composable
private fun ChatScreen(accessToken: String, onSignOut: () -> Unit) {
    val context = LocalContext.current
    var speechOutput by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(context) {
        val engine = TextToSpeech(context) { result ->
            if (result == TextToSpeech.SUCCESS) {
                val languageResult = speechOutput?.let { engineLanguageSetup(it) } ?: false
                if (!languageResult) android.util.Log.w("GENIO", "Voz portuguesa indisponível no motor TTS.")
            }
        }
        speechOutput = engine
        onDispose {
            engine.stop()
            engine.shutdown()
            speechOutput = null
        }
    }
    val preferences = remember { context.getSharedPreferences("genio_settings", Context.MODE_PRIVATE) }
    var autoAnswer by remember { mutableStateOf(preferences.getBoolean("auto_answer", false)) }
    var callRoleStatus by remember { mutableStateOf("Identificação de chamadas ainda não activada.") }
    var missedCalls by remember { mutableStateOf(emptyList<MissedCall>()) }
    var callLogStatus by remember { mutableStateOf("Autoriza o acesso para consultar chamadas perdidas.") }
    val messages = remember {
        mutableStateListOf(ChatMessage("Olá! Sou o GENIO. Agora estou ligado ao teu serviço de IA.", false))
    }
    var draft by remember { mutableStateOf("") }
    var conversationId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Ligação autenticada ao GENIO.") }
    var accessibilityEnabled by remember { mutableStateOf(GenioAccessibilityService.isEnabled(context)) }
    var showDeviceControls by remember { mutableStateOf(false) }
    var voiceState by remember { mutableStateOf("Pronto") }

    LaunchedEffect(accessToken) {
        Thread {
            try {
                val (restoredConversationId, restoredMessages) = SupabaseApi.loadLatestConversation(accessToken)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    conversationId = restoredConversationId
                    if (restoredMessages.isNotEmpty()) {
                        messages.clear()
                        restoredMessages.forEach { item -> messages.add(ChatMessage(item.text, item.fromUser)) }
                        status = "Histórico recuperado. Podes continuar a conversa."
                    } else {
                        status = "Ligação autenticada ao GENIO. Inicia uma conversa."
                    }
                }
            } catch (error: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    status = "Ligação autenticada. Não foi possível recuperar o histórico: ${error.message ?: "erro de ligação"}"
                }
            }
        }.start()
    }

    fun submitMessage(voiceText: String? = null) {
        val textToSend = (voiceText ?: draft).trim()
        if (textToSend.isBlank() || busy) return
        messages.add(ChatMessage(textToSend, true))
        draft = ""
        val localAction = runVoiceMediaCommand(context, textToSend)
        if (localAction != null) {
            messages.add(ChatMessage(localAction, false))
            status = "Acção local processada pelo Android."
            speechOutput?.speak(localAction, TextToSpeech.QUEUE_FLUSH, null, "genio-local-action")
            return
        }
        busy = true
        status = "O GENIO está a pensar..."
        Thread {
            try {
                val result = SupabaseApi.sendMessage(accessToken, textToSend, conversationId)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    conversationId = result.conversationId
                    messages.add(ChatMessage(result.reply, false))
                    speechOutput?.speak(result.reply, TextToSpeech.QUEUE_FLUSH, null, "genio-reply")
                    status = "Resposta recebida e conversa guardada."
                    busy = false
                }
            } catch (error: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    messages.add(ChatMessage(error.message ?: "Falha ao contactar o GENIO.", false))
                    status = "Não foi possível obter resposta."
                    busy = false
                }
            }
        }.start()
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Night) {
        Column(modifier = Modifier.fillMaxSize().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(46.dp).background(Accent, CircleShape), contentAlignment = Alignment.Center) {
                    Text("G", color = Night, fontSize = 25.sp, fontWeight = FontWeight.Black)
                }
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text("GENIO", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text("IA PESSOAL • ONLINE", color = Accent, fontSize = 10.sp, letterSpacing = 1.5.sp)
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onSignOut) { Text("Sair", color = SoftText) }
            }

            Spacer(modifier = Modifier.height(22.dp))
            Text("Em que posso ajudar?", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(status, color = SoftText, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(10.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("LIGAÇÕES AO TELEMÓVEL", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(if (accessibilityEnabled) "Controlo Android activo" else "Configurar acessibilidade, chamadas e permissões", color = SoftText, fontSize = 10.sp)
                    }
                    TextButton(onClick = { showDeviceControls = !showDeviceControls }) { Text(if (showDeviceControls) "Fechar" else "Configurar", color = Accent) }
                }
            }
            if (showDeviceControls) {
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Text("CONTROLO DO ANDROID", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (accessibilityEnabled) "Serviço activo. Comandos básicos do Android disponíveis." else "Autoriza o serviço nas definições para permitir comandos básicos do Android.",
                            color = SoftText,
                            fontSize = 11.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = {
                                try {
                                    val detailIntent = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").apply {
                                        putExtra("android.provider.extra.ACCESSIBILITY_SERVICE", android.content.ComponentName(context, GenioAccessibilityService::class.java))
                                        data = Uri.parse("package:" + context.packageName)
                                    }
                                    if (detailIntent.resolveActivity(context.packageManager) != null) context.startActivity(detailIntent)
                                    else context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                    status = "Selecciona GENIO — Controlo do Android e activa o serviço. Depois regressa e toca em Verificar autorização."
                                } catch (error: Exception) {
                                    status = "Não consegui abrir as definições. Abre Definições > Acessibilidade > Aplicações transferidas > GENIO."
                                    android.util.Log.e("GENIO", "Falha ao abrir definições de acessibilidade", error)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (accessibilityEnabled) "Gerir acessibilidade" else "Autorizar controlo do Android") }
                        TextButton(onClick = {
                            accessibilityEnabled = GenioAccessibilityService.isEnabled(context)
                            status = if (accessibilityEnabled) "Acessibilidade do GENIO está activa." else "O serviço ainda não está activo. Autoriza-o nas definições."
                        }) { Text("Verificar autorização", color = Accent) }
                        Button(
                            onClick = {
                                try {
                                    context.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
                                    status = "Activa o acesso de notificações para GENIO. Depois diz: «ler notificações»."
                                } catch (error: Exception) {
                                    status = "Abre Definições > Notificações > Acesso a notificações e activa GENIO."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (GenioNotificationListenerService.isEnabled(context)) "Gerir acesso às notificações" else "Autorizar leitura de notificações") }
                        Text(if (GenioNotificationListenerService.isEnabled(context)) "Acesso activo: o GENIO pode ler pré-visualizações recentes disponibilizadas pelas aplicações." else "Sem autorização, o GENIO não consegue ler o conteúdo das notificações.", color = SoftText, fontSize = 10.sp)
                        Text("Comandos: «voltar», «ecrã inicial», «mostrar notificações» e «definições rápidas».", color = SoftText, fontSize = 10.sp)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Text("CHAMADAS DO GENIO", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(callRoleStatus, color = SoftText, fontSize = 11.sp)
                        Button(
                            onClick = {
                                try {
                                    val roles = context.getSystemService(RoleManager::class.java)
                                    if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                                        context.startActivity(roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                                        callRoleStatus = "Confirma o pedido do Android para o GENIO identificar chamadas. Depois regressa à aplicação."
                                    } else {
                                        callRoleStatus = "Este Android não disponibiliza a função de identificação de chamadas."
                                    }
                                } catch (error: Exception) {
                                    callRoleStatus = "Não foi possível abrir a autorização de chamadas. Verifica as aplicações predefinidas nas definições do telemóvel."
                                    android.util.Log.e("GENIO", "Falha ao pedir função de identificação de chamadas", error)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Activar identificação de chamadas") }
                        Text(
                        "Atendimento automático: ainda não disponível. O Android exige compatibilidade específica com a aplicação de telefone predefinida. Podes experimentar o comando de voz «atender chamada» quando o telefone estiver a tocar.",
                        color = SoftText,
                        fontSize = 11.sp
                    )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("CHAMADAS PERDIDAS", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text(callLogStatus, color = SoftText, fontSize = 10.sp)
                            }
                            TextButton(onClick = {
                                val activity = findActivity(context)
                                if (activity != null && activity.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
                                    activity.requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG), 4104)
                                    callLogStatus = "Autoriza o acesso ao histórico e toca novamente em Actualizar."
                                } else {
                                    missedCalls = loadMissedCalls(context)
                                    callLogStatus = if (missedCalls.isEmpty()) "Não há chamadas perdidas registadas." else "${missedCalls.size} chamada(s) perdida(s)."
                                }
                            }) { Text("Actualizar", color = Accent) }
                        }
                        if (missedCalls.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            missedCalls.take(5).forEach { call ->
                                Text((if (call.name.isNotBlank()) call.name + " • " else "") + call.number, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(call.date, color = SoftText, fontSize = 10.sp)
                                Spacer(modifier = Modifier.height(5.dp))
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
    
    
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages) { message ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = if (message.fromUser) Color(0xFF174C50) else Panel),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(0.9f)
                        ) {
                            Text(message.text, modifier = Modifier.padding(14.dp), color = Color.White, fontSize = 14.sp)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(24.dp)).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        val activity = findActivity(context)
                        if (activity == null) {
                            status = "Não foi possível iniciar o microfone."
                        } else if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 4103)
                            voiceState = "Permissão necessária"
                            status = "O Android vai pedir acesso ao microfone. Depois regressa e toca em Voz."
                        } else if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                            status = "O reconhecimento de voz não está disponível neste telemóvel."
                        } else {
                            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                            recognizer.setRecognitionListener(object : RecognitionListener {
                                override fun onReadyForSpeech(params: Bundle?) { voiceState = "A ouvir"; status = "Estou a ouvir... Fala agora." }
                                override fun onBeginningOfSpeech() { voiceState = "A ouvir"; status = "Continua a falar..." }
                                override fun onRmsChanged(rmsdB: Float) = Unit
                                override fun onBufferReceived(buffer: ByteArray?) = Unit
                                override fun onEndOfSpeech() { status = "A processar a tua voz..." }
                                override fun onError(error: Int) {
                                    voiceState = "Pronto"
                                    status = "O reconhecimento de voz falhou (código $error). Toca em Voz para tentar novamente."
                                    recognizer.destroy()
                                }
                                override fun onResults(results: Bundle?) {
                                    voiceState = "Pronto"
                                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                                    if (!spoken.isNullOrBlank()) {
                                        if (spoken.lowercase(Locale.ROOT).contains("atender")) {
                                            val currentActivity = findActivity(context)
                                            if (currentActivity != null && currentActivity.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
                                                currentActivity.requestPermissions(arrayOf(Manifest.permission.ANSWER_PHONE_CALLS), 4102)
                                                status = "Autoriza a permissão de chamadas e repete o comando."
                                            } else {
                                                try {
                                                    context.getSystemService(TelecomManager::class.java)?.acceptRingingCall()
                                                    status = "Comando de atendimento enviado ao Android."
                                                } catch (error: Exception) {
                                                    status = "Não foi possível atender. Confirma a permissão de chamadas."
                                                }
                                            }
                                        } else {
                                            val mediaResult = runVoiceMediaCommand(context, spoken)
                                            if (mediaResult != null) {
                                                status = mediaResult
                                                val audioPermission = if (android.os.Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO" else Manifest.permission.READ_EXTERNAL_STORAGE
                                                val permissionActivity = findActivity(context)
                                                if (mediaResult.startsWith("Preciso de autorização") && permissionActivity != null) {
                                                    permissionActivity.requestPermissions(arrayOf(audioPermission), 4105)
                                                }
                                                speechOutput?.speak(mediaResult, TextToSpeech.QUEUE_FLUSH, null, "genio-command")
                                            } else {
                                                status = "Compreendi a tua voz. A enviar para o GENIO..."
                                                submitMessage(spoken)
                                            }
                                        }
                                    } else status = "Não reconheci nenhuma frase."
                                    recognizer.destroy()
                                }
                                override fun onPartialResults(partialResults: Bundle?) = Unit
                                override fun onEvent(eventType: Int, params: Bundle?) = Unit
                            })
                            val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-PT")
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pt-PT")
                            }
                            voiceState = "A iniciar"
                            status = "A preparar o microfone..."
                            recognizer.startListening(speechIntent)
                        }
                    },
                    modifier = Modifier.height(44.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent)
                ) { Text(if (voiceState == "A ouvir") "■" else "🎙 Voz", color = Night, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp),
                    decorationBox = { inner ->
                        Box {
                            if (draft.isEmpty()) Text("Escreve uma mensagem...", color = SoftText, fontSize = 14.sp)
                            inner()
                        }
                    }
                )
                Button(
                    onClick = { submitMessage() },
                    enabled = !busy,
                    modifier = Modifier.size(44.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent)
                ) {
                    Icon(Icons.Default.Send, contentDescription = "Enviar mensagem", tint = Night)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(if (busy) "A processar pedido..." else "As mensagens são processadas de forma segura pelo servidor.", color = SoftText, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}
