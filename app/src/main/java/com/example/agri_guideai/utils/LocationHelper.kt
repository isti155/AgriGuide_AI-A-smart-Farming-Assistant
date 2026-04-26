package com.example.agri_guideai.utils

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Simple coroutine wrapper around FusedLocationProviderClient.getCurrentLocation().
 * Returns a Location or throws an Exception.
 */
@SuppressLint("MissingPermission") // caller must request permission
suspend fun getCurrentLocationSuspend(context: Context, priority: Int = com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY): Location =
    suspendCancellableCoroutine { cont ->
        try {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val cts = CancellationTokenSource()

            val task = client.getCurrentLocation(priority, cts.token)
            task.addOnSuccessListener { loc ->
                if (loc != null) cont.resume(loc)
                else {
                    // fallback to last location
                    client.lastLocation.addOnSuccessListener { last ->
                        if (last != null) cont.resume(last)
                        else cont.resumeWithException(Exception("Location unavailable"))
                    }.addOnFailureListener { e ->
                        cont.resumeWithException(e)
                    }
                }
            }.addOnFailureListener { e ->
                cont.resumeWithException(e)
            }

            cont.invokeOnCancellation {
                try { cts.cancel() } catch (_: Exception) { }
            }
        } catch (e: Exception) {
            cont.resumeWithException(e)
        }
    }
