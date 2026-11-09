package com.example.cityexplorerchallenge

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.cityexplorerchallenge.auth.requireLoggedInUserId
import com.example.cityexplorerchallenge.data.ChallengeRepository
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChallengeDetailsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val userId = requireLoggedInUserId() ?: return
        setContentView(R.layout.activity_challenge_details)
        applySystemBarInsets()

        findViewById<Button>(R.id.btnBackToHome).setOnClickListener { finish() }

        lifecycleScope.launch {
            val challenge = ChallengeRepository(this@ChallengeDetailsActivity, userId).getActiveChallenge()
            if (challenge == null) {
                findViewById<TextView>(R.id.tvDetailsTitle).text = "No active challenge"
                findViewById<TextView>(R.id.tvDetailsReason).text = "Generate a challenge from the main screen first."
                findViewById<TextView>(R.id.tvDetailsPlaceInfo).text = "-"
                return@launch
            }

            val generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                .format(Date(challenge.generatedAt))

            findViewById<TextView>(R.id.tvDetailsTitle).text = "Challenge: ${challenge.title}"
            findViewById<TextView>(R.id.tvDetailsReason).text =
                challenge.reasoning.joinToString(separator = "\n") { "- $it" }
            findViewById<TextView>(R.id.tvDetailsPlaceInfo).text = """
                Name: ${challenge.targetPlaceName}
                Category: ${challenge.category}
                Type: ${challenge.rawPlaceType}
                Created by: ${challenge.source}
                Distance: ${formatDistance(challenge.distanceMeters)}
                Generated: $generatedAt
            """.trimIndent()
        }
    }
}
