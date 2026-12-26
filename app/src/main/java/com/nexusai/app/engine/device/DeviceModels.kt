package com.nexusai.app.engine.device

/** Sections of a device profile. A section is in [DeviceProfile.missingSections] when it has no data. */
enum class DeviceSection {
    MEMORY,
    CPU,
    GPU,
    STORAGE,
    OS,
    BATTERY,
    THERMAL,
}

/** Android PowerManager thermal status, mapped to a device-independent name. */
enum class ThermalStatus(val platformValue: Int?) {
    NONE(0),
    LIGHT(1),
    MODERATE(2),
    SEVERE(3),
    CRITICAL(4),
    EMERGENCY(5),
    SHUTDOWN(6),
    UNKNOWN(null);

    companion object {
        fun fromPlatform(value: Int?): ThermalStatus =
            entries.firstOrNull { it.platformValue != null && it.platformValue == value } ?: UNKNOWN
    }
}

data class MemorySnapshot(
    val totalBytes: Long? = null,
    val availableBytes: Long? = null,
    val lowRamDevice: Boolean? = null,
) {
    /** Bytes in use, or null when total or available memory is unknown. */
    val usedBytes: Long?
        get() {
            val total = totalBytes ?: return null
            val available = availableBytes ?: return null
            return (total - available).coerceAtLeast(0L)
        }
}

data class CpuSnapshot(
    val abi: String? = null,
    val supportedAbis: List<String> = emptyList(),
    val coreCount: Int? = null,
    /** Cores whose top frequency is in the highest cluster, when cpufreq files are readable. */
    val bigCoreCount: Int? = null,
    val maxFrequencyKHz: Long? = null,
) {
    /** True for arm64-v8a and x86_64, false for 32-bit ABIs, null when no ABI is known. */
    val is64Bit: Boolean?
        get() {
            val primary = abi ?: return null
            return primary.contains("64")
        }
}

data class GpuSnapshot(
    /** OpenGL ES version as "3.2", or null when the system does not report it. */
    val openGlEsVersion: String? = null,
    /** System feature flag for Vulkan hardware level. Not a performance measure. */
    val vulkanSupported: Boolean? = null,
)

data class StorageSnapshot(
    val totalBytes: Long? = null,
    val availableBytes: Long? = null,
) {
    val freeFraction: Float?
        get() {
            val total = totalBytes ?: return null
            val available = availableBytes ?: return null
            if (total <= 0L) return null
            return (available.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
        }

    /** True or false only when available storage is known; null otherwise. */
    fun canFit(bytes: Long): Boolean? = availableBytes?.let { it >= bytes }
}

data class OsSnapshot(
    val sdkInt: Int? = null,
    val release: String? = null,
    val manufacturer: String? = null,
    val model: String? = null,
)

data class BatterySnapshot(
    /** 0..100, or null when the system does not report a valid value. */
    val levelPercent: Int? = null,
    val charging: Boolean? = null,
    val temperatureCelsius: Float? = null,
)

/** One immutable view of what the device reports. Every field may be null when unavailable. */
data class DeviceProfile(
    val memory: MemorySnapshot = MemorySnapshot(),
    val cpu: CpuSnapshot = CpuSnapshot(),
    val gpu: GpuSnapshot = GpuSnapshot(),
    val storage: StorageSnapshot = StorageSnapshot(),
    val os: OsSnapshot = OsSnapshot(),
    val battery: BatterySnapshot = BatterySnapshot(),
    val thermalStatus: ThermalStatus = ThermalStatus.UNKNOWN,
    val missingSections: Set<DeviceSection> = emptySet(),
    val capturedAtMillis: Long = 0L,
) {
    val isBatteryCharging: Boolean? get() = battery.charging

    /** True when thermal status is MODERATE or worse. */
    val isThermallyConstrained: Boolean
        get() = thermalStatus.ordinal >= ThermalStatus.MODERATE.ordinal && thermalStatus != ThermalStatus.UNKNOWN
}

/** Pure conversions shared by the Android readers and the tests. No Android imports. */
object DeviceValues {

    fun thermalStatus(value: Int?): ThermalStatus = ThermalStatus.fromPlatform(value)

    /** Turns ActivityManager's packed version (major << 16 | minor) into "major.minor". */
    fun openGlEsVersion(packed: Int): String? {
        if (packed <= 0) return null
        val major = (packed shr 16) and 0xFFFF
        val minor = packed and 0xFFFF
        if (major <= 0) return null
        return "$major.$minor"
    }

    fun validPercent(value: Int?): Int? = value?.takeIf { it in 0..100 }

    /** Computes a percentage from level/scale extras; returns null for invalid input. */
    fun batteryPercent(level: Int?, scale: Int?): Int? {
        if (level == null || scale == null || scale <= 0 || level < 0 || level > scale) return null
        return ((level.toLong() * 100L) / scale.toLong()).toInt().coerceIn(0, 100)
    }

    /** Battery temperature extras are stored in tenths of a degree Celsius. */
    fun batteryTemperature(tenthsOfCelsius: Int?): Float? =
        tenthsOfCelsius?.let { it / 10f }

    /**
     * Counts cores in the fastest frequency cluster (at least 80% of the top frequency).
     * Returns null when no valid frequency is known.
     */
    fun bigCoreCount(frequenciesKHz: List<Long>): Int? {
        val valid = frequenciesKHz.filter { it > 0L }
        if (valid.isEmpty()) return null
        val top = valid.max()
        val threshold = (top * 0.8).toLong()
        return valid.count { it >= threshold }.takeIf { it > 0 }
    }
}
