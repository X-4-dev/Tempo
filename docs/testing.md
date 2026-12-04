# Testing

[← README](../README.md)

```
./gradlew testDegoogledDebugUnitTest                              # everything
./gradlew testDegoogledDebugUnitTest --tests "*.DesignSystemTest" # one class
./gradlew lintDegoogledDebug
```

The tests run on the JVM; no phone or emulator is needed. Tests of screens use
[Robolectric](https://robolectric.org/) and start the real `MainActivity`. The test tasks use
Java 21, which Gradle downloads if it isn't installed.

## Test helpers

They are in `app/src/test/java/com/cappielloantonio/tempo/testing/`.

| Helper | Use it for |
|---|---|
| `FakePreferences` | Code that reads the app's settings |
| `FakeSubsonic` | Code that sends server requests: the test decides each answer, refusal or failure |
| `FakeNavidrome` | Code that uses Navidrome's own API |
| `FakeDatabase` | Plain JVM tests where no SQL has to run |
| `InMemoryDatabase` | Tests where the SQL matters: the real Room database, in memory |
| `Screens` | Adapters and dialogs |
| `MainScreen` | Fragments and navigation, in the real `MainActivity` |

## Screenshots

[Roborazzi](https://github.com/takahirom/roborazzi) draws screens on the JVM and compares them with
the images in `app/src/test/screenshots`. A normal test run only checks that the screens open.

```
./gradlew testDegoogledDebugUnitTest -Proborazzi.verify=true   # fail if a screen changed
./gradlew testDegoogledDebugUnitTest -Proborazzi.record=true   # save the new images
```

## Memory

The suite runs in two JVMs of 2 GB each. Mockito keeps every inline mock until it is told to clear
them, and a mock that was given a context keeps that test's whole activity. `TestApplication` clears
them after each test.

## Baseline profile

The release build includes a baseline profile, so that Android compiles the start-up code when the
app is installed. The `:baselineprofile` module generates it on a phone or emulator that is logged
in and has a synced library:

```
./gradlew :app:generateDegoogledReleaseBaselineProfile
```
