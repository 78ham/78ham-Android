# 78HAM Android Client

78HAM 对讲机客户端 — 基于 Android 的业余无线电网络对讲应用，兼容手台设备。

本客户端基于以下项目开发。
- [hicaoc/nrllink](https://github.com/hicaoc/nrllink) — NRLLink 服务端
- [hicaoc/nrllink-mp](https://github.com/hicaoc/nrllink-mp) — NRLLink 微信小程序客户端

## 界面预览

| 接收语音 | 按住发射 | 多服务器频道 |
|:--:|:--:|:--:|
| <img src="docs/images/receive.jpg" width="230" alt="接收中的频道、呼号和语音回放"> | <img src="docs/images/transmit.jpg" width="230" alt="按住对讲时的发射状态与计时"> | <img src="docs/images/channels.jpg" width="230" alt="按服务器分组的频道与只听入口"> |

以上为 Android 模拟器截图，使用测试数据。矮屏会压缩页头，横屏可并排查看消息与对讲键。

## 功能特性

- **PTT 对讲** — 按住说话，支持息屏启麦
- **实体按键适配** — 兼容手台设备，目前支持和对讲 D12，其他设备暂无
- **语音编码** — 支持 G711 / Opus 编码格式
- **频道/房间** — 同时连接多台服务器。当前频道可收发，其他服务器各可选择一个只听频道。
- **CW（摩尔斯电码）** — 文本转 CW 音频发送，速度 5–35 WPM 可调
- **DTMF** — 双音多频发送，用于中继台控制命令
- **SSTV** — 先预览再确认发送 Robot36 图片（320×240，含前导信号约 37 秒）
- **文字播报（TTS）** — 输入文字合成为语音发射
- **录音发送** — 本机录音最长 60 秒，可选择发送或取消
- **尾音（Roger Beep）** — 松开 PTT 自动追加结束提示音（经典/K 字/双音/Quindar）
- **定时播报** — 定时用 TTS 自动播报设定文字（每分钟/每 5/15 分钟/每天定时）
- **PTT 按键自定义** — 可映射实体按键为 PTT
- **开机自启** — 在系统允许的情况下开机自动连接
- **前台服务** — 保持后台稳定运行

## 技术栈

- **语言** Kotlin
- **UI** Jetpack Compose + Material 3
- **最低 SDK** Android 6.0 (API 23)
- **目标 SDK** Android 15 (API 35)
- **构建工具** Gradle 9.4.1 + AGP 9.2.0

## 项目结构

```
app/src/main/java/com/ham78/app/
├── HamApplication.kt      # Application 入口
├── audio/                  # 音频录制、播放、G711/Opus 编解码、信号源（CW/DTMF/SSTV/尾音/TTS）
├── data/                   # 配置管理、设置存储、定时播报任务
├── location/               # 位置获取
├── network/                # API 客户端、UDP 通信、NRL21 协议、多服务器/多房间管理
├── ptt/                    # PTT 按键控制
├── service/                # 对讲服务、开机启动
└── ui/                     # 登录、主界面、设置界面、发送工具面板
```

## 使用说明

1. 输入服务器地址和 NRL 账号，或使用服务器提供的统一认证。选择“稍后连接”也可以在服务器页添加账号。
2. 点击顶部频道名快速换台，或在“频道”页按名称、编号搜索。点击“只听”可收听另一台服务器，不会切换发射目标。
3. 第一次发话时点击“启用麦克风”并授权。确认当前服务器和频道，按住底部话键开始发射，松手或移出按键结束。
4. 轻点语音条回放，再点停止。重启后保留消息记录，音频仅在内存中缓存，已失效的片段会显示“语音已过期”。
5. “工具”可发送 CW、DTMF、SSTV、文字播报和录音。“位置”会先提示接收频道。超窄屏可从“更多操作”打开这些入口。
6. 点击齿轮进入设置，修改音频、按键等选项后点击“保存设置”。定时播报的新增、编辑和删除会立即保存。

## 物理按键适配列表

应用启动时会自动识别设备型号，匹配对应的按键方案。

| 设备 | PTT | 方向键 | 确认键 | 按键方式 |
|------|-----|--------|--------|----------|
| 和对讲 D12 | ✓ | ✓ | ✓ | 物理 KeyCode |

> 注：部分手台的 PTT 按键不走物理 KeyCode，而是通过系统广播发送（如 `android.intent.action.PTT.down` / `PTT.up`），应用已自动适配。

### 提交新设备适配

如果你的手台按键无法使用，请通过 ADB 获取按键数据并提交给我们：

**方法一：获取物理 KeyCode**
```bash
adb shell getevent -lt | grep -i "EV_KEY"
```

**方法二：获取虚拟广播按键**（适用于无物理 KeyCode 输出的设备）
```bash
adb logcat -s PttController:* ActivityManager:* | grep -iE "ptt|key"
```

**方法三：导出音频状态变化**（对比 PTT 前后）
```bash
# 1. 先导出空闲状态
adb shell dumpsys audio > audio_before.txt
# 2. 按住 PTT 不放，等 2 秒后导出
adb shell dumpsys audio > audio_during.txt
# 3. 松开 PTT，等 2 秒后导出
adb shell dumpsys audio > audio_after.txt
```

**方法四：导出完整日志**
```bash
adb shell logcat -d > logcat_full.txt
```

**方法五：导出设备信息**
```bash
adb shell getprop ro.product.model
adb shell getprop ro.product.manufacturer
adb shell getprop ro.hardware
```

将以上结果截图或复制，提交到 [Issues](https://github.com/78ham/78ham-Android/issues)。

## 编译运行

### 环境要求

- JDK 21，与仓库 Gradle Daemon 和 CI 配置保持一致
- Android SDK Platform 35 和 Build Tools 36.0.0
- 使用 Android Studio 时请选择支持 AGP 9.2.0 的版本

### 步骤

1. **克隆项目**
   ```bash
   git clone https://github.com/78ham/78ham-Android.git
   ```

2. **用 Android Studio 打开项目**
   - 选择 `File > Open`，选择项目根目录

3. **等待 Gradle 同步完成**

4. **连接设备或启动模拟器，点击 Run**

### 命令行编译

```bash
./gradlew assembleDebug
```

调试包为 `app/build/outputs/apk/debug/app-debug.apk`。Release 签名见 [SIGNING.md](SIGNING.md)。

### 测试

```bash
./gradlew testDebugUnitTest lintDebug
# 连接测试设备或启动模拟器后运行
./gradlew connectedDebugAndroidTest
```

Compose 测试使用本地数据和回调，无需真实电台账号。实体按键、扬声器与实际网络收发仍需在目标设备上验证。

## 权限说明

| 权限 | 用途 |
|------|------|
| `RECORD_AUDIO` | 录制语音 |
| `ACCESS_FINE_LOCATION`、`ACCESS_COARSE_LOCATION` | 仅在确认分享位置后申请 |
| `INTERNET` | 网络通信 |
| `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MICROPHONE` | 后台对讲服务 |
| `WAKE_LOCK` | 息屏保持连接 |
| `RECEIVE_BOOT_COMPLETED` | 开机自启 |
| `POST_NOTIFICATIONS` | 通知提醒 |

## License

This project is private. All rights reserved.
