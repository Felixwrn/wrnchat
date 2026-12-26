package com.felixwrn.wrnchat

import android.content.Intent
import com.felixwrn.wrnchat.data.Endpoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Wie die echte App, aber ohne Netz. */
class OfflineApp : App() {
    private val dead = "http://localhost:9"
    override val endpoints = Endpoints("ws://localhost:9", dead, dead, dead, dead, dead, dead)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 34], application = OfflineApp::class)
class LaunchTest {
    @Test fun `app startet, laeuft im hintergrund und laesst sich beenden`() {
        val app = RuntimeEnvironment.getApplication() as App
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertEquals(ChatService::class.java.name, shadowOf(app).nextStartedService.component?.className)
        activity.pause().stop()

        val service = Robolectric.buildService(ChatService::class.java, Intent()).create().startCommand(0, 1)
        val notification = shadowOf(service.get()).lastForegroundNotification
        assertNotNull(notification)
        assertEquals("Beenden", notification.actions.single().title)
        service.get().onStartCommand(Intent().setAction("stop"), 0, 2)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        service.destroy()
        activity.destroy()
    }
}
