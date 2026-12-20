package com.example.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2

class HorizonSensorEngine(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    // Prefer fused rotation vector for lower jitter during handheld pans; fall back to accelerometer.
    private val rotationVector = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    private val _rollDegrees = MutableStateFlow(0f)
    val rollDegrees: StateFlow<Float> = _rollDegrees.asStateFlow()

    private var smoothedRoll = 0f

    fun start() {
        val target = rotationVector ?: accelerometer ?: return
        sensorManager.registerListener(this, target, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val rawDegrees = if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            SensorManager.getOrientation(rotationMatrix, orientationAngles)
            Math.toDegrees(orientationAngles[2].toDouble()).toFloat()
        } else {
            val ax = event.values[0]
            val ay = event.values[1]
            Math.toDegrees(atan2(ax.toDouble(), ay.toDouble())).toFloat()
        }
        smoothedRoll = smoothAngle(smoothedRoll, rawDegrees)
        _rollDegrees.value = smoothedRoll
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        internal fun smoothAngle(previous: Float, target: Float, alpha: Float = 0.18f): Float {
            if (target.isNaN() || target.isInfinite()) return previous.coerceIn(-45f, 45f)
            val clampedTarget = target.coerceIn(-45f, 45f)
            val clampedAlpha = alpha.coerceIn(0.01f, 1f)
            return (previous * (1f - clampedAlpha) + clampedTarget * clampedAlpha).coerceIn(-45f, 45f)
        }
    }
}
