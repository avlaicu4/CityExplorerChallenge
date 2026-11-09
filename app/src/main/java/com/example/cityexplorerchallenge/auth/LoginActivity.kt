package com.example.cityexplorerchallenge.auth

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.cityexplorerchallenge.MainActivity
import com.example.cityexplorerchallenge.R
import com.example.cityexplorerchallenge.applySystemBarInsets
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {
    private lateinit var authRepository: AuthRepository
    private lateinit var session: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = SessionManager(this)
        if (session.isLoggedIn) {
            openHome()
            return
        }
        setContentView(R.layout.activity_login)
        applySystemBarInsets()
        authRepository = AuthRepository(this)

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
    }

    private fun attemptLogin() {
        val tilPassword = findViewById<TextInputLayout>(R.id.tilPassword)
        val login = findViewById<TextInputEditText>(R.id.etLogin).text?.toString().orEmpty()
        val password = findViewById<TextInputEditText>(R.id.etPassword).text?.toString().orEmpty()
        tilPassword.error = null

        setLoading(true)
        lifecycleScope.launch {
            val result = authRepository.login(login, password)
            setLoading(false)
            result
                .onSuccess { user ->
                    session.login(user)
                    openHome()
                }
                .onFailure { tilPassword.error = it.message }
        }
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
