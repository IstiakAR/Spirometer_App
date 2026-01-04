package com.example.spirometer

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.spirometer.ble.BleConnectionState
import com.example.spirometer.ble.BleSpirometerClient
import com.example.spirometer.data.SpirometerHistoryStore
import com.example.spirometer.data.SpirometerSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SpirometerViewModel(app: Application) : AndroidViewModel(app) {
    private val ble = BleSpirometerClient(app.applicationContext)
    private val historyStore = SpirometerHistoryStore(app.applicationContext)

    val connectionState: StateFlow<BleConnectionState> = ble.connectionState
        .stateIn(viewModelScope, SharingStarted.Eagerly, BleConnectionState.NOT_CONNECTED)

    val latestSample: StateFlow<String?> = ble.latestSample
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val errorMessage: StateFlow<String?> = ble.errorMessage
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val sessions: StateFlow<List<SpirometerSession>> = historyStore.history
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private data class CapturedSample(val timestampMs: Long, val payload: String)

    private data class Esp32Result(
        val id: String,
        val durationMs: Long,
        val ir1Detected: Int,
        val ir2Detected: Int,
        val ir3Detected: Int,
        val raw: String,
    )

    private var captureJob: Job? = null
    private var captured = mutableListOf<CapturedSample>()

    private val _isCapturing = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isCapturing: StateFlow<Boolean> = _isCapturing

    val canGetResults: StateFlow<Boolean> = combine(connectionState, isCapturing) { state, capturing ->
        state == BleConnectionState.CONNECTED && !capturing
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        // Append samples to capture list when capture mode is active.
        viewModelScope.launch {
            ble.incomingLines.collect { line ->
                if (!_isCapturing.value) return@collect
                captured.add(CapturedSample(System.currentTimeMillis(), line))
            }
        }

        // One-time migration for older saved rows that parsed 5-field lines as 4-field
        // (e.g. Raw: 6,2667,1,1,1 => stored duration=6ms, ir1=2667, ir2=1, ir3=1).
        viewModelScope.launch {
            val list = historyStore.history.first()
            if (list.isEmpty()) return@launch
            val migrated = migrateHistoryIfNeeded(list)
            if (migrated != null) {
                historyStore.replaceHistory(migrated)
            }
        }
    }

    private fun migrateHistoryIfNeeded(existing: List<SpirometerSession>): List<SpirometerSession>? {
        val existingById = existing.associateBy { it.id }
        val existingIds = existingById.keys.toMutableSet()

        fun parseRawNotes(raw: String): Esp32Result? {
            val parts = raw.trim().trimEnd('\u0000').split(',')
            if (parts.size < 5) return null
            val id = parts[0].trim()
            val duration = parts[1].trim().toLongOrNull() ?: parts[1].trim().toDouble().toLong()
            val ir1 = parts[2].trim().toIntOrNull() ?: parts[2].trim().toDouble().toInt()
            val ir2 = parts[3].trim().toIntOrNull() ?: parts[3].trim().toDouble().toInt()
            val ir3 = parts[4].trim().toIntOrNull() ?: parts[4].trim().toDouble().toInt()
            if (id.isEmpty()) return null
            if (ir1 !in 0..1 || ir2 !in 0..1 || ir3 !in 0..1) return null
            return Esp32Result(id = id, durationMs = duration, ir1Detected = ir1, ir2Detected = ir2, ir3Detected = ir3, raw = raw.trim())
        }

        var changed = false
        val output = mutableListOf<SpirometerSession>()

        existing.forEach { s ->
            val raw = s.notes
            val parsed = raw?.let { parseRawNotes(it) }
            if (parsed == null) {
                output.add(s)
                return@forEach
            }

            val needsFix =
                (s.deviceDurationMs != parsed.durationMs) ||
                    (s.ir1Detected != parsed.ir1Detected) ||
                    (s.ir2Detected != parsed.ir2Detected) ||
                    (s.ir3Detected != parsed.ir3Detected)

            if (!needsFix && s.id == parsed.id) {
                output.add(s)
                return@forEach
            }

            // Prefer ESP32 id as the session id.
            val desiredId = parsed.id
            val finalId = when {
                s.id == desiredId -> desiredId
                !existingIds.contains(desiredId) -> desiredId
                else -> uniqueDuplicateId(existingIds, desiredId, s.startedAt)
            }

            existingIds.add(finalId)
            changed = true
            output.add(
                s.copy(
                    id = finalId,
                    endedAt = s.startedAt + parsed.durationMs,
                    deviceDurationMs = parsed.durationMs,
                    ir1Detected = parsed.ir1Detected,
                    ir2Detected = parsed.ir2Detected,
                    ir3Detected = parsed.ir3Detected,
                    notes = parsed.raw,
                )
            )
        }

        return if (changed) output else null
    }

    fun clearError() {
        ble.clearError()
    }

    fun connect() {
        ble.connect()
    }

    fun disconnect() {
        ble.disconnect()
    }

    fun startGetResultsWindow(windowMs: Long = 3_000L) {
        if (connectionState.value != BleConnectionState.CONNECTED) return
        if (_isCapturing.value) return

        ble.sendRefreshCommand()

        _isCapturing.value = true
        captured = mutableListOf()

        captureJob?.cancel()
        captureJob = viewModelScope.launch {
            delay(windowMs)
            stopCaptureAndPersistIfAny()
        }
    }

    fun deleteOnDevice() {
        if (connectionState.value != BleConnectionState.CONNECTED) return
        ble.sendDeleteCommand()
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val updated = sessions.value.filterNot { it.id == sessionId }
            historyStore.replaceHistory(updated)
        }
    }

    private suspend fun stopCaptureAndPersistIfAny() {
        _isCapturing.value = false

        val parsed = captured.mapNotNull { cs ->
            parseEsp32Result(cs.payload)?.let { r -> cs.timestampMs to r }
        }.toMutableList()

        if (parsed.isEmpty()) {
            // Fallback: if the device responded slightly before/after the capture window,
            // at least try to persist the most recent line we have using "now" as receive time.
            latestSample.value?.let { maybeLine ->
                parseEsp32Result(maybeLine)?.let { r ->
                    parsed.add(System.currentTimeMillis() to r)
                }
            }
        }

        if (parsed.isEmpty()) return

        val parsedUniqueById = parsed
            .distinctBy { (_, r) -> r.id }

        val incomingIdsToDelete = parsedUniqueById.map { (_, r) -> r.id }

        val existing = sessions.value
        val existingById = existing.associateBy { it.id }
        val existingIds = existingById.keys.toMutableSet()

        val toAdd = mutableListOf<SpirometerSession>()

        parsedUniqueById.forEach { (receivedAt, r) ->
            val startedAt = receivedAt
            val existingSameId = existingById[r.id]

            val finalId = when {
                existingSameId == null -> r.id
                sameData(existingSameId, r) -> null // exact duplicate; don't add to history
                else -> uniqueDuplicateId(existingIds, r.id, receivedAt)
            }

            if (finalId != null) {
                existingIds.add(finalId)
                toAdd.add(
                    SpirometerSession(
                        id = finalId,
                        startedAt = startedAt,
                        endedAt = startedAt + r.durationMs,
                        sampleCount = 1,
                        deviceStartMs = null,
                        deviceDurationMs = r.durationMs,
                        ir1Detected = r.ir1Detected,
                        ir2Detected = r.ir2Detected,
                        ir3Detected = r.ir3Detected,
                        notes = r.raw,
                    )
                )
            }
        }

        if (toAdd.isNotEmpty()) {
            historyStore.replaceHistory(toAdd + existing)
        }

        // Ask the device to delete any sample we have received, even if it's a duplicate on the phone.
        incomingIdsToDelete.forEach { id ->
            ble.sendDeleteSampleCommand(id)
        }
    }

    private fun parseEsp32Result(rawLine: String): Esp32Result? {
        val line = rawLine.trim().trimEnd('\u0000')
        if (line.isEmpty()) return null

        // Expected: <id>,<durationMs>,<ir1>,<ir2>,<ir3>
        val parts = line.split(',')

        if (parts.size < 5) return null

        return runCatching {
            val id = parts[0].trim()
            if (id.isEmpty()) return@runCatching null

            val durationMs = parts[1].trim().toLongOrNull() ?: parts[1].trim().toDouble().toLong()
            val ir1 = parts[2].trim().toIntOrNull() ?: parts[2].trim().toDouble().toInt()
            val ir2 = parts[3].trim().toIntOrNull() ?: parts[3].trim().toDouble().toInt()
            val ir3 = parts[4].trim().toIntOrNull() ?: parts[4].trim().toDouble().toInt()

            // Guard against the exact failure mode you saw (shifted fields like ir1=2667).
            if (ir1 !in 0..1 || ir2 !in 0..1 || ir3 !in 0..1) return@runCatching null

            Esp32Result(
                id = id,
                durationMs = durationMs,
                ir1Detected = ir1,
                ir2Detected = ir2,
                ir3Detected = ir3,
                raw = line,
            )
        }.getOrNull()
    }

    private fun sameData(existingSession: SpirometerSession, incoming: Esp32Result): Boolean {
        val sameByNotes = existingSession.notes != null && existingSession.notes == incoming.raw
        val sameByFields =
            (existingSession.deviceDurationMs == incoming.durationMs) &&
                (existingSession.ir1Detected == incoming.ir1Detected) &&
                (existingSession.ir2Detected == incoming.ir2Detected) &&
                (existingSession.ir3Detected == incoming.ir3Detected)
        return sameByNotes || sameByFields
    }

    private fun uniqueDuplicateId(existingIds: Set<String>, baseId: String, salt: Long): String {
        var candidate = "${baseId}-dup-${salt}"
        var bump = 1
        while (existingIds.contains(candidate)) {
            candidate = "${baseId}-dup-${salt}-${bump}"
            bump += 1
        }
        return candidate
    }
}
