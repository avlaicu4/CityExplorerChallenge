package com.example.cityexplorerchallenge.sensors

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pedometer based on the hardware TYPE_STEP_COUNTER sensor.
 * The sensor returns the total steps since the last reboot, so the app stores the value
 * when a challenge starts and subtracts it when the challenge is completed.
 * Needs the ACTIVITY_RECOGNITION runtime permission (requested together with location).
 */
class StepCounter(context: Context) {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    // [PAȘI] Senzorul hardware de pași (total de la ultima pornire a telefonului)
    private val stepSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    val isAvailable: Boolean get() = stepSensor != null

    fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.ACTIVITY_RECOGNITION
    ) == PackageManager.PERMISSION_GRANTED

    val canCount: Boolean get() = isAvailable && hasPermission()

    /** Total steps since boot, live. Empty if no sensor or no permission. */
    fun totalSteps(): Flow<Long> {
        val sensor = stepSensor
        if (sensor == null || !hasPermission()) return emptyFlow()
        return callbackFlow {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    // [PAȘI] Valoarea nouă a contorului
                    trySend(event.values[0].toLong())
                }

                override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
            }
            sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            awaitClose { sensorManager.unregisterListener(listener) }
        }
    }

    /** Single reading (the sensor delivers its current value right after registration). */
    suspend fun readOnce(timeoutMillis: Long = 2_000): Long? =
        if (!canCount) null else withTimeoutOrNull(timeoutMillis) { totalSteps().first() }

    companion object {
        /** Steps between two counter readings; null if the phone rebooted in between. */
        fun stepsBetween(start: Long?, now: Long?): Int? =
            if (start == null || now == null || now < start) null else (now - start).toInt()
    }
}
