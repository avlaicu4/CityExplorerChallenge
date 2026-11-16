package com.example.cityexplorerchallenge.agent

import com.google.firebase.Firebase
import com.google.firebase.ai.Chat
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Gemini through Firebase AI Logic (Gemini Developer API backend).
 * No API key in the app: requests go through the Firebase project from google-services.json
 * and are protected by Firebase App Check.
 */
class GeminiChatBackend(
    modelName: String,
    systemPrompt: String,
    tools: List<ToolSpec>
) : ChatBackend {

    // [AI][FIREBASE] Gemini prin Firebase AI Logic, fără cheie API în aplicație
    private val model: GenerativeModel = Firebase.ai(backend = GenerativeBackend.googleAI())
        .generativeModel(
            modelName = modelName,
            systemInstruction = content { text(systemPrompt) },
            // [AI] Uneltele aplicației, descrise pentru Gemini (function calling)
            tools = listOf(Tool.functionDeclarations(tools.map(::toDeclaration)))
        )

    /** The Chat object keeps the conversation history (including function calls). */
    private var chat: Chat = model.startChat()
    private var savedHistory: List<Content> = emptyList()

    override suspend fun sendUserMessage(text: String): ModelTurn = chat.sendMessage(text).toTurn()

    override suspend fun sendToolResults(results: List<ToolResult>): ModelTurn {
        val response = chat.sendMessage(content("user") {
            results.forEach { result -> part(FunctionResponsePart(result.name, toResponseJson(result))) }
        })
        return response.toTurn()
    }

    override fun checkpoint() {
        savedHistory = chat.history.toList()
    }

    override fun rollback() {
        chat = model.startChat(savedHistory.toList())
    }

    override fun reset() {
        savedHistory = emptyList()
        chat = model.startChat()
    }

    private fun GenerateContentResponse.toTurn() = ModelTurn(
        text = text,
        calls = functionCalls.map { call -> ToolCall(call.name, JsonBridge.toOrgJson(call.args)) }
    )

    private fun toResponseJson(result: ToolResult): JsonObject {
        if (result.isError) return JsonObject(mapOf("error" to JsonPrimitive(result.output)))
        return JsonBridge.parseObject(result.output)
            ?: JsonObject(mapOf("result" to JsonPrimitive(result.output)))
    }

    private fun toDeclaration(spec: ToolSpec): FunctionDeclaration = FunctionDeclaration(
        spec.name,
        spec.description,
        spec.params.associate { param -> param.name to toSchema(param) },
        spec.params.filterNot { it.required }.map { it.name }
    )

    private fun toSchema(param: ParamSpec): Schema = when {
        param.enumValues != null -> Schema.enumeration(param.enumValues, param.description)
        param.type == ParamSpec.Type.INTEGER -> Schema.integer(param.description)
        param.type == ParamSpec.Type.NUMBER -> Schema.double(param.description)
        else -> Schema.string(param.description)
    }
}
