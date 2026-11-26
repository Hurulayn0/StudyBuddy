# StudyBuddy

StudyBuddy is a Kotlin Android app for teacher announcements, student tasks, study sessions and reminders.


## Free Spark setup (current)

Use Start-FreeSender.cmd on the trusted computer and keep its console open and online. The local sender processes teacher queues every 60 seconds using the existing Firebase CLI login. No billing account or deployed Cloud Function is required. Offline queues resume on restart. Free Firestore quotas apply. See FREE_SETUP_TR.md for setup, limits and evidence.

The approved live Firestore rules/index deployment succeeded; billing remains disabled and the index is READY. An authenticated temporary teacher queued real announcements, the local worker sent actual FCM messages, device registration succeeded, and tapping the system notification opened the live inbox record. Foreground, background, closed-process and duplicate delivery checks passed. Test accounts/documents were removed. Evidence: verification/free-live-transport.json. Teacher writes in this test use authenticated REST, not mobile UI clicks.
## Setup

Open this directory in Android Studio. Use the bundled JDK, the checked-in Gradle wrapper, Android SDK 36 and an Android 8.0 or later device. Obtain the Android client configuration for package `com.studybuddy.app` in Firebase project `studybuddy-78253` and place it at `app/google-services.json`.

Enable Email/Password under Firebase Authentication. Create separate test accounts in the console. In Firestore create `users/{uid}` with string role `teacher` or `student`. For a teacher's roster, create `users/{teacherUid}/students/{studentUid}` and the matching `users/{studentUid}/teachers/{teacherUid}` document. Remove both documents when removing a student from the roster. Keep credentials outside the repository.

Teachers can add an existing student by UID in **Home → Manage lessons**, then use **Assign students** on each lesson. The teacher roster supplies the candidates. Per-lesson assignments control access. **New assignment** and **New exam** accept recipients from that lesson. Students see authorized records in **Tasks**.

Existing roster, lesson and coursework documents keep their paths and IDs. Review the actual roster for each existing lesson and save it using **Assign students**. A lesson without a saved list is private to its teacher until someone is assigned. Existing coursework becomes visible again when the student belongs to both its original recipient list and the current lesson. The announcement composer can optionally link a lesson, assignment or exam.

## Build and test

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
.\gradlew.bat installDebug connectedDebugAndroidTest
npm.cmd ci --prefix functions
firebase.cmd emulators:exec --only firestore --project demo-studybuddy "node tests/announcement-emulator-test.cjs"
```

For an isolated Android emulator run, start `firebase.cmd emulators:start --only auth,firestore,functions --project demo-studybuddy` and build with `-PstudybuddyFirebaseEmulators=true`. This debug build connects to the host at `10.0.2.2`. Create local Auth users and matching role documents to verify each role. The Functions emulator can populate the inbox, while live device delivery requires a regular Firebase build and the running free local sender (or an optional deployed function).

For unattended emulator startup, set `ANNOUNCEMENT_REGION=us-central1` in `functions/.env.local` so the CLI can resolve the function region without a prompt.

The local Firestore test substitutes FCM. Device tests need an authorized device. For an actual delivery test enable notifications on the student device, save a teacher draft, open Notifications and send it. Inspect the student inbox, notification panel and teacher result separately.

## Optional paid Cloud Functions deployment (not used by the free setup)

Review `firestore.rules` and merge any existing production indexes into `firestore.indexes.json` before publishing. Enable FCM HTTP v1. The function runtime identity needs Firestore document access and FCM send permission. Deploying Functions requires Blaze and project-owner approval. After approval, run `firebase.cmd deploy --only "firestore:rules,firestore:indexes,functions:deliverAnnouncement" --project studybuddy-78253` from this directory. Choose the configured region for the Firestore trigger. No service account key belongs in the APK.

## Presentation

Under student Notifications, open Presentation demos for Basic, Big picture, Direct reply, Custom layout, Progress, Media style and Call style. Expand the notification in the system shade. Call style requires Android 12+ and Android may reject posting without an eligible call session. Media and call demos illustrate Android layouts without placing a call or playing audio. Reply posts a local confirmation. Use assignment reminders for grouped notifications, InboxStyle, completion and snooze. Start a study session for the ongoing foreground service notification. Use a teacher announcement for the actual FCM scenario.

## Limits

FCM acceptance is recorded independently of handset display. Sound and heads-up presentation depend on device settings. Inexact alarms may be delayed. New school lessons are stored under the teacher in Firestore and synchronized to assigned students for local alarms. Legacy school lessons and personal tasks remain on the device. Check the delivery report before claiming end-to-end functionality.

See [FinalVerificationReport.md](FinalVerificationReport.md) for observed results and device evidence.

## Reproducible device verification

Use a disposable Android emulator for these tests. The normal instrumentation run skips the opt-in ten-minute snooze, two-phase reboot checks and Firebase-only workflows. A skipped test is not a passed scenario.

```powershell
# Actual ten-minute wait; the test explicitly grants exact-alarm access on the test device.
.\gradlew.bat connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.realSnooze=true

# Isolated Firebase device fixtures (requires local Auth and Firestore emulators).
$env:FIRESTORE_EMULATOR_HOST = "127.0.0.1:8080"
$env:FIREBASE_AUTH_EMULATOR_HOST = "127.0.0.1:9099"
node tests/seed-device-emulator.cjs
.\gradlew.bat assembleDebug assembleDebugAndroidTest -PstudybuddyFirebaseEmulators=true
```

`EmulatorWorkflowTest` is opt-in (`-e deviceWorkflow true`) and uses only the local `demo-studybuddy` accounts created by the seed script. Its fake password is a local fixture, not a production credential. Run the workflow before the opt-in `AnnouncementNavigationTest` with the matching local inbox ID and expected text. `DeviceRegistrationSignOutTest` checks an offline timeout followed by reconnection. `ReminderRecoveryTest` has explicit `recoveryPhase=prepare` and `recoveryPhase=verify` stages for an actual emulator reboot between runs. The prepare stage must be followed by verification to restore the original task data. Never run these fixture tests against a personal device or a live Firebase project.
The opt-in `CourseManagementTest` (`-e courseManagement true`) checks lesson create/edit/delete and remove/reassign without deleting the existing fixture course. Critical reminder metadata is persisted synchronously, and saved reminders are restored at application startup as well as from system broadcasts. On the tested API 34 emulator the boot broadcast was delayed; wait for actual active Android alarm records before judging reboot restoration. The current verification report separates real FCM delivery, mock FCM acceptance, PendingIntent navigation and physical shade tapping.
## Earlier transport-only verification (historical, superseded)

Real Google FCM transport passed foreground, background, duplicate and closed-process delivery on a disposable emulator. The teacher-triggered Cloud Function flow remains unverified: billing is disabled and the function is not deployed. Existing live Firestore rules deny child collections, so automatic device registration and inbox record loading fail. See FirebaseDeploymentReview.md for the prepared scope; explicit owner approval is required before Blaze or live deployment.

Backend dependencies now audit with zero vulnerabilities on Node 22. Android 17 targeted tests passed six cases, but full batches were killed by Android lowmemorykiller under emulator memory pressure (including a temporary 3 GB retry); they are not passing runs. See FinalVerificationReport.md and verification/completion-* for evidence.

`tests/firebase-readiness.cjs` performs read-only checks with the existing Firebase CLI login. `tests/live-push-transport.cjs` creates isolated temporary users, sends real messages only to its own emulator, and cleans them up. Set `FIREBASE_CLI_ROOT` to the installed firebase-tools package directory. Temporary credentials remain in ignored `verification/private/`; use `--cleanup` after an interrupted run. Never commit that directory.
