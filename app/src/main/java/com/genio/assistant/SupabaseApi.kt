package com.genio.assistant

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class GenioAuthResult(
    val accessToken: String?,
    val message: String
)

data class GenioChatResult(
    val conversationId: String,
    val reply: String
)

object SupabaseApi {
    private const val BASE_URL = "https://qqpirnpoqlndlwufdmyz.supabase.co"
    // Publishable key: intended for client applications. Access is controlled by Supabase Auth and RLS.
    private const val PUBLISHABLE_KEY = "sb_publishable_Xg0eKVGWK2rgPCbYxtsSZg_QL7hnjR2"

    fun signUp(email: String, password: String): GenioAuthResult {
        val response = request(
            path = "/auth/v1/signup",
            method = "POST",
            body = JSONObject().put("email", email).put("password", password)
        )
        val token = response.optString("access_token").takeIf { it.isNotBlank() && it != "null" }
        return if (token != null) {
            GenioAuthResult(token, "Conta criada e sessão iniciada.")
        } else {
            GenioAuthResult(null, "Conta criada. Verifica o teu email para confirmar a conta e depois inicia sessão.")
        }
    }

    fun signIn(email: String, password: String): GenioAuthResult {
        val response = request(
            path = "/auth/v1/token?grant_type=password",
            method = "POST",
            body = JSONObject().put("email", email).put("password", password)
        )
        val token = response.optString("access_token").takeIf { it.isNotBlank() && it != "null" }
            ?: throw IllegalStateException("O Supabase não devolveu uma sessão válida.")
        return GenioAuthResult(token, "Sessão iniciada.")
    }

    fun requestPasswordReset(email: String): String {
        request(
            path = "/auth/v1/recover",
            method = "POST",
            body = JSONObject()
                .put("email", email)
                .put("redirect_to", "genio://auth-callback")
        )
        return "Se o endereço estiver registado, receberás um email com instruções para recuperar a conta."
    }

    fun updatePassword(accessToken: String, newPassword: String) {
        request(
            path = "/auth/v1/user",
            method = "PUT",
            body = JSONObject().put("password", newPassword),
            accessToken = accessToken
        )
    }

    fun sendMessage(accessToken: String, message: String, conversationId: String?): GenioChatResult {
        val body = JSONObject().put("message", message)
        if (!conversationId.isNullOrBlank()) body.put("conversation_id", conversationId)

        val response = request(
            path = "/functions/v1/genio-chat",
            method = "POST",
            body = body,
            accessToken = accessToken
        )
        val id = response.optString("conversation_id")
        val reply = response.optString("reply")
        if (id.isBlank() || reply.isBlank()) {
            throw IllegalStateException("Resposta incompleta recebida do GENIO.")
        }
        return GenioChatResult(id, reply)
    }

    private fun request(
        path: String,
        method: String,
        body: JSONObject,
        accessToken: String? = null
    ): JSONObject {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("apikey", PUBLISHABLE_KEY)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            if (accessToken != null) {
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
        }

        try {
            connection.outputStream.use { output ->
                output.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = if (responseText.isBlank()) JSONObject() else JSONObject(responseText)

            if (status !in 200..299) {
                val message = json.optString("msg")
                    .ifBlank { json.optString("message") }
                    .ifBlank { json.optString("error_description") }
                    .ifBlank { json.optString("error") }
                    .ifBlank { "Pedido recusado pelo servidor (HTTP $status)." }
                throw IllegalStateException(message)
            }
            return json
        } finally {
            connection.disconnect()
        }
    }
}
