# Yuzu Tracker

Mori's own run and ruck recorder (Samsung S24 FE). Records GPS with the screen off, walks through
today's planned session (warm-up → main set → cool-down), ends interval reps by distance with an
automatic rest countdown, reads splits in Yuzu's voice, and saves straight to the Yuzu dashboard.

- Every push to `main` builds a signed APK and puts it on the **latest** release.
- Build logs land on the `build-logs` branch.
- Talks to the dashboard Worker's `POST /run` (`app_state`, `app_log`) with the dashboard key.
