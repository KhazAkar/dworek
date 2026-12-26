# Testing the app on a physical phone

Component: android (on-device testing over wireless debugging).
Found 2026-12-26 while verifying the swipe-to-delete fix on a
Motorola Edge 30.

## Wireless debugging pairing

`adb connect <ip>:<port>` fails until this PC is paired with the phone.
Pair first:

```
adb pair <ip>:<pairing-port>
```

The pairing port and the 6-digit code come from the phone dialog
"Pair device with pairing code" (Developer options > Wireless
debugging). The pairing port is NOT the port shown next to the
wireless debugging toggle - that one is the connect port. Pointing
`adb pair` at the connect port fails with "protocol fault". After
pairing, `adb connect <ip>:<connect-port>` works. Codes are
single-use and expire when the dialog closes.

If wireless debugging is toggled off and on again, the connect port
can change and the old port refuses connections. Pairing persists:
adb rediscovers the phone via mDNS as `adb-<GUID>._adb-tls-connect._tcp`
(see `adb devices`; the GUID matches the one from the pairing
confirmation), so use that serial with `adb -s` - no re-pairing needed.

## Auth gate on logging food

`AddFoodViewModel.save()` (ui/screens/AddFoodViewModel.kt) requires
`AuthStore.userId`; an unauthenticated save shows "Not authenticated".
The debug `SYNC_BASE_URL` is hardcoded to `http://10.0.2.2:8080`
(android/app/build.gradle.kts) - the emulator alias, unreachable from
a physical phone. The real invite-claim flow therefore needs a rebuild
with a LAN URL before it can run on a device.

## Seeding the Room DB without a server

Workaround used for UI tests without authentication:

1. `adb shell am force-stop com.dworek.app`
2. Pull the DB: `adb shell run-as com.dworek.app cat databases/dworek.db`
   (plus `dworek.db-wal`; debug builds are debuggable, so run-as works).
   Note: `run-as` is an adb SHELL command, not a top-level adb command.
3. Edit on the PC with python3/sqlite3, then
   `PRAGMA wal_checkpoint(TRUNCATE)` so the main file is complete.
4. Push back, `run-as cp` into databases/, delete `-wal`/`-shm`,
   relaunch.

`TodayViewModel.currentUserId()` falls back to "unknown" when
unauthenticated, and `TodayViewModel.deleteEntry()` has no auth check,
so rows seeded with `userId='unknown'` are visible on Today and
swipe-deletable. Room columns are camelCase (`userId`, `loggedAt`,
`isDeleted`); snapshot JSON keys follow ADR-006 (snake_case since
2026-12-26).

## Driving the UI over adb

- `uiautomator dump` + `input tap` / `input text` /
  `input touchscreen swipe x1 y1 x2 y2 ms` work well for Compose screens.
- `input keyevent KEYCODE_BACK` closes the soft keyboard without
  leaving the screen; re-dump after each text input because the IME
  resizes the layout.
- Force-stop the app before replacing the database file.
