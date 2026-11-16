package com.example.cityexplorerchallenge.data

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await

/** CRUD for users/{uid}/savedPlaces in Cloud Firestore. */
class SavedPlaceRepository(private val uid: String) {
    // [FIRESTORE] Colecția utilizatorului: users/{uid}/savedPlaces
    private val collection = FirebaseFirestore.getInstance()
        .userDoc(uid)
        .collection(Fs.SAVED_PLACES)

    /** Create. Returns the new document id (generated locally, so it works offline too). */
    suspend fun add(place: SavedPlace): String {
        // [CRUD Create] document() fără id → Firestore generează un id nou
        val doc = collection.document()
        doc.set(place.toMap()).awaitWrite()
        return doc.id
    }

    /** Read (live): emits the full list again after every add/edit/delete. */
    fun observeAll(): Flow<List<SavedPlace>> =
        // [CRUD Read] Listă live, cele mai recente primele
        collection.orderBy("updatedAt", Query.Direction.DESCENDING).observe { id, data -> SavedPlace.fromMap(id, data) }

    /** Read (once). */
    suspend fun getAll(): List<SavedPlace> =
        collection.get().await().documents
            .mapNotNull { doc -> doc.data?.let { SavedPlace.fromMap(doc.id, it) } }
            .sortedByDescending { it.updatedAt }

    suspend fun getById(id: String): SavedPlace? {
        // [CRUD Read] Un singur loc, după id (pentru formularul de editare)
        val doc = collection.document(id).get().await()
        return doc.data?.let { SavedPlace.fromMap(doc.id, it) }
    }

    /** Update. */
    suspend fun update(place: SavedPlace) {
        require(place.id.isNotBlank()) { "Cannot update a place without id" }
        // [CRUD Update] Același id → set() suprascrie documentul existent
        collection.document(place.id)
            .set(place.copy(updatedAt = System.currentTimeMillis()).toMap())
            .awaitWrite()
    }

    /** Delete. */
    suspend fun delete(id: String) {
        // [CRUD Delete] Șterge documentul din Firestore
        collection.document(id).delete().awaitWrite()
    }
}
