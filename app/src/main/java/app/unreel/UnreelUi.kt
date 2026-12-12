package app.unreel

import android.os.Build
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Date

// The native screens drawn on top of the WebView: time indicator, lock screen, settings.

@Composable
fun UnreelTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** The small pill showing time left. Tap it to open settings. */
@Composable
fun TimeIndicator(state: AppState, onClick: () -> Unit) {
    Text(
        text = formatLeft(state.remainingMs),
        fontSize = 11.sp,
        color = Color.White,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Full-screen lock when today's time is used up. DMs stay reachable. */
@Composable
fun LockScreen(state: AppState, onOpenMessages: () -> Unit, onOpenSettings: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Time's up for today", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                "You used your ${state.settings.dailyLimitMinutes} minutes. Instagram unlocks at " +
                    "${clockTime(state.toWallClock(state.resetAt))}. Messages still work.",
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onOpenMessages) { Text("Open messages") }
            TextButton(onClick = onOpenSettings) { Text("Settings") }
        }
    }
}

@Composable
fun SettingsScreen(state: AppState, onClose: () -> Unit) {
    val shown = state.shownSettings
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("unReel settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Done") }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Used today: ${state.usedMs / 60_000} of ${state.settings.dailyLimitMinutes} min. " +
                    "Resets at ${clockTime(state.toWallClock(state.resetAt))}. Time in messages doesn't count.",
                style = MaterialTheme.typography.bodyMedium,
            )

            state.pending?.let { pending ->
                Spacer(Modifier.height(16.dp))
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Pending change, active at ${clockTime(state.toWallClock(pending.activeAt))}",
                            fontWeight = FontWeight.Bold,
                        )
                        for (line in describeChanges(state.settings, pending.settings)) Text("• $line")
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = state::cancelPending) { Text("Cancel pending change") }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            Text("Daily time limit", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { state.change(shown.copy(dailyLimitMinutes = (shown.dailyLimitMinutes - 5).coerceAtLeast(Settings.MIN_LIMIT))) },
                ) { Text("−5") }
                Text(
                    "${shown.dailyLimitMinutes} min",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(110.dp),
                )
                OutlinedButton(
                    onClick = { state.change(shown.copy(dailyLimitMinutes = (shown.dailyLimitMinutes + 5).coerceAtMost(Settings.MAX_LIMIT))) },
                ) { Text("+5") }
            }

            Spacer(Modifier.height(24.dp))
            Text("Hide", style = MaterialTheme.typography.titleMedium)
            SettingSwitch("Home feed", "Only stories stay on the home page.", shown.hideHomeFeed) {
                state.change(shown.copy(hideHomeFeed = it))
            }
            SettingSwitch("Search posts (Explore)", "Searching for people still works.", shown.hideExplore) {
                state.change(shown.copy(hideExplore = it))
            }
            SettingSwitch("Suggested posts", "Posts and accounts you don't follow.", shown.hideSuggested) {
                state.change(shown.copy(hideSuggested = it))
            }
            SettingSwitch("Sponsored posts", "Ads.", shown.hideSponsored) {
                state.change(shown.copy(hideSponsored = it))
            }
            SettingSwitch("Reels in the feed", "Video posts in the home feed.", shown.hideFeedReels) {
                state.change(shown.copy(hideFeedReels = it))
            }

            Spacer(Modifier.height(24.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            Text(
                "Stricter changes apply now. Looser changes (turning something off, a higher limit) " +
                    "wait 1 hour, and you can cancel them until then. The Reels tab is always blocked.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Not affiliated with Instagram or Meta. Uses the official instagram.com website. " +
                    "unReel collects no data.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SettingSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Human-readable list of what a pending change will do. */
private fun describeChanges(now: Settings, later: Settings): List<String> = buildList {
    fun filter(name: String, a: Boolean, b: Boolean) { if (a != b) add("$name: ${if (b) "hidden" else "shown"}") }
    filter("Home feed", now.hideHomeFeed, later.hideHomeFeed)
    filter("Search posts", now.hideExplore, later.hideExplore)
    filter("Suggested posts", now.hideSuggested, later.hideSuggested)
    filter("Sponsored posts", now.hideSponsored, later.hideSponsored)
    filter("Reels in the feed", now.hideFeedReels, later.hideFeedReels)
    if (now.dailyLimitMinutes != later.dailyLimitMinutes) {
        add("Daily limit: ${now.dailyLimitMinutes} → ${later.dailyLimitMinutes} min")
    }
}

private fun formatLeft(ms: Long): String =
    if (ms >= 60_000) "${(ms + 59_999) / 60_000} min left" else "${ms / 1000} s left"

@Composable
private fun clockTime(epochMs: Long): String =
    DateFormat.getTimeFormat(LocalContext.current).format(Date(epochMs))
