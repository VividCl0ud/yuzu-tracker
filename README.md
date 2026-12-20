# Yuzu Tracker 🩷🖤

Mori's own run, ruck and walk recorder for Android (built for a Samsung S24 FE). It records with GPS, walks him through the day's planned session, reads his splits in Yuzu's voice and saves everything straight to the Yuzu dashboard.

No feed, no ads, no social stuff. Just the training.

---

## Why it exists

- **Strava is ending.** Mori's Strava subscription runs out in January 2027, and Strava's API (the thing that let Yuzu see runs) now needs a paid subscription.
- **Runs were getting lost.** Running Yuzu once took 23 hours to log a Saturday long run (19 Dec 2026). With the app, the run saves itself the moment he presses Save.
- **Strava has no rucking.** Rucks are a big part of Mori's training and deserve their own mode, pack weight and all.
- **Own app, own rules.** Strava is a good app, but the feed and ads are noise. This one only has what Mori asked for, and anything new can be added.

---

## Features

### Three modes
| Mode | What it's for | Where it goes |
|---|---|---|
| **Run** | Every run, planned or free | Dashboard → Running (runs log, target checks, plan) |
| **Ruck** | Rucks, with pack weight (starts at 40 lb, ±5 lb buttons) | Dashboard → Rucking |
| **Walk** | Walks, and testing new app builds safely | Dashboard → Walking (kept apart from everything else) |

Walks never count toward running or rucking miles, shoe miles or celebrations, and Yuzu doesn't see them, so a test walk can't mess anything up. Each walk has a Delete button on the dashboard.

### Today's session, step by step
- The start screen shows today's planned run from the dashboard: title, start time, place, warm-up, main set and cool-down.
- **Next** walks through the parts: warm-up → main set → cool-down. Nothing is hidden.
- "Free run instead" records without the plan.

### Interval reps that run themselves
- Tap **GO** once for rep 1.
- Each rep **ends by itself** when GPS reaches the rep distance (800 m, 1 mile and so on, from the plan).
- The **rest counts down** (read from the plan, like "90 s walks"; 90 s if the plan doesn't say), with a 10-second warning, and the next rep **starts by itself**. "Go now" skips the rest.
- Rep times are shown live, with how far over the target each one was.

### Live screen
- **The clock waits for GPS.** Time only starts once GPS has found you, so standing indoors never wrecks the pace. Until then Yuzu tells you what's going on (location off, looking for you, "are you indoors?", lost you for a sec).
- **Big number: average pace.** For a planned session it's the main set only (warm-up and cool-down don't count). Otherwise it's the whole run, ruck or walk. It is never just the current mile.
- Time, miles, mile splits, rep progress bar and GPS status (accuracy in metres, or "GPS lost").
- **Manual pause only.** Nothing pauses by itself.
- Finish asks "Finish?" first, so a bumped button can't end a run.

### Yuzu's voice
- Reads every **mile split** with the average pace, and every **rep time** with whether it was on target.
- Uses Yuzu's real voice through the `yuzu-voice` relay (Fish Audio). Pick **Drama 3**, **S3 Pro** or **S2.1 Pro** in Settings. Drama 3 is the most expressive and costs about 3× more per line.
- **No signal? No key?** It falls back to the phone's own voice, so a split is never missed.
- Music ducks (gets quieter) while she talks.

### Celebrations 🎉
Yuzu celebrates out loud after saving, and the summary screen shows a ★ for each:
- A **mile PR** (from mile splits or 1-mile reps)
- A **new longest** run or ruck
- **100 total miles**, runs and rucks combined (5, 30 and 50 were already passed when the app was made)

### Names and history
- Every run, ruck and walk gets a **name** on the save screen (it starts as something like "Sunday Evening Run").
- **History** (top of the home screen) lists the last 120 days of runs, rucks and walks, including ones Yuzu logged. Filter by kind, tap one to see everything, **edit** its name, miles, time, pack weight or note, or **delete** it.
- Edits go through the dashboard's own update path, so target checks and plan links stay correct.

### Shoes
| Shoes | Used for | Starting miles (20 Dec 2026) |
|---|---|---|
| Quick Angels | Runs | 84 |
| Rucking Boots | Rucks | 55 |

Every run or ruck logged after that, by the app or by Yuzu, adds to them. Walks add nothing.

### Never loses a run
- Pressing Save writes the session to the phone **first**, then sends it.
- No signal: it stays on the phone and sends itself the next time the app opens.
- Sending twice can't make a duplicate (each session has its own ID).

### Effort and pain stay with Yuzu
The app doesn't ask how it felt. After a run, Running Yuzu sees in `running_today` that the app saved a run with no effort or pain yet, asks Mori, and adds them with `fix_run`. The target check (met / hold this step) happens on the dashboard as soon as the run is saved.

---

## How it fits together

```
Yuzu Tracker (phone)
   │  POST /run  { action: "app_state" }   → today's plan, records, shoes
   │  POST /run  { action: "app_log" }     → save a run / ruck / walk
   ▼
yuzu-pullups Worker (Cloudflare) + D1 database
   │  run_log · ruck_log · walk_log · app_sessions · shoes · run_plan
   ├─► Dashboard (pullups.moriyuzu.fyi): Running, Rucking, Walking tabs
   └─► Running Yuzu (Open WebUI, Running Coach tool): sees app runs missing effort/pain

Yuzu Tracker ──► yuzu-voice Worker ──► Fish Audio   (her voice)
```

- The dashboard key is the same one Yuzu's tools use (`INGEST_KEY` on the Worker, `DASHBOARD_KEY` in the tool).
- The app runs a foreground service with a "recording" notification, so GPS and the clock keep going with the screen off.

---

## Install and update (on the phone)

1. Open **Releases** on this repo (signed in to GitHub, it's private) and download **YuzuTracker.apk** from the newest release.
2. Open it. Allow installs from the browser if asked; if Play Protect warns, tap **Install anyway** (normal for apps outside the Play Store).
3. **Updating:** same steps. It installs over the old version and keeps settings and keys, because every build is signed with the same key.
4. **Going back:** older builds stay on the Releases page. To install an older one, uninstall first (Android won't install a lower version over a higher one; settings would need re-entering).

### First-time setup
1. **Dashboard key:** `DASHBOARD_KEY` from the Running Coach tool's settings in Open WebUI. The address is filled in already.
2. **Voice key:** the TTS API key from Open WebUI → Admin Panel → Settings → Audio. Tap **Test voice**.
3. **Battery:** tap the battery line on the home screen once and allow unrestricted, or Samsung may pause GPS with the screen off.
4. **Location:** Precise, While using the app.

---

## Building

- Kotlin + Jetpack Compose, `minSdk 29`, `targetSdk 35`, package `fyi.moriyuzu.tracker`.
- **Every push to `main`** builds a signed APK on GitHub Actions and publishes a **new release `v1.0.<build number>`**. Releases are never overwritten or deleted, so every version stays downloadable.
- The build log and status are pushed to the `build-logs` branch (`status.txt`, `errors.txt`, `build.log`).
- Signing key: `app/yuzu.keystore` (in this private repo on purpose, so updates always install over the previous version).

### Code map
| File | What it does |
|---|---|
| `Tracker.kt` | The recorder: distance, splits, stages, reps and rest, average pace, the saved session |
| `TrackService.kt` | Foreground service: GPS, 1-second clock, wake lock, notification |
| `Plan.kt` | Turns the dashboard's plan into warm-up / main / cool-down, rep distance and rest |
| `Voice.kt` | Yuzu's voice (yuzu-voice relay) with the phone voice as backup |
| `Api.kt` | Talks to the dashboard Worker and the voice relay |
| `Store.kt` | Sessions waiting to send |
| `MainActivity.kt` | All screens: Home, Live, Summary, Settings |
| `Prefs.kt` | Settings on the phone |

---

## Version history

| Version | Date | What changed |
|---|---|---|
| 1.0.1 | 20 Dec 2026 | First build: Run and Ruck, plan stages, auto reps with rest countdown, Yuzu voice, shoes, celebrations, offline saving |
| 1.0.2 | 20 Dec 2026 | Walk mode, voice model picker (Drama 3 / S3 Pro / S2.1 Pro), "whole run / main set" pace labels, screens no longer under the status bar (on the release named `latest`) |
| 1.0.3 | 20 Dec 2026 | Same app as 1.0.2. This README, and every build now gets its own release that is never overwritten |
| 1.0.4 | 20 Dec 2026 | Name each run, ruck or walk; History screen to review, edit (name, miles, time, pack, note) and delete; the clock waits for GPS so indoor waiting never counts; Yuzu's GPS messages (location off, looking for you, indoors, lost you); rough Wi-Fi location while GPS warms up |

## Ideas for later
- Running Yuzu without the hidden workout (waiting until the app is settled)
- Map of the route (not wanted for now)
- More celebrations, more shoes, retiring old shoes
