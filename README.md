# unReel

A distraction-free Android app for Instagram. It shows the official **instagram.com** website and
removes the addictive parts: Reels, Explore, suggested posts, ads, and (if you want) the endless
home feed. Stories, DMs, profiles and posting keep working. A daily time limit locks everything
except your messages.

> **Not affiliated with Instagram or Meta. Uses the official instagram.com website. Use at your own risk.**

<!-- Screenshots: add images to docs/ and link them here, e.g. ![Home](docs/home.png) -->
_Screenshots coming soon._

## What it does

- **No Reels.** The Reels tab and buttons are hidden, and every reel URL sends you back to home.
  - *Exception:* a reel or post someone sends you **in a DM** plays. You can't swipe from it to
    other reels; the viewer is frozen on that one video.
- **Hide distractions** (each one is a switch in Settings, all on by default):
  home feed (stories stay), search/Explore posts (searching for people still works),
  suggested posts, sponsored posts, reels in the feed.
- **Daily time limit** (default 20 minutes).
  - Only counts while the app is open and you're **not** in DMs.
  - When time is up, a lock screen covers Instagram. DMs still work.
  - Resets every day at **06:00**, not midnight.
  - A small "12 min left" pill shows the time left; tap it to open Settings.
- **1-hour cooldown for loosening rules.** Turning a filter off or raising the limit only takes
  effect after 1 hour ("Pending change, active at HH:MM", cancellable). Stricter changes apply
  immediately.
- Normal browser things work: staying logged in, photo/video upload, camera/mic for voice
  messages, fullscreen video, back button, pull to refresh. Links to other websites open in your
  browser.

## Privacy

unReel has **no analytics, no tracking, no ads and no servers**. It only talks to Instagram,
exactly like a browser. Your settings and usage time are stored only on your phone.
Your Instagram login is a normal cookie stored in the app's private storage, like in a browser.

## Install the APK

1. On your phone, open the [Releases page](../../releases) and download the latest `unReel-x.y.z.apk`.
2. Open the downloaded file. Android will ask to allow installing apps from your browser or
   file manager: tap **Settings**, turn on **Allow from this source**, go back, tap **Install**.
3. If Play Protect warns about an unknown app, tap **More details → Install anyway**.
   (It warns because unReel is not from the Play Store.)
4. Open unReel and log in with your Instagram username and password.
   "Log in with Facebook" is not supported inside the app.

Updates: download the newer APK and install it over the old one. You stay logged in.

## Honest limits

unReel makes the distracting parts hard to reach, but it can't make them impossible:

- **Clearing the app's data or reinstalling resets everything**, including the timer, the
  settings and the cooldown. Android lets any user do that.
- The timer ignores changes to the phone's clock and time zone while the phone stays on.
  **Setting the clock forward and then rebooting** can still skip to the next day.
- It hides things by looking at Instagram's web page. **When Instagram changes its website,
  filters can stop working** until the rules are updated (see below).
- Labels like "Sponsored" depend on your Instagram language. English and Slovak are verified;
  other languages may need entries in `rules.json`.
- A reel from a DM is identified by how Instagram shows it. If Instagram changes that viewer,
  swiping might work again until the rules are fixed.
- Instagram's website has fewer features than the official app, and Instagram may treat
  embedded browsers differently. Wrapping the website may go against Instagram's terms.

## Build from source

Requirements: [Android Studio](https://developer.android.com/studio) (recent version).

1. Clone this repo, or download it as a ZIP and unzip it.
2. In Android Studio: **File → Open** and pick the folder. Wait for "Gradle sync" to finish
   (it may download the Android SDK platform it needs).
3. Plug in your phone with **USB debugging** on (Settings → About phone → tap Build number 7
   times; then Developer options → USB debugging), select it at the top and press **Run ▶**.

From the command line: `./gradlew assembleDebug` (Windows: `gradlew assembleDebug`).
The APK is in `app/build/outputs/apk/debug/`.

## When Instagram breaks something: updating the rules

All Instagram-specific rules are in **one file**:
[`app/src/main/assets/rules.json`](app/src/main/assets/rules.json). It contains:

| Section | What it controls |
|---|---|
| `paths` | URL patterns: what counts as a reel, a DM, the home page, search |
| `hide` | CSS selectors for things to hide (Reels buttons, home feed, search grid, feed reels) |
| `textRules` | Hide posts/sections by their text: "Sponsored", "Suggested for you", "More posts from" (one entry per language) |
| `lockVideoSwipers` | Freezes swipe-to-next-video viewers (the DM reel viewer) |

**How to find a new selector:**

1. Build and run a **debug** build on your phone (see above) and keep the USB cable plugged in.
2. On your PC, open Chrome and go to `chrome://inspect`. Under your phone, click **inspect**
   below the instagram.com page. You now see the live page from the app.
3. Use the element picker (arrow icon, top left) and tap/click the thing that should be hidden.
4. Find a **stable** way to describe it. Good: `a[href='/reels/']`,
   `svg[aria-label='Reels']`, `[role='progressbar']`, the visible text. Bad: class names like
   `x1lliihq` (Instagram changes them all the time).
5. Test it in the DevTools console: `document.querySelectorAll("your selector")`.
6. Add it to `rules.json`, rebuild, and check on the phone.

If your Instagram is in another language, add the translated texts (e.g. the word for
"Sponsored") to the matching `textRules` entry and the aria-labels to `hide.reelsButtons`.

Please share fixes with an issue ("Something broke") or a pull request.

## Releases (for maintainers)

Pushing a tag like `v1.0.0` runs [`.github/workflows/release.yml`](.github/workflows/release.yml),
which builds a signed release APK and attaches it to a new GitHub Release.

### One-time setup: the signing key

Android only installs an update if it is signed with the **same key** as the installed version,
so create one key and keep it safe. **Never commit the keystore** (`.gitignore` blocks `*.jks`).

1. Create a keystore (run in PowerShell; Android Studio includes `keytool`):
   ```powershell
   & "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore unreel-release.jks -alias unreel -keyalg RSA -keysize 4096 -validity 10000
   ```
   Choose a strong password. Store the `.jks` file **outside** the project folder and back it up
   (e.g. in a password manager). If you lose it, you can't publish updates to existing installs.
2. Add four repository secrets (GitHub → repo → **Settings → Secrets and variables → Actions →
   New repository secret**), or with the `gh` CLI:
   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\path\to\unreel-release.jks")) | gh secret set UNREEL_KEYSTORE_BASE64
   gh secret set UNREEL_KEYSTORE_PASSWORD
   gh secret set UNREEL_KEY_ALIAS --body unreel
   gh secret set UNREEL_KEY_PASSWORD
   ```
   (`gh secret set` without `--body` asks for the value, so passwords don't end up in your
   shell history. With the command above, the key password is the same as the keystore password
   unless you chose a different one.)

### Publishing a release

```powershell
git tag v1.0.0
git push origin v1.0.0
```

The **Actions** tab shows the build; when it finishes, the APK is on the **Releases** page.

## License

[MIT](LICENSE). Not affiliated with Instagram or Meta.
