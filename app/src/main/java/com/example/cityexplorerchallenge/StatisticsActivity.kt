package com.example.cityexplorerchallenge

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.cityexplorerchallenge.auth.requireLoggedInUserId
import com.example.cityexplorerchallenge.data.ChallengeRepository
import kotlinx.coroutines.launch
import java.util.Locale

class StatisticsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val userId = requireLoggedInUserId() ?: return
        setContentView(R.layout.activity_statistics)
        applySystemBarInsets()

        lifecycleScope.launch {
            val stats = ChallengeRepository(this@StatisticsActivity, userId).stats()
            val categoriesText = if (stats.categoryCounts.isEmpty()) {
                "- No categories completed yet"
            } else {
                stats.categoryCounts.entries
                    .sortedByDescending { it.value }
                    .joinToString("\n") { "- ${it.key}: ${it.value}" }
            }
            val rating = stats.averageRating?.let { "%.1f / 5".format(Locale.US, it) } ?: "-"

            findViewById<TextView>(R.id.tvStatsTotal).text = """
                Total completed challenges: ${stats.completedTotal}
                Completed today: ${stats.completedToday}
                Total explored distance: ${formatDistance(stats.exploredMeters)}
                Steps walked on challenges: ${stats.totalSteps}
                Average journal rating: $rating
            """.trimIndent()

            findViewById<TextView>(R.id.tvStatsCategories).text = categoriesText
            findViewById<TextView>(R.id.tvStatsFavorite).text =
                "Most explored category: ${stats.favoriteCategory ?: "-"}"
        }
    }
}
