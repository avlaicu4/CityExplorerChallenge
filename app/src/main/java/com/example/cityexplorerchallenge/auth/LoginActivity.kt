package com.example.cityexplorerchallenge.auth

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.cityexplorerchallenge.MainActivity
import com.example.cityexplorerchallenge.R
import com.example.cityexplorerchallenge.applySystemBarInsets
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {
    private val authRepository by lazy { AuthRepository() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // [FIREBASE] Fără google-services.json aplicația explică ce lipsește, nu se închide
        if (!Session.isFirebaseConfigured(this)) {
            showFirebaseSetupHelp()
            return
        }
        // [AUTH] Deja logat → direct la Home
        if (Session.isLoggedIn) {
            openHome()
            return
        }
        setContentView(R.layout.activity_login)
        applySystemBarInsets()

        val etPassword = findViewById<TextInputEditText>(R.id.etPassword)
        findViewById<Button>(R.id.btnLogin).setOnClickListener { attemptLogin() }
        etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptLogin()
                true
            } else {
                false
            }
        }
        findViewById<TextView>(R.id.tvGoToRegister).setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }
        findViewById<TextView>(R.id.tvForgotPassword).setOnClickListener { sendPasswordReset() }
    }

    /** Firebase emails a reset link to the address typed in the email field. */
    private fun sendPasswordReset() {
        val tilLogin = findViewById<TextInputLayout>(R.id.tilLogin)
        val email = findViewById<TextInputEditText>(R.id.etLogin).text?.toString().orEmpty()
        lifecycleScope.launch {
            authRepository.sendPasswordReset(email)
                .onSuccess {
                    tilLogin.error = null
                    Toast.makeText(
                        this@LoginActivity,
                        "If an account exists for $email, a reset link was sent.",
                        Toast.LENGTH_LONG
                    ).show()
                }
                .onFailure { tilLogin.error = it.message }
        }
    }

    private fun attemptLogin() {
        val tilPassword = findViewById<TextInputLayout>(R.id.tilPassword)
        val login = findViewById<TextInputEditText>(R.id.etLogin).text?.toString().orEmpty()
        val password = findViewById<TextInputEditText>(R.id.etPassword).text?.toString().orEmpty()
        tilPassword.error = null

        setLoading(true)
        lifecycleScope.launch {
            // [AUTH] Login prin AuthRepository (Firebase Authentication)
            val result = authRepository.login(login, password)
            setLoading(false)
            result
                .onSuccess { openHome() }
                .onFailure { tilPassword.error = it.message }
        }
    }

    /** Shown instead of crashing when app/google-services.json has not been added yet. */
    private fun showFirebaseSetupHelp() {
        AlertDialog.Builder(this)
            .setTitle("Firebase is not set up yet")
            .setMessage(
                "Login and the database use Firebase.\n\n" +
                    "1. Create a project on console.firebase.google.com\n" +
                    "2. Add an Android app with package com.example.cityexplorerchallenge\n" +
                    "3. Put google-services.json in the app/ folder\n" +
                    "4. Enable Authentication > Email/Password and create the Firestore database\n" +
                    "5. Sync Gradle and run the app again"
            )
            .setCancelable(false)
            .setPositiveButton("OK") { _, _ -> finish() }
            .show()
    }

    private fun setLoading(loading: Boolean) {
        findViewById<ProgressBar>(R.id.progressLogin).visibility = if (loading) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.btnLogin).isEnabled = !loading
    }

    private fun openHome() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}
