package com.nexusai.app.engine.device

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import java.io.File

/*
 * Android implementations of the device readers. Each reader catches its own errors and returns
 * null when a value is not available. No reader asks for a permission.
 */

class AndroidMemoryReader(context: Context) : MemoryReader {
    private val appContext = context.applicationContext

    override fun read(): MemorySnapshot? = runCatching {
        val manager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return@runCatching null
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        val total = info.totalMem.takeIf { it > 0L }
        val available = info.availMem.takeIf { it >= 0L }
        val lowRam = runCatching { manager.isLowRamDevice }.getOrNull()
        if (total == null && available == null) null else MemorySnapshot(total, available, lowRam)
    }.getOrNull()
}

class AndroidCpuReader : CpuReader {
    override fun read(): CpuSnapshot? = runCatching {
        val abis = runCatching { Build.SUPPORTED_ABIS?.toList().orEmpty() }.getOrDefault(emptyList())
        val cores = runCatching { Runtime.getRuntime().availableProcessors() }.getOrNull()?.takeIf { it > 0 }
        val frequencies = readMaxFrequenciesKHz()
        if (abis.isEmpty() && cores == null) return@runCatching null
        CpuSnapshot(
            abi = abis.firstOrNull(),
            supportedAbis = abis,
            coreCount = cores,
            bigCoreCount = DeviceValues.bigCoreCount(frequencies),
            maxFrequencyKHz = frequencies.maxOrNull(),
        )
    }.getOrNull()

    private fun readMaxFrequenciesKHz(): List<Long> = runCatching {
        val cpuDir = File("/sys/devices/system/cpu")
        val dirs = cpuDir.listFiles { file -> file.name.matches(Regex("cpu[0-9]+")) }
            ?: return@runCatching emptyList()
        dirs.sortedBy { it.name.removePrefix("cpu").toIntOrNull() ?: 0 }.mapNotNull { dir ->
            val file = File(dir, "cpufreq/cpuinfo_max_freq")
            runCatching {
                if (file.isFile && file.canRead()) file.readText().trim().toLongOrNull() else null
            }.getOrNull()
        }
    }.getOrDefault(emptyList())
}

class AndroidGpuReader(context: Context) : GpuReader {
    private val appContext = context.applicationContext

    override fun read(): GpuSnapshot? = runCatching {
        val gl = runCatching {
            val manager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val packed = manager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
            DeviceValues.openGlEsVersion(packed)
        }.getOrNull()
        val vulkan = runCatching {
            appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
        }.getOrNull()
        if (gl == null && vulkan == null) null else GpuSnapshot(gl, vulkan)
    }.getOrNull()
}

class AndroidStorageReader(context: Context) : StorageReader {
    private val appContext = context.applicationContext

    override fun read(): StorageSnapshot? = runCatching {
        val stats = StatFs(appContext.filesDir.absolutePath)
        val total = stats.totalBytes.takeIf { it > 0L }
        val available = stats.availableBytes.takeIf { it >= 0L }
        if (total == null && available == null) null else StorageSnapshot(total, available)
    }.getOrNull()
}

class AndroidOsReader : OsReader {
    override fun read(): OsSnapshot? = runCatching {
        OsSnapshot(
            sdkInt = Build.VERSION.SDK_INT,
            release = Build.VERSION.RELEASE,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
        )
    }.getOrNull()
}

class AndroidBatteryReader(context: Context) : BatteryReader {
    private val appContext = context.applicationContext

    override fun read(): BatterySnapshot? = runCatching {
        val manager = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val sticky = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val level = DeviceValues.validPercent(
            runCatching { manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }.getOrNull()
        ) ?: DeviceValues.batteryPercent(
            sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
            sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
        )

        val chargingFromSticky = sticky?.let { intent ->
            when (intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
                BatteryManager.BATTERY_STATUS_CHARGING,
                BatteryManager.BATTERY_STATUS_FULL,
                -> true
                BatteryManager.BATTERY_STATUS_DISCHARGING,
                BatteryManager.BATTERY_STATUS_NOT_CHARGING,
                -> false
                else -> null
            }
        }
        val charging = chargingFromSticky ?: runCatching { manager?.isCharging }.getOrNull()

        val temperature = if (sticky?.hasExtra(BatteryManager.EXTRA_TEMPERATURE) == true) {
            DeviceValues.batteryTemperature(
                sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
            )
        } else {
            null
        }

        if (level == null && charging == null && temperature == null) {
            null
        } else {
            BatterySnapshot(level, charging, temperature)
        }
    }.getOrNull()
}

class AndroidThermalReader(context: Context) : ThermalReader {
    private val appContext = context.applicationContext

    override fun read(): ThermalStatus? = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@runCatching null
        val manager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return@runCatching null
        DeviceValues.thermalStatus(manager.currentThermalStatus)
    }.getOrNull()
}

/** Android reader set used by [com.nexusai.app.di.AppContainer]. */
class AndroidDeviceReaders(context: Context) : DeviceReaders {
    private val appContext = context.applicationContext
    override val memory: MemoryReader = AndroidMemoryReader(appContext)
    override val cpu: CpuReader = AndroidCpuReader()
    override val gpu: GpuReader = AndroidGpuReader(appContext)
    override val storage: StorageReader = AndroidStorageReader(appContext)
    override val os: OsReader = AndroidOsReader()
    override val battery: BatteryReader = AndroidBatteryReader(appContext)
    override val thermal: ThermalReader = AndroidThermalReader(appContext)
}
