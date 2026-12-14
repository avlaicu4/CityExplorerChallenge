package com.example.cityexplorerchallenge.agent

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.cityexplorerchallenge.BuildConfig
import com.example.cityexplorerchallenge.MapActivity
import com.example.cityexplorerchallenge.R
import com.example.cityexplorerchallenge.applySystemBarInsets
import com.example.cityexplorerchallenge.auth.Session
import com.example.cityexplorerchallenge.auth.requireLoggedInUserId
import com.example.cityexplorerchallenge.location.LocationTracker
import com.example.cityexplorerchallenge.location.PermissionGate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Chat screen for the AI City Guide (Gemini through Firebase AI Logic + app tools). */
class AgentActivity : AppCompatActivity() {
    private lateinit var agent: ExplorerAgent
    private val messages = mutableListOf<ChatMessage>()
    private val adapter = ChatAdapter(messages)

    private lateinit var recyclerView: RecyclerView
    private lateinit var input: EditText
    private lateinit var sendButton: Button
    private lateinit var status: TextView
    private var isWaiting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val userId = requireLoggedInUserId() ?: return
        setContentView(R.layout.activity_agent)
        applySystemBarInsets()

        recyclerView = findViewById(R.id.rvChat)
        input = findViewById(R.id.etAgentMessage)
        sendButton = findViewById(R.id.btnAgentSend)
        status = findViewById(R.id.tvAgentStatus)
        recyclerView.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        recyclerView.adapter = adapter

        val openMapButton = findViewById<Button>(R.id.btnAgentOpenMap)
        openMapButton.setOnClickListener { startActivity(Intent(this, MapActivity::class.java)) }

        val tools = ExplorerTools(this, userId) {
            runOnUiThread { openMapButton.visibility = View.VISIBLE }
        }
        val backend = try {
            GeminiChatBackend(
                listOf(BuildConfig.GEMINI_MODEL) + BuildConfig.GEMINI_FALLBACK_MODELS.split(','),
                ExplorerAgent.SYSTEM_PROMPT,
                tools.definitions()
            )
        } catch (e: Exception) {
            null // Firebase not configured
        }
        if (backend == null) {
            findViewById<TextView>(R.id.tvAgentNoKey).apply {
                text = "The AI guide uses Firebase AI Logic. Add google-services.json and enable " +
                    "AI Logic in the Firebase console, then run the app again."
                visibility = View.VISIBLE
            }
            input.isEnabled = false
            sendButton.isEnabled = false
            greet()
            return
        }
        agent = ExplorerAgent(backend, tools)

        sendButton.setOnClickListener { sendCurrentInput() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendCurrentInput()
                true
            } else {
                false
            }
        }
        listOf(R.id.btnSuggestion1, R.id.btnSuggestion2, R.id.btnSuggestion3).forEach { id ->
            findViewById<Button>(id).setOnClickListener { button -> send((button as Button).text.toString()) }
        }
        findViewById<Button>(R.id.btnAgentReset).setOnClickListener {
            agent.reset()
            messages.clear()
            adapter.notifyDataSetChanged()
            openMapButton.visibility = View.GONE
            greet()
        }

        greet()
        // Ask for location once, so the guide can use real GPS instead of the demo position.
        PermissionGate(this, LocationTracker(this)).request { }
    }

    companion object {
        private const val STATUS_IDLE = "Gemini via Firebase AI Logic · uses your real places"
        private const val AGENT_TIMEOUT_MILLIS = 120_000L
        private const val MAX_ATTEMPTS = 3
        private const val LOG_TAG = "CityGuide"
        private const val RETRY_DELAY_MILLIS = 3_000L

        private fun progressLabel(tool: String): String = when (tool) {
            "get_user_location" -> "Reading your GPS position…"
            "search_nearby_places" -> "Searching OpenStreetMap…"
            "get_explorer_profile" -> "Checking your statistics…"
            "list_saved_places" -> "Reading My places…"
            "save_place" -> "Saving the place…"
            "start_challenge" -> "Starting the challenge…"
            else -> "Working…"
        }
    }

    private fun greet() {
        val name = Session.username
        addMessage(
            ChatMessage(
                ChatMessage.Role.ASSISTANT,
                "Hi $name! I'm your city guide. Tell me what you feel like (coffee, a walk in a park, " +
                    "some history) and I'll find a real place near you and set it as your challenge."
            )
        )
    }

    private fun sendCurrentInput() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.text.clear()
        send(text)
    }

    private fun send(text: String) {
        if (isWaiting || !::agent.isInitialized) return
        isWaiting = true
        sendButton.isEnabled = false
        findViewById<View>(R.id.suggestionsScroll).visibility = View.GONE
        addMessage(ChatMessage(ChatMessage.Role.USER, text))
        status.text = "Asking Gemini…"

        lifecycleScope.launch {
            try {
                val reply = withTimeout(AGENT_TIMEOUT_MILLIS) {
                    sendWithRetry(text)
                }
                addMessage(ChatMessage(ChatMessage.Role.ASSISTANT, reply.text, toolLabels(reply.toolsUsed)))
            } catch (e: Exception) {
                addMessage(
                    ChatMessage(
                        ChatMessage.Role.ERROR,
                        AiErrors.message(e)
                    )
                )
            } finally {
                isWaiting = false
                sendButton.isEnabled = true
                status.text = STATUS_IDLE
            }
        }
    }

    /**
     * [AI] Gemini răspunde uneori "overloaded" (503) sau nu răspunde la timp:
     * reîncercăm automat de 2 ori, întâi cu un model de rezervă.
     * A failed turn is rolled back by ExplorerAgent, so the retry starts from a clean conversation.
     */
    private suspend fun sendWithRetry(text: String): ExplorerAgent.Reply {
        var attempt = 1
        while (true) {
            try {
                return agent.send(text) { tool -> status.text = progressLabel(tool) }
            } catch (e: Exception) {
                // [AI] În Logcat (filtru "CityGuide") se vede ce a răspuns fiecare model
                Log.w(LOG_TAG, "Attempt $attempt failed: ${e.javaClass.simpleName}: ${e.message}", e)
                // [AI] Limita gratuită e pe model → trecem pe modelul de rezervă
                if (AiErrors.isQuota(e) && agent.useFallbackModel()) {
                    status.text = "Free Gemini limit reached, trying another model…"
                    continue
                }
                if (attempt >= MAX_ATTEMPTS || !AiErrors.isTemporary(e)) throw e
                // Prefer another Gemini model (separate capacity); otherwise wait and retry the same one.
                if (agent.useFallbackModel()) {
                    status.text = "Gemini is busy, trying another model…"
                } else {
                    status.text = "Gemini is busy, retrying ($attempt/${MAX_ATTEMPTS - 1})…"
                    delay(RETRY_DELAY_MILLIS * attempt)
                }
                attempt++
            }
        }
    }

    private fun toolLabels(tools: List<String>): String? {
        if (tools.isEmpty()) return null
        val labels = tools.distinct().map {
            when (it) {
                "get_user_location" -> "read GPS"
                "search_nearby_places" -> "searched OpenStreetMap"
                "get_explorer_profile" -> "checked your stats"
                "list_saved_places" -> "read My places"
                "save_place" -> "saved a place"
                "start_challenge" -> "started a challenge"
                else -> it
            }
        }
        return "Guide used: " + labels.joinToString(", ")
    }

    private fun addMessage(message: ChatMessage) {
        messages += message
        adapter.notifyItemInserted(messages.lastIndex)
        recyclerView.scrollToPosition(messages.lastIndex)
    }
}

data class ChatMessage(val role: Role, val text: String, val meta: String? = null) {
    enum class Role { USER, ASSISTANT, ERROR }
}

private class ChatAdapter(private val items: List<ChatMessage>) : RecyclerView.Adapter<ChatAdapter.ViewHolder>() {
    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val row: LinearLayout = view.findViewById(R.id.chatRow)
        val bubble: TextView = view.findViewById(R.id.tvChatBubble)
        val meta: TextView = view.findViewById(R.id.tvChatMeta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_chat_message, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val message = items[position]
        val context = holder.itemView.context
        val isUser = message.role == ChatMessage.Role.USER

        holder.row.gravity = if (isUser) Gravity.END else Gravity.START
        holder.bubble.text = message.text
        holder.bubble.setBackgroundResource(if (isUser) R.drawable.bg_bubble_user else R.drawable.bg_bubble_assistant)
        holder.bubble.setTextColor(
            when (message.role) {
                ChatMessage.Role.USER -> ContextCompat.getColor(context, R.color.white)
                ChatMessage.Role.ERROR -> 0xFFC62828.toInt()
                ChatMessage.Role.ASSISTANT -> ContextCompat.getColor(context, R.color.app_text)
            }
        )
        holder.meta.visibility = if (message.meta != null) View.VISIBLE else View.GONE
        holder.meta.text = message.meta
    }
}
