package com.example.cityexplorerchallenge.agent

import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests the agentic loop with a fake API: no network, no API key needed. */
class ExplorerAgentTest {

    private class FakeApi(private val responses: MutableList<JSONObject>) : MessagesApi {
        val requests = mutableListOf<JSONObject>()
        override suspend fun createMessage(request: JSONObject): JSONObject {
            requests += JSONObject(request.toString()) // snapshot
            return responses.removeAt(0)
        }
    }

    private class FakeTools : AgentToolbox {
        val calls = mutableListOf<Pair<String, JSONObject>>()
        override fun definitions() = JSONArray()
        override suspend fun execute(name: String, input: JSONObject): String {
            calls += name to input
            if (name == "broken") throw IllegalStateException("boom")
            return """{"places":[{"place_id":"node-1","name":"Cafe X"}]}"""
        }
    }

    private fun toolUse(id: String, name: String, input: JSONObject = JSONObject()) = JSONObject()
        .put("stop_reason", "tool_use")
        .put(
            "content",
            JSONArray().put(JSONObject().put("type", "tool_use").put("id", id).put("name", name).put("input", input))
        )

    private fun text(answer: String) = JSONObject()
        .put("stop_reason", "end_turn")
        .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", answer)))

    @Test
    fun runsToolsThenReturnsFinalText() = runTest {
        val api = FakeApi(mutableListOf(toolUse("t1", "search_nearby_places"), text("Go to Cafe X!")))
        val tools = FakeTools()
        val agent = ExplorerAgent(api, tools, model = "test-model", systemPrompt = "sys")

        val reply = agent.send("I want coffee")

        assertEquals("Go to Cafe X!", reply.text)
        assertEquals(listOf("search_nearby_places"), reply.toolsUsed)
        assertEquals(1, tools.calls.size)
        // Second request must contain: user, assistant(tool_use), user(tool_result)
        val messages = api.requests[1].getJSONArray("messages")
        assertEquals(3, messages.length())
        val toolResult = messages.getJSONObject(2).getJSONArray("content").getJSONObject(0)
        assertEquals("tool_result", toolResult.getString("type"))
        assertEquals("t1", toolResult.getString("tool_use_id"))
    }

    @Test
    fun toolErrors_areReportedToTheModel() = runTest {
        val api = FakeApi(mutableListOf(toolUse("t1", "broken"), text("Sorry, try again later.")))
        val agent = ExplorerAgent(api, FakeTools(), model = "m", systemPrompt = "s")

        agent.send("hi")

        val result = api.requests[1].getJSONArray("messages").getJSONObject(2)
            .getJSONArray("content").getJSONObject(0)
        assertTrue(result.getBoolean("is_error"))
        assertTrue(result.getString("content").contains("boom"))
    }

    @Test
    fun apiFailure_rollsBackConversation() = runTest {
        val failing = object : MessagesApi {
            var fail = true
            override suspend fun createMessage(request: JSONObject): JSONObject {
                if (fail) throw AgentException("offline")
                assertEquals(1, request.getJSONArray("messages").length()) // no dangling user turn
                return text("ok")
            }
        }
        val agent = ExplorerAgent(failing, FakeTools(), model = "m", systemPrompt = "s")
        runCatching { agent.send("first") }
        failing.fail = false
        assertEquals("ok", agent.send("second").text)
    }

    @Test
    fun stopsAfterMaxSteps() = runTest {
        val responses = MutableList(ExplorerAgent.MAX_STEPS) { toolUse("t$it", "search_nearby_places") }
        val agent = ExplorerAgent(FakeApi(responses), FakeTools(), model = "m", systemPrompt = "s")
        val reply = agent.send("loop forever")
        assertEquals(ExplorerAgent.MAX_STEPS, reply.toolsUsed.size)
    }
}
