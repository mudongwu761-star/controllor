# 两轮平衡车控制系统规划

## 1. 现状与边界

ESP32-S3 固件已经实现 MPU6050 姿态、两路编码器、TB6612 双电机、电池遥测、BLE V1 协议和三级控制环。
正式控制固件默认处于 DISARMED，直立增益默认为 0；配置增益并通过安全角度检查后才允许 ARM。

实物测试已经确认：电机 A 是左轮、电机 B 是右轮、两轮正 PWM 均使车辆前进；左编码器向前为负、
右编码器向前为正，两侧均为 1050 count/轮圈。车体前后倾绕 MPU6050 X 轴，向前倾时 `roll` 和
`gyro_x` 减小；从车顶看左转时 `gyro_z` 为负。

## 2. 推荐控制结构

推荐三级串级结构，并用状态机包住所有控制环：

```text
前进/后退/停止 ─→ 目标轮速 ─→ 速度 PI（20~50 Hz）─→ 目标倾角 ─┐
                                                                  ├→ 直立 PD/PID（200 Hz）─→ 公共 PWM ─┐
MPU6050 ─→ 姿态融合 ─→ 倾角 + 角速度 ──────────────────────────────┘                         ├→ 左/右电机
左转/右转/停止 ─→ 目标差速 ─→ 转向 P/PD（50~100 Hz）─→ 差分 PWM ────────────────────────────┘
编码器 A/B ─→ 方向修正、速度计算和低通滤波 ────────────────────────┘
```

电机混合建议定义为：

```text
pwm_a = clamp(motor_a_sign × (balance_output - turn_output))
pwm_b = clamp(motor_b_sign × (balance_output + turn_output))
```

如果实物左右轮对应关系相反，只调整方向配置，不改控制公式。

### 2.1 姿态估计

- MPU6050 采样与直立环统一使用 200 Hz，使用固定周期调度，不用普通延时累积周期误差。
- 从实际车体前后倾轴选择 `pitch` 或 `roll`，并用 `hardware.pitch_sign` 统一成“向前倾为正”或团队约定的方向。
- 本车使用 `hardware.pitch_sign=-1` 和 `wrap(roll-180°)`，统一成向前倾为正；使用 `hardware.yaw_sign=-1`，统一成左转为正。
- 倾角可使用现有 Madgwick 输出；直立环的 D 项优先直接使用对应陀螺仪角速度，避免对带噪倾角做差分。
- 上电静止时完成陀螺仪零偏校准；校准期间电机必须禁用。

### 2.2 直立环（最内层）

目标是快速抵消倾倒趋势：

```text
angle_error = target_angle - measured_angle
balance_output = Kp × angle_error + Ki × integral(angle_error) - Kd × gyro_rate
target_angle = mechanical_offset + speed_angle_correction
```

最初将 Ki 设为 0，先调成 PD。积分必须有限幅、在输出饱和/倒地/未使能时冻结或清零。

### 2.3 速度环（外层）

先对编码器正方向修正，再计算平均轮速：

```text
speed_a = encoder_a_sign × delta_a / dt
speed_b = encoder_b_sign × delta_b / dt
measured_speed = low_pass((speed_a + speed_b) / 2)
speed_error = target_speed - measured_speed
speed_angle_correction = clamp(speed_Kp × error + speed_Ki × integral(error), ±max_lean_angle)
```

手机方向命令改变的是“命令目标速度”。固件以 `speed.acceleration_limit` 和
`speed.deceleration_limit` 将它斜坡化为“实际速度目标”，再送入速度 PI；因此起步、停车和前后反向
不会让目标倾角阶跃。`DISARM` 不走斜坡，仍立即关闭电机驱动。

“前进/后退”分别把 `target_speed` 设为正/负幅值；“停止”把目标速度和转向都设为 0，
但直立环继续运行。这样车会刹回原位附近，而不是直接倒下。

### 2.4 转向环

左/右转使用差速，建议同时利用编码器差和陀螺仪 Z 轴角速度：

```text
turn_error = target_wheel_difference - (speed_b - speed_a)
turn_output = turn_Kp × turn_error - turn_Kd × gyro_z_rate
```

左转、右转分别设置正负 `target_wheel_difference`；停止将其归零。低速原地转向与行驶中转向可以
先共用同一目标，实测后再分开限幅。

## 3. 安全状态机

| 状态 | 电机输出 | 进入条件 | 允许操作 |
|---|---:|---|---|
| `CALIBRATING` | 0，驱动禁用 | 上电、开始 IMU 校准 | 仅等待/取消 |
| `DISARMED` | 0，驱动禁用 | 校准完成、主动断使能 | 读取/修改参数、ARM |
| `ARMED` | 控制环输出 | 角度在允许范围且收到 ARM | 行驶、停车、调参 |
| `FALLEN` | 0，驱动禁用 | 超过倒车角、电池过低、传感器故障 | 扶正后显式 ARM |
| `FAULT` | 0，驱动禁用 | 初始化/采样/电机异常 | 只允许诊断和复位 |

必须具备的保护：

- 倾角超过 `safety.fall_angle` 立即清零 PWM 并锁定到 `FALLEN`。
- BLE 断开立即将速度、转向归零；若策略要求，可进一步 DISARM。
- V1 模式超过 `safety.command_timeout_ms` 未收到命令或 PING，先将移动目标归零。
- 输出限幅、速度环目标倾角限幅、所有积分抗饱和。
- 传感器读失败连续达到阈值、电池欠压或任务超期时断使能。
- 重新 ARM 前清空所有积分器、滤波器历史和上次误差。

## 4. 参数清单

| 参数键 | 控制环 | 含义 | 单位 | 应用校验范围 | 初始策略 |
|---|---|---|---|---:|---|
| `balance.angle_offset` | 直立 | 机械平衡角 | ° | -15~15 | 实物静态测定 |
| `balance.kp` | 直立 | 倾角比例增益 | PWM/° | 0~1000 | 从小到大 |
| `balance.ki` | 直立 | 倾角积分增益 | PWM/(°·s) | 0~500 | 初始为 0 |
| `balance.kd` | 直立 | 角速度阻尼增益 | PWM/(°/s) | 0~100 | 从小到大 |
| `speed.kp` | 速度 | 轮速比例增益 | °/count | 0~100 | 直立稳定后再调 |
| `speed.ki` | 速度 | 轮速积分增益 | °/(count·s) | 0~100 | 最后少量加入 |
| `speed.filter_alpha` | 速度 | 一阶低通历史权重 | 1 | 0~0.999 | 按噪声/延迟实测 |
| `speed.target` | 速度 | 按钮使用的速度幅值 | count/s | 0~10000 | 先低速 |
| `speed.acceleration_limit` | 速度 | 起步目标速度变化率 | count/s² | 0~20000 | 先使用 100~200 |
| `speed.deceleration_limit` | 速度 | 停车/反向速度变化率 | count/s² | 0~20000 | 可略大于起步值 |
| `turn.kp` | 转向 | 差速比例增益 | PWM/(count/s) | 0~100 | 低速架空调试 |
| `turn.kd` | 转向 | Z 轴角速度阻尼 | PWM/(°/s) | 0~100 | 按振荡情况加入 |
| `turn.target` | 转向 | 按钮使用的差速幅值 | count/s | 0~10000 | 先小后大 |
| `limit.max_pwm` | 限制 | 双电机最大输出 | PWM | 0~4000 | 首调显著低于 4000 |
| `limit.max_lean_angle` | 限制 | 速度环最大目标倾角 | ° | 0~20 | 首调使用小角度 |
| `safety.fall_angle` | 安全 | 倒地判定角 | ° | 5~60 | 结合车架实测 |
| `safety.command_timeout_ms` | 安全 | 心跳超时时间 | ms | 100~10000 | 大于 2 个心跳周期 |
| `hardware.pitch_sign` | 硬件 | 倾角方向 | ±1 | -1 或 +1 | 手动前倾观察数据 |
| `hardware.yaw_sign` | 硬件 | 转向角速度方向 | ±1 | -1 或 +1 | 手动左转观察 Z 轴数据 |
| `hardware.motor_a_sign` | 硬件 | A 电机正方向 | ±1 | -1 或 +1 | 架空单轮测试 |
| `hardware.motor_b_sign` | 硬件 | B 电机正方向 | ±1 | -1 或 +1 | 架空单轮测试 |
| `hardware.encoder_a_sign` | 硬件 | A 编码器正方向 | ±1 | -1 或 +1 | 正向转轮看计数 |
| `hardware.encoder_b_sign` | 硬件 | B 编码器正方向 | ±1 | -1 或 +1 | 正向转轮看计数 |

范围是手机端的误输入保护，不是推荐参数。PID 量纲取决于嵌入式端最终如何归一化编码器、PWM 和周期。

## 5. 推荐调参顺序

1. **断使能检查方向**：架空轮子，确认前倾角符号、两电机正向、两编码器正向；任何一个方向错都先改 sign。
2. **设置安全限制**：较小 `max_pwm`、较小 `max_lean_angle`，验证倒地保护能可靠关断。
3. **只调直立 Kp**：Ki=0、Kd=0、速度环和转向环关闭。逐步增加到能明显扶正但开始高频振荡。
4. **加入直立 Kd**：增加阻尼，直到摆动快速收敛；若噪声导致电机啸叫，检查陀螺仪滤波和机械振动。
5. **校准机械平衡角**：微调 `angle_offset`，让车在速度目标为 0 时不持续向一侧跑。
6. **开启速度 PI**：先 Kp 后 Ki，并始终限制输出到小的目标倾角。
7. **调转向环**：先原地低速测试 Kp，再按需要加入陀螺仪 Z 轴阻尼 Kd。
8. **提高性能边界**：最后才逐步增加目标速度、转向幅值、PWM 和最大倾角。
9. **保存参数**：稳定验证后再写 NVS；保留一套已知可恢复的安全默认值。

每次只改一个参数，每次记录“修改前值、修改后值、现象”，不要一次同时改多个环。
