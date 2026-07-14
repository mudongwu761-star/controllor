# ESP32-S3 两轮平衡车安卓遥控器

这是一个通过 BLE GATT 控制 `D:\balenc_car\my_balance_car` 固件的原生 Android 应用，
手机端与嵌入式端共同遵循 `docs/PROTOCOL.md` 中的 V1 协议。

## 当前已实现

- 扫描并连接 `ESP32S3_BLE_NUM`
- 使用固件现有的 `0xFFF0 / 0xFFF1 / 0xFFF2` 服务和特征
- 前进、后退、左转、右转、停止均为单击锁存，不需要长按
- “停止”和“紧急断使能”分开，避免平衡车因普通停车而失去自平衡
- 当前固件兼容协议与 V1 完整协议可切换
- 参数读取、修改、范围校验、保存、恢复入口
- 倾角、速度、电池、双路 PWM、累计最小/最大 G 值、跳台状态和平衡使能状态显示
- 最小/最大 G 值清零并立即重新统计
- 跳台手动准备/取消入口，以及空中 PWM、离地/落地阈值和恢复时序参数
- V1 模式每 500 ms 发送心跳

旧固件兼容模式仍可发送纯文本方向命令；当前配套固件应使用 V1 模式，以支持 ARM、完整方向控制、
跳台状态机、参数读写、确认与周期遥测。

## 零基础环境配置

1. 从 [Android Studio 官方页面](https://developer.android.com/studio) 下载最新稳定版并安装。
2. 第一次启动时选择 Standard，让 Android Studio 安装 Android SDK。项目需要 Android SDK 36。
3. 用 Android Studio 打开本目录 `D:\balenc_car\control`，等待右下角 Gradle Sync 完成。
4. 手机打开“开发者选项”和“USB 调试”，用 USB 连接电脑；手机弹窗选择允许。
5. 工具栏设备下拉框选择手机，点击绿色运行按钮。
6. 给 ESP32-S3 小车上电。在应用中点击“扫描”，允许“附近设备”权限，再连接名称为
   `ESP32S3_BLE_NUM` 的设备。BLE 不需要先在系统蓝牙页面配对。

不要用模拟器测试蓝牙；应使用有 BLE 功能的 Android 真机。Android 8.0（API 26）及以上受支持。

## 工程入口

- `app/src/main/java/com/balancecar/remote/ble/BalanceCarBleManager.kt`：BLE 扫描、连接、通知和发送队列
- `app/src/main/java/com/balancecar/remote/protocol/Protocol.kt`：消息编码与解析
- `app/src/main/java/com/balancecar/remote/MainViewModel.kt`：应用状态与参数校验
- `app/src/main/java/com/balancecar/remote/ui/BalanceCarApp.kt`：遥控和调参界面
- [控制系统规划](docs/CONTROL_SYSTEM.md)
- [完整消息协议表](docs/PROTOCOL.md)

## 安全提示

第一次调平衡参数必须把车架固定或让轮子悬空，设置物理急停条件，并限制 PWM。没有确认电机、
编码器和倾角正方向之前，不要让车辆自由落地运行。应用中的数值范围只是输入保护，不是推荐增益。
