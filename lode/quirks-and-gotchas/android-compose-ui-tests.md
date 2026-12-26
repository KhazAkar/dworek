# Android: JVM Compose UI tests conflict with AuthStore

Found 2026-12-26 while adding UI rendering tests (round-7 review
finding: Today and food-form verification untested).

## Conflict

JVM Compose UI tests (ui-test-junit4 under Robolectric) need
`unitTests.isIncludeAndroidResources = true` so the Compose test
activity from ui-test-manifest resolves. That flag makes Robolectric
read the real manifest, and then:

1. Robolectric uses the real DworekApplication, which starts Koin in
   onCreate. Koin static state leaks across tests in the reused
   sandbox (KoinApplicationAlreadyStartedException).
2. The AndroidKeyStore provider breaks. AuthStore uses
   EncryptedSharedPreferences, so every test that builds AuthStore
   fails with "AndroidKeyStore not found". Verified in isolation:
   with the flag alone, 12/12 tests in AddFoodViewModelTest fail.

Without the flag, the Compose test activity does not resolve. Both
needs are global build flags, so they cannot coexist in this
project. Per-class @Config cannot fix an environment-level provider
issue.

## Decision

Use on-device instrumented tests (androidTest,
connectedDebugAndroidTest) for UI rendering instead. A real device
has a real KeyStore and a single Koin start. Recorded 2026-12-26
after three attempts on the JVM path; all experiments reverted, no
production code changed.

## On-device tests and real app data

androidTest runs against the real app process and data. Tests that
build AuthStore must save the existing auth values in setUp and
restore them in tearDown (putString(key, null) removes the key).
Never call authStore.clear() without a save/restore pair: on a
signed-in install it erases real credentials, and invite codes are
single-use (round-8 BUG_0001, found 2026-12-26). Also note that
connectedDebugAndroidTest uninstalls the app after the run.
