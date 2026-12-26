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
3. **versionCode 只增不减**。升级包被拒最常见的原因就是 `versionCode` 没涨。当前是 `10` / `2.0.0`。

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

---

# 七、GitHub Actions 云端签名构建（已配置并跑通）

## 7.1 密钥怎么进 CI

GitHub Secrets 只能存文本，keystore 是二进制，所以走 base64：

```bash
base64 -w0 app/78ham-release.jks > keystore.b64
gh secret set KEYSTORE_BASE64 --repo 78ham/78ham-Android --body "$(cat keystore.b64)"

gh secret set KEYSTORE_PASSWORD --repo 78ham/78ham-Android --body '你的 store 口令'
gh secret set KEY_ALIAS         --repo 78ham/78ham-Android --body '78ham'
gh secret set KEY_PASSWORD      --repo 78ham/78ham-Android --body '你的 key 口令'
```

当前仓库已设置这 4 个 Secret。查看：

```bash
gh secret list --repo 78ham/78ham-Android
```

## 7.2 构建时发生了什么

`.github/workflows/release.yml` 的流程：

1. `echo "$KEYSTORE_BASE64" | base64 -d > $RUNNER_TEMP/release.jks`
   密钥只在 runner 的临时目录存在，随 job 结束销毁，不进工作区、不进缓存、不进 artifact。
2. 把 `RELEASE_STORE_FILE` 写进 `$GITHUB_ENV`，另三个用 job 级 `env` 直接注入。
3. `./gradlew assembleRelease bundleRelease`，`app/build.gradle` 的环境变量优先逻辑接管签名。
4. `apksigner verify --verbose --print-certs` 自证，签名不对就直接失败。
5. 产物进 `dist/`，生成 `SHA256SUMS.txt`，上传 artifact。
6. 只有推 `v*` 标签才建 Release；手动触发不建。

## 7.3 两种触发方式

**手动跑（验证改动能构建）**

```bash
gh workflow run release.yml --repo 78ham/78ham-Android --ref main
gh run watch --repo 78ham/78ham-Android
```

出 `78ham-main-signed.apk` + `78ham-main.aab` + `78ham-debug.apk`，不建 Release。

**发版（自动建 Release）**

```bash
git tag v1.2.1
git push origin v1.2.1
```

出 `78ham-v1.2.1-signed.apk` + `78ham-v1.2.1.aab`，并自动创建 GitHub Release 挂上这些文件。

## 7.4 实测结果（run 46123260992）

```
keystore restored: 2710 bytes
apksigner: .../build-tools/37.0.0/apksigner

Verifies
Verified using v1 scheme (JAR signing): true
Verified using v2 scheme (APK Signature Scheme v2): true
Number of signers: 1
V2 Signer: certificate DN: CN=78HAM, OU=Android, O=78HAM, L=Hangzhou, ST=Zhejiang, C=CN
V2 Signer: certificate SHA-256 digest: 11bf80cd396cac09fc14f0e6ccd53fdbaacd74e0f29fe27f1cd403258d359b7c
V2 Signer: key algorithm: RSA

dist/78ham-main-signed.apk   4,184,822 B
dist/78ham-main.aab           7,126,093 B
dist/78ham-debug.apk         22,285,387 B
dist/SHA256SUMS.txt
```

SHA-256 与本地 `keytool` 打印的完全一致，说明云端用的就是本地这把 key。

## 7.5 一个会吓你一跳的现象

因为 `KEY_ALIAS` 的值就是字符串 `78ham`，GitHub 的 Secret 掩码会把日志里所有 `78ham` 打成 `***`。
所以 action 日志里会出现 `***-main-signed.apk`、`cp ***-main-signed.apk ...` 这种字样。
这是掩码的正常表现，真实文件名和 artifact 名字都是完整的 `78ham-main-signed.apk`。

想避免这种噪音，可以把 alias 改成不含仓库名的标识，例如 `release-key`。

## 7.6 缺 Secret 时不会炸

`app/build.gradle` 的四项校验是 `&&` 关系，缺任何一项 `hasSigning=false`：

```gradle
def hasSigning = storeFilePath && storePasswordV && keyAliasV && keyPasswordV
```

此时 release 产出 `app-release-unsigned.apk`，workflow 里 `Collect artifacts` 自动改名为 `-unsigned.apk`，签名校验步骤打 warning 后继续。
所以 fork、PR、别人 clone 都不会因为没密钥而构建失败。

## 7.7 换 key 时要同步改的地方

1. 本地：覆盖 `app/78ham-release.jks`，改 `signing.properties` 两处口令。
2. CI：重新 `gh secret set KEYSTORE_BASE64 / KEYSTORE_PASSWORD / KEY_PASSWORD`。
3. 两边的证书 SHA-256 必须一致，验法：

```bash
keytool -list -v -keystore app/78ham-release.jks -storepass '口令' | grep SHA256
gh run view --repo 78ham/78ham-Android --log | grep 'certificate SHA-256'
```