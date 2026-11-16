package com.example.cityexplorerchallenge.agent

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests the agentic loop with a fake model: no network, no Firebase needed. */
class ExplorerAgentTest {

    private class FakeBackend(private val turns: MutableList<ModelTurn>) : ChatBackend {
        val sentResults = mutableListOf<List<ToolResult>>()
        var rollbacks = 0
        var failOnUserMessage = false

        override suspend fun sendUserMessage(text: String): ModelTurn {
            if (failOnUserMessage) throw AgentException("offline")
            return turns.removeAt(0)
        }

        override suspend fun sendToolResults(results: List<ToolResult>): ModelTurn {
            sentResults += results
            return turns.removeAt(0)
        }

        override fun checkpoint() = Unit
        override fun rollback() { rollbacks++ }
        override fun reset() = Unit
    }

    private class FakeTools : AgentToolbox {
        val calls = mutableListOf<Pair<String, JSONObject>>()
        override fun definitions() = emptyList<ToolSpec>()
        override suspend fun execute(name: String, input: JSONObject): String {
            calls += name to input
            if (name == "broken") throw IllegalStateException("boom")
            return """{"places":[{"place_id":"node-1","name":"Cafe X"}]}"""
        }
    }

    private fun call(name: String, args: JSONObject = JSONObject()) = ModelTurn(null, listOf(ToolCall(name, args)))
    private fun text(answer: String) = ModelTurn(answer, emptyList())

    @Test
    fun runsToolsThenReturnsFinalText() = runTest {
        val backend = FakeBackend(mutableListOf(call("search_nearby_places", JSONObject().put("limit", 3)), text("Go to Cafe X!")))
        val tools = FakeTools()

        val reply = ExplorerAgent(backend, tools).send("I want coffee")

        assertEquals("Go to Cafe X!", reply.text)
        assertEquals(listOf("search_nearby_places"), reply.toolsUsed)
        assertEquals(3, tools.calls.single().second.getInt("limit"))
        val result = backend.sentResults.single().single()
        assertEquals("search_nearby_places", result.name)
        assertTrue(result.output.contains("Cafe X"))
        assertEquals(0, backend.rollbacks)
    }

    @Test
    fun toolErrors_areReportedToTheModel() = runTest {
        val backend = FakeBackend(mutableListOf(call("broken"), text("Sorry, try again later.")))
        ExplorerAgent(backend, FakeTools()).send("hi")

        val result = backend.sentResults.single().single()
        assertTrue(result.isError)
        assertTrue(result.output.contains("boom"))
    }

    @Test
    fun apiFailure_rollsBackAndRethrows() = runTest {
        val backend = FakeBackend(mutableListOf()).apply { failOnUserMessage = true }
        val error = runCatching { ExplorerAgent(backend, FakeTools()).send("first") }.exceptionOrNull()
        assertTrue(error is AgentException)
        assertEquals(1, backend.rollbacks)
    }

    @Test
    fun stopsAfterMaxSteps() = runTest {
        val turns = MutableList(ExplorerAgent.MAX_STEPS + 1) { call("search_nearby_places") }
        val backend = FakeBackend(turns)
        val reply = ExplorerAgent(backend, FakeTools()).send("loop forever")
        assertEquals(ExplorerAgent.MAX_STEPS, reply.toolsUsed.size)
        assertEquals(1, backend.rollbacks)
    }
}
