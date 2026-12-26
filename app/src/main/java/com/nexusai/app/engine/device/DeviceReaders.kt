package com.nexusai.app.engine.device

import kotlinx.coroutines.flow.Flow

/** One platform data source. Returns null when the value is not available. */
interface MemoryReader { fun read(): MemorySnapshot? }
interface CpuReader { fun read(): CpuSnapshot? }
interface GpuReader { fun read(): GpuSnapshot? }
interface StorageReader { fun read(): StorageSnapshot? }
interface OsReader { fun read(): OsSnapshot? }
interface BatteryReader { fun read(): BatterySnapshot? }
interface ThermalReader { fun read(): ThermalStatus? }

/**
 * All device data sources used by [DeviceIntelligence]. Production uses
 * [AndroidDeviceReaders]; tests use fakes.
 */
interface DeviceReaders {
    val memory: MemoryReader
    val cpu: CpuReader
    val gpu: GpuReader
    val storage: StorageReader
    val os: OsReader
    val battery: BatteryReader
    val thermal: ThermalReader
}

/** Emits a signal when thermal status or battery state changes. Active only while collected. */
interface DeviceChangeSource {
    fun changes(): Flow<Unit>
}
