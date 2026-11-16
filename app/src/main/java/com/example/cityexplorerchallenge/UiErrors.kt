package com.example.cityexplorerchallenge

import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.cityexplorerchallenge.auth.AuthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * lifecycleScope.launch + error handling. Firebase calls can fail (no internet, security rules);
 * an uncaught exception in a coroutine would crash the app, so it is shown as a message instead.
 */
fun AppCompatActivity.launchUi(block: suspend CoroutineScope.() -> Unit): Job =
    lifecycleScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e // normal when the screen closes
        } catch (e: Exception) {
            Log.e("CityExplorer", "Operation failed", e)
            Toast.makeText(this@launchUi, AuthRepository.friendlyMessage(e), Toast.LENGTH_LONG).show()
        }
    }
