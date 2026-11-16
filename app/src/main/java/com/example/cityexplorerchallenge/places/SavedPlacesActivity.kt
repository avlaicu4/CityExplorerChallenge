package com.example.cityexplorerchallenge.places

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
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
import com.example.cityexplorerchallenge.Challenge
import com.example.cityexplorerchallenge.ChallengeStarter
import com.example.cityexplorerchallenge.MapActivity
import com.example.cityexplorerchallenge.R
import com.example.cityexplorerchallenge.launchUi
import com.example.cityexplorerchallenge.applySystemBarInsets
import com.example.cityexplorerchallenge.auth.requireLoggedInUserId
import com.example.cityexplorerchallenge.data.ChallengeRepository
import com.example.cityexplorerchallenge.data.SavedPlace
import com.example.cityexplorerchallenge.data.SavedPlaceRepository
import com.example.cityexplorerchallenge.distanceBetweenMeters
import com.example.cityexplorerchallenge.formatDistance
import com.example.cityexplorerchallenge.location.LocationFix
import com.example.cityexplorerchallenge.location.LocationTracker
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton

/**
 * CRUD for the user's own places.
 *  Create -> "+ Add place" (EditPlaceActivity)
 *  Read   -> this list, observed live from Cloud Firestore (snapshot listener)
 *  Update -> "Edit" (EditPlaceActivity with the place id)
 *  Delete -> "Delete" with confirmation
 * Bonus: "Start challenge" turns a saved place into the active challenge.
 */
class SavedPlacesActivity : AppCompatActivity() {
    private var userId: String = ""
    private lateinit var placesRepository: SavedPlaceRepository
    private lateinit var starter: ChallengeStarter
    private lateinit var adapter: SavedPlaceAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = requireLoggedInUserId() ?: return
        setContentView(R.layout.activity_saved_places)
        applySystemBarInsets()
        starter = ChallengeStarter(this, userId)
        placesRepository = SavedPlaceRepository(userId)

        adapter = SavedPlaceAdapter(
            onStart = this::confirmStartChallenge,
            // [CRUD Update] Deschide formularul cu id-ul locului
            onEdit = { place -> startActivity(EditPlaceActivity.intent(this, place.id)) },
            onDelete = this::confirmDelete
        )
        findViewById<RecyclerView>(R.id.rvPlaces).apply {
            layoutManager = LinearLayoutManager(this@SavedPlacesActivity)
            adapter = this@SavedPlacesActivity.adapter
        }
        findViewById<ExtendedFloatingActionButton>(R.id.fabAddPlace).setOnClickListener {
            // [CRUD Create] Formular gol (fără id) → loc nou
            startActivity(EditPlaceActivity.intent(this, null))
        }

        val emptyView = findViewById<TextView>(R.id.tvPlacesEmpty)
        launchUi {
            // Distances appear once a location is available (no permission prompt on this screen).
            adapter.userLocation = LocationTracker(this@SavedPlacesActivity).getBestLocation()
        }
        launchUi {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // [CRUD Read] Lista se actualizează singură la orice modificare
                placesRepository.observeAll().collect { places ->
                    adapter.submitList(places)
                    emptyView.visibility = if (places.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun confirmDelete(place: SavedPlace) {
        AlertDialog.Builder(this)
            .setTitle("Delete \"${place.name}\"?")
            .setMessage("This place will be removed from your list.")
            .setPositiveButton("Delete") { _, _ ->
                launchUi {
                    // [CRUD Delete] După confirmarea utilizatorului
                    placesRepository.delete(place.id)
                    Toast.makeText(this@SavedPlacesActivity, "Place deleted.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmStartChallenge(place: SavedPlace) {
        launchUi {
            val active = ChallengeRepository(this@SavedPlacesActivity, userId).getActiveChallenge()
            if (active == null) {
                startChallenge(place)
            } else {
                AlertDialog.Builder(this@SavedPlacesActivity)
                    .setTitle("Replace current challenge?")
                    .setMessage("\"${active.targetPlaceName}\" is still active. Start \"${place.name}\" instead?")
                    .setPositiveButton("Start") { _, _ -> launchUi { startChallenge(place) } }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
    }

    private suspend fun startChallenge(place: SavedPlace) {
        val fix: LocationFix = starter.currentLocation()
        starter.startForPlace(
            place = place.toPlace(fix.latitude, fix.longitude),
            fix = fix,
            reasons = listOf("you picked this place from your saved places"),
            source = Challenge.SOURCE_SAVED_PLACE
        )
        if (fix.isDemo) {
            Toast.makeText(this, "No GPS fix: distance is measured from the demo location.", Toast.LENGTH_LONG).show()
        }
        startActivity(Intent(this, MapActivity::class.java))
    }
}

private class SavedPlaceAdapter(
    private val onStart: (SavedPlace) -> Unit,
    private val onEdit: (SavedPlace) -> Unit,
    private val onDelete: (SavedPlace) -> Unit
) : ListAdapter<SavedPlace, SavedPlaceAdapter.ViewHolder>(DIFF) {

    var userLocation: LocationFix? = null
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.tvPlaceName)
        val meta: TextView = view.findViewById(R.id.tvPlaceMeta)
        val note: TextView = view.findViewById(R.id.tvPlaceNote)
        val start: Button = view.findViewById(R.id.btnPlaceStart)
        val edit: Button = view.findViewById(R.id.btnPlaceEdit)
        val delete: Button = view.findViewById(R.id.btnPlaceDelete)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_saved_place, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val place = getItem(position)
        holder.name.text = place.name
        val distance = userLocation?.let {
            " · " + formatDistance(distanceBetweenMeters(it.latitude, it.longitude, place.latitude, place.longitude))
        } ?: ""
        holder.meta.text = place.category + distance
        holder.note.text = place.note.ifBlank { "%.5f, %.5f".format(java.util.Locale.US, place.latitude, place.longitude) }
        holder.start.setOnClickListener { onStart(place) }
        holder.edit.setOnClickListener { onEdit(place) }
        holder.delete.setOnClickListener { onDelete(place) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<SavedPlace>() {
            override fun areItemsTheSame(oldItem: SavedPlace, newItem: SavedPlace) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: SavedPlace, newItem: SavedPlace) = oldItem == newItem
        }
    }
}
