package com.example.cityexplorerchallenge.auth

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.cityexplorerchallenge.MainActivity
import com.example.cityexplorerchallenge.R
import com.example.cityexplorerchallenge.applySystemBarInsets
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

class RegisterActivity : AppCompatActivity() {
    private val authRepository by lazy { AuthRepository() }

    private lateinit var tilUsername: TextInputLayout
    private lateinit var tilEmail: TextInputLayout
    private lateinit var tilPassword: TextInputLayout
    private lateinit var tilConfirm: TextInputLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)
        applySystemBarInsets()

        tilUsername = findViewById(R.id.tilUsername)
        tilEmail = findViewById(R.id.tilEmail)
        tilPassword = findViewById(R.id.tilPassword)
        tilConfirm = findViewById(R.id.tilConfirm)

        findViewById<Button>(R.id.btnRegister).setOnClickListener { attemptRegister() }
        findViewById<TextView>(R.id.tvGoToLogin).setOnClickListener { finish() }
    }

    private fun attemptRegister() {
        val username = text(R.id.etUsername).trim()
        val email = text(R.id.etEmail).trim()
        val password = text(R.id.etPassword)
        val confirmation = text(R.id.etConfirm)

        // Validate locally first so every field shows its own error.
        // [VALIDARE] Fiecare câmp își primește eroarea sub input
        tilUsername.error = AuthValidator.validateUsername(username)
        tilEmail.error = AuthValidator.validateEmail(email)
        tilPassword.error = AuthValidator.validatePassword(password)
        tilConfirm.error = AuthValidator.validateConfirmation(password, confirmation)
        if (listOf(tilUsername, tilEmail, tilPassword, tilConfirm).any { it.error != null }) return

        setLoading(true)
        lifecycleScope.launch {
            // [AUTH] Cont nou în Firebase + profil în Firestore
            val result = authRepository.register(username, email, password)
            setLoading(false)
            result
                .onSuccess {
                    startActivity(
                        Intent(this@RegisterActivity, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                    finish()
                }
                .onFailure { error ->
                    val message = error.message.orEmpty()
                    when {
                        message.contains("email", ignoreCase = true) -> tilEmail.error = message
                        message.contains("username", ignoreCase = true) -> tilUsername.error = message
                        message.contains("password", ignoreCase = true) -> tilPassword.error = message
                        else -> Toast.makeText(this@RegisterActivity, message, Toast.LENGTH_LONG).show()
                    }
                }
        }
    }

    private fun text(id: Int): String = findViewById<TextInputEditText>(id).text?.toString().orEmpty()

    private fun setLoading(loading: Boolean) {
        findViewById<ProgressBar>(R.id.progressRegister).visibility = if (loading) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.btnRegister).isEnabled = !loading
    }
}
