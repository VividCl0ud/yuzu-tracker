# Changelog

Every version of Yuzu Tracker and what changed in it. Each release on GitHub shows its own section from this file.

## 1.0.7 (23 Dec 2026)

### New
- **Sleep.** A Sleep card on the home screen reads last night from your band and sends it to the dashboard, so Yuzu can see it. Tap **Connect sleep** once to allow it.
- It reads time asleep, bedtime, wake time, stages, sleeping heart rate, resting heart rate and HRV. It only reads: it never changes anything in Health Connect.
- With background access allowed, it sends your sleep a few times a day without opening the app.

## 1.0.6 (22 Dec 2026)

### New
- **A comment under the title.** The save screen has a Comment box right under the name, for runs, rucks and walks.
- History shows the comment under each title. Tap a workout, even an old one, to add or change its comment.
- Comments are kept apart from the note with the splits, so nothing overwrites them.

### Changed
- When you open a workout from History, its name and comment are now at the top.

## 1.0.5 (22 Dec 2026)

### Changed
- **The big number is now the average pace of the mile you're in.** It starts over at every mile, so mile 2 is only about mile 2. The label tells you which mile it is.
- When you finish a mile, its pace stays up for a few seconds ("MILE 1 DONE") before the next one takes over.
- On a planned session it works in the warm-up and cool-down too, and starts over at each part, so the warm-up never mixes into the main set.
- The whole-run average is still on the finish screen and in Yuzu's mile call-outs.

### Fixed
- The pace shows up after about 100 feet instead of 260, and it says "starts after a few steps" until then, so the dashes don't look broken.
- During a planned warm-up the pace stayed blank the whole time. Not any more.

## 1.0.4 (20 Dec 2026)

### New
- **Name every activity.** The save screen has a Name box that starts as something like "Sunday Evening Walk". Change it to anything.
- **History screen** (top of the home screen, next to Settings): the last 120 days of runs, rucks and walks, including runs Yuzu logged in chat.
  - Filter: All, Runs, Rucks, Walks.
  - Tap one to see everything: place, effort, pain, rep times, mile splits, target check.
  - **Edit** its name, miles, time, pack weight (rucks) or note.
  - **Delete** it (asks first). It disappears from the app, the dashboard and Yuzu.
  - Runs still waiting for effort and pain are marked "Needs effort and pain from Yuzu".
- **Yuzu's GPS messages** on the live screen:
  - Location off: "Your phone's location is off, silly. Switch it on so I can find you!" (also said out loud once)
  - Waiting: "Looking for you... the clock starts once I find the sky."
  - Rough Wi-Fi position while GPS warms up: "I can roughly see you (about 40 m), just waiting for proper GPS."
  - After a minute with no GPS: "Still can't find the sky. Are you indoors? Pop outside for me!"
  - GPS dropped: "Lost you for a sec... keep going, I'm looking!"
  - Out loud when GPS locks: "Got you! The clock's running now."
- The app also listens to the phone's Wi-Fi location while GPS warms up. It only feeds the messages above and never counts toward distance.

### Fixed
- **The clock now waits for GPS.** Before, time spent indoors waiting for GPS counted as moving time, so a short test walk showed an average pace of 5:18:20 per mile. Now time only starts once GPS has found you.
- Average pace now waits for 80 m of distance before showing (was 30 m), so the first few seconds don't show silly numbers.

### Changed
- "GPS ±x m" in the top corner only shows once GPS is locked and fresh; everything else is in Yuzu's message box.

## 1.0.3 (20 Dec 2026)

### New
- README on GitHub: what the app is, why it was made, every feature, setup, how it connects to the dashboard and Yuzu.

### Changed
- Every build now gets its **own release** (v1.0.3, v1.0.4, ...). Old releases are never overwritten or deleted.
- The app itself is the same as 1.0.2.

## 1.0.2 (20 Dec 2026)

### New
- **Walk mode**, next to Run and Ruck. Walks go to a new Walking tab on the dashboard (with a Delete button), and never count toward running or rucking miles, shoe miles or celebrations. Yuzu doesn't see them, so they're safe for testing.
- **Voice model picker** in Settings: Drama 3, S3 Pro or S2.1 Pro.

### Changed
- Pace label says what it covers: "AVG PACE /MI · WHOLE RUN" (or ruck, or walk), and "· MAIN SET" on a planned session.

### Fixed
- Titles like "Settings" and "RUN" no longer sit under the phone's clock and status bar.

## 1.0.1 (20 Dec 2026)

First build.

### New
- Run and Ruck modes (ruck pack weight, 40 lb to start, ±5 lb buttons).
- Today's planned session on the start screen; Next walks warm-up → main set → cool-down.
- Interval reps end by GPS distance; the rest counts down and the next rep starts by itself.
- Big average pace (main set only on planned sessions), time, miles, mile splits, rep progress.
- Yuzu's voice reads mile splits and rep times (phone voice as backup).
- Saves straight to the dashboard; waits on the phone with no signal.
- Shoes: Quick Angels (84 mi) and Rucking Boots (55 mi).
- Celebrations: mile PR, longest run or ruck, 100 total miles.

### Removed
- This build's download was replaced by 1.0.2 before releases were kept, so it can't be downloaded any more.
