package com.genio.assistant

import org.json.JSONObject
import org.json.JSONArray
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

data class GenioHistoryMessage(val text: String, val fromUser: Boolean)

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
            path = "/auth/v1/recover?redirect_to=genio%3A%2F%2Fauth-callback",
            method = "POST",
            body = JSONObject()
                .put("email", email)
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

    fun loadLatestConversation(accessToken: String): Pair<String?, List<GenioHistoryMessage>> {
        val conversations = request(
            path = "/rest/v1/conversations?select=id&order=updated_at.desc&limit=1",
            method = "GET",
            body = null,
            accessToken = accessToken
        ).optJSONArray("data") ?: JSONArray()
        if (conversations.length() == 0) return null to emptyList()
        val id = conversations.getJSONObject(0).optString("id")
        if (id.isBlank()) return null to emptyList()

        val rows = request(
            path = "/rest/v1/messages?select=role,content&conversation_id=eq.$id&order=created_at.asc&limit=60",
            method = "GET",
            body = null,
            accessToken = accessToken
        ).optJSONArray("data") ?: JSONArray()
        val history = mutableListOf<GenioHistoryMessage>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val role = row.optString("role")
            val content = row.optString("content")
            if (content.isNotBlank() && (role == "user" || role == "assistant")) {
                history.add(GenioHistoryMessage(content, role == "user"))
            }
        }
        return id to history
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
        body: JSONObject?,
        accessToken: String? = null
    ): JSONObject {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20000
            readTimeout = 60000
            doOutput = body != null
            setRequestProperty("apikey", PUBLISHABLE_KEY)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            if (accessToken != null) {
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
        }

        try {
            if (body != null) {
                connection.outputStream.use { output ->
                    output.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = if (responseText.isBlank()) JSONObject() else if (responseText.trimStart().startsWith("[")) JSONObject().put("data", JSONArray(responseText)) else JSONObject(responseText)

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
