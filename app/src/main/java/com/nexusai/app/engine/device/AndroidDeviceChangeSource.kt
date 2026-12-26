package com.nexusai.app.engine.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Event-driven change source: a battery broadcast receiver plus a thermal status listener on
 * Android 10 and newer. Nothing is registered until a collector starts, and both registrations
 * are removed when the collector stops.
 */
class AndroidDeviceChangeSource(context: Context) : DeviceChangeSource {
    private val appContext = context.applicationContext

    override fun changes(): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                trySend(Unit)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        val receiverRegistered = runCatching {
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.isSuccess

        var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
        var thermalManager: PowerManager? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val manager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                if (manager != null) {
                    val listener = PowerManager.OnThermalStatusChangedListener { trySend(Unit) }
                    manager.addThermalStatusListener(appContext.mainExecutor, listener)
                    thermalManager = manager
                    thermalListener = listener
                }
            }
        }

        awaitClose {
            if (receiverRegistered) runCatching { appContext.unregisterReceiver(receiver) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val manager = thermalManager
                val listener = thermalListener
                if (manager != null && listener != null) {
                    runCatching { manager.removeThermalStatusListener(listener) }
                }
            }
        }
    }
}
