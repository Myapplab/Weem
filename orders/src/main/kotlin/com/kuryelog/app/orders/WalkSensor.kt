package com.kuryelog.app.orders

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import com.kuryelog.logic.orders.OrderFlow

/**
 * S48-5: yürüyüşle varış için adım sensörü (`TYPE_STEP_DETECTOR`, Play Services yok). Yalnız hedefe ≤ 50 m kalınca ([OrderFlow.walkArmed]) kayıtlı
 * (pil); olay saati duvar saatine çevrilip [OrderFlow.steps]'e gider (toplu teslim edilse de başlangıç anı doğru). İzin ya da sensör yoksa sessizce
 * kapalı kalır (eski varış kuralları sürer).
 */
internal class WalkSensor(private val ctx: Context, private val flow: OrderFlow) : SensorEventListener {
    private val sensors = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var registered = false

    /** [armed] true iken dinler, false olunca bırakır; her saniyelik döngüden çağrılır. */
    @Synchronized fun sync(armed: Boolean) {
        if (armed == registered) return
        if (!armed) { sensors?.unregisterListener(this); registered = false; return }
        if (Build.VERSION.SDK_INT >= 29 && ctx.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) return
        val s = sensors?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) ?: return
        registered = sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL, REPORT_LATENCY_US)
    }

    override fun onSensorChanged(e: SensorEvent) {
        // Olay saati elapsedRealtimeNanos tabanında: duvar saatine bugünkü farkla çevrilir.
        val age = (SystemClock.elapsedRealtimeNanos() - e.timestamp).coerceAtLeast(0) / 1_000_000L
        flow.steps(System.currentTimeMillis() - age)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private companion object { const val REPORT_LATENCY_US = 2_000_000 }
}
