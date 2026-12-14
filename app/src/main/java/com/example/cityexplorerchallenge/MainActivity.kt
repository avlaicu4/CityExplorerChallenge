package com.example.cityexplorerchallenge

import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.view.Window
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.cityexplorerchallenge.agent.AgentActivity
import com.example.cityexplorerchallenge.auth.AuthRepository
import com.example.cityexplorerchallenge.auth.LoginActivity
import com.example.cityexplorerchallenge.auth.Session
import com.example.cityexplorerchallenge.auth.requireLoggedInUserId
import com.example.cityexplorerchallenge.data.ChallengeRepository
import com.example.cityexplorerchallenge.location.LocationAccess
import com.example.cityexplorerchallenge.location.LocationFix
import com.example.cityexplorerchallenge.location.LocationTracker
import com.example.cityexplorerchallenge.location.PermissionGate
import com.example.cityexplorerchallenge.places.SavedPlacesActivity
import com.google.android.material.textfield.TextInputEditText

class MainActivity : AppCompatActivity() {
    private var userId: String = ""
    private lateinit var repository: ChallengeRepository
    private lateinit var starter: ChallengeStarter
    private lateinit var permissionGate: PermissionGate

    private lateinit var tvChallengeTitle: TextView
    private lateinit var tvChallengeDescription: TextView
    private lateinit var tvChallengeCategory: TextView
    private lateinit var tvChallengeDistance: TextView
    private lateinit var tvChallengeStatus: TextView
    private lateinit var tvCompletedToday: TextView
    private lateinit var tvTotalCompleted: TextView

    private var isGenerating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userId = requireLoggedInUserId() ?: return
        setContentView(R.layout.activity_main)
        applySystemBarInsets()

        repository = ChallengeRepository(this, userId)
        starter = ChallengeStarter(this, userId)
        permissionGate = PermissionGate(this, LocationTracker(this))
        bindViews()
        bindActions()
        findViewById<TextView>(R.id.tvGreeting).text = "Hi, ${Session.username}!"

        // Expiration is handled in onResume; here we only greet brand-new users with a first challenge.
        launchUi {
            if (savedInstanceState == null &&
                repository.getActiveChallenge() == null &&
                repository.getHistory().isEmpty()
            ) {
                requestNewChallenge()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::repository.isInitialized) return
        launchUi {
            val expired = repository.expireActiveChallengeIfNeeded()
            refreshScreen()
            expired?.let { showExpiredChallengeDialog(it) }
        }
    }

    private fun bindViews() {
        tvChallengeTitle = findViewById(R.id.tvChallengeTitle)
        tvChallengeDescription = findViewById(R.id.tvChallengeDescription)
        tvChallengeCategory = findViewById(R.id.tvChallengeCategory)
        tvChallengeDistance = findViewById(R.id.tvChallengeDistance)
        tvChallengeStatus = findViewById(R.id.tvChallengeStatus)
        tvCompletedToday = findViewById(R.id.tvCompletedToday)
        tvTotalCompleted = findViewById(R.id.tvTotalCompleted)
    }

    private fun bindActions() {
        findViewById<Button>(R.id.btnOpenMap).setOnClickListener {
            launchUi {
                if (repository.getActiveChallenge() == null) {
                    toast("Generate a challenge first.")
                } else {
                    startActivity(Intent(this@MainActivity, MapActivity::class.java))
                }
            }
        }
        findViewById<Button>(R.id.btnNewChallenge).setOnClickListener { handleNewChallengeRequest() }
        findViewById<Button>(R.id.btnDetails).setOnClickListener {
            startActivity(Intent(this, ChallengeDetailsActivity::class.java))
        }
        findViewById<Button>(R.id.btnHistory).setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }
        findViewById<Button>(R.id.btnStatistics).setOnClickListener {
            startActivity(Intent(this, StatisticsActivity::class.java))
        }
        findViewById<Button>(R.id.btnSavedPlaces).setOnClickListener {
            startActivity(Intent(this, SavedPlacesActivity::class.java))
        }
        findViewById<Button>(R.id.btnAiGuide).setOnClickListener {
            startActivity(Intent(this, AgentActivity::class.java))
        }
        findViewById<Button>(R.id.btnAccount).setOnClickListener { showAccountDialog() }
    }

    // ---------------------------------------------------------------- Challenge generation

    private fun handleNewChallengeRequest() {
        if (isGenerating) return
        launchUi {
            val skipCount = if (repository.getActiveChallenge() != null) repository.recordChallengeSkipped() else 0
            if (skipCount >= SKIPS_BEFORE_CATEGORY_PROMPT) {
                repository.resetChallengeSkips()
                showCategoryPreferenceDialog()
            } else {
                requestNewChallenge()
            }
        }
    }

    /** Permission + "turn on location" first, then generation with a real fix. */
    private fun requestNewChallenge(preferredCategory: String? = null) {
        // [GPS] Întâi permisiune + locație pornită, apoi generare
        permissionGate.request { access ->
            when (access) {
                LocationAccess.READY -> generateChallenge(preferredCategory, useDemo = false)
                LocationAccess.SERVICES_OFF -> {
                    toast("Location is off, so a demo location is used. Turn it on for real challenges.")
                    generateChallenge(preferredCategory, useDemo = true)
                }
                LocationAccess.DENIED -> {
                    toast("Location permission denied, so a demo location is used.")
                    generateChallenge(preferredCategory, useDemo = true)
                }
            }
        }
    }

    private fun generateChallenge(preferredCategory: String?, useDemo: Boolean) {
        isGenerating = true
        tvChallengeTitle.text = "Finding nearby places..."
        tvChallengeDescription.text = "Reading your GPS position and OpenStreetMap data."
        tvChallengeStatus.text = "Status: Loading"

        launchUi {
            val result = try {
                val fix = if (useDemo) LocationFix.demo() else starter.currentLocation()
                // [GPS][API] Challenge din locația curentă și locurile din jur
                starter.generate(preferredCategory, fix)
            } finally {
                isGenerating = false // also on errors, so the button keeps working
            }

            if (result.challenge == null) {
                toast(result.errorMessage ?: "No places found nearby.")
                refreshScreen()
                return@launchUi
            }
            if (preferredCategory != null) repository.resetChallengeSkips()
            refreshScreen()

            toast(
                when {
                    result.fix.isDemo -> "Challenge generated around the DEMO location (no GPS)."
                    // Food places come only from OpenStreetMap; if it is down there may be none nearby.
                    preferredCategory != null && result.challenge.category != preferredCategory ->
                        "No $preferredCategory places found nearby right now (OpenStreetMap may be unavailable), " +
                            "so this is the best other place."
                    preferredCategory != null -> "Challenge tailored for $preferredCategory."
                    !result.onlinePlacesLoaded -> "Offline: challenge generated from your saved places."
                    else -> "New challenge generated from your location (±${result.fix.accuracyMeters.toInt()} m)."
                }
            )
        }
    }

    // ---------------------------------------------------------------- Rendering

    private suspend fun refreshScreen() {
        val challenge = repository.getActiveChallenge()
        if (challenge == null) {
            renderEmptyState()
        } else {
            tvChallengeTitle.text = challenge.title
            tvChallengeDescription.text = challenge.description
            tvChallengeCategory.text = "Category: ${challenge.category}"
            tvChallengeDistance.text = "Distance: ${formatDistance(challenge.distanceMeters)}"
            tvChallengeStatus.text = "Status: ${challenge.status} · ${challenge.source}"
        }
        val stats = repository.stats()
        tvCompletedToday.text = "Completed today: ${stats.completedToday}"
        tvTotalCompleted.text = "Total completed: ${stats.completedTotal}"
    }

    private fun renderEmptyState() {
        tvChallengeTitle.text = "No active challenge yet"
        tvChallengeDescription.text = "Tap New Challenge and the app will suggest a nearby place automatically."
        tvChallengeCategory.text = "Category: -"
        tvChallengeDistance.text = "Distance: -"
        tvChallengeStatus.text = "Status: Waiting"
    }

    // ---------------------------------------------------------------- Account

    private fun showAccountDialog() {
        AlertDialog.Builder(this)
            .setTitle("Account: ${Session.username}")
            .setItems(arrayOf("Log out", "Delete account")) { _, which ->
                when (which) {
                    0 -> logout()
                    1 -> confirmDeleteAccount()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Firebase only deletes accounts after a recent login, so the password is asked again. */
    private fun confirmDeleteAccount() {
        val view = layoutInflater.inflate(R.layout.dialog_password, null)
        val passwordInput = view.findViewById<TextInputEditText>(R.id.etConfirmPassword)
        AlertDialog.Builder(this)
            .setTitle("Delete account?")
            .setMessage("All your challenges, saved places and journal entries will be permanently deleted. Enter your password to confirm.")
            .setView(view)
            .setPositiveButton("Delete") { _, _ ->
                val password = passwordInput.text?.toString().orEmpty()
                launchUi {
                    toast("Deleting account…")
                    // [AUTH] Ștergem contul și toate datele lui din Firestore
                    AuthRepository().deleteAccount(password)
                        .onSuccess { goToLogin() }
                        .onFailure { toast("Account not deleted: ${it.message}") }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun logout() {
        // [AUTH] Logout din Firebase
        AuthRepository().logout()
        goToLogin()
    }

    private fun goToLogin() {
        startActivity(
            Intent(this, LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    // ---------------------------------------------------------------- Dialogs

    private fun showExpiredChallengeDialog(challenge: Challenge) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_challenge_expired)
        dialog.setCancelable(false)

        dialog.findViewById<TextView>(R.id.tvExpiredMessage).text =
            "${challenge.targetPlaceName} expired after 24 hours. Let's find a fresh place nearby."

        dialog.findViewById<Button>(R.id.btnExpiredNewChallenge).setOnClickListener {
            dialog.dismiss()
            requestNewChallenge()
        }

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }

    private fun showCategoryPreferenceDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_category_preference)
        dialog.setCancelable(true)
        dialog.setOnCancelListener { repository.resetChallengeSkips() }

        fun choose(category: String?) {
            dialog.dismiss()
            if (category == null) repository.resetChallengeSkips()
            requestNewChallenge(category)
        }

        dialog.findViewById<Button>(R.id.btnCategoryNature).setOnClickListener { choose(Categories.NATURE) }
        dialog.findViewById<Button>(R.id.btnCategoryCulture).setOnClickListener { choose(Categories.CULTURE) }
        dialog.findViewById<Button>(R.id.btnCategoryFood).setOnClickListener { choose(Categories.FOOD) }
        dialog.findViewById<Button>(R.id.btnCategoryHistory).setOnClickListener { choose(Categories.HISTORY) }
        dialog.findViewById<Button>(R.id.btnCategorySurprise).setOnClickListener { choose(null) }

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val SKIPS_BEFORE_CATEGORY_PROMPT = 3
    }
}
