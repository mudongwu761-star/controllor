package com.balancecar.remote

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.balancecar.remote.ble.BalanceCarBleManager
import com.balancecar.remote.model.DriveCommand
import com.balancecar.remote.model.ConnectionState
import com.balancecar.remote.model.ParameterValue
import com.balancecar.remote.model.ProtocolMode
import com.balancecar.remote.model.Telemetry
import com.balancecar.remote.model.parameterSpecs
import com.balancecar.remote.protocol.IncomingFrame
import com.balancecar.remote.protocol.ProtocolCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val ble = BalanceCarBleManager(application)
    private val codec = ProtocolCodec()

    val connectionState = ble.connectionState
    val devices = ble.devices
    val statusMessage = ble.statusMessage
    val isBluetoothSupported: Boolean get() = ble.isBluetoothSupported
    val isBluetoothEnabled: Boolean get() = ble.isBluetoothEnabled

    private val _protocolMode = MutableStateFlow(ProtocolMode.V1)
    val protocolMode: StateFlow<ProtocolMode> = _protocolMode.asStateFlow()

    private val _parameters = MutableStateFlow(parameterSpecs.map { ParameterValue(it) })
    val parameters: StateFlow<List<ParameterValue>> = _parameters.asStateFlow()

    private val _telemetry = MutableStateFlow(Telemetry())
    val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    private val _lastResponse = MutableStateFlow("尚未收到小车回传")
    val lastResponse: StateFlow<String> = _lastResponse.asStateFlow()

    init {
        viewModelScope.launch {
            ble.receivedFrames.collect { timestamped ->
                handleIncoming(timestamped.second)
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(500)
                if (ble.connectionState.value == ConnectionState.READY &&
                    _protocolMode.value == ProtocolMode.V1
                ) {
                    ble.send(codec.ping())
                }
            }
        }
    }

    fun startScan() = ble.startScan()
    fun stopScan() = ble.stopScan()
    fun connect(address: String) = ble.connect(address)
    fun disconnect() = ble.disconnect()

    fun setProtocolMode(mode: ProtocolMode) {
        _protocolMode.value = mode
    }

    fun drive(command: DriveCommand) {
        val payload = when (_protocolMode.value) {
            ProtocolMode.LEGACY -> codec.legacyDrive(command)
            ProtocolMode.V1 -> codec.drive(command)
        }
        if (!ble.send(payload, priority = command == DriveCommand.STOP)) {
            _lastResponse.value = "发送失败：蓝牙尚未就绪或队列繁忙"
        }
    }

    fun arm() = send(codec.arm())

    fun prepareJump() = send(codec.prepareJump())

    fun cancelJump() = send(codec.cancelJump())

    fun resetAccelerationExtrema() = send(codec.resetAccelerationExtrema())

    fun emergencyDisarm() {
        // 先发送当前固件也能识别的 stop，再发送 V1 断使能请求。
        ble.send(codec.legacyDrive(DriveCommand.STOP), priority = true)
        send(codec.disarm())
    }

    fun requestAllParameters() = send(codec.getAllParameters())
    fun saveParameters() = send(codec.saveParameters())
    fun restoreDefaults() = send(codec.restoreParameters())

    fun updateParameterDraft(key: String, draft: String) {
        _parameters.value = _parameters.value.map { current ->
            if (current.spec.key == key) current.copy(draft = draft, error = null) else current
        }
    }

    fun sendParameter(key: String) {
        val current = _parameters.value.firstOrNull { it.spec.key == key } ?: return
        val value = current.draft.toFloatOrNull()
        val error = when {
            value == null || !value.isFinite() -> "请输入有效数字"
            value < current.spec.min || value > current.spec.max ->
                "范围 ${current.spec.min.toCompactString()} ～ ${current.spec.max.toCompactString()}"
            current.spec.key.endsWith("_sign") && value != -1f && value != 1f -> "方向只能填 -1 或 +1"
            else -> null
        }
        if (error != null) {
            _parameters.value = _parameters.value.map {
                if (it.spec.key == key) it.copy(error = error) else it
            }
            return
        }
        send(codec.setParameter(key, value!!))
    }

    private fun send(payload: ByteArray) {
        if (!ble.send(payload)) _lastResponse.value = "发送失败：蓝牙尚未就绪"
    }

    private fun handleIncoming(bytes: ByteArray) {
        when (val frame = codec.parse(bytes)) {
            is IncomingFrame.Ack -> {
                _lastResponse.value = if (frame.ok) "成功：${frame.message}" else "小车拒绝：${frame.message}"
            }
            is IncomingFrame.Parameter -> {
                _parameters.value = _parameters.value.map { current ->
                    if (current.spec.key == frame.key) {
                        current.copy(
                            draft = frame.value.toCompactString(),
                            confirmedValue = frame.value,
                            error = null,
                        )
                    } else current
                }
                _lastResponse.value = "已回读 ${frame.key} = ${frame.value.toCompactString()}"
            }
            is IncomingFrame.TelemetryFrame -> _telemetry.value = frame.telemetry
            is IncomingFrame.Unknown -> _lastResponse.value = "收到原始消息：${frame.raw}"
        }
    }

    override fun onCleared() {
        ble.close()
        super.onCleared()
    }
}

private fun Float.toCompactString(): String =
    if (this % 1f == 0f) toInt().toString() else toString()
