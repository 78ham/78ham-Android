# APK 签名说明

## 一、当前配置（已生效）

| 项 | 值 |
|---|---|
| Keystore | `app/78ham-release.jks`（PKCS12，RSA 2048，有效期 10950 天） |
| Alias | `78ham` |
| 证书 DN | `CN=78HAM, OU=Android, O=78HAM, L=Hangzhou, ST=Zhejiang, C=CN` |
| 口令文件 | `signing.properties`（**已 gitignore，不要提交**） |
| 口令 | 见 `signing.properties`，建议首次使用后立即改成自己的 |

`app/build.gradle` 会在启动时读 `signing.properties`：

```gradle
def signingPropsFile = rootProject.file('signing.properties')
def signingProps = new Properties()
if (signingPropsFile.exists()) { signingPropsFile.withInputStream { signingProps.load(it) } }
```

文件不存在时 `release` 仍可构建，只产出未签名 APK——这样别人 clone 仓库不会因为缺私钥而构建失败。

## 二、出一条签名包

```bash
./gradlew :app:assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`（已签名，不再是 `-unsigned`）。

验签：

```bash
$ANDROID_HOME/build-tools/35.0.0/apksigner verify --verbose --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

本次实测输出：

```
Verifies
Verified using v1 scheme (JAR signing): true
Verified using v2 scheme (APK Signature Scheme v2): true
Number of signers: 1
Signer #1 certificate DN: CN=78HAM, OU=Android, O=78HAM, L=Hangzhou, ST=Zhejiang, C=CN
Signer #1 certificate SHA-256 digest: 11bf80cd396cac09fc14f0e6ccd53fdbaacd74e0f29fe27f1cd403258d359b7c
```

## 三、重新生成一个 keystore（换成自己的）

```bash
keytool -genkeypair -v \
  -keystore app/78ham-release.jks \
  -alias 78ham \
  -keyalg RSA -keysize 2048 -validity 10950 \
  -storepass '你的口令' -keypass '你的口令' \
  -dname "CN=78HAM, OU=Android, O=78HAM, L=Hangzhou, ST=Zhejiang, C=CN"
```

查看指纹 / 别名：

```bash
keytool -list -v -keystore app/78ham-release.jks -storepass '你的口令'
```

## 四、三条硬规则

1. **keystore 丢了就永远无法升级**。Android 只认签名证书，换 key 后已安装用户必须卸载重装，Play 商店也不允许覆盖。至少留两份异地备份（离线 U 盘 / 私密网盘）。
2. **口令别写进仓库**。`signing.properties` 和 `*.jks` 已在 `.gitignore` 里；如果误提交，`git rm --cached` 之后还要**换 key**，因为历史里已经有密文了。
3. **versionCode 只增不减**。升级包被拒最常见的原因就是 `versionCode` 没涨。当前是 `9` / `1.2.1`。

## 五、CI / 其他机器上构建

两种做法，任选其一：

**A. 塞文件（简单）**

```bash
# 把 signing.properties 和 78ham-release.jks 从密码库拉下来放到仓库根/app 下
./gradlew :app:assembleRelease
```

**B. 走环境变量（推荐，密钥不落盘）**

先改 `app/build.gradle` 的取值优先级：

```gradle
def env = System.getenv()
def hasSigning = signingProps.containsKey('RELEASE_STORE_FILE') || env.RELEASE_STORE_FILE
...
storeFile file(env.RELEASE_STORE_FILE ?: signingProps['RELEASE_STORE_FILE'])
storePassword env.RELEASE_STORE_PASSWORD ?: signingProps['RELEASE_STORE_PASSWORD']
```

然后：

```bash
RELEASE_STORE_FILE=/secure/78ham-release.jks \
RELEASE_STORE_PASSWORD=*** \
RELEASE_KEY_ALIAS=78ham \
RELEASE_KEY_PASSWORD=*** \
./gradlew :app:assembleRelease
```

## 六、上 Google Play 的话

Play 要 **AAB** 不要 APK：

```bash
./gradlew :app:bundleRelease
# app/build/outputs/bundle/release/app-release.aab
```

注意：启用 Play App Signing 后，上传用的 key 只是「上传密钥」，真正的分发签名由 Google 持有。此时上面的 keystore 丢了的后果会轻一些，但**上传密钥丢了也换不了应用**，照样要备份。
