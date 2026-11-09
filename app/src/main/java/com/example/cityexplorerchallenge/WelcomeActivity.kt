package com.example.cityexplorerchallenge

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import com.example.cityexplorerchallenge.auth.LoginActivity
import com.example.cityexplorerchallenge.auth.SessionManager

class WelcomeActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_welcome)
        applySystemBarInsets()

        findViewById<Button>(R.id.btnStartExploring).setOnClickListener {
            // Logged-in users go straight home; everyone else goes through Login.
            val next = if (SessionManager(this).isLoggedIn) MainActivity::class.java else LoginActivity::class.java
            startActivity(Intent(this, next))
            finish()
        }
    }
}
