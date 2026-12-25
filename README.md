<div align="center">

<img src="docs/icon.png" width="112" alt="">

# YunaPlayer

**A small music player for Android that streams from YouTube Music.**

Works without an account. With YouTube Premium you can sign in for 256 kbps sound and your own playlists.

[![Android 8.0 or newer](https://img.shields.io/badge/Android-8.0%20or%20newer-3DDC84?logo=android&logoColor=white)](#build-it)
[![Kotlin and Jetpack Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](app/src/main/kotlin/app/yunaplayer)
[![Licence GPL-3.0](https://img.shields.io/badge/licence-GPL--3.0-blue)](LICENSE)

<img src="docs/start.png" width="24%" alt="The home screen with liked songs and playlists">
<img src="docs/playlist.png" width="24%" alt="A playlist in dark mode">
<img src="docs/player.png" width="24%" alt="The full-screen player, coloured like the album cover">
<img src="docs/settings.png" width="24%" alt="The settings in dark mode">

</div>

## What it does

| | |
|---|---|
| 🔎 **Search and play** | The search box suggests while you type and keeps your earlier searches on the phone. Before you type, it shows the artists you like and play most. Tap a song and the rest of the list follows, then similar songs. Shuffle, repeat, or change the queue: play a song next, add, move and remove songs. A sleep timer stops the music after a while or at the end of the song. The home screen suggests songs like the ones you played, and what YouTube Music suggests. The music goes on when the app is closed, with controls in the notification and on the lock screen. |
| 🎤 **Lyrics** | The line that is sung lights up, word by word for many popular songs, and a tap on a line jumps there. They come from [lrc.red](https://lrc.red) and [LRCLIB](https://lrclib.net), two free collections. Opening the lyrics sends them the title and the artist of the song, nothing is sent before. |
| 👤 **Artists and albums** | The most played songs, albums and singles of an artist. |
| ❤️ **Your library** | Like songs, make playlists, and copy a whole YouTube Music playlist by its link. All of it is stored on your phone. |
| 🎧 **YouTube Premium** | Sign in on Google's own page for 256 kbps sound, your liked music and your private playlists. |
| 🎨 **Material 3** | The app is black and white, the player takes its colours from the album cover (Android 8.1 or newer). Light, dark, or like your phone. |
| 💬 **Discord** | Shows the song on your Discord profile, through Discord's official login. |

## Good to know

- **It is not lossless.** YouTube Music has no lossless sound. You get up to 160 kbps without an account and 256 kbps with Premium.
- **Signing in is your own risk.** YouTube does not allow unofficial apps and could block an account that uses one. Everything except Premium sound and private playlists works without signing in.
- **It can break at any time.** When YouTube changes something, songs may stop playing until YunaPlayer is updated. See [When songs stop playing](#when-songs-stop-playing).
- **Your library is only on your phone,** and in your Google account if Android's backup is on. Without that backup, uninstalling the app deletes it.

## Build it

GitHub builds an APK from every change, without the Discord switch. To get it, sign in to GitHub and open the newest run under [Actions](https://github.com/YunaBotDeveloper/YunaPlayer/actions/workflows/build.yml).

To build it yourself, you need a JDK (17 or newer) and the Android SDK with platform 37.2.

```bash
git clone https://github.com/YunaBotDeveloper/YunaPlayer.git
cd YunaPlayer
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # where your Android SDK is
./gradlew assembleRelease
adb install app/build/outputs/apk/release/app-release.apk
```

<details>
<summary><b>With the Discord switch</b></summary>

<br>

Discord does not allow its Application IDs in public source code, so you need your own. Without one, the app simply has no Discord switch.

1. Create an application on [discord.com/developers](https://discord.com/developers/applications).
2. Under **OAuth2**, add the redirect `yunaplayer://discord-auth` and switch on **Public Client**.
3. Fill in the form for the **Discord Social SDK**.
4. Add the Application ID to `local.properties`:

   ```properties
   discord.app=123456789012345678
   ```

</details>

## How it works

```mermaid
flowchart TB
    S[Search and playlists] --> N[NewPipeExtractor]
    P[Player] --> Q{Signed in with Premium?}
    Q -- no --> N
    Q -- yes --> A[YouTube Music's web player]
    A --> J[Link unscrambled in Android's JavaScript sandbox]
    N --> M[Sound, 512 KB at a time]
    J --> M
    J -. if anything fails .-> N
```

| File | What is in it |
|---|---|
| `YouTube.kt` | Search, playlists and sound without an account |
| `Account.kt`, `SignInActivity.kt` | The sign-in, Premium sound and private playlists, and what YouTube Music shows everyone: suggestions, artists and albums |
| `Solver.kt`, `assets/solver.js` | Unscrambles the links to Premium sound |
| `PlaybackService.kt`, `Player.kt` | Plays the queue in the background |
| `Queue.kt`, `QueueUi.kt`, `SleepTimer.kt` | Changes the queue, and stops the music by itself |
| `Lyrics.kt`, `LyricsUi.kt` | Lyrics from lrc.red and LRCLIB |
| `Library.kt` | Liked songs and playlists, saved as one JSON file |
| `HomeModel.kt` | The suggestions on the home screen, and the songs played lately, which stay on the phone |
| `MainActivity.kt`, `Screens.kt`, `SongList.kt`, `PlayerUi.kt`, `ArtistUi.kt`, `Dialogs.kt`, `Theme.kt` | The screens and their colours |
| `Discord.kt`, `DiscordSetting.kt` | The song on the Discord profile |

YunaPlayer never sees your Google password. The sign-in is stored only in the app's private folder and is left out of backups.

## When songs stop playing

```bash
./gradlew testDebugUnitTest
```

These tests ask the real YouTube, so they show what changed. They need Linux or macOS.

- **`YouTubeTest` fails:** update NewPipeExtractor in `app/build.gradle.kts`.
- **Only Premium sound is gone:** sign in again first. If that doesn't help, replace the two scripts in `assets/solver.js` with `yt.solver.lib.min.js` and `yt.solver.core.min.js` from a newer release of [yt-dlp/ejs](https://github.com/yt-dlp/ejs), and keep the lines between them.

## Built with

[NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) ·
[yt-dlp/ejs](https://github.com/yt-dlp/ejs) ·
[Media3](https://github.com/androidx/media) ·
[Jetpack Compose](https://developer.android.com/compose) ·
[Coil](https://github.com/coil-kt/coil) ·
[OkHttp](https://github.com/square/okhttp) ·
[Material Symbols](https://github.com/google/material-design-icons) ([Apache 2.0](LICENSES/Apache-2.0.txt))

## Licence

[GPL-3.0](LICENSE), because NewPipeExtractor uses it too.

YunaPlayer is an unofficial app. It has no connection to YouTube, Google or Discord; those names belong to their owners. Please support the artists you listen to.
