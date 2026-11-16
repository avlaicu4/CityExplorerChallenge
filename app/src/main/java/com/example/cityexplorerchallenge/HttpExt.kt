package com.example.cityexplorerchallenge

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Same identification for every public web service the app uses (Overpass, Wikipedia). */
internal const val APP_USER_AGENT =
    "CityExplorerChallenge/2.1 (Android student project; +https://github.com/avlaicu4/cityexplorerchallenge)"

/** OkHttp call as a cancellable suspend function: cancelling the coroutine cancels the HTTP request. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            // If nobody waits anymore (another server answered first), free the connection.
            if (continuation.isActive) continuation.resume(response) else response.close()
        }
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }
    })
}
