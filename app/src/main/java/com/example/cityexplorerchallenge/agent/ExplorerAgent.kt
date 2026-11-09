package com.example.cityexplorerchallenge.agent

import org.json.JSONArray
import org.json.JSONObject

/** Abstraction over the Messages API, so the agent loop can be unit tested with a fake. */
interface MessagesApi {
    suspend fun createMessage(request: JSONObject): JSONObject
}

/** The tools the agent can call. Implemented by [ExplorerTools]. */
interface AgentToolbox {
    fun definitions(): JSONArray

    /** Returns the tool result as text (usually JSON). Throwing = the tool failed. */
    suspend fun execute(name: String, input: JSONObject): String
}

class AgentException(message: String) : Exception(message)

/**
 * A tool-using agent ("agentic loop"):
 *   1. send the conversation + tool definitions to Claude;
 *   2. if Claude answers with tool_use blocks, run those tools in the app
 *      (search OpenStreetMap, read stats, save a place, start a challenge...);
 *   3. send the tool results back and repeat, until Claude gives a final text answer.
 */
class ExplorerAgent(
    private val api: MessagesApi,
    private val toolbox: AgentToolbox,
    private val model: String,
    private val systemPrompt: String = DEFAULT_SYSTEM_PROMPT
) {
    private val conversation = JSONArray()

    data class Reply(val text: String, val toolsUsed: List<String>)

    suspend fun send(userText: String): Reply {
        val checkpoint = conversation.length()
        try {
            conversation.put(JSONObject().put("role", "user").put("content", userText))
            val toolsUsed = mutableListOf<String>()

            repeat(MAX_STEPS) {
                val response = api.createMessage(
                    JSONObject()
                        .put("model", model)
                        .put("max_tokens", MAX_TOKENS)
                        .put("system", systemPrompt)
                        .put("tools", toolbox.definitions())
                        .put("messages", conversation)
                )
                val content = response.optJSONArray("content") ?: JSONArray()
                conversation.put(JSONObject().put("role", "assistant").put("content", content))

                if (response.optString("stop_reason") != "tool_use") {
                    return Reply(extractText(content), toolsUsed)
                }

                val results = JSONArray()
                for (i in 0 until content.length()) {
                    val block = content.optJSONObject(i) ?: continue
                    if (block.optString("type") != "tool_use") continue
                    val name = block.optString("name")
                    toolsUsed += name
                    val result = JSONObject()
                        .put("type", "tool_result")
                        .put("tool_use_id", block.optString("id"))
                    try {
                        result.put("content", toolbox.execute(name, block.optJSONObject("input") ?: JSONObject()))
                    } catch (e: Exception) {
                        // The model sees the error and can recover (e.g. retry with other arguments).
                        result.put("content", "Error: ${e.message}").put("is_error", true)
                    }
                    results.put(result)
                }
                conversation.put(JSONObject().put("role", "user").put("content", results))
            }
            return Reply("That took too many steps. Could you ask in a simpler way?", toolsUsed)
        } catch (e: Exception) {
            // Roll back so the conversation stays valid (alternating user/assistant turns).
            while (conversation.length() > checkpoint) conversation.remove(conversation.length() - 1)
            throw e
        }
    }

    fun reset() {
        while (conversation.length() > 0) conversation.remove(conversation.length() - 1)
    }

    private fun extractText(content: JSONArray): String = buildList {
        for (i in 0 until content.length()) {
            val block = content.optJSONObject(i) ?: continue
            if (block.optString("type") == "text") add(block.optString("text"))
        }
    }.joinToString("\n").trim().ifEmpty { "(no answer)" }

    companion object {
        const val MAX_STEPS = 6
        const val MAX_TOKENS = 1024

        val DEFAULT_SYSTEM_PROMPT = """
            You are the City Explorer Guide inside an Android app that turns walking through a city
            into location-based challenges. You help the user decide where to go next, explain
            places, and manage their saved places.

            Rules:
            - Always use the tools to get real data. Never invent places, coordinates or statistics.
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
