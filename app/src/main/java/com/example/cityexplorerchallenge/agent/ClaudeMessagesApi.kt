package com.example.cityexplorerchallenge.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Plain HTTPS client for the Claude Messages API (no SDK needed on Android). */
class ClaudeMessagesApi(private val apiKey: String) : MessagesApi {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    override suspend fun createMessage(request: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val httpRequest = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .addHeader("content-type", "application/json")
            .post(request.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(httpRequest).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val apiMessage = runCatching {
                    JSONObject(body).getJSONObject("error").getString("message")
                }.getOrDefault(body.take(200))
                throw AgentException("Claude API error ${response.code}: $apiMessage")
            }
            JSONObject(body)
        }
    }
}
