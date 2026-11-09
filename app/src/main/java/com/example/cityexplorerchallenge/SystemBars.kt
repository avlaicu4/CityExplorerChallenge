package com.example.cityexplorerchallenge

import android.app.Activity
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * With targetSdk 35+ Android draws every app edge-to-edge (behind the status and navigation bars),
 * and android:windowSoftInputMode="adjustResize" no longer moves content above the keyboard.
 * This adds the system-bar and keyboard insets to the screen's own padding.
 * Call it right after setContentView.
 */
fun Activity.applySystemBarInsets() {
    val root = findViewById<ViewGroup>(android.R.id.content).getChildAt(0) ?: return
    val left = root.paddingLeft
    val top = root.paddingTop
    val right = root.paddingRight
    val bottom = root.paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
        insets
    }
}
