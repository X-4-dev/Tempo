package com.cappielloantonio.tempo.testing

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.cappielloantonio.tempo.R

/** A plain activity with the app's theme, kept when Robolectric re-creates it (test host only). */
class ThemedActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.AppTheme)
        super.onCreate(savedInstanceState)
    }
}
