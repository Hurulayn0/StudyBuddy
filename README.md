# StudyBuddy

StudyBuddy is a Kotlin Android app for teacher announcements, student tasks, study sessions and reminders.

## Setup

Open this directory in Android Studio. Use the bundled JDK, the checked-in Gradle wrapper, Android SDK 36 and an Android 8.0 or later device. Obtain the Android client configuration for package `com.studybuddy.app` in Firebase project `studybuddy-78253` and place it at `app/google-services.json`.

Enable Email/Password under Firebase Authentication. Create separate test accounts in the console. In Firestore create `users/{uid}` with string role `teacher` or `student`. For each assignment, create `users/{teacherUid}/students/{studentUid}` and the matching `users/{studentUid}/teachers/{teacherUid}` document. Remove both documents when unassigning a student. Keep credentials outside the repository.

## Build and test

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
.\gradlew.bat installDebug connectedDebugAndroidTest
npm.cmd ci --prefix functions
firebase.cmd emulators:exec --only firestore --project demo-studybuddy "node tests/announcement-emulator-test.cjs"
```

The local Firestore test substitutes FCM. Device tests need an authorized device. For an actual delivery test enable notifications on the student device, save a teacher draft, open Notifications and send it. Inspect the student inbox, notification panel and teacher result separately.

## Firebase deployment

Review firestore.rules against the live rules before publishing. Enable FCM HTTP v1. The function runtime identity needs Firestore document access and FCM send permission. Deploying Functions requires Blaze and project-owner approval. After approval, run `firebase.cmd deploy --only "firestore:rules,functions:deliverAnnouncement" --project studybuddy-78253` from this directory. Choose the appropriate Firestore region. No service account key belongs in the APK.

## Presentation

Under student Notifications, open Presentation demos for Basic, Big picture, Direct reply, Custom layout, Progress, Media style and Call style. Expand the notification in the system shade. Call style requires Android 12+ and Android may reject posting without an eligible call session. Media and call demos illustrate Android layouts without placing a call or playing audio. Reply posts a local confirmation. Use assignment reminders for grouped notifications, InboxStyle, completion and snooze. Start a study session for the ongoing foreground service notification. Use a teacher announcement for the actual FCM scenario.

## Limits

FCM acceptance is recorded independently of handset display. Sound and heads-up presentation depend on device settings. Inexact alarms may be delayed. New school lessons are stored under the teacher in Firestore and synchronized to assigned students for local alarms. Legacy school lessons and personal tasks remain on the device. Check the delivery report before claiming end-to-end functionality.
