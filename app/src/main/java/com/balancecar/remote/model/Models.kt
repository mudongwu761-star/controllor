package com.balancecar.remote.model

enum class ConnectionState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    DISCOVERING,
    READY,
    ERROR,
}

data class BleDeviceItem(
    val name: String,
    val address: String,
    val rssi: Int,
)

enum class DriveCommand(val legacyText: String, val v1Value: String) {
    FORWARD("front", "FRONT"),
    BACKWARD("back", "BACK"),
    LEFT("left", "LEFT"),
    RIGHT("right", "RIGHT"),
    STOP("stop", "STOP"),
}

enum class ProtocolMode {
    LEGACY,
    V1,
}

data class Telemetry(
    val pitchDeg: Float? = null,
    val speed: Float? = null,
    val batteryV: Float? = null,
    val pwmLeft: Int? = null,
    val pwmRight: Int? = null,
    val armed: Boolean? = null,
    val cameraDataValid: Boolean? = null,
    val cameraSequence: Int? = null,
    val trackingActive: Boolean? = null,
    val lineErrorPixels: Int? = null,
    val lineConfidence: Int? = null,
    val trackingTurnTarget: Int? = null,
    val accelerationMinG: Float? = null,
    val accelerationMaxG: Float? = null,
    val jumpState: Int? = null,
    val raw: String = "",
)

enum class ParameterGroup(val title: String) {
    BALANCE("直立环（内环）"),
    SPEED("速度环（外环）"),
    TURN("转向环"),
    VISION("视觉循迹"),
    JUMP("跳台状态机"),
    SAFETY("安全与限制"),
    HARDWARE("硬件方向配置"),
}

data class ParameterSpec(
    val key: String,
    val label: String,
    val unit: String,
    val group: ParameterGroup,
    val min: Float,
    val max: Float,
    val description: String,
)

data class ParameterValue(
    val spec: ParameterSpec,
    val draft: String = "",
    val confirmedValue: Float? = null,
    val error: String? = null,
)

val parameterSpecs = listOf(
    ParameterSpec("balance.angle_offset", "机械平衡角", "°", ParameterGroup.BALANCE, -15f, 15f, "车体能静止直立时的目标倾角偏置"),
    ParameterSpec("balance.kp", "直立 Kp", "PWM/°", ParameterGroup.BALANCE, 0f, 1000f, "倾角误差的比例增益"),
    ParameterSpec("balance.ki", "直立 Ki", "PWM/(°·s)", ParameterGroup.BALANCE, 0f, 500f, "通常从 0 开始，仅用于消除小静差"),
    ParameterSpec("balance.kd", "直立 Kd", "PWM/(°/s)", ParameterGroup.BALANCE, 0f, 100f, "角速度阻尼，建议直接使用陀螺仪角速度"),
    ParameterSpec("speed.kp", "速度 Kp", "°/count", ParameterGroup.SPEED, 0f, 100f, "平均轮速误差到目标倾角的比例增益"),
    ParameterSpec("speed.ki", "速度 Ki", "°/(count·s)", ParameterGroup.SPEED, 0f, 100f, "消除恒定速度偏差"),
    ParameterSpec("speed.filter_alpha", "速度滤波系数", "", ParameterGroup.SPEED, 0f, 0.999f, "越大越平滑但延迟越明显"),
    ParameterSpec("speed.target", "行驶目标速度", "count/s", ParameterGroup.SPEED, 0f, 10000f, "前进/后退按钮使用的速度幅值"),
    ParameterSpec("speed.acceleration_limit", "起步加速度限制", "count/s²", ParameterGroup.SPEED, 0f, 20000f, "0 表示立即切换；正值使目标速度平滑爬升"),
    ParameterSpec("speed.deceleration_limit", "减速限制", "count/s²", ParameterGroup.SPEED, 0f, 20000f, "STOP 或反向时目标速度的最大变化率"),
    ParameterSpec("turn.kp", "转向 Kp", "PWM/(count/s)", ParameterGroup.TURN, 0f, 100f, "左右轮差速误差增益"),
    ParameterSpec("turn.kd", "转向 Kd", "PWM/(°/s)", ParameterGroup.TURN, 0f, 100f, "利用 Z 轴角速度抑制急转振荡"),
    ParameterSpec("turn.target", "转向目标", "count/s", ParameterGroup.TURN, 0f, 10000f, "左转/右转按钮使用的差速幅值"),
    ParameterSpec("tracking.enabled", "启用视觉循迹", "0/1", ParameterGroup.VISION, 0f, 1f, "0 为关闭；1 时仅在前进命令、有效新图像和置信度达标时接管转向"),
    ParameterSpec("tracking.kp", "循迹 Kp", "count/(s·px)", ParameterGroup.VISION, 0f, 1000f, "图像横向偏差转换为左右轮差速目标；先从默认值开始小步调整"),
    ParameterSpec("tracking.kd", "循迹 Kd", "count/px", ParameterGroup.VISION, 0f, 100f, "偏差变化率阻尼；初次调试建议为 0"),
    ParameterSpec("tracking.deadband_pixels", "中线死区", "px", ParameterGroup.VISION, 0f, 20f, "偏差落在此范围内不转向，降低中线附近抖动"),
    ParameterSpec("tracking.max_turn_target", "最大循迹转向", "count/s", ParameterGroup.VISION, 0f, 10000f, "限制视觉循迹给转向环的差速目标"),
    ParameterSpec("tracking.turn_slew_rate", "转向变化率限制", "count/s²", ParameterGroup.VISION, 0f, 50000f, "限制视觉目标的突变；0 表示不限制"),
    ParameterSpec("tracking.min_confidence", "最低有效置信度", "%", ParameterGroup.VISION, 0f, 100f, "低于此值的识别结果不参与控制"),
    ParameterSpec("vision.start_line", "识别起始行", "row", ParameterGroup.VISION, 0f, 119f, "摄像头识别区域起始行；必须小于结束行"),
    ParameterSpec("vision.end_line", "识别结束行", "row", ParameterGroup.VISION, 1f, 120f, "摄像头识别区域结束行；最大为 120"),
    ParameterSpec("vision.line_width", "线宽阈值", "px", ParameterGroup.VISION, 2f, 89f, "下发至摄像头的期望线宽阈值；修改后自动 I²C 回读验证"),
    ParameterSpec("jump.airborne_pwm", "空中 PWM", "PWM", ParameterGroup.JUMP, -4000f, 4000f, "离地后两台电机使用的有符号统一 PWM；实际输出仍受最大 PWM 限制"),
    ParameterSpec("jump.takeoff_max_g", "离地检测最大 G 值", "g", ParameterGroup.JUMP, 0.05f, 1f, "总加速度连续低于该值 3 个控制周期后判定离地"),
    ParameterSpec("jump.landing_min_g", "落地检测最小 G 值", "g", ParameterGroup.JUMP, 0.5f, 8f, "离地后总加速度达到该值时判定落地；必须大于离地阈值"),
    ParameterSpec("jump.stabilize_ms", "落地原地稳定时间", "ms", ParameterGroup.JUMP, 0f, 5000f, "落地后目标速度保持 0、目标倾角保持机械零点的时间"),
    ParameterSpec("jump.recovery_ms", "速度循迹恢复时间", "ms", ParameterGroup.JUMP, 0f, 5000f, "稳定结束后速度与循迹从 0 渐进恢复到正常值的时间"),
    ParameterSpec("limit.max_pwm", "最大 PWM", "", ParameterGroup.SAFETY, 0f, 4000f, "匹配现有 MOTOR_PWM_MAX_DUTY=4000"),
    ParameterSpec("limit.max_lean_angle", "速度环最大倾角", "°", ParameterGroup.SAFETY, 0f, 20f, "限制速度环对直立环目标角的修改"),
    ParameterSpec("safety.fall_angle", "倒车保护角", "°", ParameterGroup.SAFETY, 5f, 60f, "超过该角度立即关闭电机并锁定"),
    ParameterSpec("safety.command_timeout_ms", "遥控超时", "ms", ParameterGroup.SAFETY, 100f, 10000f, "超过时间未收到有效命令时目标速度和转向归零"),
    ParameterSpec("hardware.pitch_sign", "倾角方向", "+1/-1", ParameterGroup.HARDWARE, -1f, 1f, "根据 MPU6050 实际安装方向选择"),
    ParameterSpec("hardware.yaw_sign", "转向角速度方向", "+1/-1", ParameterGroup.HARDWARE, -1f, 1f, "保证从车顶看车头左转时角速度为正"),
    ParameterSpec("hardware.motor_a_sign", "电机 A 方向", "+1/-1", ParameterGroup.HARDWARE, -1f, 1f, "保证正值代表车辆前进"),
    ParameterSpec("hardware.motor_b_sign", "电机 B 方向", "+1/-1", ParameterGroup.HARDWARE, -1f, 1f, "保证正值代表车辆前进"),
    ParameterSpec("hardware.encoder_a_sign", "编码器 A 方向", "+1/-1", ParameterGroup.HARDWARE, -1f, 1f, "保证前进时计数为正"),
    ParameterSpec("hardware.encoder_b_sign", "编码器 B 方向", "+1/-1", ParameterGroup.HARDWARE, -1f, 1f, "保证前进时计数为正"),
)
