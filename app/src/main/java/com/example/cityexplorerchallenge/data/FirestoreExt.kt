package com.example.cityexplorerchallenge.data

import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** users/{uid} */
fun FirebaseFirestore.userDoc(uid: String): DocumentReference = collection(Fs.USERS).document(uid)

/**
 * Firestore applies a write to its local cache immediately (the UI and later reads see it at once),
 * but the Task only completes when the server confirms. Offline that can take a long time, so we wait
 * a few seconds: errors such as PERMISSION_DENIED still arrive in that window and are thrown, and if
 * the device is offline the write stays queued and is synced automatically later.
 */
suspend fun Task<Void>.awaitWrite(timeoutMillis: Long = 4_000) {
    // [FIRESTORE] Așteptăm confirmarea serverului maxim 4 s; offline, scrierea rămâne în coadă
    withTimeoutOrNull(timeoutMillis) { await() }
}

/** Real-time listener as a Flow: the UI updates by itself when data changes (on this or another device). */
fun <T> Query.observe(mapper: (id: String, data: Map<String, Any?>) -> T?): Flow<List<T>> = callbackFlow {
    // [FIRESTORE] Snapshot listener: Firestore ne anunță la fiecare modificare (timp real)
    val registration = addSnapshotListener { snapshot, error ->
        if (error != null) {
            close(error)
            return@addSnapshotListener
        }
        val items = snapshot?.documents.orEmpty().mapNotNull { doc ->
            doc.data?.let { mapper(doc.id, it) }
        }
        trySend(items)
    }
    // Oprim ascultarea când ecranul nu mai e vizibil
    awaitClose { registration.remove() }
}
