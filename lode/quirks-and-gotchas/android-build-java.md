# Android builds fail on system Java 25

Component: android (Gradle build). Found 2026-12-26 while verifying
commit a318168 (swipe-to-delete fix).

## Symptom

`./gradlew <any task>` fails in about 2 seconds, before any task runs:

```
FAILURE: Build failed with an exception.

* What went wrong:
25.0.5.1
```

## Cause

The system default `java` is OpenJDK 25.0.5.1 (Red Hat build
25.0.5.1.2-1). The Gradle 8.12 wrapper compiles the build scripts with
an embedded Kotlin compiler whose `JavaVersion.parse` cannot parse the
four-component version string "25.0.5.1". It throws
`IllegalArgumentException: 25.0.5.1` from
`org.jetbrains.kotlin.com.intellij.util.lang.JavaVersion.parse`.
Gradle 8.12 also does not support running on Java 25 at all (newest
supported runtime: Java 23).

## Fix

Run Gradle with JDK 21:

```
JAVA_HOME=/home/khazakar/opt/jdk-21.0.13+9 ./gradlew :app:assembleDebug
```

`~/.local/opt/jdk-21` is a second JDK 21 install. AGP 8.7.3 requires
JDK 17 or newer, so JDK 21 satisfies both Gradle 8.12 and AGP.

## Notes

- Only Java 25/26/27 exist system-wide in `/usr/lib/jvm`; there is no
  system JDK 17 or 21. The working JDK 21 lives in the user home.
- Do not fix this by upgrading the Gradle wrapper without a recorded
  decision: AGP 8.7.3 compatibility with newer Gradle versions is
  unverified in this repo.
