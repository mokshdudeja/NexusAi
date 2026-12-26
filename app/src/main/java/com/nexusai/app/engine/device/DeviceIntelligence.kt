package com.nexusai.app.engine.device

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow

/** Reads all device sections and marks sections that have no data. Never throws. */
object DeviceProfileBuilder {

    fun build(readers: DeviceReaders, nowMillis: Long): DeviceProfile {
        val memory = runCatching { readers.memory.read() }.getOrNull() ?: MemorySnapshot()
        val cpu = runCatching { readers.cpu.read() }.getOrNull() ?: CpuSnapshot()
        val gpu = runCatching { readers.gpu.read() }.getOrNull() ?: GpuSnapshot()
        val storage = runCatching { readers.storage.read() }.getOrNull() ?: StorageSnapshot()
        val os = runCatching { readers.os.read() }.getOrNull() ?: OsSnapshot()
        val battery = runCatching { readers.battery.read() }.getOrNull() ?: BatterySnapshot()
        val thermal = runCatching { readers.thermal.read() }.getOrNull() ?: ThermalStatus.UNKNOWN

        val missing = buildSet {
            if (memory.totalBytes == null && memory.availableBytes == null) add(DeviceSection.MEMORY)
            if (cpu.abi == null && cpu.coreCount == null && cpu.supportedAbis.isEmpty()) add(DeviceSection.CPU)
            if (gpu.openGlEsVersion == null && gpu.vulkanSupported == null) add(DeviceSection.GPU)
            if (storage.totalBytes == null && storage.availableBytes == null) add(DeviceSection.STORAGE)
            if (os.sdkInt == null && os.release == null && os.manufacturer == null && os.model == null) add(DeviceSection.OS)
            if (battery.levelPercent == null && battery.charging == null) add(DeviceSection.BATTERY)
            if (thermal == ThermalStatus.UNKNOWN) add(DeviceSection.THERMAL)
        }

        return DeviceProfile(
            memory = memory,
            cpu = cpu,
            gpu = gpu,
            storage = storage,
            os = os,
            battery = battery,
            thermalStatus = thermal,
            missingSections = missing,
            capturedAtMillis = nowMillis,
        )
    }
}

/**
 * Single entry point for device capabilities. Holds the last [DeviceProfile] in a StateFlow.
 * Call [refresh] when the app wants a fresh snapshot. [observeChanges] registers the platform
 * thermal and battery listeners only while the flow is collected, so no background polling runs.
 */
class DeviceIntelligence(
    private val readers: DeviceReaders,
    private val changes: DeviceChangeSource? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _profile = MutableStateFlow(readProfile())
    val profile: StateFlow<DeviceProfile> = _profile.asStateFlow()

    /** Reads every section again and publishes the new profile. */
    fun refresh() {
        _profile.value = readProfile()
    }

    /**
     * Emits the current profile, then a fresh profile on each thermal or battery change.
     * The listeners are removed when the collector stops.
     */
    fun observeChanges(): Flow<DeviceProfile> = flow {
        emit(_profile.value)
        val source = changes ?: return@flow
        source.changes().collect {
            refresh()
            emit(_profile.value)
        }
    }

    private fun readProfile(): DeviceProfile = DeviceProfileBuilder.build(readers, clock())
}
