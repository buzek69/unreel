package app.unreel

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.ZoneId

/** All saved data lives in one small DataStore file on the phone. Nothing leaves the device. */
private val Context.dataStore by preferencesDataStore(name = "unreel")

/**
 * The app's brain: settings (with the 1-hour cooldown for looser changes) and the
 * daily time limit. Values are Compose state, so the UI updates by itself.
 */
class AppState(private val context: Context) {
    private val clock = TrustedClock(context)

    var settings by mutableStateOf(Settings()); private set
    var pending by mutableStateOf<PendingChange?>(null); private set
    var usedMs by mutableLongStateOf(0L); private set
    var resetAt by mutableLongStateOf(0L); private set   // next 06:00, in trusted time

    /** Read by the JavaScript bridge from another thread, so kept as a plain volatile string. */
    @Volatile var enabledFiltersCsv: String = Settings().enabledFilterNames().joinToString(","); private set

    private var lastTickElapsed = 0L
    private var lastSaveElapsed = 0L

    val limitMs get() = settings.dailyLimitMinutes * 60_000L
    val remainingMs get() = (limitMs - usedMs).coerceAtLeast(0)
    val isTimeUp get() = usedMs >= limitMs

    // ------------------------------------------------------------------ settings

    /** What the settings screen shows: the pending values if there are any. */
    val shownSettings get() = pending?.settings ?: settings

    /**
     * The user changed something on the settings screen. Stricter parts apply now; looser
     * parts wait an hour. A new looser change restarts the hour.
     */
    fun change(wanted: Settings) {
        val base = shownSettings
        val (now, later) = settings.split(wanted)
        val addsSomethingLooser = base.split(wanted).second != null
        settings = now
        pending = later?.let {
            val activeAt = if (addsSomethingLooser || pending == null) clock.now() + Settings.COOLDOWN_MS
                           else pending!!.activeAt
            PendingChange(it, activeAt)
        }
        afterSettingsChanged()
    }

    fun cancelPending() {
        pending = null
        afterSettingsChanged()
    }

    private fun afterSettingsChanged() {
        enabledFiltersCsv = settings.enabledFilterNames().joinToString(",")
        save()
    }

    // ---------------------------------------------------------------- time limit

    /**
     * Called about once a second by MainActivity. [counting] = app visible and not in DMs.
     * Uses elapsedRealtime() to measure, so changing the phone's clock doesn't help.
     */
    fun tick(counting: Boolean) {
        val now = clock.now()
        val elapsed = SystemClock.elapsedRealtime()

        // New day at 06:00. The reset moment is fixed when the day starts, so changing the
        // time zone later can't move it closer.
        if (now >= resetAt || resetAt - now > 25 * 3_600_000L) {
            usedMs = 0
            resetAt = nextSixAm(now)
        }

        pending?.let { if (now >= it.activeAt) { settings = it.settings; pending = null; afterSettingsChanged() } }

        // Count at most 5 s per tick, so time while the app was asleep is never counted.
        if (counting && lastTickElapsed != 0L) {
            usedMs += (elapsed - lastTickElapsed).coerceIn(0, 5_000)
        }
        lastTickElapsed = elapsed

        if (elapsed - lastSaveElapsed > 5_000) save()
    }

    /** Call when the app goes to the background, so the next tick doesn't count the gap. */
    fun pause() {
        lastTickElapsed = 0L
        save()
    }

    private fun nextSixAm(after: Long): Long {
        val zone = ZoneId.systemDefault()
        val local = Instant.ofEpochMilli(after).atZone(zone)
        var reset = local.toLocalDate().atTime(RESET_HOUR, 0).atZone(zone)
        if (!reset.isAfter(local)) reset = reset.plusDays(1)
        return reset.toInstant().toEpochMilli()
    }

    /** Converts trusted time to a wall-clock time for display ("active at 14:05"). */
    fun toWallClock(trusted: Long): Long = System.currentTimeMillis() + (trusted - clock.now())

    // --------------------------------------------------------------- persistence

    fun load() = runBlocking {
        val p = context.dataStore.data.first()
        settings = p.readSettings("a_") ?: Settings()
        pending = p.readSettings("p_")?.let { PendingChange(it, p[PENDING_AT] ?: 0L) }
        usedMs = p[USED] ?: 0L
        resetAt = p[RESET_AT] ?: 0L
        clock.restore(p[CLOCK_TRUSTED] ?: 0L, p[CLOCK_ELAPSED] ?: 0L, p[CLOCK_BOOT] ?: -1)
        enabledFiltersCsv = settings.enabledFilterNames().joinToString(",")
    }

    private fun save() {
        lastSaveElapsed = SystemClock.elapsedRealtime()
        val s = settings; val pc = pending; val used = usedMs; val reset = resetAt
        val trusted = clock.lastTrusted; val el = clock.lastElapsed; val boot = clock.lastBoot
        // Small file, quick write. Blocking keeps the code simple and the data safe if the
        // app is killed right after.
        runBlocking {
            context.dataStore.edit { p ->
                p.writeSettings("a_", s)
                if (pc != null) { p.writeSettings("p_", pc.settings); p[PENDING_AT] = pc.activeAt }
                else { p.clearSettings("p_"); p.remove(PENDING_AT) }
                p[USED] = used; p[RESET_AT] = reset
                p[CLOCK_TRUSTED] = trusted; p[CLOCK_ELAPSED] = el; p[CLOCK_BOOT] = boot
            }
        }
    }

    private fun Preferences.readSettings(prefix: String): Settings? {
        val limit = this[intPreferencesKey(prefix + "limit")] ?: return null
        fun b(name: String) = this[booleanPreferencesKey(prefix + name)] ?: true
        return Settings(b("homeFeed"), b("explore"), b("suggested"), b("sponsored"), b("feedReels"), limit)
    }

    private fun MutablePreferences.writeSettings(prefix: String, s: Settings) {
        this[booleanPreferencesKey(prefix + "homeFeed")] = s.hideHomeFeed
        this[booleanPreferencesKey(prefix + "explore")] = s.hideExplore
        this[booleanPreferencesKey(prefix + "suggested")] = s.hideSuggested
        this[booleanPreferencesKey(prefix + "sponsored")] = s.hideSponsored
        this[booleanPreferencesKey(prefix + "feedReels")] = s.hideFeedReels
        this[intPreferencesKey(prefix + "limit")] = s.dailyLimitMinutes
    }

    private fun MutablePreferences.clearSettings(prefix: String) {
        for (name in listOf("homeFeed", "explore", "suggested", "sponsored", "feedReels")) {
            remove(booleanPreferencesKey(prefix + name))
        }
        remove(intPreferencesKey(prefix + "limit"))
    }

    companion object {
        const val RESET_HOUR = 6
        private val PENDING_AT = longPreferencesKey("pending_at")
        private val USED = longPreferencesKey("used_ms")
        private val RESET_AT = longPreferencesKey("reset_at")
        private val CLOCK_TRUSTED = longPreferencesKey("clock_trusted")
        private val CLOCK_ELAPSED = longPreferencesKey("clock_elapsed")
        private val CLOCK_BOOT = intPreferencesKey("clock_boot")
    }
}
