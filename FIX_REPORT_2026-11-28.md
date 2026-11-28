# 78HAM Android 修复报告（2026-11-28）

基线：`343426f` (v1.2.0, versionCode 8)
验证环境：Gradle 9.4.1 / AGP 9.2.0 / JDK 21.0.12 / compileSdk 35

## 一、修复清单

| 优先级 | 问题 | 修改位置 | 处理方式 |
|---|---|---|---|
| 立即 | 定时播报去重键用全局分钟，多任务互相吞 | `service/TalkService.kt:527-560` | 改为 `lastFiredMinute: Map<taskId, minuteOfDay>`，每任务独立去重；跨日/时间倒退清空；任务删除后 `retainAll` 清理残留键 |
| 立即 | 发信消息 SSID 硬编码 `DEFAULT_SSID` | `service/TalkService.kt:457` | 取 `_serverConnections` 中该连接的 `callsign` 与真实 `ssid`，无值才回落默认 |
| 立即 | UDP 重连协程自我取消，卡死在 RECONNECTING | `network/UdpClient.kt:72-96,141-150,305-335` | `connect→connectInternal(caller)`；`disconnectInternal` 跳过调用方 Job；`reconnect`/慢探测传自身 Job 并在 `finally` 清理引用 |
| 立即 | 语音会话 PCM 无上限 | `network/MultiServerManager.kt:31,645-651` | `MAX_SESSION_PCM_BYTES = 16_000 * 60`（约 60 秒），超限先落一段，后续同呼号包开新段 |
| 高 | voiceLock 内做回调/落库，易死锁 | `MultiServerManager.kt:528-580,615-655` | 拆为 `takeVoiceSessionLocked()`（锁内只产 `VoiceFlush` 快照）+ `deliverVoiceSession()`（锁外 `clearLiveSpeaker`/`VoiceClipStore.put`/`onVoiceReceived`） |
| 高 | disconnect 只 cancel 不等待，资源 use-after-free | `MultiServerManager.kt:270-290,255-265,495-505` | `disconnectFromServer` 改 `suspend` + `cancelAndJoin`，先摘连接再等协程退出；`release()` 用 `runBlocking` 收口；`cleanupFailedConnection` 同步改 suspend |
| 高 | `GlobalScope` 无法追踪/取消 | `data/SettingsRepository.kt:52-95`, `service/BootReceiver.kt:28-60` | 改 `CoroutineScope(SupervisorJob() + Dispatchers.IO)`；仓库读盘加 3 次退避重试，失败也放行 `ready`；Receiver 在 `goAsync` 结束处 `scope.cancel()` |
| 中 | `emitState` 每次全量 copy，触发无谓重组 | `MultiServerManager.kt:465-477` | 不变的条目复用旧对象，列表相等时不再赋值；另加 UDP→上层的连接状态单向同步（`takeWhile` 随连接移除自动停） |
| 中 | `HttpURLConnection` 不释放，长期轮询耗尽 fd | `network/ApiClient.kt` `makeRequest`/`readResponse` | 去掉 `reusable` 逻辑，`finally` 一律 `connection.disconnect()` |
| 中 | 备份包含加密 prefs，恢复后解不开 | `res/xml/backup_rules.xml`, `data_extraction_rules.xml` | 排除 `ham78_settings.xml`（密钥在 Keystore，不可迁移） |
| 低 | ProGuard 规则为空，release minify 必崩 | `app/proguard-rules.pro` | 补 Gson 模型/TypeToken、concentus、okhttp、tink、Service/Receiver keep 规则；`app/build.gradle` 开 `buildConfig`（AppLog 依赖 `BuildConfig.DEBUG`） |
| 低 | 文档引用不存在的文件 | `BUILD_REPORT.txt`、`OPTIMIZATION_SUMMARY.md`、`README_V2.md`、`RELEASE_NOTES_V2.md`、`TESTING_CHECKLIST_V2.md` | 删除/标注 `MessageScreen.kt`、`VoiceService.kt`；targetSdk 33 → 35 |
| 低 | 日志到处 `android.util.Log`，release 也打印 | 19 个文件的 import 与调用点 | 统一 `util/AppLog`（release 静默 + token/password 打码），残留 `android.util.Log` 仅 AppLog 自身 |
| 低 | `SimpleDateFormat` 被多线程共享 | `util/TimeFormat.kt`（新）、`TalkService.kt`、`MultiServerManager.kt` | minSdk 23 不开 desugaring，用 `ThreadLocal<SimpleDateFormat>` 实现线程安全 `hhmmss()` |

## 二、顺带修掉的编译级问题

HEAD 本身编译不过，两处：

1. `audio/Mdc1200.kt:35` —— Kotlin 不支持十六进制浮点字面量 `0x80000000.0`，改为 `2147483648.0`。
2. `ui/screens/ChannelScreen.kt:327` —— `onOpenGroup` 只在 `ChannelScreen` 声明，未下传到 `ServerChannelSection`；补参数并在调用处传入。

## 三、验证证据

```
$ gradlew :app:compileDebugKotlin
> Task :app:compileDebugKotlin
BUILD SUCCESSFUL in 1m 8s

$ gradlew :app:assembleDebug
> Task :app:assembleDebug
BUILD SUCCESSFUL in 2m 35s
app-debug.apk  22,285,384 bytes

$ gradlew :app:assembleRelease        # 含 minifyReleaseWithR8 + lintVital
> Task :app:minifyReleaseWithR8
> Task :app:lintVitalRelease
> Task :app:assembleRelease
BUILD SUCCESSFUL in 3m 4s
app-release-unsigned.apk  4,110,136 bytes
mapping.txt               44,405,823 bytes
```

静态自检：

```
android.util.Log 残留（除 AppLog.kt）: 0
裸 Log.x(...) 调用: 0
GlobalScope 实际使用: 0（仅剩 2 行注释）
AppLog.* 调用点: 116
U+FFFD / mojibake: 0
BOM 文件: 0
```

## 四、行为取舍说明

- **连接池**：为保证低端机 fd 可预期回收，`ApiClient` 改为每次请求后 `disconnect()`，放弃 keep-alive 复用（多服务器 × 5 秒轮询场景下复用收益小于泄漏风险）。
- **会话分段**：单段上限 60 秒，超长连续讲话会被切成多段语音气泡，属预期行为。
- **`release()` 阻塞**：`runBlocking` 只用于 Service 销毁路径，等待的是 `Dispatchers.IO` 上的 `cancelAndJoin`，不会卡主线程事件循环。

## 五、未做（需人工决策）

- 未提交 git（全部改动仍在工作区）。
- `gradle-wrapper.properties` 未改；本机因 `services.gradle.org` 不可达，分发包是手工放入 `GRADLE_USER_HOME/wrapper/dists` 的。
- 项目 `settings.gradle` 为 `FAIL_ON_PROJECT_REPOS`，与全局 `$GRADLE_USER_HOME/init.gradle` 的项目级仓库注入冲突；验证时用临时 `-I init-local.gradle` 绕过，未改动仓库文件。
