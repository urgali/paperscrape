package com.paperscrape.livewallpaper.update

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.paperscrape.livewallpaper.prefs.PrefsRecovery
import com.paperscrape.livewallpaper.prefs.PrefsRecovery.recoveringFromReadErrors
import kotlinx.coroutines.flow.first

/**
 * Shared with the instrumented recovery test, which corrupts a scratch file named after it
 * (`<name>-recoverytest`), never the real store.
 */
internal const val UPDATE_PREFS_STORE_NAME = "paperscrape_update_prefs"

/** The file of GitHub's last reply; shared with the same recovery test. */
internal const val UPDATE_REPLY_STORE_NAME = "paperscrape_update_reply"

/**
 * GitHub's last reply to a check, in a file of its own ([SavedUpdateReply]): it carries the notes of
 * every release newer than the installed one, which for a user far behind is a couple of hundred
 * kilobytes, and the snooze, the notified tag and GitHub's limit -- read before a check or a
 * notification -- should not have to parse them. Losing it costs one full download.
 */
private val Context.updateReplyDataStore by preferencesDataStore(
    name = UPDATE_REPLY_STORE_NAME,
    corruptionHandler = PrefsRecovery.replacingCorruptFile(),
)

// Its own file and its own handler. A corrupt snooze file is among the cheapest to lose -- it costs
// one "remind me later" (the reply's file above, one full download): the handler rewrites it empty
// once and the store comes up on its defaults. See [PrefsRecovery].
private val Context.updateDataStore by preferencesDataStore(
    name = UPDATE_PREFS_STORE_NAME,
    corruptionHandler = PrefsRecovery.replacingCorruptFile(),
)

/**
 * Persists what has already been decided about each release: the "remind me later" snooze, the last
 * version notified about, GitHub's last reply to a check ([readReply]) and the moment GitHub's limit
 * lifts ([readLimitedUntil]).
 * Read on demand, not as a reactive Flow: by the checks ([UpdateChecker.checkForUpdate]), by the
 * settings screen before it shows the prompt, and by the update job before it posts a notification
 * (`UpdateCheckJobService`).
 *
 * Snoozing is tied to the *specific version* that was snoozed: if a newer release comes out
 * during the snooze period, the prompt reappears immediately for that newer version instead of
 * staying silent until the original snooze expires — a month-old "remind me later" shouldn't
 * suppress news of a completely different, newer update.
 */
class UpdatePrefs(private val context: Context) : UpdateReplyStore {

    private object Keys {
        val SNOOZE_UNTIL_MILLIS = longPreferencesKey("update_snooze_until_millis")
        val SNOOZED_VERSION_TAG = stringPreferencesKey("update_snoozed_version_tag")

        /**
         * The release a notification has already been posted about.
         *
         * Deliberately in this file and not in [com.paperscrape.livewallpaper.prefs.WallpaperPrefs]:
         * it is not a user preference, it is the same kind of "what has already been said about
         * which version" bookkeeping the two keys above are, keyed the same way and losable at the
         * same cost. A corrupt file here costs one repeated notification, which is why this store
         * is among the cheapest to lose (the reply's file costs one full download).
         */
        val NOTIFIED_VERSION_TAG = stringPreferencesKey("update_notified_version_tag")

        /**
         * The last reply GitHub gave to a check, with its `ETag` ([SavedUpdateReply]): what
         * lets the next check ask "has anything changed?" and download nothing when it has not. One
         * key, so the tag and the answer it vouches for are written together; in a file of its own
         * (`updateReplyDataStore`). Bookkeeping of the same kind as the two keys above: losing it costs
         * one full download, nothing else.
         */
        val LAST_REPLY = stringPreferencesKey("update_last_reply")

        /**
         * Until when GitHub said this network may not ask again, on the wall clock; absent or 0 for no
         * limit. Written when a check is turned away by the rate limit,
         * cleared by a check GitHub answers with the list ([UpdateChecker.checkForUpdate]); read before every check
         * nobody asked for this instant, so none is made before then. Losing it costs one refused request.
         */
        val LIMITED_UNTIL_MILLIS = longPreferencesKey("update_limited_until_millis")
    }

    data class SnoozeState(val untilMillis: Long, val versionTag: String?)

    suspend fun readSnoozeState(): SnoozeState {
        // `first()` on a flow that can throw has no collector to fall back on, so the recovery goes
        // on the flow before the terminal operator rather than around the call site (every read of
        // this class does the same).
        val prefs = context.updateDataStore.data.recoveringFromReadErrors().first()
        return SnoozeState(
            untilMillis = prefs[Keys.SNOOZE_UNTIL_MILLIS] ?: 0L,
            versionTag = prefs[Keys.SNOOZED_VERSION_TAG],
        )
    }

    /**
     * The newest release a notification has already gone out for, or null if none ever has.
     *
     * Read by the update job before posting (`UpdateCheckJobService`), so that **one
     * notification per version tag** survives the process being killed and restarted -- which for a
     * live wallpaper and for a job of the phone's scheduler is a routine event, not an exception.
     * Without it, every run would be a fresh chance to raise the same release again.
     */
    suspend fun readNotifiedTag(): String? =
        context.updateDataStore.data.recoveringFromReadErrors().first()[Keys.NOTIFIED_VERSION_TAG]

    /**
     * Records that [versionTag] has been notified about.
     *
     * Written **only after a post that actually went out**: recording a notification the platform
     * dropped -- a denied permission, a blocked channel -- would silence that release permanently
     * for the one user who never saw it. See [com.paperscrape.livewallpaper.update.UpdateNotifier.post],
     * which returns whether it posted for exactly this reason.
     */
    suspend fun setNotifiedTag(versionTag: String) {
        context.updateDataStore.edit { prefs -> prefs[Keys.NOTIFIED_VERSION_TAG] = versionTag }
    }

    override suspend fun readReply(): SavedUpdateReply? =
        SavedUpdateReply.fromJson(context.updateReplyDataStore.data.recoveringFromReadErrors().first()[Keys.LAST_REPLY])

    override suspend fun writeReply(reply: SavedUpdateReply) {
        context.updateReplyDataStore.edit { prefs -> prefs[Keys.LAST_REPLY] = reply.toJson() }
    }

    override suspend fun readLimitedUntil(): Long =
        context.updateDataStore.data.recoveringFromReadErrors().first()[Keys.LIMITED_UNTIL_MILLIS] ?: 0L

    override suspend fun writeLimitedUntil(untilMillis: Long) {
        context.updateDataStore.edit { prefs ->
            if (untilMillis > 0L) prefs[Keys.LIMITED_UNTIL_MILLIS] = untilMillis else prefs.remove(Keys.LIMITED_UNTIL_MILLIS)
        }
    }

    /** "Remind me later" -> "In a month": suppress the prompt for this specific version for ~30 days. */
    suspend fun snoozeForOneMonth(versionTag: String) {
        val oneMonthMillis = 30L * 24 * 60 * 60 * 1000
        context.updateDataStore.edit { prefs ->
            prefs[Keys.SNOOZE_UNTIL_MILLIS] = System.currentTimeMillis() + oneMonthMillis
            prefs[Keys.SNOOZED_VERSION_TAG] = versionTag
        }
    }
}
