package com.example.spirometer.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.nio.charset.Charset
import java.util.UUID

class BleSpirometerClient(
    private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager.adapter

    private var scanner: BluetoothLeScanner? = null
    private var scanCallback: ScanCallback? = null
    private var scanTimeoutJob: Job? = null

    private var gatt: BluetoothGatt? = null
    private var dataCharacteristic: BluetoothGattCharacteristic? = null
    private var controlCharacteristic: BluetoothGattCharacteristic? = null

    private val incomingTextBuffer = StringBuilder()

    private val _connectionState = MutableStateFlow(BleConnectionState.NOT_CONNECTED)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _latestSample = MutableStateFlow<String?>(null)
    val latestSample: StateFlow<String?> = _latestSample.asStateFlow()

    private val _incomingLines = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val incomingLines: SharedFlow<String> = _incomingLines.asSharedFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun clearError() {
        _errorMessage.value = null
    }

    fun isBluetoothAvailable(): Boolean = bluetoothAdapter != null

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun connect() {
        if (_connectionState.value == BleConnectionState.SCANNING || _connectionState.value == BleConnectionState.CONNECTING) return
        if (!isBluetoothAvailable()) {
            _errorMessage.value = "Bluetooth is not available on this device."
            return
        }
        if (!isBluetoothEnabled()) {
            _errorMessage.value = "Bluetooth is disabled. Please enable Bluetooth."
            return
        }

        disconnectInternal(resetState = true)

        _connectionState.value = BleConnectionState.SCANNING
        _errorMessage.value = null

        scanner = bluetoothAdapter?.bluetoothLeScanner
        if (scanner == null) {
            _connectionState.value = BleConnectionState.NOT_CONNECTED
            _errorMessage.value = "BLE scanner unavailable."
            return
        }

        val localCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val deviceName = result.device?.name ?: result.scanRecord?.deviceName
                if (deviceName != null && deviceName.startsWith(SpirometerUuids.NAME_PREFIX)) {
                    stopScan()
                    connectGatt(result.device)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                stopScan()
                _connectionState.value = BleConnectionState.NOT_CONNECTED
                _errorMessage.value = "Scan failed (code $errorCode)."
            }
        }

        scanCallback = localCallback

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        scanner?.startScan(null, settings, localCallback)

        scanTimeoutJob?.cancel()
        scanTimeoutJob = scope.launch {
            delay(SCAN_TIMEOUT_MS)
            if (_connectionState.value == BleConnectionState.SCANNING) {
                stopScan()
                _connectionState.value = BleConnectionState.NOT_CONNECTED
                _errorMessage.value = "No spirometer found. Make sure it is powered on and advertising."
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        disconnectInternal(resetState = true)
        _connectionState.value = BleConnectionState.NOT_CONNECTED
    }

    @SuppressLint("MissingPermission")
    fun sendRefreshCommand() {
        writeControlCommand(SpirometerUuids.CMD_REFRESH)
    }

    @SuppressLint("MissingPermission")
    fun sendDeleteCommand() {
        writeControlCommand(SpirometerUuids.CMD_DELETE)
    }

    @SuppressLint("MissingPermission")
    fun sendDeleteSampleCommand(sampleId: String) {
        val id = sampleId.trim()
        if (id.isEmpty()) return
        writeControlPayload("${SpirometerUuids.CMD_DELETE}$id")
    }

    @SuppressLint("MissingPermission")
    private fun writeControlCommand(command: Char) {
        writeControlPayload(command.toString())
    }

    @SuppressLint("MissingPermission")
    private fun writeControlPayload(payloadString: String) {
        val gattLocal = gatt
        val control = controlCharacteristic

        if (_connectionState.value != BleConnectionState.CONNECTED || gattLocal == null || control == null) {
            _errorMessage.value = "Not connected."
            return
        }

        _errorMessage.value = null

        val payload = payloadString.toByteArray(Charset.forName("US-ASCII"))
        val ok = writeCharacteristicAscii(gattLocal, control, payload)
        if (!ok) {
            _errorMessage.value = "Failed to send command."
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeCharacteristicAscii(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        payload: ByteArray,
    ): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(characteristic, payload, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                characteristic.value = payload
                gatt.writeCharacteristic(characteristic)
            }
        }
    }

    private fun buildTimeSyncPayload(): ByteArray {
        // Required payload format: T<epoch> where <epoch> is digits only.
        // Use ms since epoch; firmware also accepts seconds.
        val payloadString = "T" + System.currentTimeMillis().toString()
        return payloadString.toByteArray(Charsets.US_ASCII)
    }

    @SuppressLint("MissingPermission")
    private fun connectGatt(device: BluetoothDevice) {
        _connectionState.value = BleConnectionState.CONNECTING

        val callback = object : BluetoothGattCallback() {
            private var waitingForCccdWrite = false

            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    scope.launch {
                        _errorMessage.value = "Connection failed (status $status)."
                        disconnectInternal(resetState = true)
                        _connectionState.value = BleConnectionState.NOT_CONNECTED
                    }
                    return
                }

                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    scope.launch {
                        this@BleSpirometerClient.gatt = gatt
                        val started = gatt.discoverServices()
                        if (!started) {
                            _errorMessage.value = "Service discovery failed to start."
                        }
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    scope.launch {
                        disconnectInternal(resetState = true)
                        _connectionState.value = BleConnectionState.NOT_CONNECTED
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    scope.launch {
                        _errorMessage.value = "Service discovery failed (status $status)."
                        disconnectInternal(resetState = true)
                        _connectionState.value = BleConnectionState.NOT_CONNECTED
                    }
                    return
                }

                val service = gatt.getService(UUID.fromString(SpirometerUuids.SERVICE_UUID))
                if (service == null) {
                    scope.launch {
                        _errorMessage.value = "Spirometer service not found."
                        disconnectInternal(resetState = true)
                        _connectionState.value = BleConnectionState.NOT_CONNECTED
                    }
                    return
                }

                val data = service.getCharacteristic(UUID.fromString(SpirometerUuids.DATA_CHAR_UUID))
                val control = service.getCharacteristic(UUID.fromString(SpirometerUuids.CONTROL_CHAR_UUID))

                if (data == null || control == null) {
                    scope.launch {
                        _errorMessage.value = "Required characteristics not found."
                        disconnectInternal(resetState = true)
                        _connectionState.value = BleConnectionState.NOT_CONNECTED
                    }
                    return
                }

                dataCharacteristic = data
                controlCharacteristic = control

                val subscribed = enableNotifications(gatt, service, data)
                scope.launch {
                    if (subscribed) {
                        // Wait for CCCD write callback before doing any additional GATT operations.
                        waitingForCccdWrite = true
                    } else {
                        _errorMessage.value = "Failed to subscribe to data notifications."
                        disconnectInternal(resetState = true)
                        _connectionState.value = BleConnectionState.NOT_CONNECTED
                    }
                }
            }

            override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                if (!waitingForCccdWrite) return
                if (descriptor.uuid != UUID.fromString(CCCD_UUID)) return

                waitingForCccdWrite = false

                if (status != BluetoothGatt.GATT_SUCCESS) {
                    scope.launch {
                        _errorMessage.value = "Failed to subscribe to data notifications (status $status)."
                        disconnectInternal(resetState = true)
                        _connectionState.value = BleConnectionState.NOT_CONNECTED
                    }
                    return
                }

                // Mark connected, then immediately time-sync the device.
                scope.launch {
                    _connectionState.value = BleConnectionState.CONNECTED
                    _errorMessage.value = null
                }

                val control = controlCharacteristic
                if (control != null) {
                    val ok = writeCharacteristicAscii(gatt, control, buildTimeSyncPayload())
                    if (!ok) {
                        scope.launch {
                            _errorMessage.value = "Failed to send time sync."
                        }
                    }
                }
            }

            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
                if (characteristic.uuid != UUID.fromString(SpirometerUuids.DATA_CHAR_UUID)) return

                val chunk = decodeTextChunk(value)
                scope.launch {
                    appendChunkAndEmitLines(chunk)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
                if (characteristic.uuid != UUID.fromString(SpirometerUuids.DATA_CHAR_UUID)) return
                val value = characteristic.value ?: return
                val chunk = decodeTextChunk(value)
                scope.launch {
                    appendChunkAndEmitLines(chunk)
                }
            }
        }

        gatt = device.connectGatt(context, false, callback)
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications(
        gatt: BluetoothGatt,
        service: BluetoothGattService,
        characteristic: BluetoothGattCharacteristic,
    ): Boolean {
        val ok1 = gatt.setCharacteristicNotification(characteristic, true)
        if (!ok1) return false

        val cccd = characteristic.getDescriptor(UUID.fromString(CCCD_UUID))
        if (cccd == null) return false

        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(cccd, value) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                cccd.value = value
                gatt.writeDescriptor(cccd)
            }
        }
    }

    private fun decodeTextChunk(value: ByteArray): String {
        // Best-effort: many devices send ASCII chunks which should be reassembled into \n-delimited lines.
        val ascii = value.toString(Charsets.US_ASCII)
        return if (ascii.isNotEmpty() && ascii.all { it.code == 10 || it.code == 13 || it.code in 9..126 }) {
            ascii
        } else {
            // If binary, emit as a single pseudo-line.
            value.joinToString(separator = " ") { b -> "%02X".format(b) } + "\n"
        }
    }

    private fun appendChunkAndEmitLines(chunk: String) {
        if (chunk.isEmpty()) return

        incomingTextBuffer.append(chunk)

        while (true) {
            val newlineIndex = incomingTextBuffer.indexOf("\n")
            if (newlineIndex < 0) break

            val line = incomingTextBuffer.substring(0, newlineIndex)
                .trimEnd('\r')
                .trim()

            incomingTextBuffer.delete(0, newlineIndex + 1)

            if (line.isNotEmpty()) {
                _latestSample.value = line
                _incomingLines.tryEmit(line)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        val cb = scanCallback
        val sc = scanner
        scanCallback = null
        scanner = null
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null
        if (cb != null && sc != null) {
            runCatching { sc.stopScan(cb) }
        }
        if (_connectionState.value == BleConnectionState.SCANNING) {
            _connectionState.value = BleConnectionState.CONNECTING
        }
    }

    @SuppressLint("MissingPermission")
    private fun disconnectInternal(resetState: Boolean) {
        stopScan()
        runCatching {
            gatt?.disconnect()
        }
        runCatching {
            gatt?.close()
        }
        gatt = null
        dataCharacteristic = null
        controlCharacteristic = null
        if (resetState) {
            _latestSample.value = null
            incomingTextBuffer.clear()
        }
    }

    companion object {
        private const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"
        private const val SCAN_TIMEOUT_MS = 10_000L
    }
}
