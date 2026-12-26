package com.paperscrape.livewallpaper.weather

import android.app.WallpaperManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.paperscrape.livewallpaper.location.DeviceLocationProvider
import com.paperscrape.livewallpaper.location.LocationSource
import com.paperscrape.livewallpaper.prefs.WallpaperPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * The hidden hour's weather ([HiddenWeather]): a job of the phone's own scheduler, id [HiddenWeather.JOB_ID], periodic every
 * hour, with a network. The phone decides when inside the period, and waits longer with the screen off for long or for an
 * app it judges rarely used (its *standby bucket*); with no network it does not start it. **A run that fails waits for the
 * next hour** (decision 99): the job is finished without asking the phone to try again on its back-off, so it asks at most
 * once a period. **Kept in the calendar only while Live Weather is on at the real time and PaperScrape is the wallpaper**
 * (decision 163): not persisted, it is put in each time the wallpaper's service starts ([reconcile]), after a restart of the
 * phone too, and a run that finds either untrue takes it out once it is finished ([HiddenWeather.cancelsTheJob]). The
 * wallpaper's engine takes it out when the user turns Live Weather off or picks a fixed hour ([cancel]), and puts it back,
 * with Live Weather on at the real time and PaperScrape the wallpaper as a run reads it ([isTheWallpaper]), when it hides
 * after a showing or the screen goes off with it hidden ([reconcile]). The log (`adb logcat -s PaperScrapeWeather`) says of
 * each run whether it asked and why not, and each time the job's cancel is asked.
 */
class HiddenWeatherJobService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var run: Job? = null

    /** The main thread, from which the phone is told that a run is finished. */
    private val main = Handler(Looper.getMainLooper())

    /** What the run in progress decided ([runOnce]), null until it has: its coroutine's alone. */
    private var outcome: HiddenWeather.Outcome? = null

    override fun onStartJob(params: JobParameters): Boolean {
        HeldWeatherStore.attach(this)
        run = scope.launch {
            outcome = null
            try {
                runOnce(applicationContext)
            } catch (stopped: CancellationException) {
                // Stopped by the phone ([onStopJob], which has said so): not an error, and the phone has ended the job already.
                throw stopped
            } catch (e: Exception) {
                Log.i(TAG, "job: error ${e.javaClass.simpleName}")
            }
            // Finished without a retry, whatever the answer: the next request is the next period's, while the job is kept.
            jobFinished(params, false)
            // **Out of the calendar after the finish, never before** (decision 163): a cancel while it runs would have the
            // phone stop a run whose work is done, and the log say "stopped by the phone". The finish is handed to the phone
            // from the main thread, so the cancel is posted there behind it: it reaches the phone once the run is over, and
            // takes out the next period the finish put in.
            val decided = outcome
            if (decided != null && HiddenWeather.cancelsTheJob(decided)) main.post { HiddenWeatherJobService.cancel(applicationContext, "after $decided") }
        }
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Stopped by the phone (its network gone, the phone asleep, the job cancelled while it runs): the request is dropped and
     * never tried again on the phone's quicker retries (decision 99); a job still in the calendar waits for its next hour, as
     * after a failure.
     */
    override fun onStopJob(params: JobParameters): Boolean {
        Log.i(TAG, "job: stopped by the phone")
        run?.cancel()
        return false
    }

    /** One run: asks, or says why not; what it decided goes in [outcome], for the end of the run. */
    suspend fun runOnce(context: Context) {
        val settings = WallpaperPrefs(context).readSettings()
        val kind = settings?.let { LocationSource.of(it).deviceKind }
        val mayUse = kind != null && DeviceLocationProvider(context).access(kind).mayUsePosition
        val isTheWallpaper = isTheWallpaper(context)
        fun decide() = HiddenWeather.skip(settings, isTheWallpaper, mayUse, HeldWeatherStore.read(), HeldWeatherStore.readRejection(), System.currentTimeMillis())
        val decision = decide()
        outcome = decision.outcome
        if (decision.outcome != HiddenWeather.Outcome.ASKS || settings == null) {
            Log.i(TAG, "job: not asked, ${decision.outcome}")
            return
        }
        // Decided again once no other request is under way: the wallpaper's own may have just been answered.
        val result = WeatherRepository.fetchHidden(settings.weatherProvider, settings.apiKeyForWeatherProvider) {
            val now = decide()
            outcome = now.outcome
            Log.i(TAG, if (now.fix != null) "job: asks (${LocationSource.of(settings).name})" else "job: not asked, ${now.outcome}")
            now.fix
        } ?: return
        Log.i(TAG, "job: answer ${result.javaClass.simpleName}")
    }

    companion object {
        const val TAG = "PaperScrapeWeather"

        /**
         * Puts the job in the calendar unless one of the same period is there, and a job put in is due at once: called each
         * time the wallpaper's service starts, and by its engine, with Live Weather on at the real time, when it hides after a
         * showing or the screen goes off with it hidden (decision 163). The engine's call sets [onlyAsTheWallpaper]: then a
         * job not there is put in only while PaperScrape is the wallpaper as a run reads it ([isTheWallpaper]), so the engine
         * puts in no job whose run would find another wallpaper and take it out again. A scheduler that refuses it (it throws:
         * too many jobs of the app, a component it does not take) is written in the log and the wallpaper goes on all the same.
         */
        fun reconcile(context: Context, onlyAsTheWallpaper: Boolean = false) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            try {
                val pending = scheduler.getPendingJob(HiddenWeather.JOB_ID)
                if (pending != null && pending.intervalMillis == HiddenWeather.PERIOD_MILLIS) return
                if (onlyAsTheWallpaper && !isTheWallpaper(context)) return
                val job = JobInfo.Builder(HiddenWeather.JOB_ID, ComponentName(context, HiddenWeatherJobService::class.java))
                    .setPeriodic(HiddenWeather.PERIOD_MILLIS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(false)
                    .build()
                val outcome = scheduler.schedule(job)
                Log.i(TAG, "job: scheduled every ${HiddenWeather.PERIOD_MILLIS / 60_000} min, outcome $outcome")
            } catch (refused: RuntimeException) {
                Log.i(TAG, "job: not scheduled, ${refused.javaClass.simpleName}")
            }
        }

        /**
         * Takes the job out of the calendar, saying [why] in the log whether or not it was there (decision 163): after a run
         * that found Live Weather off or at a fixed hour, or another wallpaper, and when the user turns Live Weather off or
         * picks a fixed hour. A run in progress is stopped. A scheduler that refuses (it throws) is written in the log and
         * nothing else happens.
         */
        fun cancel(context: Context, why: String) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            try {
                scheduler.cancel(HiddenWeather.JOB_ID)
                Log.i(TAG, "job: cancelled, $why")
            } catch (refused: RuntimeException) {
                Log.i(TAG, "job: not cancelled, ${refused.javaClass.simpleName}")
            }
        }

        /**
         * Whether PaperScrape is the wallpaper, as the phone's wallpaper manager names it (the home screen's): read by a run
         * before it asks ([HiddenWeather.Outcome.NOT_THE_WALLPAPER] when not) and by the engine's [reconcile] before it puts
         * the job back, one reading for both. A reading that fails counts as another wallpaper.
         */
        fun isTheWallpaper(context: Context): Boolean =
            runCatching { WallpaperManager.getInstance(context).wallpaperInfo }.getOrNull()?.packageName == context.packageName
    }
}
