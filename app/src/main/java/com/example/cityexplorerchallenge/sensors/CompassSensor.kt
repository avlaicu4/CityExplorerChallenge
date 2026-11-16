package com.example.cityexplorerchallenge.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.example.cityexplorerchallenge.normalizeDegrees
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class CompassReading(
    /** Direction the top of the phone points to, degrees from magnetic North (0..360). */
    val azimuthDegrees: Float,
    /** True when the magnetometer reports low accuracy (user should wave the phone in an 8). */
    val needsCalibration: Boolean
)

/**
 * Compass built from motion sensors.
 * Preferred: TYPE_ROTATION_VECTOR (sensor fusion, stable).
 * Fallback: TYPE_ACCELEROMETER + TYPE_MAGNETIC_FIELD combined with SensorManager.getRotationMatrix.
 * A low-pass filter smooths the needle so it does not jitter.
 */
class CompassSensor(context: Context) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationVector: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    val isAvailable: Boolean
        get() = rotationVector != null || (accelerometer != null && magnetometer != null)

    fun readings(): Flow<CompassReading> = callbackFlow {
        val rotationMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        val gravity = FloatArray(3)
        val geomagnetic = FloatArray(3)
        var hasGravity = false
        var hasGeomagnetic = false
        var smoothed: Float? = null
        var needsCalibration = false

        fun emitFromMatrix() {
            // [BUSOLĂ] Azimut = direcția în care e îndreptat telefonul
            SensorManager.getOrientation(rotationMatrix, orientation)
            val azimuth = normalizeDegrees(Math.toDegrees(orientation[0].toDouble())).toFloat()
            smoothed = smoothAngle(smoothed, azimuth)
            trySend(CompassReading(smoothed!!, needsCalibration))
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        // [BUSOLĂ] Senzorul rotation vector → matrice de rotație
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                        emitFromMatrix()
                    }
                    Sensor.TYPE_ACCELEROMETER -> {
                        lowPass(event.values, gravity)
                        hasGravity = true
                    }
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        lowPass(event.values, geomagnetic)
                        hasGeomagnetic = true
                    }
                }
                if (rotationVector == null && hasGravity && hasGeomagnetic &&
                    SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)
                ) {
                    emitFromMatrix()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
                if (sensor.type == Sensor.TYPE_MAGNETIC_FIELD || sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    needsCalibration = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW
                }
            }
        }

        if (rotationVector != null) {
            // [BUSOLĂ] Pornim senzorul; awaitClose îl oprește
            sensorManager.registerListener(listener, rotationVector, SensorManager.SENSOR_DELAY_UI)
            // Also listen to the magnetometer, only to know if calibration is needed.
            magnetometer?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
        } else if (accelerometer != null && magnetometer != null) {
            sensorManager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
            sensorManager.registerListener(listener, magnetometer, SensorManager.SENSOR_DELAY_UI)
        } else {
            close()
        }

        awaitClose { sensorManager.unregisterListener(listener) }
    }

    private fun lowPass(input: FloatArray, output: FloatArray) {
        for (i in input.indices.take(3)) {
            output[i] = output[i] + LOW_PASS_ALPHA * (input[i] - output[i])
        }
    }

    companion object {
        private const val LOW_PASS_ALPHA = 0.15f
        private const val ANGLE_SMOOTHING = 0.2f

        /** Smooths an angle while handling the 359° -> 0° wrap-around. */
        fun smoothAngle(previous: Float?, current: Float): Float {
            if (previous == null) return current
            var delta = current - previous
            if (delta > 180f) delta -= 360f
            if (delta < -180f) delta += 360f
            return normalizeDegrees((previous + ANGLE_SMOOTHING * delta).toDouble()).toFloat()
        }

        /**
         * Rotation for the on-screen arrow: where the target is, relative to where the phone points.
         * 0 = straight ahead, 90 = to the right.
         */
        fun arrowRotation(bearingToTarget: Double, deviceAzimuth: Float): Float =
            normalizeDegrees(bearingToTarget - deviceAzimuth).toFloat()
    }
}
