package app.unreel

import android.content.Context
import android.os.SystemClock

/**
 * A clock that ignores changes to the phone's date/time settings.
 *
 * It counts forward with `elapsedRealtime()` (time since boot, which the user can't change)
 * from the last time it saw. Only after a reboot does it have to trust the wall clock
 * again, and even then it never goes backwards.
 *
 * Limit: setting the clock forward AND rebooting can still skip time. That's documented.
 */
class TrustedClock(private val context: Context) {
    var lastTrusted = 0L; private set   // our idea of "now", in epoch milliseconds
    var lastElapsed = 0L; private set   // elapsedRealtime() at that moment
    var lastBoot = -1; private set      // boot count at that moment

    /** Restores the state saved by [AppState]. */
    fun restore(trusted: Long, elapsed: Long, boot: Int) {
        lastTrusted = trusted; lastElapsed = elapsed; lastBoot = boot
    }

    fun now(): Long {
        val elapsed = SystemClock.elapsedRealtime()
        val boot = bootCount()
        val sameBoot = boot == lastBoot && elapsed >= lastElapsed
        val trusted = when {
            lastTrusted == 0L -> System.currentTimeMillis()           // first run ever
            sameBoot -> lastTrusted + (elapsed - lastElapsed)         // ignore the wall clock
            else -> maxOf(System.currentTimeMillis(), lastTrusted)    // rebooted
        }
        lastTrusted = trusted; lastElapsed = elapsed; lastBoot = boot
        return trusted
    }

    private fun bootCount(): Int = try {
        android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT)
    } catch (e: android.provider.Settings.SettingNotFoundException) {
        0  // unknown: we still detect reboots because elapsedRealtime() goes back to 0
    }
}
