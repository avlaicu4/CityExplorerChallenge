package com.example.cityexplorerchallenge

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RatingBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.cityexplorerchallenge.auth.requireLoggedInUserId
import com.example.cityexplorerchallenge.data.ChallengeRepository
import com.example.cityexplorerchallenge.data.HistoryItem
import com.google.android.material.textfield.TextInputEditText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * History + journal (CRUD):
 *  C/U - "Add journal" / "Edit journal" opens a dialog with rating + impressions;
 *  R   - the list listens to Firestore in real time (snapshot listener), so it refreshes by itself;
 *  D   - "Remove note" deletes the journal entry, "Delete" removes the whole history entry.
 */
class HistoryActivity : AppCompatActivity() {
    private lateinit var repository: ChallengeRepository
    private val adapter = HistoryAdapter(
        onJournal = this::showJournalDialog,
        onDeleteJournal = this::confirmDeleteJournal,
        onDeleteEntry = this::confirmDeleteEntry
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val userId = requireLoggedInUserId() ?: return
        setContentView(R.layout.activity_history)
        applySystemBarInsets()
        repository = ChallengeRepository(this, userId)

        val recyclerView = findViewById<RecyclerView>(R.id.rvHistory)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
        val emptyView = findViewById<TextView>(R.id.tvHistoryEmpty)

        launchUi {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // [CRUD Read] Istoricul + jurnalul, live din Firestore
                repository.observeHistory().collect { items ->
                    adapter.submitList(items)
                    emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun showJournalDialog(item: HistoryItem) {
        val view = layoutInflater.inflate(R.layout.dialog_journal, null)
        val ratingBar = view.findViewById<RatingBar>(R.id.ratingJournal)
        val noteInput = view.findViewById<TextInputEditText>(R.id.etJournalNote)
        item.journal?.let {
            ratingBar.rating = it.rating.toFloat()
            noteInput.setText(it.note)
        }

        AlertDialog.Builder(this)
            .setTitle(item.challenge.targetPlaceName)
            .setView(view)
            .setPositiveButton("Save") { _, _ ->
                val rating = ratingBar.rating.toInt().coerceIn(1, 5)
                val note = noteInput.text?.toString()?.trim().orEmpty()
                launchUi {
                    // [CRUD Create/Update] Fără jurnal → creare; cu jurnal → editare
                    repository.saveJournal(item.challenge.id, rating, note, item.journal)
                    toast(if (item.journal == null) "Journal entry added." else "Journal entry updated.")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDeleteJournal(item: HistoryItem) {
        AlertDialog.Builder(this)
            .setTitle("Remove journal note?")
            .setMessage("The rating and impressions for ${item.challenge.targetPlaceName} will be deleted.")
            .setPositiveButton("Remove") { _, _ ->
                // [CRUD Delete] Doar nota
                launchUi { repository.deleteJournal(item.challenge.id) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDeleteEntry(item: HistoryItem) {
        AlertDialog.Builder(this)
            .setTitle("Delete this challenge?")
            .setMessage("It will disappear from history and statistics, together with its journal note.")
            .setPositiveButton("Delete") { _, _ ->
                // [CRUD Delete] Tot challenge-ul
                launchUi { repository.deleteHistoryChallenge(item.challenge.id) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

private class HistoryAdapter(
    private val onJournal: (HistoryItem) -> Unit,
    private val onDeleteJournal: (HistoryItem) -> Unit,
    private val onDeleteEntry: (HistoryItem) -> Unit
) : ListAdapter<HistoryItem, HistoryAdapter.ViewHolder>(DIFF) {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val card: LinearLayout = view.findViewById(R.id.historyCard)
        val title: TextView = view.findViewById(R.id.tvHistoryTitle)
        val details: TextView = view.findViewById(R.id.tvHistoryDetails)
        val journalSection: View = view.findViewById(R.id.journalSection)
        val journalRating: TextView = view.findViewById(R.id.tvJournalRating)
        val journalNote: TextView = view.findViewById(R.id.tvJournalNote)
        val btnJournal: Button = view.findViewById(R.id.btnJournal)
        val btnDeleteJournal: Button = view.findViewById(R.id.btnDeleteJournal)
        val btnDeleteEntry: Button = view.findViewById(R.id.btnDeleteEntry)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_history, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        val challenge = item.challenge
        val completed = challenge.status == Challenge.STATUS_COMPLETED
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val time = (if (completed) challenge.completedAt else challenge.expiredAt)
            ?.let { dateFormat.format(Date(it)) } ?: "-"

        holder.card.background = GradientDrawable().apply {
            cornerRadius = 36f
            setColor(if (completed) Color.rgb(232, 249, 223) else Color.rgb(255, 222, 234))
        }
        holder.title.text = "[${challenge.status}] ${challenge.targetPlaceName}"
        holder.details.text = buildString {
            append("Category: ${challenge.category}\n")
            append("Distance: ${formatDistance(challenge.distanceMeters)}")
            challenge.stepsTaken?.let { append(" · $it steps") }
            append("\n${challenge.status}: $time · via ${challenge.source}")
        }

        val journal = item.journal
        holder.journalSection.visibility = if (journal != null) View.VISIBLE else View.GONE
        holder.btnDeleteJournal.visibility = if (journal != null) View.VISIBLE else View.GONE
        if (journal != null) {
            holder.journalRating.text = "★".repeat(journal.rating) + "☆".repeat(5 - journal.rating)
            holder.journalNote.text = journal.note.ifBlank { "(no impressions written)" }
        }

        // Journals only make sense for places the user actually visited.
        holder.btnJournal.visibility = if (completed) View.VISIBLE else View.GONE
        holder.btnJournal.text = if (journal == null) "Add journal" else "Edit journal"
        holder.btnJournal.setOnClickListener { onJournal(item) }
        holder.btnDeleteJournal.setOnClickListener { onDeleteJournal(item) }
        holder.btnDeleteEntry.setOnClickListener { onDeleteEntry(item) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<HistoryItem>() {
            override fun areItemsTheSame(oldItem: HistoryItem, newItem: HistoryItem) =
                oldItem.challenge.id == newItem.challenge.id

            override fun areContentsTheSame(oldItem: HistoryItem, newItem: HistoryItem) = oldItem == newItem
        }
    }
}
