package com.cappielloantonio.tempo.service

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * PB-1 (v1 review): DownloaderService hands Media3 a PlatformScheduler, which schedules a job on
 * PlatformScheduler.PlatformSchedulerService whenever downloads wait for a network. JobScheduler
 * rejects a job whose service isn't declared with BIND_JOB_SERVICE ("No such service"), which
 * crashed the app on the main thread.
 */
@RunWith(AndroidJUnit4::class)
class DownloadSchedulerManifestTest {

    @Test
    fun thePlatformSchedulerJobServiceIsDeclaredWithTheJobPermission() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val component = ComponentName(context, PlatformScheduler.PlatformSchedulerService::class.java)

        val info = try {
            context.packageManager.getServiceInfo(component, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            throw AssertionError("PlatformSchedulerService is not declared in the manifest", e)
        }

        assertEquals("android.permission.BIND_JOB_SERVICE", info.permission)
        assertTrue("JobScheduler binds it from the system process", info.exported)
    }

    // PlatformScheduler builds its job with setPersisted(true): JobScheduler throws unless the app
    // holds RECEIVE_BOOT_COMPLETED
    @Test
    fun theAppHoldsTheBootPermissionThePersistedJobNeeds() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val requested = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()

        assertTrue(android.Manifest.permission.RECEIVE_BOOT_COMPLETED in requested)
    }
}
