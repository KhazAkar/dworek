# quirks-and-gotchas

One file per component for the traps that cost a session to learn.

- [android-build-java.md](android-build-java.md) - Gradle 8.12 fails on system Java 25.0.5.1 (version string parse crash); build with JAVA_HOME pointing at JDK 21
- [android-device-testing.md](android-device-testing.md) - wireless debugging pairing (pair port != connect port), auth gate on food save, seeding the Room DB via run-as for UI tests without a server
- [sync-malformed-payload.md](sync-malformed-payload.md) - one undecodable pulled payload holds the sync cursor and blocks all entity types (accepted fail-loud, developer decision 2026-12-26)
- [android-compose-ui-tests.md](android-compose-ui-tests.md) - JVM Compose UI tests need includeAndroidResources, which breaks AuthStore's AndroidKeyStore and starts Koin; use on-device androidTest for UI rendering
