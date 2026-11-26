# StudyBuddy

StudyBuddy is a Kotlin Android app for teacher announcements, student tasks, study sessions and reminders.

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

For an isolated Android emulator run, start `firebase.cmd emulators:start --only auth,firestore,functions --project demo-studybuddy` and build with `-PstudybuddyFirebaseEmulators=true`. This debug build connects to the host at `10.0.2.2`. Create local Auth users and matching role documents to verify each role. The Functions emulator can populate the inbox, while live device delivery requires a regular Firebase build and the deployed function.

For unattended emulator startup, set `ANNOUNCEMENT_REGION=us-central1` in `functions/.env.local` so the CLI can resolve the function region without a prompt.

The local Firestore test substitutes FCM. Device tests need an authorized device. For an actual delivery test enable notifications on the student device, save a teacher draft, open Notifications and send it. Inspect the student inbox, notification panel and teacher result separately.

## Firebase deployment

Review `firestore.rules` and merge any existing production indexes into `firestore.indexes.json` before publishing. Enable FCM HTTP v1. The function runtime identity needs Firestore document access and FCM send permission. Deploying Functions requires Blaze and project-owner approval. After approval, run `firebase.cmd deploy --only "firestore:rules,firestore:indexes,functions:deliverAnnouncement" --project studybuddy-78253` from this directory. Choose the configured region for the Firestore trigger. No service account key belongs in the APK.

## Presentation

Under student Notifications, open Presentation demos for Basic, Big picture, Direct reply, Custom layout, Progress, Media style and Call style. Expand the notification in the system shade. Call style requires Android 12+ and Android may reject posting without an eligible call session. Media and call demos illustrate Android layouts without placing a call or playing audio. Reply posts a local confirmation. Use assignment reminders for grouped notifications, InboxStyle, completion and snooze. Start a study session for the ongoing foreground service notification. Use a teacher announcement for the actual FCM scenario.

## Limits

FCM acceptance is recorded independently of handset display. Sound and heads-up presentation depend on device settings. Inexact alarms may be delayed. New school lessons are stored under the teacher in Firestore and synchronized to assigned students for local alarms. Legacy school lessons and personal tasks remain on the device. Check the delivery report before claiming end-to-end functionality.

See [FinalVerificationReport.md](FinalVerificationReport.md) for observed results and device evidence.
