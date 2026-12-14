package com.example.cityexplorerchallenge.agent

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Description of one app function the AI may call (independent of the AI provider). */
data class ToolSpec(
    val name: String,
    val description: String,
    val params: List<ParamSpec> = emptyList()
)

data class ParamSpec(
    val name: String,
    val type: Type,
    val description: String,
    val required: Boolean = true,
    val enumValues: List<String>? = null
) {
    enum class Type { STRING, INTEGER, NUMBER }
}

/** The tools the agent can call. Implemented by [ExplorerTools]. */
interface AgentToolbox {
    fun definitions(): List<ToolSpec>

    /** Returns the tool result as text (usually JSON). Throwing = the tool failed. */
    suspend fun execute(name: String, input: JSONObject): String
}

/** A function call requested by the model. */
data class ToolCall(val name: String, val args: JSONObject)

/** What the model answered in one step: some text and/or function calls. */
data class ModelTurn(val text: String?, val calls: List<ToolCall>)

/** Result of one executed tool, sent back to the model. */
data class ToolResult(val name: String, val output: String, val isError: Boolean)

/**
 * A chat with an AI model that supports function calling.
 * Implemented with Gemini through Firebase AI Logic ([GeminiChatBackend]); faked in unit tests.
 */
interface ChatBackend {
    suspend fun sendUserMessage(text: String): ModelTurn
    suspend fun sendToolResults(results: List<ToolResult>): ModelTurn

    /** Remembers the conversation before a user message, so a failed turn can be undone. */
    fun checkpoint()
    fun rollback()
    fun reset()

    /** Switches to a backup model, keeping the conversation. Returns false if there is none left. */
    fun useFallbackModel(): Boolean = false
}

class AgentException(message: String) : Exception(message)

/**
 * A tool-using agent ("agentic loop"):
 *   1. send the user's message to the model, together with the tool descriptions;
 *   2. if the model asks for function calls, run those tools in the app
 *      (search OpenStreetMap, read stats, save a place, start a challenge...);
 *   3. send the results back and repeat, until the model gives a final text answer.
 */
class ExplorerAgent(
    private val backend: ChatBackend,
    private val toolbox: AgentToolbox
) {
    data class Reply(val text: String, val toolsUsed: List<String>)

    /** [onToolCall] is called before each tool runs, so the UI can show what the guide is doing. */
    suspend fun send(userText: String, onToolCall: (String) -> Unit = {}): Reply {
        backend.checkpoint()
        try {
            val toolsUsed = mutableListOf<String>()
            // [AI] 1. Trimitem mesajul utilizatorului la Gemini
            var turn = backend.sendUserMessage(userText)

            repeat(MAX_STEPS) {
                if (turn.calls.isEmpty()) {
                    return Reply(turn.text?.trim().orEmpty().ifEmpty { "(no answer)" }, toolsUsed)
                }
                // [AI] 2. Gemini a cerut unelte → le rulăm în aplicație, în paralel
                turn.calls.forEach { call ->
                    toolsUsed += call.name
                    onToolCall(call.name)
                }
                val results = runTools(turn.calls)
                // [AI] 3. Trimitem rezultatele înapoi; repetăm până vine răspunsul final
                turn = backend.sendToolResults(results)
            }
            backend.rollback() // do not keep a half-finished turn in the history
            return Reply("That took too many steps. Could you ask in a simpler way?", toolsUsed)
        } catch (e: Exception) {
            // Undo the failed turn so the conversation stays valid.
            backend.rollback()
            throw e
        }
    }

    /** Runs all tools of one step at the same time (e.g. GPS and profile), so the user waits less. */
    private suspend fun runTools(calls: List<ToolCall>): List<ToolResult> = coroutineScope {
        calls.map { call ->
            async {
                try {
                    // A slow tool (GPS fix, OpenStreetMap) must not block the whole conversation.
                    val output = withTimeoutOrNull(TOOL_TIMEOUT_MILLIS) { toolbox.execute(call.name, call.args) }
                        ?: throw AgentException("timed out after ${TOOL_TIMEOUT_MILLIS / 1000} s")
                    ToolResult(call.name, output, isError = false)
                } catch (e: Exception) {
                    // The model sees the error and can recover (e.g. retry with other arguments).
                    ToolResult(call.name, "Error: ${e.message}", isError = true)
                }
            }
        }.awaitAll()
    }

    fun reset() = backend.reset()

    fun useFallbackModel(): Boolean = backend.useFallbackModel()

    companion object {
        const val MAX_STEPS = 6
        const val TOOL_TIMEOUT_MILLIS = 45_000L

        val SYSTEM_PROMPT = """
            You are the City Explorer Guide inside an Android app that turns walking through a city
            into location-based challenges. You help the user decide where to go next, explain
            places, and manage their saved places.

            Rules:
            - Always use the tools to get real data. Never invent places, coordinates or statistics.
            - Be fast: search_nearby_places already uses the GPS, so call it directly (no need for
              get_user_location first). When you need several tools, request them in the same step.
            - Use search_nearby_places before recommending somewhere. Prefer places the user has not
              completed yet and that fit their stated mood, time and preferences.
            - Only call start_challenge after the user clearly agreed to a specific place; it replaces
              their current active challenge.
            - If get_user_location says is_demo=true, tell the user GPS is off and results are around
              a demo location.
            - Answer in the same language the user writes in. Be warm, short (max ~120 words) and
              practical. Use plain text only: no markdown, no asterisks, no tables.
        """.trimIndent()
    }
}
