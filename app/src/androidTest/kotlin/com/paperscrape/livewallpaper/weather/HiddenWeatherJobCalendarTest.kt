package com.paperscrape.livewallpaper.weather

import android.app.job.JobInfo
import android.app.job.JobScheduler
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **The hidden hour's job goes in and out of the phone's own calendar** (decision 163), on this package's real scheduler:
 * [HiddenWeatherJobService.reconcile] puts it in, of its period, [HiddenWeatherJobService.cancel] takes it out, and
 * `reconcile` puts it back; the engine's `reconcile` (`onlyAsTheWallpaper`) puts nothing in while the package is not the
 * wallpaper. `am instrument` stops the package before the tests, which takes its jobs out and, were the `.debug` the
 * wallpaper, puts the phone's own wallpaper back: so the `.debug` is not the wallpaper while the tests run. A periodic job
 * is due as soon as it is scheduled, and its run, with a network, finds Live Weather off or at a fixed hour, or another
 * wallpaper (`OFF_OR_FIXED_HOUR`, `NOT_THE_WALLPAPER`), asks the provider nothing and, once finished, takes the job out by
 * itself with a cancel it posts to the main thread. The test's cancel before the job is put back is followed by `waitForIdleSync`, so a cancel posted
 * before it runs before the job is put back. A run that ends between a reconcile and its read, or a cancel posted after that
 * `waitForIdleSync`, leaves no job to read: then the posted cancels are let run (`waitForIdleSync`) and reconcile and the read
 * are made again, [TRIES] tries in all ([reconcileAndRead]); the test fails only if no try finds the job, as with a
 * reconcile that never puts it in. At the end the job is left as the test found it: out, or in the calendar.
 */
@RunWith(AndroidJUnit4::class)
class HiddenWeatherJobCalendarTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scheduler = context.getSystemService(JobScheduler::class.java)

    @Test
    fun reconcile_puts_the_job_in_cancel_takes_it_out_and_reconcile_puts_it_back() {
        val before = scheduler.getPendingJob(HiddenWeather.JOB_ID)
        try {
            HiddenWeatherJobService.cancel(context, "test, from nothing")
            assertNull("out of the calendar to begin with", scheduler.getPendingJob(HiddenWeather.JOB_ID))
            val put = reconcileAndRead()
            assertNotNull("reconcile puts the job in the calendar", put)
            assertEquals("of its period", HiddenWeather.PERIOD_MILLIS, put!!.intervalMillis)
            HiddenWeatherJobService.cancel(context, "test")
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertNull("cancel takes it out", scheduler.getPendingJob(HiddenWeather.JOB_ID))
            assertNotNull("reconcile puts it back", reconcileAndRead())
        } finally {
            if (before == null) HiddenWeatherJobService.cancel(context, "test over") else HiddenWeatherJobService.reconcile(context)
        }
    }

    /**
     * [HiddenWeatherJobService.reconcile], then the job in the calendar. A try that reads no job (a run that ended first and
     * took it out, the class's KDoc) lets the posted cancels run (`waitForIdleSync`) and is made again, [TRIES] tries in all,
     * each try after the first written in the log under this class's name: null only if no try finds the job.
     */
    private fun reconcileAndRead(): JobInfo? {
        repeat(TRIES) { attempt ->
            if (attempt > 0) {
                android.util.Log.i(TAG, "no job after reconcile: try ${attempt + 1} of $TRIES")
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            }
            HiddenWeatherJobService.reconcile(context)
            scheduler.getPendingJob(HiddenWeather.JOB_ID)?.let { return it }
        }
        return null
    }

    /**
     * The engine's put-back reads the wallpaper as a run does ([HiddenWeatherJobService.isTheWallpaper]): with the `.debug`
     * not the wallpaper it puts nothing in, where a run would find another wallpaper. Skipped if the `.debug` is the wallpaper.
     */
    @Test
    fun the_engines_reconcile_puts_nothing_in_while_the_package_is_not_the_wallpaper() {
        assumeFalse("the package is the wallpaper", HiddenWeatherJobService.isTheWallpaper(context))
        val before = scheduler.getPendingJob(HiddenWeather.JOB_ID)
        try {
            HiddenWeatherJobService.cancel(context, "test, from nothing")
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertNull("out of the calendar to begin with", scheduler.getPendingJob(HiddenWeather.JOB_ID))
            HiddenWeatherJobService.reconcile(context, onlyAsTheWallpaper = true)
            assertNull("not put in for another wallpaper", scheduler.getPendingJob(HiddenWeather.JOB_ID))
        } finally {
            if (before == null) HiddenWeatherJobService.cancel(context, "test over") else HiddenWeatherJobService.reconcile(context)
        }
    }

    private companion object {
        const val TAG = "HiddenWeatherJobCalendarTest"
        const val TRIES = 3
    }
}
