package app.unreel

/**
 * The user's rules. `true` on a filter = stricter. A lower time limit = stricter.
 * Field names of the filters must match the "setting" names used in rules.json.
 */
data class Settings(
    val hideHomeFeed: Boolean = true,
    val hideExplore: Boolean = true,
    val hideSuggested: Boolean = true,
    val hideSponsored: Boolean = true,
    val hideFeedReels: Boolean = true,
    val dailyLimitMinutes: Int = 20,
) {
    /** Names of the filters that are on, for the injected JavaScript (see JsBridge). */
    fun enabledFilterNames(): List<String> = buildList {
        if (hideHomeFeed) add("hideHomeFeed")
        if (hideExplore) add("hideExplore")
        if (hideSuggested) add("hideSuggested")
        if (hideSponsored) add("hideSponsored")
        if (hideFeedReels) add("hideFeedReels")
    }

    /**
     * Splits a change from `this` to [wanted] into the part that can apply now (stricter)
     * and what is left for later (looser). Returns (applyNow, applyLater-or-null).
     */
    fun split(wanted: Settings): Pair<Settings, Settings?> {
        // Stricter values apply at once; looser ones keep the current value for now.
        val now = Settings(
            hideHomeFeed = hideHomeFeed || wanted.hideHomeFeed,
            hideExplore = hideExplore || wanted.hideExplore,
            hideSuggested = hideSuggested || wanted.hideSuggested,
            hideSponsored = hideSponsored || wanted.hideSponsored,
            hideFeedReels = hideFeedReels || wanted.hideFeedReels,
            dailyLimitMinutes = minOf(dailyLimitMinutes, wanted.dailyLimitMinutes),
        )
        return now to wanted.takeIf { it != now }
    }

    companion object {
        const val MIN_LIMIT = 5
        const val MAX_LIMIT = 240
        const val COOLDOWN_MS = 60 * 60 * 1000L  // looser changes wait 1 hour
    }
}

/** A looser change waiting for its cooldown. [activeAt] is in [TrustedClock] time. */
data class PendingChange(val settings: Settings, val activeAt: Long)
