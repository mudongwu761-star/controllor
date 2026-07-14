package com.balancecar.remote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balancecar.remote.MainViewModel
import com.balancecar.remote.ble.BalanceCarBleManager
import com.balancecar.remote.model.BleDeviceItem
import com.balancecar.remote.model.ConnectionState
import com.balancecar.remote.model.DriveCommand
import com.balancecar.remote.model.ParameterGroup
import com.balancecar.remote.model.ParameterValue
import com.balancecar.remote.model.ProtocolMode
import com.balancecar.remote.model.Telemetry

private enum class AppPage(val title: String, val icon: ImageVector) {
    CONTROL("遥控", Icons.Default.DirectionsCar),
    PARAMETERS("调参", Icons.Default.Build),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BalanceCarApp(viewModel: MainViewModel, onScanRequest: () -> Unit) {
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val devices by viewModel.devices.collectAsStateWithLifecycle()
    val status by viewModel.statusMessage.collectAsStateWithLifecycle()
    val protocolMode by viewModel.protocolMode.collectAsStateWithLifecycle()
    val parameters by viewModel.parameters.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val lastResponse by viewModel.lastResponse.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pageIndex by remember { mutableIntStateOf(0) }

    BalanceCarTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("平衡车遥控器", fontWeight = FontWeight.SemiBold)
                            Text(status, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    },
                    actions = {
                        ConnectionIndicator(connectionState)
                        if (connectionState == ConnectionState.READY) {
                            IconButton(onClick = viewModel::disconnect) {
                                Icon(Icons.Default.PowerSettingsNew, contentDescription = "断开连接")
                            }
                        }
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    AppPage.entries.forEachIndexed { index, page ->
                        NavigationBarItem(
                            selected = pageIndex == index,
                            onClick = { pageIndex = index },
                            icon = { Icon(page.icon, contentDescription = null) },
                            label = { Text(page.title) },
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { innerPadding ->
            when (AppPage.entries[pageIndex]) {
                AppPage.CONTROL -> ControlPage(
                    modifier = Modifier.padding(innerPadding),
                    connectionState = connectionState,
                    devices = devices,
                    protocolMode = protocolMode,
                    telemetry = telemetry,
                    onScan = onScanRequest,
                    onConnect = viewModel::connect,
                    onDrive = viewModel::drive,
                    onArm = viewModel::arm,
                    onPrepareJump = viewModel::prepareJump,
                    onCancelJump = viewModel::cancelJump,
                    onResetAccelerationExtrema = viewModel::resetAccelerationExtrema,
                    onEmergencyDisarm = viewModel::emergencyDisarm,
                )
                AppPage.PARAMETERS -> ParametersPage(
                    modifier = Modifier.padding(innerPadding),
                    connectionState = connectionState,
                    protocolMode = protocolMode,
                    parameters = parameters,
                    lastResponse = lastResponse,
                    onModeChange = viewModel::setProtocolMode,
                    onDraftChange = viewModel::updateParameterDraft,
                    onSendParameter = viewModel::sendParameter,
                    onReadAll = viewModel::requestAllParameters,
                    onSave = viewModel::saveParameters,
                    onRestore = viewModel::restoreDefaults,
                )
            }
        }
    }
}

@Composable
private fun ConnectionIndicator(state: ConnectionState) {
    val color = when (state) {
        ConnectionState.READY -> Color(0xFF168352)
        ConnectionState.ERROR -> MaterialTheme.colorScheme.error
        ConnectionState.CONNECTING, ConnectionState.DISCOVERING, ConnectionState.SCANNING ->
            MaterialTheme.colorScheme.tertiary
        ConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.outline
    }
    if (state == ConnectionState.CONNECTING || state == ConnectionState.DISCOVERING || state == ConnectionState.SCANNING) {
        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = color)
    } else {
        Icon(Icons.Default.Bluetooth, contentDescription = null, tint = color)
    }
}

@Composable
private fun ControlPage(
    modifier: Modifier,
    connectionState: ConnectionState,
    devices: List<BleDeviceItem>,
    protocolMode: ProtocolMode,
    telemetry: Telemetry,
    onScan: () -> Unit,
    onConnect: (String) -> Unit,
    onDrive: (DriveCommand) -> Unit,
    onArm: () -> Unit,
    onPrepareJump: () -> Unit,
    onCancelJump: () -> Unit,
    onResetAccelerationExtrema: () -> Unit,
    onEmergencyDisarm: () -> Unit,
) {
    val ready = connectionState == ConnectionState.READY
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!ready) DeviceConnectionCard(connectionState, devices, onScan, onConnect)
        else TelemetryCard(telemetry, onResetAccelerationExtrema)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("行驶控制", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("点击一次持续执行，点击停止让目标速度归零", style = MaterialTheme.typography.bodySmall)
                DirectionButton("前进", Icons.Default.KeyboardArrowUp, ready) { onDrive(DriveCommand.FORWARD) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DirectionButton(
                        "左转",
                        Icons.Default.KeyboardArrowLeft,
                        ready,
                        modifier = Modifier.weight(1f).height(64.dp),
                    ) { onDrive(DriveCommand.LEFT) }
                    Button(
                        onClick = { onDrive(DriveCommand.STOP) },
                        enabled = ready,
                        modifier = Modifier.weight(1.15f).height(64.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("停止")
                    }
                    DirectionButton(
                        "右转",
                        Icons.Default.KeyboardArrowRight,
                        ready,
                        modifier = Modifier.weight(1f).height(64.dp),
                    ) { onDrive(DriveCommand.RIGHT) }
                }
                DirectionButton("后退", Icons.Default.KeyboardArrowDown, ready) { onDrive(DriveCommand.BACKWARD) }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("跳台控制", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("当前用于手动测试；以后视觉或距离模块会调用同一个准备接口。")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = onPrepareJump,
                        enabled = ready && protocolMode == ProtocolMode.V1,
                    ) { Text("准备跳台") }
                    OutlinedButton(
                        onClick = onCancelJump,
                        enabled = ready && protocolMode == ProtocolMode.V1 && telemetry.jumpState == 1,
                    ) { Text("取消准备") }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("安全控制", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("“停止”应保持自平衡，仅把速度与转向目标归零；“紧急断使能”才关闭电机输出。")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(onClick = onArm, enabled = ready && protocolMode == ProtocolMode.V1) {
                        Text("启用平衡")
                    }
                    Button(
                        onClick = onEmergencyDisarm,
                        enabled = ready,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) { Text("紧急断使能") }
                }
            }
        }

        if (protocolMode == ProtocolMode.LEGACY) {
            NoticeCard("兼容模式仅发送纯文本方向命令；正式平衡控制、ARM、调参和遥测请使用 V1。")
        }
    }
}

@Composable
private fun DeviceConnectionCard(
    state: ConnectionState,
    devices: List<BleDeviceItem>,
    onScan: () -> Unit,
    onConnect: (String) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("连接 ESP32-S3 小车", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("目标名称：${BalanceCarBleManager.TARGET_DEVICE_NAME}", style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = onScan, enabled = state != ConnectionState.CONNECTING && state != ConnectionState.DISCOVERING) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(5.dp))
                    Text(if (state == ConnectionState.SCANNING) "扫描中" else "扫描")
                }
            }
            if (devices.isEmpty()) {
                Text("请先给小车上电，再点击扫描。ESP32-S3 BLE 无需在系统设置中预先配对。")
            } else {
                devices.take(8).forEach { device ->
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(device.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${device.address} · RSSI ${device.rssi} dBm", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(onClick = { onConnect(device.address) }) { Text("连接") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DirectionButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    modifier: Modifier = Modifier.size(width = 96.dp, height = 64.dp),
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
    ) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(3.dp))
        Text(label)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TelemetryCard(telemetry: Telemetry, onResetAccelerationExtrema: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("实时状态", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusValue("倾角", telemetry.pitchDeg?.let { "%.2f°".format(it) } ?: "--")
                StatusValue("速度", telemetry.speed?.let { "%.1f".format(it) } ?: "--")
                StatusValue("电池", telemetry.batteryV?.let { "%.2f V".format(it) } ?: "--")
                StatusValue("PWM A", telemetry.pwmLeft?.toString() ?: "--")
                StatusValue("PWM B", telemetry.pwmRight?.toString() ?: "--")
                StatusValue("平衡", telemetry.armed?.let { if (it) "已启用" else "未启用" } ?: "--")
                StatusValue("摄像头帧", telemetry.cameraDataValid?.let { if (it) "有效" else "无效" } ?: "--")
                StatusValue("视觉帧序号", telemetry.cameraSequence?.toString() ?: "--")
                StatusValue("循迹", telemetry.trackingActive?.let { if (it) "正在控制" else "未接管" } ?: "--")
                StatusValue("线偏差", telemetry.lineErrorPixels?.let { "$it px" } ?: "--")
                StatusValue("线置信度", telemetry.lineConfidence?.let { "$it%" } ?: "--")
                StatusValue("循迹转向", telemetry.trackingTurnTarget?.toString() ?: "--")
                StatusValue("最小 G 值", telemetry.accelerationMinG?.let { "%.3f g".format(it) } ?: "--")
                StatusValue("最大 G 值", telemetry.accelerationMaxG?.let { "%.3f g".format(it) } ?: "--")
                StatusValue("跳台状态", telemetry.jumpState.toJumpStateLabel())
            }
            OutlinedButton(onClick = onResetAccelerationExtrema) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(5.dp))
                Text("清零 G 值统计")
            }
        }
    }
}

private fun Int?.toJumpStateLabel(): String = when (this) {
    0 -> "正常"
    1 -> "已准备"
    2 -> "空中"
    3 -> "落地稳定"
    4 -> "渐进恢复"
    else -> "--"
}

@Composable
private fun StatusValue(label: String, value: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(value, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParametersPage(
    modifier: Modifier,
    connectionState: ConnectionState,
    protocolMode: ProtocolMode,
    parameters: List<ParameterValue>,
    lastResponse: String,
    onModeChange: (ProtocolMode) -> Unit,
    onDraftChange: (String, String) -> Unit,
    onSendParameter: (String) -> Unit,
    onReadAll: () -> Unit,
    onSave: () -> Unit,
    onRestore: () -> Unit,
) {
    val ready = connectionState == ConnectionState.READY
    var confirmRestore by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("协议模式", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = protocolMode == ProtocolMode.LEGACY,
                            onClick = { onModeChange(ProtocolMode.LEGACY) },
                            label = { Text("旧固件兼容") },
                        )
                        FilterChip(
                            selected = protocolMode == ProtocolMode.V1,
                            onClick = { onModeChange(ProtocolMode.V1) },
                            label = { Text("V1 完整协议") },
                        )
                    }
                    Text(
                        if (protocolMode == ProtocolMode.LEGACY) "方向使用纯文本命令；ARM、调参、确认和遥测仍需切换到 V1。"
                        else "方向、调参、确认和遥测均使用带序号的 V1 帧。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(onClick = onReadAll, enabled = ready) { Text("读取全部") }
                        FilledTonalButton(onClick = onSave, enabled = ready) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("重新写入全部")
                        }
                        OutlinedButton(onClick = { confirmRestore = true }, enabled = ready) { Text("恢复默认") }
                    }
                    Text(lastResponse, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        ParameterGroup.entries.forEach { group ->
            item {
                Text(group.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            items(parameters.filter { it.spec.group == group }, key = { it.spec.key }) { parameter ->
                ParameterCard(parameter, ready, onDraftChange, onSendParameter)
            }
        }

        item {
            NoticeCard("“发送”只修改车端运行参数；确认效果后点击“重新写入全部”保存到 NVS。首次调试请架空车轮，并严格按控制系统文档的顺序调节。")
        }
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("恢复默认参数？") },
            text = { Text("该操作会请求小车恢复嵌入式端定义的默认值。应用本身没有擅自设定默认 PID。") },
            confirmButton = {
                Button(onClick = { confirmRestore = false; onRestore() }) { Text("确认恢复") }
            },
            dismissButton = { OutlinedButton(onClick = { confirmRestore = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ParameterCard(
    parameter: ParameterValue,
    enabled: Boolean,
    onDraftChange: (String, String) -> Unit,
    onSend: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(parameter.spec.label, fontWeight = FontWeight.SemiBold)
                    Text(parameter.spec.key, style = MaterialTheme.typography.labelSmall)
                }
                parameter.confirmedValue?.let {
                    Text("车端值 $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(parameter.spec.description, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = parameter.draft,
                    onValueChange = { onDraftChange(parameter.spec.key, it) },
                    modifier = Modifier.weight(1f),
                    label = { Text(parameter.spec.unit.ifBlank { "数值" }) },
                    supportingText = {
                        Text(parameter.error ?: "允许 ${parameter.spec.min} ～ ${parameter.spec.max}")
                    },
                    isError = parameter.error != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus(); onSend(parameter.spec.key) }),
                )
                Button(onClick = { onSend(parameter.spec.key) }, enabled = enabled) { Text("发送") }
            }
        }
    }
}

@Composable
private fun NoticeCard(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Text(text, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
