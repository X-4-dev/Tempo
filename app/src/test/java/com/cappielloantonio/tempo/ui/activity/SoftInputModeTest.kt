package com.cappielloantonio.tempo.ui.activity

import android.content.ComponentName
import android.content.Context
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v1 review BUILD-2: the adjust values of windowSoftInputMode aren't separate bits. adjustPan (0x20)
 * with adjustResize (0x10) is 0x30, adjustNothing: the keyboard covered Add server's Save button
 * and the fields below it. The main activity resizes for the keyboard.
 */
@RunWith(AndroidJUnit4::class)
class SoftInputModeTest {
    @Test
    fun theMainActivityResizesForTheKeyboard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)

        assertEquals(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            info.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST,
        )
    }
}
