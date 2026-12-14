package com.example.cityexplorerchallenge.agent

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiBridgeTest {
    @Test
    fun geminiArgs_becomeOrgJson() {
        val args = mapOf(
            "name" to JsonPrimitive("My bench"),
            "latitude" to JsonPrimitive(45.7537),
            "limit" to JsonPrimitive(5),
            "flag" to JsonPrimitive(true),
            "tags" to JsonArray(listOf(JsonPrimitive("a"))),
            "nested" to JsonObject(mapOf("x" to JsonPrimitive(1)))
        )
        val json = JsonBridge.toOrgJson(args)
        assertEquals("My bench", json.getString("name"))
        assertEquals(45.7537, json.optDouble("latitude"), 1e-9)
        assertEquals(5, json.optInt("limit"))
        assertTrue(json.getBoolean("flag"))
        assertEquals(1, json.getJSONObject("nested").getInt("x"))
    }

    @Test
    fun toolOutput_isParsedOnlyWhenItIsAnObject() {
        assertEquals("1", JsonBridge.parseObject("""{"a":1}""")!!["a"].toString())
        assertNull(JsonBridge.parseObject("plain text"))
        assertNull(JsonBridge.parseObject("[1,2]"))
    }

    @Test
    fun aiErrors_giveActionableMessages() {
        assertTrue(AiErrors.message(Exception("Firebase App Check token is invalid")).contains("debug token"))
        assertTrue(AiErrors.message(Exception("Firebase AI Logic API has not been used in project 123")).contains("AI Logic"))
        assertTrue(AiErrors.message(Exception("RESOURCE_EXHAUSTED: quota")).contains("limit"))
        assertTrue(AiErrors.isQuota(Exception("You exceeded your current quota, please check your plan")))
        assertTrue(!AiErrors.isTemporary(Exception("You exceeded your current quota")))
        val overloaded = Exception("Gemini Developer API is overloaded. Please try again later.")
        assertTrue(AiErrors.isTemporary(overloaded))
        assertTrue(AiErrors.message(overloaded).contains("busy"))
        assertTrue(!AiErrors.isTemporary(Exception("Firebase App Check token is invalid")))
        assertTrue(AiErrors.isTemporary(Exception("The request failed to complete in the allotted time.")))
        assertTrue(AiErrors.message(RuntimeException("wrap", Exception("Unable to resolve host"))).contains("internet"))
    }
}
