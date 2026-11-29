package net.afanasev.otonfm.chat.data

import android.os.SystemClock
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.concurrent.atomic.AtomicBoolean
import net.afanasev.otonfm.auth.data.USERS_COLLECTION
import net.afanasev.otonfm.auth.data.UserModel
import net.afanasev.otonfm.common.log.Logger

private const val COLLECTION = "messages"
private const val MESSAGE_LIMIT = 50L
private const val LOAD_TIMEOUT_MS = 15_000L

class ChatRepository {

    private val collection = Firebase.firestore.collection(COLLECTION)

    /**
     * Also reports how long the messages take to arrive from the server (`chat_load`). Offline,
     * Firestore serves its cache or waits without an error, so a load that takes longer than
     * [LOAD_TIMEOUT_MS] is reported as a `load_timeout` chat error.
     */
    fun observeMessages(): Flow<List<MessageModel>> = callbackFlow {
        val startedAt = SystemClock.elapsedRealtime()
        val loaded = AtomicBoolean(false)
        val reportedBadDocs = mutableSetOf<String>()
        val loadTimeout = launch {
            delay(LOAD_TIMEOUT_MS)
            if (!loaded.get()) Logger.logChatError("load_timeout", null)
        }

        val registration = collection
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .limitToLast(MESSAGE_LIMIT)
            // Includes metadata-only changes, so the server's copy arrives even when it matches
            // the cache, and the load can be timed.
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    loaded.set(true) // reported as an error, not also as a timeout
                    loadTimeout.cancel()
                    Logger.logChatError("observe_messages", error)
                    trySend(emptyList())
                    return@addSnapshotListener
                }

                if (snapshot?.metadata?.isFromCache == false && loaded.compareAndSet(false, true)) {
                    loadTimeout.cancel()
                    Logger.onChatLoad(SystemClock.elapsedRealtime() - startedAt)
                } else if (loaded.get() && snapshot?.documentChanges?.isEmpty() == true) {
                    // Metadata only, e.g. a pending write confirmed: the messages are unchanged,
                    // so skip mapping them all again. Metadata is included only to time the load.
                    return@addSnapshotListener
                }

                val messages = snapshot?.documents?.mapNotNull { doc ->
                    toMessage(doc, reportedBadDocs, "parse_message")
                }?.filter { !it.isHidden } ?: emptyList()

                trySend(messages)
            }

        awaitClose { registration.remove() }
    }

    /**
     * Observes the most recently pinned message, independently of [observeMessages],
     * so it stays available after more than [MESSAGE_LIMIT] newer messages arrive.
     *
     * Requires a Firestore composite index on `messages`: `isPinned` ascending,
     * `createdAt` descending.
     *
     * @return a flow emitting the latest pinned message, or `null` when there is none,
     * when it is hidden, or when the query fails (the error is logged).
     */
    fun observePinnedMessage(): Flow<MessageModel?> = callbackFlow {
        val reportedBadDocs = mutableSetOf<String>()
        val registration = collection
            .whereEqualTo("isPinned", true)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(1)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Logger.logChatError("observe_pinned", error)
                    trySend(null)
                    return@addSnapshotListener
                }

                // isHidden is checked here rather than in the query because older
                // documents may lack the field, and isHidden == false would skip them.
                val pinnedMessage = snapshot?.documents?.firstOrNull()
                    ?.let { doc -> toMessage(doc, reportedBadDocs, "parse_pinned") }
                    ?.takeUnless { it.isHidden }

                trySend(pinnedMessage)
            }

        awaitClose { registration.remove() }
    }

    suspend fun sendMessage(text: String, authorId: String, user: UserModel) {
        val data = hashMapOf(
            "type" to MessageType.USER_MESSAGE.value,
            "text" to text,
            "authorId" to authorId,
            "authorName" to user.displayName,
            "authorFlag" to user.countryFlag,
            "authorIsAdmin" to user.isAdmin,
            "authorIsPremium" to user.isPremium,
            "createdAt" to FieldValue.serverTimestamp(),
        )
        collection.add(data).await()

        // Fire-and-forget: updating lastMessageAt is non-critical to the chat flow,
        // so we intentionally don't await it — a failure here is acceptable.
        Firebase.firestore.collection(USERS_COLLECTION).document(authorId)
            .update("lastMessageAt", Timestamp.now())
    }
}

/**
 * Maps [doc], or returns null when a field has the wrong type: `toObject()` throws then, and
 * from a snapshot listener that would crash the app. A bad document is reported as a [kind]
 * chat error once per listener, by tracking ids in [reported], not on every snapshot.
 */
private fun toMessage(doc: DocumentSnapshot, reported: MutableSet<String>, kind: String): MessageModel? =
    try {
        doc.toObject(MessageModel::class.java)?.copy(id = doc.id)
    } catch (e: RuntimeException) {
        if (reported.add(doc.id)) Logger.logChatError(kind, e)
        null
    }
