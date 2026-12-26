package com.nexusai.app.engine.device

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val GB = 1024L * 1024L * 1024L

private open class FakeMemoryReader(var value: MemorySnapshot? = null, var failure: Throwable? = null) : MemoryReader {
    override fun read(): MemorySnapshot? {
        failure?.let { throw it }
        return value
    }
}

private open class FakeCpuReader(var value: CpuSnapshot? = null, var failure: Throwable? = null) : CpuReader {
    override fun read(): CpuSnapshot? {
        failure?.let { throw it }
        return value
    }
}

private open class FakeGpuReader(var value: GpuSnapshot? = null, var failure: Throwable? = null) : GpuReader {
    override fun read(): GpuSnapshot? {
        failure?.let { throw it }
        return value
    }
}

private open class FakeStorageReader(var value: StorageSnapshot? = null, var failure: Throwable? = null) : StorageReader {
    override fun read(): StorageSnapshot? {
        failure?.let { throw it }
        return value
    }
}

private open class FakeOsReader(var value: OsSnapshot? = null, var failure: Throwable? = null) : OsReader {
    override fun read(): OsSnapshot? {
        failure?.let { throw it }
        return value
    }
}

private open class FakeBatteryReader(var value: BatterySnapshot? = null, var failure: Throwable? = null) : BatteryReader {
    override fun read(): BatterySnapshot? {
        failure?.let { throw it }
        return value
    }
}

private open class FakeThermalReader(var value: ThermalStatus? = null, var failure: Throwable? = null) : ThermalReader {
    override fun read(): ThermalStatus? {
        failure?.let { throw it }
        return value
    }
}

private class FakeReaders(
    memory: MemorySnapshot? = null,
    cpu: CpuSnapshot? = null,
    gpu: GpuSnapshot? = null,
    storage: StorageSnapshot? = null,
    os: OsSnapshot? = null,
    battery: BatterySnapshot? = null,
    thermal: ThermalStatus? = null,
) : DeviceReaders {
    override val memory = FakeMemoryReader(memory)
    override val cpu = FakeCpuReader(cpu)
    override val gpu = FakeGpuReader(gpu)
    override val storage = FakeStorageReader(storage)
    override val os = FakeOsReader(os)
    override val battery = FakeBatteryReader(battery)
    override val thermal = FakeThermalReader(thermal)

    fun complete() = apply {
        memory.value = MemorySnapshot(8 * GB, 4 * GB, lowRamDevice = false)
        cpu.value = CpuSnapshot("arm64-v8a", listOf("arm64-v8a", "armeabi-v7a"), 8, 4, 2_800_000L)
        gpu.value = GpuSnapshot("3.2", vulkanSupported = true)
        storage.value = StorageSnapshot(64 * GB, 30 * GB)
        os.value = OsSnapshot(36, "16", "Google", "Pixel")
        battery.value = BatterySnapshot(80, charging = false, temperatureCelsius = 31.5f)
        thermal.value = ThermalStatus.LIGHT
    }
}

private class FakeChangeSource : DeviceChangeSource {
    val events = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    var subscribers = 0
        private set
    var totalSubscriptions = 0
        private set

    override fun changes(): Flow<Unit> = flow {
        totalSubscriptions++
        subscribers++
        try {
            events.collect { emit(it) }
        } finally {
            subscribers--
        }
    }
}

class DeviceIntelligenceTest {

    @Test
    fun lowRamPhone_buildsProfileWithExactValues() {
        val readers = FakeReaders(
            memory = MemorySnapshot(2 * GB, 600L * 1024 * 1024, lowRamDevice = true),
            cpu = CpuSnapshot("arm64-v8a", listOf("arm64-v8a"), coreCount = 4, bigCoreCount = 2, maxFrequencyKHz = 1_800_000L),
            gpu = GpuSnapshot("2.0", vulkanSupported = false),
            storage = StorageSnapshot(32 * GB, 3 * GB),
            os = OsSnapshot(26, "8.0.0", "Nokia", "Old Phone"),
            battery = BatterySnapshot(15, charging = false, temperatureCelsius = 35.0f),
            thermal = ThermalStatus.NONE,
        )
        val profile = DeviceProfileBuilder.build(readers, nowMillis = 1234L)

        assertEquals(2 * GB, profile.memory.totalBytes)
        assertEquals(600L * 1024 * 1024, profile.memory.availableBytes)
        assertEquals(true, profile.memory.lowRamDevice)
        assertEquals(2 * GB - 600L * 1024 * 1024, profile.memory.usedBytes)
        assertEquals(4, profile.cpu.coreCount)
        assertEquals(2, profile.cpu.bigCoreCount)
        assertEquals(true, profile.cpu.is64Bit)
        assertEquals("2.0", profile.gpu.openGlEsVersion)
        assertEquals(false, profile.gpu.vulkanSupported)
        assertEquals(32 * GB, profile.storage.totalBytes)
        assertEquals(3 * GB, profile.storage.availableBytes)
        assertTrue(profile.storage.canFit(1 * GB) == true)
        assertTrue(profile.storage.canFit(4 * GB) == false)
        assertEquals(false, profile.isBatteryCharging)
        assertEquals(ThermalStatus.NONE, profile.thermalStatus)
        assertFalse(profile.isThermallyConstrained)
        assertEquals(1234L, profile.capturedAtMillis)
        assertTrue(profile.missingSections.isEmpty())
    }

    @Test
    fun midRangeAndFlagshipRam_profilesKeepReportedNumbers() {
        val mid = FakeReaders(memory = MemorySnapshot(4 * GB, 1_500L * 1024 * 1024, lowRamDevice = false)).let {
            DeviceProfileBuilder.build(it, 1L)
        }
        assertEquals(4 * GB, mid.memory.totalBytes)
        assertEquals(1_500L * 1024 * 1024, mid.memory.availableBytes)
        assertEquals(false, mid.memory.lowRamDevice)

        val flagship = FakeReaders(memory = MemorySnapshot(12 * GB, 7 * GB, lowRamDevice = false)).let {
            DeviceProfileBuilder.build(it, 2L)
        }
        assertEquals(12 * GB, flagship.memory.totalBytes)
        assertEquals(7 * GB, flagship.memory.availableBytes)
        assertEquals(5 * GB, flagship.memory.usedBytes)
    }

    @Test
    fun memoryReaderThrows_sectionIsMissingAndOtherSectionsRemain() {
        val readers = FakeReaders()
        readers.cpu.value = CpuSnapshot(abi = "arm64-v8a", coreCount = 8)
        readers.memory.failure = IllegalStateException("ActivityManager unavailable")

        val profile = DeviceProfileBuilder.build(readers, 10L)

        assertNull(profile.memory.totalBytes)
        assertNull(profile.memory.availableBytes)
        assertNull(profile.memory.usedBytes)
        assertTrue(DeviceSection.MEMORY in profile.missingSections)
        assertEquals(8, profile.cpu.coreCount)
        assertFalse(DeviceSection.CPU in profile.missingSections)
    }

    @Test
    fun partialMemoryAvailableOnly_isNotMarkedMissing() {
        val readers = FakeReaders(memory = MemorySnapshot(availableBytes = 512L * 1024 * 1024))
        val profile = DeviceProfileBuilder.build(readers, 1L)
        assertFalse(DeviceSection.MEMORY in profile.missingSections)
        assertNull(profile.memory.totalBytes)
        assertNull(profile.memory.usedBytes)
    }

    @Test
    fun cpu_arm64OctaCoreWithBigCluster() {
        val readers = FakeReaders(cpu = CpuSnapshot("arm64-v8a", listOf("arm64-v8a"), 8, 4, 2_800_000L))
        val profile = DeviceProfileBuilder.build(readers, 1L)
        assertEquals("arm64-v8a", profile.cpu.abi)
        assertEquals(8, profile.cpu.coreCount)
        assertEquals(4, profile.cpu.bigCoreCount)
        assertEquals(true, profile.cpu.is64Bit)
        assertFalse(DeviceSection.CPU in profile.missingSections)
    }

    @Test
    fun cpu_x86_64And32BitArm_reportCorrectWidth() {
        val x86 = CpuSnapshot(abi = "x86_64", coreCount = 4)
        assertEquals(true, x86.is64Bit)
        val arm32 = CpuSnapshot(abi = "armeabi-v7a", coreCount = 4)
        assertEquals(false, arm32.is64Bit)
        assertEquals(null, CpuSnapshot().is64Bit)
    }

    @Test
    fun cpu_missingAbiAndCores_isMarkedMissing() {
        val readers = FakeReaders(cpu = CpuSnapshot())
        val profile = DeviceProfileBuilder.build(readers, 1L)
        assertTrue(DeviceSection.CPU in profile.missingSections)
        assertNull(profile.cpu.coreCount)
        assertNull(profile.cpu.is64Bit)
    }

    @Test
    fun cpu_readerFailure_doesNotCrash() {
        val readers = FakeReaders()
        readers.cpu.failure = RuntimeException("sysfs read failed")
        val profile = DeviceProfileBuilder.build(readers, 1L)
        assertTrue(DeviceSection.CPU in profile.missingSections)
    }

    @Test
    fun cpu_bigCoreCountFromFrequencies() {
        assertEquals(2, DeviceValues.bigCoreCount(listOf(1_800_000L, 1_800_000L, 2_400_000L, 2_400_000L)))
        assertEquals(1, DeviceValues.bigCoreCount(listOf(1_800_000L, 1_800_000L, 2_800_000L)))
        assertEquals(4, DeviceValues.bigCoreCount(listOf(2_000_000L, 2_000_000L, 2_000_000L, 2_000_000L)))
        assertNull(DeviceValues.bigCoreCount(emptyList()))
        assertNull(DeviceValues.bigCoreCount(listOf(0L, 0L)))
    }

    @Test
    fun gpu_openGlEsVersionFormatting() {
        assertEquals("3.2", DeviceValues.openGlEsVersion(0x30002))
        assertEquals("2.0", DeviceValues.openGlEsVersion(0x20000))
        assertEquals("3.1", DeviceValues.openGlEsVersion(0x30001))
        assertNull(DeviceValues.openGlEsVersion(0))
        assertNull(DeviceValues.openGlEsVersion(-1))
    }

    @Test
    fun gpu_missingCapabilities_markedMissing() {
        val readers = FakeReaders(gpu = GpuSnapshot())
        val profile = DeviceProfileBuilder.build(readers, 1L)
        assertTrue(DeviceSection.GPU in profile.missingSections)
        assertNull(profile.gpu.openGlEsVersion)
        assertNull(profile.gpu.vulkanSupported)
    }

    @Test
    fun gpu_readerFailure_markedMissing() {
        val readers = FakeReaders()
        readers.gpu.failure = IllegalArgumentException("no package manager")
        val profile = DeviceProfileBuilder.build(readers, 1L)
        assertTrue(DeviceSection.GPU in profile.missingSections)
    }

    @Test
    fun storage_freeFractionAndFitChecks() {
        val storage = StorageSnapshot(totalBytes = 10 * GB, availableBytes = 5 * GB)
        assertEquals(0.5f, storage.freeFraction!!, 0.0001f)
        assertEquals(true, storage.canFit(5 * GB))
        assertEquals(false, storage.canFit(5 * GB + 1))
        assertNull(StorageSnapshot().freeFraction)
        assertNull(StorageSnapshot().canFit(1L))
        assertNull(StorageSnapshot(totalBytes = 0L, availableBytes = 0L).freeFraction)
    }

    @Test
    fun storage_tightProfile_keepsAvailableSpace() {
        val readers = FakeReaders(storage = StorageSnapshot(totalBytes = 16 * GB, availableBytes = 200L * 1024 * 1024))
        val profile = DeviceProfileBuilder.build(readers, 1L)
        assertEquals(200L * 1024 * 1024, profile.storage.availableBytes)
        assertEquals(false, profile.storage.canFit(491_400_032L))
        assertFalse(DeviceSection.STORAGE in profile.missingSections)
    }

    @Test
    fun storage_missingMarkedMissing() {
        val profile = DeviceProfileBuilder.build(FakeReaders(), 1L)
        assertTrue(DeviceSection.STORAGE in profile.missingSections)
    }

    @Test
    fun battery_valuesAreValidatedAndConditionsRead() {
        assertEquals(100, DeviceValues.validPercent(100))
        assertEquals(0, DeviceValues.validPercent(0))
        assertNull(DeviceValues.validPercent(101))
        assertNull(DeviceValues.validPercent(-1))
        assertNull(DeviceValues.validPercent(null))

        assertEquals(50, DeviceValues.batteryPercent(50, 100))
        assertEquals(33, DeviceValues.batteryPercent(1, 3))
        assertNull(DeviceValues.batteryPercent(-1, 100))
        assertNull(DeviceValues.batteryPercent(120, 100))
        assertNull(DeviceValues.batteryPercent(50, 0))
        assertNull(DeviceValues.batteryPercent(null, 100))

        assertEquals(31.5f, DeviceValues.batteryTemperature(315)!!, 0.001f)
        assertNull(DeviceValues.batteryTemperature(null))

        val charging = DeviceProfileBuilder.build(
            FakeReaders(battery = BatterySnapshot(77, charging = true, temperatureCelsius = 30.0f)),
            1L,
        )
        assertEquals(77, charging.battery.levelPercent)
        assertEquals(true, charging.isBatteryCharging)
        assertEquals(30.0f, charging.battery.temperatureCelsius!!, 0.001f)
        assertFalse(DeviceSection.BATTERY in charging.missingSections)
    }

    @Test
    fun battery_lowAndFullProfilesReported() {
        val low = DeviceProfileBuilder.build(FakeReaders(battery = BatterySnapshot(5, charging = false)), 1L)
        assertTrue(low.battery.levelPercent == 5)
        assertTrue(low.battery.charging == false)

        val full = DeviceProfileBuilder.build(FakeReaders(battery = BatterySnapshot(100, charging = true)), 1L)
        assertEquals(100, full.battery.levelPercent)
        assertEquals(true, full.isBatteryCharging)
    }

    @Test
    fun battery_missingOrFailedMarkedMissing() {
        val readers = FakeReaders()
        readers.battery.failure = SecurityException("no battery service")
        val profile = DeviceProfileBuilder.build(readers, 1L)
        assertTrue(DeviceSection.BATTERY in profile.missingSections)
        assertNull(profile.battery.levelPercent)
        assertNull(profile.isBatteryCharging)
    }

    @Test
    fun thermal_mapsEveryPlatformValue() {
        assertEquals(ThermalStatus.NONE, DeviceValues.thermalStatus(0))
        assertEquals(ThermalStatus.LIGHT, DeviceValues.thermalStatus(1))
        assertEquals(ThermalStatus.MODERATE, DeviceValues.thermalStatus(2))
        assertEquals(ThermalStatus.SEVERE, DeviceValues.thermalStatus(3))
        assertEquals(ThermalStatus.CRITICAL, DeviceValues.thermalStatus(4))
        assertEquals(ThermalStatus.EMERGENCY, DeviceValues.thermalStatus(5))
        assertEquals(ThermalStatus.SHUTDOWN, DeviceValues.thermalStatus(6))
        assertEquals(ThermalStatus.UNKNOWN, DeviceValues.thermalStatus(7))
        assertEquals(ThermalStatus.UNKNOWN, DeviceValues.thermalStatus(-1))
        assertEquals(ThermalStatus.UNKNOWN, DeviceValues.thermalStatus(null))
    }

    @Test
    fun thermal_constraintFlagFollowsStatus() {
        assertFalse(DeviceProfile(thermalStatus = ThermalStatus.NONE).isThermallyConstrained)
        assertFalse(DeviceProfile(thermalStatus = ThermalStatus.LIGHT).isThermallyConstrained)
        assertFalse(DeviceProfile(thermalStatus = ThermalStatus.UNKNOWN).isThermallyConstrained)
        assertTrue(DeviceProfile(thermalStatus = ThermalStatus.MODERATE).isThermallyConstrained)
        assertTrue(DeviceProfile(thermalStatus = ThermalStatus.SEVERE).isThermallyConstrained)
        assertTrue(DeviceProfile(thermalStatus = ThermalStatus.CRITICAL).isThermallyConstrained)
        assertTrue(DeviceProfile(thermalStatus = ThermalStatus.EMERGENCY).isThermallyConstrained)
        assertTrue(DeviceProfile(thermalStatus = ThermalStatus.SHUTDOWN).isThermallyConstrained)
    }

    @Test
    fun thermal_unavailableOrFailedMarkedMissing() {
        val unknown = DeviceProfileBuilder.build(FakeReaders(thermal = ThermalStatus.UNKNOWN), 1L)
        assertEquals(ThermalStatus.UNKNOWN, unknown.thermalStatus)
        assertTrue(DeviceSection.THERMAL in unknown.missingSections)

        val readers = FakeReaders()
        readers.thermal.failure = RuntimeException("PowerManager missing")
        val failed = DeviceProfileBuilder.build(readers, 1L)
        assertEquals(ThermalStatus.UNKNOWN, failed.thermalStatus)
        assertTrue(DeviceSection.THERMAL in failed.missingSections)
    }

    @Test
    fun profileBuilder_completeProfileHasNoMissingSections() {
        val profile = DeviceProfileBuilder.build(FakeReaders().complete(), 99L)
        assertTrue(profile.missingSections.isEmpty())
        assertEquals(99L, profile.capturedAtMillis)
        assertEquals("arm64-v8a", profile.cpu.abi)
        assertEquals("16", profile.os.release)
        assertEquals(ThermalStatus.LIGHT, profile.thermalStatus)
    }

    @Test
    fun profileBuilder_allReadersMissing_returnsSafeDefaults() {
        val readers = FakeReaders().apply {
            memory.failure = RuntimeException("m")
            cpu.failure = RuntimeException("c")
            gpu.failure = RuntimeException("g")
            storage.failure = RuntimeException("s")
            os.failure = RuntimeException("o")
            battery.failure = RuntimeException("b")
            thermal.failure = RuntimeException("t")
        }
        val profile = DeviceProfileBuilder.build(readers, 42L)

        assertEquals(42L, profile.capturedAtMillis)
        assertEquals(DeviceSection.entries.toSet(), profile.missingSections)
        assertEquals(MemorySnapshot(), profile.memory)
        assertEquals(CpuSnapshot(), profile.cpu)
        assertEquals(GpuSnapshot(), profile.gpu)
        assertEquals(StorageSnapshot(), profile.storage)
        assertEquals(OsSnapshot(), profile.os)
        assertEquals(BatterySnapshot(), profile.battery)
        assertEquals(ThermalStatus.UNKNOWN, profile.thermalStatus)
    }

    @Test
    fun deviceIntelligence_initialStateFlowUsesClock() {
        val readers = FakeReaders().complete()
        val intelligence = DeviceIntelligence(readers, clock = { 777L })
        assertEquals(777L, intelligence.profile.value.capturedAtMillis)
        assertEquals(8 * GB, intelligence.profile.value.memory.totalBytes)
    }

    @Test
    fun refresh_publishesNewMemoryAndThermalValues() {
        val readers = FakeReaders().complete()
        val intelligence = DeviceIntelligence(readers, clock = { 100L })
        assertEquals(4 * GB, intelligence.profile.value.memory.availableBytes)

        readers.memory.value = MemorySnapshot(8 * GB, 1 * GB, lowRamDevice = false)
        readers.thermal.value = ThermalStatus.SEVERE
        intelligence.refresh()

        assertEquals(1 * GB, intelligence.profile.value.memory.availableBytes)
        assertEquals(ThermalStatus.SEVERE, intelligence.profile.value.thermalStatus)
        assertTrue(intelligence.profile.value.isThermallyConstrained)
        assertEquals(100L, intelligence.profile.value.capturedAtMillis)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun observeChanges_emitsFreshProfileOnThermalAndBatteryChanges() = runTest {
        val readers = FakeReaders().complete()
        val source = FakeChangeSource()
        val intelligence = DeviceIntelligence(readers, source, clock = { 5L })
        val emitted = mutableListOf<DeviceProfile>()

        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            intelligence.observeChanges().take(3).toList(emitted)
        }

        assertEquals(1, source.subscribers)
        assertEquals(1, emitted.size)
        assertEquals(ThermalStatus.LIGHT, emitted[0].thermalStatus)

        readers.thermal.value = ThermalStatus.MODERATE
        readers.battery.value = BatterySnapshot(40, charging = false)
        source.events.emit(Unit)
        assertEquals(2, emitted.size)
        assertEquals(ThermalStatus.MODERATE, emitted[1].thermalStatus)
        assertEquals(40, emitted[1].battery.levelPercent)

        readers.thermal.value = ThermalStatus.SEVERE
        readers.battery.value = BatterySnapshot(39, charging = true)
        source.events.emit(Unit)
        assertEquals(3, emitted.size)
        assertEquals(ThermalStatus.SEVERE, emitted[2].thermalStatus)
        assertEquals(true, emitted[2].battery.charging)

        job.join()
        assertEquals(0, source.subscribers)
        assertEquals(1, source.totalSubscriptions)
    }

    @Test
    fun observeChanges_withoutChangeSource_emitsSnapshotOnly() = runTest {
        val readers = FakeReaders().complete()
        val intelligence = DeviceIntelligence(readers, changes = null, clock = { 11L })
        val emitted = intelligence.observeChanges().toList()
        assertEquals(1, emitted.size)
        assertEquals(11L, emitted[0].capturedAtMillis)
        assertEquals(ThermalStatus.LIGHT, emitted[0].thermalStatus)
    }
}
