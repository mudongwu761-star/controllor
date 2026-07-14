package com.balancecar.remote.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.balancecar.remote.model.BleDeviceItem
import com.balancecar.remote.model.ConnectionState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque
import java.util.UUID

@SuppressLint("MissingPermission")
class BalanceCarBleManager(context: Context) {
    companion object {
        const val TARGET_DEVICE_NAME = "ESP32S3_BLE_NUM"
        val SERVICE_UUID: UUID = uuid16(0xFFF0)
        val RX_UUID: UUID = uuid16(0xFFF1)
        val TX_UUID: UUID = uuid16(0xFFF2)
        val CCCD_UUID: UUID = uuid16(0x2902)
        private const val SCAN_TIMEOUT_MS = 10_000L

        private fun uuid16(value: Int): UUID =
            UUID.fromString(String.format("0000%04x-0000-1000-8000-00805f9b34fb", value))
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter
    private val scanner: BluetoothLeScanner? get() = adapter?.bluetoothLeScanner

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _devices = MutableStateFlow<List<BleDeviceItem>>(emptyList())
    val devices: StateFlow<List<BleDeviceItem>> = _devices.asStateFlow()

    private val _statusMessage = MutableStateFlow("未连接")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _receivedFrames = MutableSharedFlow<Pair<Long, ByteArray>>(extraBufferCapacity = 64)
    val receivedFrames: SharedFlow<Pair<Long, ByteArray>> = _receivedFrames.asSharedFlow()

    private var gatt: BluetoothGatt? = null
    private var rxCharacteristic: BluetoothGattCharacteristic? = null
    private var serviceDiscoveryStarted = false
    private val writeQueue = ArrayDeque<ByteArray>()
    private var writeInProgress = false
    private val discovered = linkedMapOf<String, BleDeviceItem>()

    val isBluetoothEnabled: Boolean get() = adapter?.isEnabled == true
    val isBluetoothSupported: Boolean get() = adapter != null

    private val stopScanRunnable = Runnable { stopScan() }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.device.name ?: result.scanRecord?.deviceName ?: "未命名设备"
            val item = BleDeviceItem(name, result.device.address, result.rssi)
            discovered[item.address] = item
            _devices.value = discovered.values.sortedWith(
                compareByDescending<BleDeviceItem> { it.name == TARGET_DEVICE_NAME }
                    .thenByDescending { it.rssi },
            )
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
        }

        override fun onScanFailed(errorCode: Int) {
            mainHandler.removeCallbacks(stopScanRunnable)
            _connectionState.value = ConnectionState.ERROR
            _statusMessage.value = "扫描失败，错误码 $errorCode"
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                _connectionState.value = ConnectionState.DISCOVERING
                _statusMessage.value = "已连接，正在协商 BLE 数据长度…"
                serviceDiscoveryStarted = false
                if (!gatt.requestMtu(185)) {
                    discoverServices(gatt)
                } else {
                    // 部分手机不会回调 onMtuChanged，超时后仍继续发现服务。
                    mainHandler.postDelayed({
                        if (this@BalanceCarBleManager.gatt === gatt && !serviceDiscoveryStarted) {
                            discoverServices(gatt)
                        }
                    }, 1_500L)
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                clearConnection(gatt, if (status == BluetoothGatt.GATT_SUCCESS) "连接已断开" else "连接异常：$status")
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            discoverServices(gatt)
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failAndClose(gatt, "服务发现失败：$status")
                return
            }
            val service = gatt.getService(SERVICE_UUID)
            val rx = service?.getCharacteristic(RX_UUID)
            val tx = service?.getCharacteristic(TX_UUID)
            if (service == null || rx == null || tx == null) {
                failAndClose(gatt, "未找到 FFF0/FFF1/FFF2 服务，请确认连接的是目标小车")
                return
            }
            rxCharacteristic = rx
            if (!gatt.setCharacteristicNotification(tx, true)) {
                failAndClose(gatt, "无法开启 TX 通知")
                return
            }
            val descriptor = tx.getDescriptor(CCCD_UUID)
            if (descriptor == null) {
                failAndClose(gatt, "小车 TX 特征缺少 0x2902 通知描述符")
                return
            }
            val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
            if (!started) failAndClose(gatt, "无法写入通知配置")
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid != CCCD_UUID) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                _connectionState.value = ConnectionState.READY
                _statusMessage.value = "已连接 ${gatt.device.name ?: TARGET_DEVICE_NAME}"
            } else {
                failAndClose(gatt, "通知配置失败：$status")
            }
        }

        @Deprecated("Kept for Android 12 and older")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            publishReceived(characteristic.value ?: byteArrayOf())
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            publishReceived(value)
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            synchronized(this@BalanceCarBleManager) {
                writeInProgress = false
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    writeQueue.clear()
                    _statusMessage.value = "消息发送失败：$status"
                    return
                }
                writeNext()
            }
        }
    }

    fun startScan() {
        if (!isBluetoothSupported) {
            _connectionState.value = ConnectionState.ERROR
            _statusMessage.value = "此手机不支持蓝牙"
            return
        }
        if (!isBluetoothEnabled) {
            _connectionState.value = ConnectionState.ERROR
            _statusMessage.value = "请先打开蓝牙"
            return
        }
        stopScan()
        discovered.clear()
        _devices.value = emptyList()
        _connectionState.value = ConnectionState.SCANNING
        _statusMessage.value = "正在扫描 BLE 设备…"
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner?.startScan(null, settings, scanCallback)
        mainHandler.postDelayed(stopScanRunnable, SCAN_TIMEOUT_MS)
    }

    fun stopScan() {
        mainHandler.removeCallbacks(stopScanRunnable)
        runCatching { scanner?.stopScan(scanCallback) }
        if (_connectionState.value == ConnectionState.SCANNING) {
            _connectionState.value = ConnectionState.DISCONNECTED
            _statusMessage.value = if (_devices.value.isEmpty()) "未发现设备，可重新扫描" else "扫描完成，请选择小车"
        }
    }

    fun connect(address: String) {
        stopScan()
        disconnect()
        val device = runCatching { adapter?.getRemoteDevice(address) }.getOrNull()
        if (device == null) {
            _connectionState.value = ConnectionState.ERROR
            _statusMessage.value = "设备地址无效"
            return
        }
        _connectionState.value = ConnectionState.CONNECTING
        _statusMessage.value = "正在连接 ${device.name ?: address}…"
        gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(appContext, false, gattCallback, android.bluetooth.BluetoothDevice.TRANSPORT_LE)
        } else {
            device.connectGatt(appContext, false, gattCallback)
        }
    }

    @Synchronized
    fun send(value: ByteArray, priority: Boolean = false): Boolean {
        if (_connectionState.value != ConnectionState.READY || value.isEmpty() || value.size > 128) return false
        if (priority) {
            writeQueue.clear()
            writeQueue.addFirst(value.copyOf())
        } else {
            if (writeQueue.size >= 16) return false
            writeQueue.addLast(value.copyOf())
        }
        writeNext()
        return true
    }

    @Synchronized
    fun disconnect() {
        writeQueue.clear()
        writeInProgress = false
        serviceDiscoveryStarted = false
        rxCharacteristic = null
        gatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        gatt = null
        if (_connectionState.value != ConnectionState.DISCONNECTED) {
            _connectionState.value = ConnectionState.DISCONNECTED
            _statusMessage.value = "未连接"
        }
    }

    fun close() {
        stopScan()
        disconnect()
    }

    @Synchronized
    private fun writeNext() {
        if (writeInProgress) return
        val currentGatt = gatt ?: return
        val characteristic = rxCharacteristic ?: return
        val value = writeQueue.poll() ?: return
        writeInProgress = true
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            currentGatt.writeCharacteristic(
                characteristic,
                value,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
            ) == BluetoothGatt.GATT_SUCCESS
        } else {
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            characteristic.value = value
            @Suppress("DEPRECATION")
            currentGatt.writeCharacteristic(characteristic)
        }
        if (!started) {
            writeInProgress = false
            writeQueue.clear()
            _statusMessage.value = "消息未能加入蓝牙发送队列"
        }
    }

    private fun publishReceived(value: ByteArray) {
        _receivedFrames.tryEmit(System.nanoTime() to value.copyOf())
    }

    private fun discoverServices(gatt: BluetoothGatt) {
        if (serviceDiscoveryStarted) return
        serviceDiscoveryStarted = true
        _statusMessage.value = "正在发现小车服务…"
        if (!gatt.discoverServices()) failAndClose(gatt, "无法启动 BLE 服务发现")
    }

    private fun failAndClose(gatt: BluetoothGatt, message: String) {
        _connectionState.value = ConnectionState.ERROR
        _statusMessage.value = message
        clearConnection(gatt, message, preserveError = true)
    }

    @Synchronized
    private fun clearConnection(gatt: BluetoothGatt, message: String, preserveError: Boolean = false) {
        runCatching { gatt.close() }
        if (this.gatt === gatt) this.gatt = null
        rxCharacteristic = null
        writeQueue.clear()
        writeInProgress = false
        serviceDiscoveryStarted = false
        if (!preserveError) _connectionState.value = ConnectionState.DISCONNECTED
        _statusMessage.value = message
    }
}
