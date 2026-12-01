package net.afanasev.otonfm.auth.data

import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import net.afanasev.otonfm.common.log.Logger

internal const val USERS_COLLECTION = "users"

/** What a user's profile document holds, as seen by [UserRepository.observeUser]. */
sealed interface UserDocument {
    /** The server has no profile for this user yet. */
    data object Missing : UserDocument

    data class Found(val user: UserModel) : UserDocument

    /** The listener failed or the document couldn't be read; the error is logged. */
    data object Failed : UserDocument
}

class UserRepository {

    private val collection = Firebase.firestore.collection(USERS_COLLECTION)

    /**
     * Reports [UserDocument.Missing] only once the server confirms it: offline, the cache may
     * not have the profile yet, and treating that as missing would ask the user to set it up again.
     */
    fun observeUser(uid: String): Flow<UserDocument> = callbackFlow {
        val registration = collection.document(uid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                Logger.logChatError("observe_user", error)
                trySend(UserDocument.Failed)
                return@addSnapshotListener
            }
            if (snapshot == null) return@addSnapshotListener
            if (!snapshot.exists()) {
                if (!snapshot.metadata.isFromCache) trySend(UserDocument.Missing)
                return@addSnapshotListener
            }
            // toObject() throws when a field has an incompatible type.
            val user = try {
                snapshot.toObject(UserModel::class.java)
            } catch (e: RuntimeException) {
                Logger.logChatError("parse_user", e)
                null
            }
            trySend(if (user != null) UserDocument.Found(user) else UserDocument.Failed)
        }
        awaitClose { registration.remove() }
    }

    suspend fun createUser(uid: String, displayName: String, countryFlag: String) {
        val user = UserModel(
            displayName = displayName,
            countryFlag = countryFlag,
            createdAt = Timestamp.now(),
        )
        collection.document(uid).set(user).await()
    }

    suspend fun updateProfile(uid: String, displayName: String, countryFlag: String) {
        collection.document(uid).update("displayName", displayName, "countryFlag", countryFlag).await()
    }
}
