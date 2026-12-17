package com.paperscrape.livewallpaper.weather

import android.app.WallpaperManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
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
 * once a period. Not persisted: the wallpaper's service puts it in the calendar at each start of its process ([reconcile]),
 * after a restart of the phone too. Each run says in the log (`adb logcat -s PaperScrapeWeather`) whether it asked and why not.
 */
class HiddenWeatherJobService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var run: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        HeldWeatherStore.attach(this)
        run = scope.launch {
            try {
                runOnce(applicationContext)
            } catch (stopped: CancellationException) {
                // Stopped by the phone ([onStopJob], which has said so): not an error, and the phone has ended the job already.
                throw stopped
            } catch (e: Exception) {
                Log.i(TAG, "job: error ${e.javaClass.simpleName}")
            }
            // Finished without a retry, whatever the answer: the next request is the next period's.
            jobFinished(params, false)
        }
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Stopped by the phone (its network gone, the phone asleep): the request is dropped and the job waits for its next hour,
     * as after a failure, never the phone's quicker retries (decision 99).
     */
    override fun onStopJob(params: JobParameters): Boolean {
        Log.i(TAG, "job: stopped by the phone")
        run?.cancel()
        return false
    }

    companion object {
        const val TAG = "PaperScrapeWeather"

        /**
         * Puts the job in the calendar unless one of the same period is there: called at each start of the wallpaper's process.
         * A scheduler that refuses it (it throws: too many jobs of the app, a component it does not take) is written in the log
         * and the wallpaper starts all the same.
         */
        fun reconcile(context: Context) {
            HeldWeatherStore.attach(context)
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            try {
                val pending = scheduler.getPendingJob(HiddenWeather.JOB_ID)
                if (pending != null && pending.intervalMillis == HiddenWeather.PERIOD_MILLIS) return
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

        /** One run: asks, or says why not. */
        suspend fun runOnce(context: Context) {
            val settings = WallpaperPrefs(context).readSettings()
            val isTheWallpaper = runCatching { WallpaperManager.getInstance(context).wallpaperInfo }.getOrNull()?.packageName == context.packageName
            val kind = settings?.let { LocationSource.of(it).deviceKind }
            val mayUse = kind != null && DeviceLocationProvider(context).access(kind).mayUsePosition
            val decision = HiddenWeather.skip(settings, isTheWallpaper, mayUse, HeldWeatherStore.read(), System.currentTimeMillis())
            val fix = decision.fix
            if (decision.outcome != HiddenWeather.Outcome.ASKS || settings == null || fix == null) {
                Log.i(TAG, "job: not asked, ${decision.outcome}")
                return
            }
            Log.i(TAG, "job: asks (${LocationSource.of(settings).name})")
            // The provider itself, not [WeatherRepository]: the repository would hand back the answer held.
            val result = WeatherRepository.providerFor(settings.weatherProvider).fetch(fix.latitude, fix.longitude, settings.apiKeyForWeatherProvider)
            Log.i(TAG, "job: answer ${result.javaClass.simpleName}")
            HeldWeatherStore.keep(settings.weatherProvider, settings.apiKeyForWeatherProvider, fix.latitude, fix.longitude, result)
        }
    }
}
