package com.studybuddy.app

import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Source
import com.studybuddy.app.notifications.FirebaseConnection
import com.studybuddy.app.notifications.saveAnnouncementSubmission
import com.studybuddy.app.notifications.userDocument
import java.util.Date
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class AnnouncementSubmissionTest {
    @Test fun assignmentCreationRetryReuseAndRejectionPreserveActualCoursework() {
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS)
        val auth=FirebaseConnection.auth()
        Tasks.await(auth.signInWithEmailAndPassword("teacher-device@example.test","DeviceTest123!"),20,TimeUnit.SECONDS)
        val teacher=userDocument("device_teacher")
        val id=teacher.collection("announcements").document().id
        val title="Atomic assignment $id"
        val due=Date(System.currentTimeMillis()+86400000)
        fun send(key:String,targets:List<String>,kind:String?,record:String?,image:String?=null)=Tasks.await(
            saveAnnouncementSubmission("device_teacher",key,title,"Details","assignment",targets,kind,record,due,true,null,image),20,TimeUnit.SECONDS)
        val reuse=teacher.collection("announcements").document().id
        val denied=teacher.collection("announcements").document().id
        val invalid=teacher.collection("announcements").document().id
        try {
            send(id,listOf("device_student"),"lesson","device_course")
            send(id,listOf("device_student"),"lesson","device_course")
            try {
                Tasks.await(saveAnnouncementSubmission("device_teacher",id,title,"Details","assignment",listOf("device_student"),
                    "lesson","device_course",Date(due.time+60000),true,null,null),20,TimeUnit.SECONDS)
                fail("A changed due date must not be silently accepted as a successful retry")
            } catch (_:java.util.concurrent.ExecutionException) { }
            val work=Tasks.await(teacher.collection("coursework").document(id).get(Source.SERVER),15,TimeUnit.SECONDS)
            assertEquals("device_course",work.getString("lessonId"))
            assertEquals(due,work.getDate("due"))
            assertEquals(listOf("device_student"),work.get("students"))
            assertEquals("assigned",work.getString("completionStatus"))
            send(reuse,listOf("device_student"),"coursework",id)
            assertEquals(id,Tasks.await(teacher.collection("announcements").document(reuse).get(Source.SERVER),15,TimeUnit.SECONDS).getString("linkId"))
            val same=Tasks.await(teacher.collection("coursework").whereEqualTo("title",title).get(Source.SERVER),15,TimeUnit.SECONDS)
            assertEquals(1,same.size())
            try { send(denied,listOf("device_second_student"),"coursework",id);fail("Unassigned recipient accepted") } catch(_:java.util.concurrent.ExecutionException) {}
            try { send(invalid,listOf("device_student"),null,null,"invalid-jpeg");fail("Invalid attachment accepted") } catch(_:java.util.concurrent.ExecutionException) {}
            assertFalse(Tasks.await(teacher.collection("announcements").document(denied).get(Source.SERVER),15,TimeUnit.SECONDS).exists())
            assertFalse(Tasks.await(teacher.collection("announcements").document(invalid).get(Source.SERVER),15,TimeUnit.SECONDS).exists())
            assertEquals(due,Tasks.await(teacher.collection("coursework").document(id).get(Source.SERVER),15,TimeUnit.SECONDS).getDate("due"))
        } finally {
            // Only this test's randomly allocated teacher-owned records.
            Tasks.await(teacher.collection("coursework").document(id).delete(),15,TimeUnit.SECONDS)
            // Announcement history is intentionally immutable in client rules; local emulator is disposable.
        }
        println("PASS: linked assignment, idempotent retry, existing coursework reuse, due preservation and selected-recipient/image rejection")
    }
}
