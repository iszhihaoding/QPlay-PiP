package com.andrerinas.openheadunit.utils

import android.app.Activity
import android.app.ActivityOptions
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import com.qplay.app.DeviceDisplay
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDisplayManager

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class OwnScreenStartTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val intent = Intent().setClassName("test", "test.Projection")
    private val calls = mutableListOf<Pair<Intent, Bundle?>>()
    private var id = Display.DEFAULT_DISPLAY
    private var refuse = false
    private var denyDisplay = false
    private var rejectRetry = false
    private val caller = object : Activity() {
        override fun getDisplay(): Display? = app.getSystemService(DisplayManager::class.java)!!.getDisplay(id)
        override fun getSystemService(name: String): Any? {
            if (name != WINDOW_SERVICE) return app.getSystemService(name)
            val wm = app.getSystemService(WindowManager::class.java)!!
            return object : WindowManager by wm {
                override fun getDefaultDisplay(): Display = app.getSystemService(DisplayManager::class.java)!!.getDisplay(id)!!
            }
        }
        override fun startActivity(intent: Intent) = startActivity(intent, null)
        override fun startActivity(intent: Intent, options: Bundle?) {
            calls.add(intent to options)
            if (denyDisplay) throw SecurityException("Permission Denial: with launchDisplayId=$id")
            if (refuse) throw IllegalArgumentException("There is no running activity in rootTask")
        }
        override fun getApplicationContext(): Context = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) = startActivity(intent, null)
            override fun startActivity(intent: Intent, options: Bundle?) {
                calls.add(intent to options)
                if (rejectRetry) throw SecurityException()
            }
        }
    }

    private fun assertTarget(expected: Int) {
        val bundle = ActivityOptions.makeBasic().setLaunchDisplayId(expected).toBundle()
        val key = bundle.keySet().single { it.endsWith("launchDisplayId") }
        assertEquals(expected, calls.last().second!!.getInt(key, -1))
    }

    @Test @Config(sdk = [26, 33])
    fun virtualDisplayThenMainUsesFreshIdAndReusesTask() {
        id = ShadowDisplayManager.addDisplay("w800dp-h480dp-mdpi")
        assertNotEquals(Display.DEFAULT_DISPLAY, id)
        assertTrue(OwnScreenStart.start(caller, intent))
        assertTarget(id)
        assertEquals(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT, calls.single().first.flags)
        assertEquals(0, intent.flags)
        id = Display.DEFAULT_DISPLAY
        assertTrue(OwnScreenStart.start(caller, intent))
        assertTarget(Display.DEFAULT_DISPLAY)
    }

    @Test fun retryRetainsDisplayAndDoesNotEscapeToDefaultOnFailure() {
        id = ShadowDisplayManager.addDisplay("w800dp-h480dp-mdpi")
        refuse = true
        assertTrue(OwnScreenStart.start(caller, intent))
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, calls.last().first.flags)
        assertSame(calls.first().second, calls.last().second)
        assertTarget(id)
        rejectRetry = true
        assertFalse(OwnScreenStart.start(caller, intent))
        assertEquals(4, calls.size)
        assertTarget(id)
    }

    @Test @Config(sdk = [29])
    fun virtualDisplayDeniedDoesNotLaunchOnMain() {
        id = ShadowDisplayManager.addDisplay("w620dp-h924dp-mdpi")
        denyDisplay = true
        assertFalse(OwnScreenStart.start(caller, intent))
        assertEquals(1, calls.size)
        assertTarget(id)
    }

    @Test fun missingDisplayFallsBackToDefault() {
        id = Display.INVALID_DISPLAY
        assertEquals(Display.DEFAULT_DISPLAY, DeviceDisplay.currentId(caller))
        assertTrue(OwnScreenStart.start(caller, intent))
        assertTarget(Display.DEFAULT_DISPLAY)
    }

    @Test @Config(sdk = [25])
    fun legacyLaunchAndRetryHaveNoOptions() {
        refuse = true
        assertTrue(OwnScreenStart.start(caller, intent))
        assertEquals(2, calls.size)
        assertTrue(calls.all { it.second == null })
    }
}
