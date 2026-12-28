package com.qplay.test

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.Display
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.icoca.IcocaProjectionActivity
import com.andrerinas.openheadunit.main.MainActivity
import com.andrerinas.openheadunit.utils.OwnScreenStart

/** Test APK only. No phone or network peer: inject the connection callback into QPlay. */
class DisplayProbe : Instrumentation() {
    @Volatile private var front: Activity? = null
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }

    override fun callActivityOnResume(activity: Activity) {
        super.callActivityOnResume(activity)
        front = activity
        Log.i("DisplayProbe", "resume ${activity.localClassName} display=${activity.display?.displayId} task=${activity.taskId}")
    }

    private fun awaitPage(type: Class<*>, id: Int): Activity {
        repeat(100) {
            SystemClock.sleep(100)
            val page = front
            if (page != null && type.isInstance(page) && page.display?.displayId == id && !page.isFinishing) return page
        }
        error("Expected ${type.simpleName} on $id, got ${front?.localClassName} on ${front?.display?.displayId}")
    }

    override fun onStart() {
        val result = runCatching {
            val dm = targetContext.getSystemService(DisplayManager::class.java)!!
            val id = dm.displays.first { it.displayId != Display.DEFAULT_DISPLAY }.displayId
            fun launchHome(displayId: Int) {
                // Simulate the external launcher on the emulator. Projection launches remain unprivileged.
                val command = "am start --display $displayId -n com.qplay.app.debug/com.andrerinas.openheadunit.main.MainActivity"
                val output = android.os.ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(command))
                    .bufferedReader().use { it.readText() }
                Log.i("DisplayProbe", "home request display=$displayId: " + output.take(300))
                awaitPage(MainActivity::class.java, displayId)
                waitForIdleSync()
            }
            launchHome(id)
            val home = front!!
            val bridge = App.provide(targetContext).icocaBridge
            runOnMainSync { bridge.onConnectionState(2) }
            val mirror = awaitPage(IcocaProjectionActivity::class.java, id)
            check(mirror.taskId != home.taskId)
            runOnMainSync { OwnScreenStart.start(mirror, Intent(mirror, MainActivity::class.java)) }
            awaitPage(MainActivity::class.java, id)
            runOnMainSync { OwnScreenStart.start(home, IcocaProjectionActivity.intent(home)) }
            check(awaitPage(IcocaProjectionActivity::class.java, id) === mirror)
            launchHome(Display.DEFAULT_DISPLAY)
            val movedHome = front!!
            runOnMainSync { OwnScreenStart.start(movedHome, IcocaProjectionActivity.intent(movedHome)) }
            check(awaitPage(IcocaProjectionActivity::class.java, Display.DEFAULT_DISPLAY).taskId == mirror.taskId)
            Log.i("DisplayProbe", "PASS virtual=$id homeTask=${home.taskId} projectionTask=${mirror.taskId}")
        }
        val msg = result.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "PASS"
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("probe", msg) })
    }
}
