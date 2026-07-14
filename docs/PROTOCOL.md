# BLE 消息协议总表

## 1. BLE GATT 基础

这些值来自现有 ESP32-S3 固件，安卓端已经按此实现。

| 项目 | 值 | 方向 | 用途 |
|---|---|---|---|
| 广播名称 | `ESP32S3_BLE_NUM` | 小车 → 手机 | 扫描列表识别目标设备 |
| Service UUID | `0xFFF0` | — | 自定义平衡车服务 |
| RX Characteristic | `0xFFF1` | 手机 → 小车 | Write / Write Without Response；应用使用 Write With Response |
| TX Characteristic | `0xFFF2` | 小车 → 手机 | Notify / Indicate；应用连接后写 CCCD 开启通知 |
| CCCD | `0x2902` | 手机 → 小车 | 写 `0x0001` 开启 Notify |
| 单帧上限 | 128 bytes | 双向 | 与现有 `BLUE_MAX_VALUE_LENGTH` 一致 |
| 字符编码 | UTF-8（协议字段限 ASCII） | 双向 | 每次 GATT 写入/通知承载一条完整消息，不拼包 |

现有广播包没有携带 Service UUID，所以安卓扫描不能只用 `0xFFF0` 做硬过滤；应用扫描全部 BLE 设备，
将目标名称排在最前，并在连接后校验服务和两个特征。

## 2. 当前固件兼容消息

这类消息没有版本、序号、确认或参数，大小写按表中小写发送。

| 消息文本 | 方向 | 当前固件状态 | 语义 |
|---|---|---|---|
| `front` | 手机 → 小车 | 已支持 | 锁存正目标速度 |
| `back` | 手机 → 小车 | 已支持 | 锁存负目标速度 |
| `stop` | 手机 → 小车 | 已支持 | 速度和转向目标归零，直立环继续工作 |
| `left` | 手机 → 小车 | 已支持 | 锁存左转差速目标 |
| `right` | 手机 → 小车 | 已支持 | 锁存右转差速目标 |

当前固件断开 BLE 或命令超时时会把速度和转向目标归零，但已 ARM 时仍保持直立；紧急停止应使用 DISARM。

## 3. V1 帧格式

```text
V1|sequence|category|operation|field...
```

- `|` 是字段分隔符；字段中禁止出现 `|`、`;`、CR、LF。
- `sequence` 是手机生成的 1~65535 序号，到 65535 后回到 1；周期遥测固定使用 0。
- 每条请求使用相同序号返回 ACK 或参数值，便于手机匹配。
- 数值使用十进制点号，不带单位，例如 `12.5`。
- BLE 自带 CRC 和重传；应用又使用 Write With Response，因此协议不再重复增加校验和。
- 一次 GATT Write/Notify 就是一帧，禁止把两帧拼在同一个 characteristic value 中。

## 4. 手机 → 小车消息

表中的 `<seq>` 代表请求序号，尖括号内容是变量。

| 消息格式 | 触发来源 | 小车处理要求 | 是否 ACK |
|---|---|---|---|
| `V1\|<seq>\|CMD\|MOVE\|FRONT` | 前进 | 锁存正目标速度，转向目标归零 | 是 |
| `V1\|<seq>\|CMD\|MOVE\|BACK` | 后退 | 锁存负目标速度，转向目标归零 | 是 |
| `V1\|<seq>\|CMD\|MOVE\|LEFT` | 左转 | 锁存左转差速目标；速度目标策略由车端定义 | 是 |
| `V1\|<seq>\|CMD\|MOVE\|RIGHT` | 右转 | 锁存右转差速目标 | 是 |
| `V1\|<seq>\|CMD\|MOVE\|STOP` | 停止 | 速度和转向目标归零，保持直立环 | 是 |
| `V1\|<seq>\|SYS\|ARM` | 启用平衡 | 通过安全检查后进入 ARMED | 是 |
| `V1\|<seq>\|SYS\|DISARM` | 紧急断使能 | 立即清零 PWM、禁用驱动、清积分 | 是 |
| `V1\|<seq>\|SYS\|PING` | 500 ms 心跳 | 刷新连接看门狗，不改变运动目标 | 可省略 |
| `V1\|<seq>\|JUMP\|PREPARE` | 手动测试/未来元素检测器 | 进入跳台准备态并持续保存最新轮速和 PWM | 是 |
| `V1\|<seq>\|JUMP\|CANCEL` | 取消准备 | 仅在尚未离地的 PREPARED 状态返回正常态 | 是 |
| `V1\|<seq>\|IMU\|RESET_G_EXTREMA` | APP清零按钮 | 清空累计最小/最大 G 值，下一次控制采样重新开始统计 | 是 |
| `V1\|<seq>\|PARAM\|GET\|ALL` | 读取全部 | 每个参数各返回一条 VALUE | 最后返回 ACK |
| `V1\|<seq>\|PARAM\|GET\|<key>` | 读取单项 | 返回指定参数 VALUE | 错误时 ACK ERR |
| `V1\|<seq>\|PARAM\|SET\|<key>\|<value>` | 发送参数 | 校验范围并更新运行值；需要 SAVE 才写入 NVS | 是 |
| `V1\|<seq>\|PARAM\|SAVE` | 重新保存 | 将全部当前运行值重新写入 NVS，用于手动复核 | 是 |
| `V1\|<seq>\|PARAM\|DEFAULTS` | 恢复默认 | DISARM 后恢复车端编译时安全默认值；需要 SAVE 才写入 NVS | 是 |

示例：

```text
V1|42|PARAM|SET|balance.kp|36.5
```

## 5. 小车 → 手机消息

| 消息格式 | 用途 | 手机行为 |
|---|---|---|
| `V1\|<seq>\|ACK\|OK\|<message>` | 请求成功 | 显示成功信息 |
| `V1\|<seq>\|ACK\|ERR\|<reason>` | 请求失败 | 显示拒绝原因，不更新确认值 |
| `V1\|<seq>\|PARAM\|VALUE\|<key>\|<value>` | 参数回读 | 更新输入框和“车端值” |
| `V1\|0\|TEL\|p=<f>;s=<f>;b=<f>;a=<i>;c=<i>;r=<0/1>;t=<0/1>;l=<i>;f=<u>;u=<i>;gn=<f>;gx=<f>;j=<i>` | 周期遥测 | `gn/gx` 是清零后累计的最小/最大总加速度；`j` 是跳台状态 0~4 |

推荐错误原因使用稳定短码，后面可附文字，例如：

| 原因码 | 含义 |
|---|---|
| `BAD_FRAME` | 字段数量、版本或格式错误 |
| `UNKNOWN_COMMAND` | 未知类别或操作 |
| `UNKNOWN_PARAM` | 参数键不存在 |
| `OUT_OF_RANGE` | 参数超出车端安全范围 |
| `NOT_SAFE` | 当前倾角/故障状态不允许 ARM |
| `BUSY` | 正在校准、保存或执行互斥操作 |
| `NVS_ERROR` | 参数持久化失败 |

示例：

```text
V1|42|ACK|OK|applied
V1|43|ACK|ERR|OUT_OF_RANGE
V1|44|PARAM|VALUE|balance.kp|36.5
V1|0|TEL|p=0.42;s=1.5;b=11.7;a=183;c=179;r=1;t=1;l=-6;f=88;u=60;gn=0.238;gx=2.714;j=0
```

## 6. 参数键表

| 参数键 | 类型 | 手机允许范围 | 说明 |
|---|---|---:|---|
| `balance.angle_offset` | float | -15~15 | 机械平衡角，° |
| `balance.kp` | float | 0~1000 | 直立比例增益 |
| `balance.ki` | float | 0~500 | 直立积分增益 |
| `balance.kd` | float | 0~100 | 直立角速度阻尼 |
| `speed.kp` | float | 0~100 | 速度比例增益 |
| `speed.ki` | float | 0~100 | 速度积分增益 |
| `speed.filter_alpha` | float | 0~0.999 | 速度低通历史权重 |
| `speed.target` | float | 0~10000 | 前后行驶目标速度幅值 |
| `speed.acceleration_limit` | float | 0~20000 | 目标速度起步变化率；0 表示不使用斜坡 |
| `speed.deceleration_limit` | float | 0~20000 | STOP 或反向时目标速度变化率；DISARM 仍立即断使能 |
| `turn.kp` | float | 0~100 | 转向差速比例增益 |
| `turn.kd` | float | 0~100 | 转向角速度阻尼 |
| `turn.target` | float | 0~10000 | 左右转向目标幅值 |
| `tracking.enabled` | 0/1 | 0~1 | 视觉循迹总开关；仅前进、有有效新图像且置信度达标时接管转向 |
| `tracking.kp` | float | 0~1000 | 像素偏差到差速目标的比例增益 |
| `tracking.kd` | float | 0~100 | 像素偏差变化率阻尼；首次调试设为 0 |
| `tracking.deadband_pixels` | float | 0~20 | 中线死区，范围内不转向 |
| `tracking.max_turn_target` | float | 0~10000 | 视觉循迹差速目标限幅 |
| `tracking.turn_slew_rate` | float | 0~50000 | 转向目标变化率限制，0 为不限制 |
| `tracking.min_confidence` | float | 0~100 | 允许参与控制的最低视觉置信度 |
| `vision.start_line` | integer | 0~119 | 摄像头处理区域开始行，必须小于结束行 |
| `vision.end_line` | integer | 1~120 | 摄像头处理区域结束行 |
| `vision.line_width` | integer | 2~89 | 下发至摄像头并回读验证的线宽阈值 |
| `jump.airborne_pwm` | float/int | -4000~4000 | 空中两台电机的统一有符号 PWM，仍受 `limit.max_pwm` 限制 |
| `jump.takeoff_max_g` | float | 0.05~1 | 连续 3 个 5 ms 周期低于此值判定离地 |
| `jump.landing_min_g` | float | 0.5~8 | 离地后达到此冲击值判定落地，必须大于离地阈值 |
| `jump.stabilize_ms` | float/int | 0~5000 | 落地后速度目标为 0、倾角目标为机械零点的时间 |
| `jump.recovery_ms` | float/int | 0~5000 | 速度与循迹从 0 渐进恢复的时间 |
| `limit.max_pwm` | float/int | 0~4000 | 电机 PWM 上限 |
| `limit.max_lean_angle` | float | 0~20 | 速度环目标倾角限幅，° |
| `safety.fall_angle` | float | 5~60 | 倒地保护角，° |
| `safety.command_timeout_ms` | float/int | 100~10000 | 心跳超时，ms |
| `hardware.pitch_sign` | int | -1 或 +1 | 倾角正方向 |
| `hardware.yaw_sign` | int | -1 或 +1 | 转向角速度正方向 |
| `hardware.motor_a_sign` | int | -1 或 +1 | A 电机正方向 |
| `hardware.motor_b_sign` | int | -1 或 +1 | B 电机正方向 |
| `hardware.encoder_a_sign` | int | -1 或 +1 | A 编码器正方向 |
| `hardware.encoder_b_sign` | int | -1 或 +1 | B 编码器正方向 |

手机范围是第一层输入保护；嵌入式端必须独立重复校验，不能信任手机传入值。

## 7. 时序与失效处理

1. 手机连接 GATT，发现 `FFF0` 服务并开启 `FFF2` 通知。
2. V1 模式下手机每 500 ms 发送一次 PING。
3. 方向按钮单击后目标在小车端锁存，直到另一条 MOVE 或 STOP 到达；不依赖长按。
4. `command_timeout_ms` 内没有 PING/有效命令，小车把速度和转向目标归零。
5. BLE 断开，小车立即停车；是否进一步 DISARM 由安全策略决定。
6. SET 只改 RAM；SAVE 才写 NVS，避免调参时频繁擦写闪存。
7. 遥测建议 10~20 Hz，不要占用 200 Hz 控制任务；由低优先级任务读取控制快照并发送。

跳台状态 `j`：`0=IDLE`、`1=PREPARED`、`2=AIRBORNE`、`3=STABILIZING`、`4=RECOVERING`。未来视觉或距离模块只负责触发 PREPARE；离地、落地和恢复均由主控制状态机完成。
