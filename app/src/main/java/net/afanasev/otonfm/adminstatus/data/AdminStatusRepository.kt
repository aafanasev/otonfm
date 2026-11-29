package net.afanasev.otonfm.adminstatus.data

import com.google.firebase.Firebase
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import net.afanasev.otonfm.common.log.Logger

private const val COLLECTION = "admin_status"
private const val DOCUMENT = "current"

class AdminStatusRepository {

    private val docRef = Firebase.firestore.collection(COLLECTION).document(DOCUMENT)

    /**
     * Emits null when the document is missing, the listener fails, or a field has the wrong
     * type. `toObject()` throws then, and from a snapshot listener that would crash the app, so
     * a bad document hides the status instead, and is reported once per listener.
     */
    fun observe(): Flow<AdminStatusModel?> = callbackFlow {
        var reportedBadDoc = false
        val registration = docRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Logger.logAdminStatusError(error.code.name, error)
                trySend(null)
                return@addSnapshotListener
            }

            val model = try {
                snapshot?.toObject(AdminStatusModel::class.java)
            } catch (e: RuntimeException) {
                if (!reportedBadDoc) {
                    reportedBadDoc = true
                    Logger.logAdminStatusError("PARSE", e)
                }
                null
            }
            trySend(model)
        }

        awaitClose { registration.remove() }
    }
}
