package com.genio.assistant

import android.telecom.Call
import android.telecom.CallScreeningService
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class GenioCallScreeningService : CallScreeningService() {
    private var tts: TextToSpeech? = null

    override fun onScreenCall(callDetails: Call.Details) {
        if (callDetails.callDirection != Call.Details.DIRECTION_INCOMING) return

        // Allow the call. This service only announces the caller ID supplied by Android.
        respondToCall(callDetails, CallResponse.Builder().build())

        val caller = callDetails.handle
            ?.takeIf { it.scheme == "tel" }
            ?.schemeSpecificPart
            ?.takeIf { it.isNotBlank() }
            ?: "número desconhecido"

        announceCaller(caller)
    }

    private fun announceCaller(caller: String) {
        val engine = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val language = engineRef?.setLanguage(Locale("pt", "PT")) ?: TextToSpeech.ERROR
                if (language >= TextToSpeech.LANG_AVAILABLE) {
                    @Suppress("DEPRECATION")
                    engineRef?.speak(
                        "Chamada recebida de $caller",
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "genio-incoming-call"
                    )
                }
            }
        }
        engineRef = engine
        tts = engine
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                engine.shutdown()
                if (tts === engine) tts = null
                if (engineRef === engine) engineRef = null
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                engine.shutdown()
                if (tts === engine) tts = null
                if (engineRef === engine) engineRef = null
            }
        })
    }

    override fun onDestroy() {
        tts?.shutdown()
        tts = null
        engineRef = null
        super.onDestroy()
    }

    private var engineRef: TextToSpeech?
        get() = tts
        set(value) { tts = value }
}
