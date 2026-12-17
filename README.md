# OpenOBD Android

[下载 v0.2.0 安卓安装包](https://github.com/Sniper-WHL/OpenOBD-Android/releases/download/v0.2.0/OpenOBD-Android-v0.2.0.apk) · [版本说明和 SHA-256 校验值](https://github.com/Sniper-WHL/OpenOBD-Android/releases/tag/v0.2.0)

用安卓手机连接兼容 ELM327 的蓝牙读取器，查看车辆支持的标准 OBD-II 数据，选取感兴趣的参数连续采集，导出 CSV 或原始响应。界面为简体中文，无需注册。支持 Android 6.0 及以上。

**v0.2.0 · 预览版**　已用模拟响应测试协议解析、查询顺序、停止刷新和记录导出。蓝牙连接与实车读取仍待验证。项目独立开发，未获得任何车厂或读取器厂商背书。

## 先试一遍

无需读取器即可点击 **试用模拟数据**。应用会显示模拟的转速、车速、冷却液温度、控制模块电压和环境温度。勾选想看的项目，点击 **连续刷新**。点击 **停止刷新** 后可导出记录。演示模式不使用蓝牙，界面和文件都标有模拟来源。

连接自己的车辆时，请在停车状态下操作。

1. 把读取器插入车辆诊断口，给车辆通电，关闭正在占用读取器的其他应用。
2. BLE 读取器用 **搜索 BLE**。经典蓝牙串口设备先在系统设置中配对，再选 **已配对设备**。只选择自己的诊断读取器。
3. 看到“读取器已连接”后点 **读取一次**。应用先识别车辆支持的标准参数，再逐项查询能解码的项目。
4. 勾选需要更新的参数，点击 **连续刷新**。取消勾选的读数会变淡并保留上次结果。轮询所需时间取决于所选项目数和车辆响应速度。
5. 停止刷新后，用 **导出 CSV** 保存带本地时间的读数，用 **导出 TXT** 保存查询与原始响应。进入系统文件选择器时蓝牙连接会关闭，返回后可继续导出另一种格式。

## 如何判断读到了什么

| 显示结果 | 含义 |
| --- | --- |
| 读取器已连接 | 已建立蓝牙数据通道，车辆可能还没有响应 |
| OBD 接口电压 | 读取器测量的接口供电电压，单独列在连接区 |
| 车辆报告 | 由车辆回复的支持位图统计，去掉分页标志并合并多个控制模块的结果 |
| 匹配 | 车辆报告的项目中，本版本有对应换算规则的数量 |
| 本次读到 | 本轮收到并解析成功的车辆参数数量，不计接口电压 |
| 无响应 | 未拿到能解析的数值，空缺不会按零处理 |
| 同一项目出现多个值 | 多个控制模块可能回复了不同读数，以 / 分隔。关闭报文头时无法按模块归属区分 |

支持 BLE 的部分串口服务和经典蓝牙 SPP。BLE 需要匹配服务与读写特征，当前覆盖 18F0、FFF0、FFE0 和 Nordic UART 的若干组合，详见 [BleLink.java](app/src/main/java/dev/openobd/android/BleLink.java)。设备广播名、蓝牙版本号或车型名称本身不能保证兼容。暂未实现 Wi-Fi、USB 和专有诊断协议。

部分纯电车、混动车或带网关的车辆可能没有开放相应标准数据。**当前不解码厂商专用参数或空调功率**。接口电压不能用于计算空调功率。

## 查询方式与数据范围

点击读取后，应用使用 `ATZ`、`ATE0`、`ATL0`、`ATH0`、`ATSP0` 配置适配器，用 `ATRV` 查询供电电压。随后主动发送服务 01 的标准查询。从 `0100` 开始，仅在支持位图指示存在下一页时继续。列表为空时保留原始响应。应用不发送清码、编码或执行器控制指令，不提供任意命令终端或 CAN 全帧监听。

当前有 24 项解码规则，编号为十六进制，定义见 [Obd.java](app/src/main/java/dev/openobd/android/core/Obd.java)。

| 项目组 | PID 和读数 |
| --- | --- |
| 行驶与运行 | 0C 转速，0D 车速，1F 发动机运行时间，21 故障灯亮后行驶距离 |
| 温度与电压 | 05 冷却液温度，0F 进气温度，42 控制模块电压，46 环境温度，5C 发动机油温 |
| 进气与燃油 | 0A 燃油压力，0B 进气歧管绝对压力，10 空气流量，2F 燃油液位，33 大气压力，5E 燃油流量 |
| 负荷与控制 | 04 发动机负荷，0E 点火提前角，11 节气门位置，45 相对节气门位置，49 与 4A 加速踏板位置 D 和 E |
| 扭矩 | 61 驾驶员请求扭矩比例，62 发动机实际扭矩比例，63 发动机参考扭矩 |

## 会话与隐私

- 应用未申请联网权限。Android 12 及以上按连接方式申请附近设备权限。Android 6 至 11 扫描 BLE 需要位置权限，部分系统还需要开启定位开关。
- 切到后台时关闭蓝牙连接。停止刷新会等正在发送的查询结束。连续三轮无有效车辆读数时自动停止，通信超时则关闭连接。
- 会话记录只在内存中保留，最多保留最近 10,000 条读数及约 240,000 个字符的原始记录。更换设备、进入演示、退出演示或应用进程结束前请导出需要的内容。文件保存位置由安卓系统选择器决定。
- 诊断日志可能包含设备信息。提交问题时请提供安卓版本、适配器型号、连接方式和已脱敏的必要响应片段。不要公开车架号、蓝牙地址或个人信息。

## 构建与验证

安装 JDK 17 或 21、Android SDK Platform 36 及 Build Tools 35.0.0。配置 `ANDROID_HOME` 或在本地 `local.properties` 设置 `sdk.dir`。项目包含 Gradle 8.14.3 Wrapper，首次运行需要下载构建依赖。

```sh
./gradlew :checks:checkProtocol :app:lintDebug :app:assembleDebug
```

Windows PowerShell 使用 `.\gradlew.bat` 替换 `./gradlew`。默认从 Google 和 Maven Central 获取依赖。加上 `-PuseMirror` 可选择优先从阿里云 Maven 镜像解析依赖。调试包在 `app/build/outputs/apk/debug/app-debug.apk`。构建未签名的发布包使用 `:app:assembleRelease`。

[协议测试](checks/src/test/java/dev/openobd/android/core/ProtocolTest.java)在 JVM 上运行，无需手机或车辆。贡献解码规则时，请附带能复现的模拟输入和预期输出。

## English

OpenOBD is an experimental Android client for ELM327-compatible BLE and Bluetooth Classic serial adapters. It discovers supported Mode 01 PIDs, polls selected measurements and exports CSV readings and raw text logs. The interface is in Simplified Chinese. Hardware compatibility remains unverified. The offline demo uses synthetic data.

## 许可证

应用源码采用 [MIT 许可证](LICENSE)。随项目提供的 [Gradle Wrapper](https://github.com/gradle/gradle/blob/v8.14.3/LICENSE) 遵循其上游许可。
