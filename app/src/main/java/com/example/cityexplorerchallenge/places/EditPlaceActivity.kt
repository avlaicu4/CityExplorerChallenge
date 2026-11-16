package com.example.cityexplorerchallenge.places

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.cityexplorerchallenge.Categories
import com.example.cityexplorerchallenge.R
import com.example.cityexplorerchallenge.launchUi
import com.example.cityexplorerchallenge.applySystemBarInsets
import com.example.cityexplorerchallenge.auth.requireLoggedInUserId
import com.example.cityexplorerchallenge.data.SavedPlace
import com.example.cityexplorerchallenge.data.SavedPlaceRepository
import com.example.cityexplorerchallenge.location.LocationAccess
import com.example.cityexplorerchallenge.location.LocationTracker
import com.example.cityexplorerchallenge.location.PermissionGate
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.Locale

/** Create (no id in the intent) or Update/Delete (with id) a saved place. */
class EditPlaceActivity : AppCompatActivity() {
    private var userId: String = ""
    private var existing: SavedPlace? = null
    private lateinit var tracker: LocationTracker
    private lateinit var permissionGate: PermissionGate

    private lateinit var tilName: TextInputLayout
    private lateinit var tilLatitude: TextInputLayout
    private lateinit var tilLongitude: TextInputLayout
    private lateinit var spinnerCategory: Spinner

    private val repository by lazy { SavedPlaceRepository(userId) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = requireLoggedInUserId() ?: return
        setContentView(R.layout.activity_edit_place)
        applySystemBarInsets()
        tracker = LocationTracker(this)
        permissionGate = PermissionGate(this, tracker)

        tilName = findViewById(R.id.tilPlaceName)
        tilLatitude = findViewById(R.id.tilLatitude)
        tilLongitude = findViewById(R.id.tilLongitude)
        spinnerCategory = findViewById(R.id.spinnerCategory)
        spinnerCategory.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            Categories.ALL
        )

        findViewById<Button>(R.id.btnUseMyLocation).setOnClickListener { fillCurrentLocation() }
        findViewById<Button>(R.id.btnSavePlace).setOnClickListener { save() }
        findViewById<Button>(R.id.btnDeletePlace).setOnClickListener { confirmDelete() }

        val placeId = intent.getStringExtra(EXTRA_PLACE_ID)
        if (placeId != null) {
            // After rotation the fields are restored by Android; only re-load the entity.
            launchUi { loadPlace(placeId, fillFields = savedInstanceState == null) }
        }
    }

    private suspend fun loadPlace(placeId: String, fillFields: Boolean) {
        // [CRUD Read] Încărcăm locul ca să precompletăm formularul
        val place = repository.getById(placeId)
        if (place == null) {
            Toast.makeText(this, "Place not found.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        existing = place
        findViewById<TextView>(R.id.tvEditPlaceTitle).text = "Edit place"
        findViewById<Button>(R.id.btnDeletePlace).visibility = View.VISIBLE
        if (!fillFields) return
        setText(R.id.etPlaceName, place.name)
        setText(R.id.etLatitude, "%.6f".format(Locale.US, place.latitude))
        setText(R.id.etLongitude, "%.6f".format(Locale.US, place.longitude))
        setText(R.id.etPlaceNote, place.note)
        spinnerCategory.setSelection(Categories.ALL.indexOf(place.category).coerceAtLeast(0))
    }

    private fun fillCurrentLocation() {
        permissionGate.request { access ->
            if (access != LocationAccess.READY) {
                Toast.makeText(this, "Location is not available. Enter coordinates manually.", Toast.LENGTH_LONG).show()
                return@request
            }
            val button = findViewById<Button>(R.id.btnUseMyLocation)
            button.isEnabled = false
            button.text = "Reading GPS…"
            launchUi {
                // [GPS] Completăm coordonatele cu locația curentă
                val fix = tracker.getBestLocation()
                button.isEnabled = true
                button.text = "Use my current GPS location"
                if (fix == null) {
                    Toast.makeText(this@EditPlaceActivity, "No GPS fix yet, try again outside.", Toast.LENGTH_LONG).show()
                    return@launchUi
                }
                setText(R.id.etLatitude, "%.6f".format(Locale.US, fix.latitude))
                setText(R.id.etLongitude, "%.6f".format(Locale.US, fix.longitude))
                Toast.makeText(
                    this@EditPlaceActivity,
                    "Location filled (±${fix.accuracyMeters.toInt()} m).",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun save() {
        val name = text(R.id.etPlaceName).trim()
        val latText = text(R.id.etLatitude)
        val lonText = text(R.id.etLongitude)
        val note = text(R.id.etPlaceNote).trim()

        // [VALIDARE] Verificăm câmpurile înainte de salvare
        tilName.error = PlaceValidator.validateName(name)
        tilLatitude.error = PlaceValidator.validateLatitude(latText)
        tilLongitude.error = PlaceValidator.validateLongitude(lonText)
        if (tilName.error != null || tilLatitude.error != null || tilLongitude.error != null) return

        val latitude = PlaceValidator.parseCoordinate(latText)!!
        val longitude = PlaceValidator.parseCoordinate(lonText)!!
        val category = spinnerCategory.selectedItem as String

        launchUi {
            val current = existing
            // Fără loc încărcat → Create; cu loc încărcat → Update
            if (current == null) {
                // [CRUD Create] Salvăm locul nou în Firestore
                repository.add(
                    SavedPlace(
                        name = name,
                        category = category,
                        latitude = latitude,
                        longitude = longitude,
                        note = note
                    )
                )
                Toast.makeText(this@EditPlaceActivity, "Place saved.", Toast.LENGTH_SHORT).show()
            } else {
                // [CRUD Update] Salvăm modificările
                repository.update(
                    current.copy(
                        name = name,
                        category = category,
                        latitude = latitude,
                        longitude = longitude,
                        note = note
                    )
                )
                Toast.makeText(this@EditPlaceActivity, "Place updated.", Toast.LENGTH_SHORT).show()
            }
            finish()
        }
    }

    private fun confirmDelete() {
        val place = existing ?: return
        AlertDialog.Builder(this)
            .setTitle("Delete \"${place.name}\"?")
            .setPositiveButton("Delete") { _, _ ->
                launchUi {
                    // [CRUD Delete] Ștergere din formularul de editare
                    repository.delete(place.id)
                    finish()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun text(id: Int): String = findViewById<TextInputEditText>(id).text?.toString().orEmpty()
    private fun setText(id: Int, value: String) = findViewById<TextInputEditText>(id).setText(value)

    companion object {
        private const val EXTRA_PLACE_ID = "PLACE_ID"

        fun intent(context: Context, placeId: String?): Intent =
            Intent(context, EditPlaceActivity::class.java).apply {
                if (placeId != null) putExtra(EXTRA_PLACE_ID, placeId)
            }
    }
}
