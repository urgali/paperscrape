package com.paperscrape.livewallpaper.update

import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **One update notification at a time**: a newer release's takes the place of the older one's, still in the shade, and the
 * settings' window takes back whichever is there. Against the phone's own notification manager, which is what lists them.
 */
@RunWith(AndroidJUnit4::class)
class OneUpdateNotificationTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = checkNotNull(context.getSystemService(NotificationManager::class.java))

    private fun shown(): Set<String?> = manager.activeNotifications.map { it.tag }.toSet()

    /** The manager lists a post or a cancel a moment after the call; what it lists then has to stay. */
    private fun awaitShown(expected: Set<String?>) {
        val until = System.currentTimeMillis() + 5_000L
        while (shown() != expected && System.currentTimeMillis() < until) Thread.sleep(50L)
        assertEquals(expected, shown())
        Thread.sleep(600L)
        assertEquals("and it stays", expected, shown())
    }

    @Before
    fun quiet() {
        UpdateNotifier.ensureChannel(context)
        // Android 13 and later: a fresh install may not post, and nothing here can say yes for the user.
        assumeTrue(!UpdateNotifier.phoneState(context).blocks && UpdateNotificationPolicy.mayPost(UpdateNotifier.phoneState(context).permission))
        UpdateNotifier.cancel(context)
        awaitShown(emptySet())
    }

    @After
    fun none() = UpdateNotifier.cancel(context)

    @Test
    fun aNewerReleaseTakesTheOlderOnesPlace() {
        assertTrue(UpdateNotifier.post(context, "v98.1", "6.0"))
        awaitShown(setOf("v98.1"))
        assertTrue(UpdateNotifier.post(context, "v98.2", "6.0"))
        awaitShown(setOf("v98.2"))
        assertTrue("the same release again stays one", UpdateNotifier.post(context, "v98.2", "6.0"))
        awaitShown(setOf("v98.2"))
        UpdateNotifier.cancel(context)
        awaitShown(emptySet())
    }
}
