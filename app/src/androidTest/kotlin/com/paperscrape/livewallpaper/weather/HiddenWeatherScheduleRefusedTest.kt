package com.paperscrape.livewallpaper.weather

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.app.job.JobWorkItem
import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **A scheduler that refuses the hidden hour's job does not stop the wallpaper's start**: [HiddenWeatherJobService.reconcile]
 * runs in the wallpaper service's `onCreate`, and the phone's scheduler throws when it refuses a job (too many jobs of the
 * app, a component it does not accept), and can throw on the read of the pending job too. Here a scheduler that refuses the
 * job, and one that refuses the read as well, stand in for the phone's: `reconcile` returns either way.
 */
@RunWith(AndroidJUnit4::class)
class HiddenWeatherScheduleRefusedTest {

    private class RefusingScheduler(private val readRefused: Boolean = false) : JobScheduler() {
        var asked = 0
        var read = 0
        override fun schedule(job: JobInfo): Int { asked++; throw IllegalStateException("refused") }
        override fun enqueue(job: JobInfo, work: JobWorkItem): Int = throw IllegalStateException("refused")
        override fun cancel(jobId: Int) = Unit
        override fun cancelAll() = Unit
        override fun getAllPendingJobs(): MutableList<JobInfo> = mutableListOf()
        override fun getPendingJob(jobId: Int): JobInfo? {
            read++
            if (readRefused) throw IllegalStateException("refused")
            return null
        }
    }

    private fun contextWith(scheduler: JobScheduler): Context {
        val real = InstrumentationRegistry.getInstrumentation().targetContext
        return object : ContextWrapper(real) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.JOB_SCHEDULER_SERVICE) scheduler else super.getSystemService(name)
        }
    }

    @Test
    fun a_refused_job_is_logged_and_the_wallpapers_start_goes_on() {
        val scheduler = RefusingScheduler()
        HiddenWeatherJobService.reconcile(contextWith(scheduler))
        assertEquals("the scheduler was asked once", 1, scheduler.asked)
    }

    @Test
    fun a_refused_read_of_the_pending_job_is_logged_and_the_wallpapers_start_goes_on() {
        val scheduler = RefusingScheduler(readRefused = true)
        HiddenWeatherJobService.reconcile(contextWith(scheduler))
        assertEquals("the pending job was read once", 1, scheduler.read)
        assertEquals("nothing asked after a refused read", 0, scheduler.asked)
    }
}
