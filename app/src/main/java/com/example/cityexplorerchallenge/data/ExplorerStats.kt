package com.example.cityexplorerchallenge.data

import com.example.cityexplorerchallenge.Challenge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExplorerStats(
    val completedTotal: Int,
    val completedToday: Int,
    val exploredMeters: Int,
    val totalSteps: Int,
    val categoryCounts: Map<String, Int>,
    val averageRating: Double?,
    val recentPlaces: List<String>
) {
    val favoriteCategory: String? get() = categoryCounts.maxByOrNull { it.value }?.key

    companion object {
        /** Pure function, unit tested. */
        fun from(history: List<HistoryItem>, now: Long = System.currentTimeMillis()): ExplorerStats {
            val completed = history.filter { it.challenge.status == Challenge.STATUS_COMPLETED }
            val dayFormat = SimpleDateFormat("yyyyMMdd", Locale.US)
            val today = dayFormat.format(Date(now))
            val ratings = history.mapNotNull { it.journal?.rating }
            return ExplorerStats(
                completedTotal = completed.size,
                completedToday = completed.count { item ->
                    item.challenge.completedAt?.let { dayFormat.format(Date(it)) == today } == true
                },
                exploredMeters = completed.sumOf { it.challenge.distanceMeters },
                totalSteps = completed.sumOf { it.challenge.stepsTaken ?: 0 },
                categoryCounts = completed.groupingBy { it.challenge.category }.eachCount(),
                averageRating = if (ratings.isEmpty()) null else ratings.average(),
                recentPlaces = completed.take(5).map { it.challenge.targetPlaceName }
            )
        }
    }
}
