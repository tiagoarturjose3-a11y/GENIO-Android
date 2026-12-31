package com.genio.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.provider.ContactsContract
import java.util.Locale

class GenioCallScreeningService : CallScreeningService() {
    private var tts: TextToSpeech? = null

    override fun onScreenCall(callDetails: Call.Details) {
        if (callDetails.callDirection != Call.Details.DIRECTION_INCOMING) return

        // Do not block or reject calls. Always notify Android that this call is allowed.
        respondToCall(callDetails, CallResponse.Builder().build())

        val number = callDetails.handle
            ?.takeIf { it.scheme == "tel" }
            ?.schemeSpecificPart
            ?.takeIf { it.isNotBlank() }

        if (number != null) announceCaller(findContactName(number) ?: number)

        val prefs = getSharedPreferences("genio_settings", MODE_PRIVATE)
        if (prefs.getBoolean("auto_answer", false) &&
            checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        ) {
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    getSystemService(TelecomManager::class.java)?.acceptRingingCall()
                } catch (error: Exception) {
                    android.util.Log.e("GENIO", "Não foi possível atender a chamada", error)
                }
            }, 1200L)
        }
    }

    private fun findContactName(number: String): String? {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (error: Exception) {
            android.util.Log.w("GENIO", "Falha ao consultar contacto", error)
            null
        }
    }

    private fun announceCaller(caller: String) {
        val engine = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val language = tts?.setLanguage(Locale("pt", "PT")) ?: TextToSpeech.ERROR
                if (language >= TextToSpeech.LANG_AVAILABLE) {
                    @Suppress("DEPRECATION")
                    tts?.speak("Chamada recebida de $caller", TextToSpeech.QUEUE_FLUSH, null, "genio-incoming-call")
                }
            }
        }
        tts = engine
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { engine.shutdown(); if (tts === engine) tts = null }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { engine.shutdown(); if (tts === engine) tts = null }
        })
    }

    override fun onDestroy() {
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}
