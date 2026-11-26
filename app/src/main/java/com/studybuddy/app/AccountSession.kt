package com.studybuddy.app

import com.studybuddy.app.notifications.FirebaseConnection

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges

internal enum class AccountRole { STUDENT, TEACHER }

internal data class AccountSession(
    val user: FirebaseUser? = null,
    val role: AccountRole? = null,
    val message: String = ""
)

@Composable
internal fun rememberAccountSession(auth: FirebaseAuth?): AccountSession {
    val session = remember(auth) { mutableStateOf(AccountSession()) }
    DisposableEffect(auth) {
        var roleListener: ListenerRegistration? = null
        var generation = 0
        val listener = FirebaseAuth.AuthStateListener { source ->
            val request = ++generation
            roleListener?.remove()
            val user = source.currentUser
            session.value = AccountSession(user, message = "Verifying account role…")
            roleListener = user?.let {
                FirebaseConnection.firestore().collection("users").document(it.uid)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                        if (request != generation || source.currentUser?.uid != user.uid) {
                            return@addSnapshotListener
                        }
                        val role = if (snapshot?.metadata?.isFromCache == false &&
                            !snapshot.metadata.hasPendingWrites()
                        ) {
                            when (snapshot.get("role")) {
                                "student" -> AccountRole.STUDENT
                                "teacher" -> AccountRole.TEACHER
                                else -> null
                            }
                        } else null
                        val message = when {
                            error != null -> "Couldn't verify the account role."
                            snapshot?.metadata?.isFromCache != false -> "Connect to the internet to verify your account role."
                            role == null -> "Your account has no valid role."
                            else -> ""
                        }
                        session.value = AccountSession(user, role, message)
                    }
            }
        }
        auth?.addAuthStateListener(listener)
        onDispose {
            generation++
            auth?.removeAuthStateListener(listener)
            roleListener?.remove()
        }
    }
    return session.value
}
