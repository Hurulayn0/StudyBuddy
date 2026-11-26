package com.studybuddy.app.school

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.studybuddy.app.notifications.userDocument

@Composable
internal fun LessonSync(uid: String, isTeacher: Boolean) {
    val context = LocalContext.current.applicationContext
    DisposableEffect(uid, isTeacher) {
        val subscriptions = mutableMapOf<String, ListenerRegistration>()
        var active = true
        fun observe(teacher: String) {
            val lessonsQuery = userDocument(teacher).collection("lessons")
            val query = if (isTeacher) lessonsQuery else lessonsQuery.whereArrayContains("students", uid)
            subscriptions[teacher] = query.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (!active || teacher !in subscriptions) return@addSnapshotListener
                if (error?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    SchoolSchedule.sync(context, uid, teacher, emptyList())
                }
                if (snapshot == null || snapshot.metadata.isFromCache) return@addSnapshotListener
                val lessons = snapshot.documents.mapNotNull { doc ->
                    SchoolLesson(0, doc.getString("name") ?: return@mapNotNull null,
                        doc.getString("teacher").orEmpty(), doc.getString("room").orEmpty(),
                        doc.getLong("start") ?: return@mapNotNull null, doc.getLong("end") ?: return@mapNotNull null,
                        cloudId = "$teacher/${doc.id}", owner = uid, scopeVerified = true)
                }
                SchoolSchedule.sync(context, uid, teacher, lessons)
            }
        }
        val roster = if (isTeacher) {
            observe(uid)
            null
        } else userDocument(uid).collection("teachers").addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, _ ->
            if (!active || snapshot == null || snapshot.metadata.isFromCache) return@addSnapshotListener
            val teachers = snapshot.documents.map { it.id }.toSet()
            val cached = SchoolSchedule.load(context).filter { it.owner == uid }.map { it.cloudId.substringBefore('/') }
            for (removed in (subscriptions.keys + cached) - teachers) {
                subscriptions.remove(removed)?.remove()
                SchoolSchedule.sync(context, uid, removed, emptyList())
            }
            for (added in teachers - subscriptions.keys) observe(added)
        }
        onDispose {
            active = false
            roster?.remove()
            subscriptions.values.forEach { it.remove() }
        }
    }
}
