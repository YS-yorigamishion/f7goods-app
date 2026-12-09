# f7goods-app

f7goods 聚合客户端（Android）源码仓库。

- 应用名：永七吧 / f7goods
- 包名：`com.f7goods.agg`
- 当前版本：`2.10.2`（versionCode `74`）
- 许可：GPL-3.0（见 `aggapp/LICENSE-GPL-3.0.txt`、`aggapp/NOTICE.md`）

## 仓库布局

```
aggapp/                 Android 应用模块（原生聚合客户端：周边 / Wiki / 视频 / 我的）
  build-apk.ps1         构建并签名 release APK
  application.properties 版本号（供内嵌贴吧模块读取，需与 app/build.gradle 一致）
third_party/FluxTie/    贴吧 UI/接口模块（git submodule，已改造为 Android library）
gradlew / gradlew.bat   Gradle 9.7.1 wrapper
keystore.properties     本地签名配置（不入库）
```

## 首次拉取

```powershell
git clone git@github.com:YS-yorigamishion/f7goods-app.git
cd f7goods-app
git submodule update --init --recursive
```

## 环境要求

| 依赖 | 版本 / 位置 |
|---|---|
| JDK | 21（`JAVA_HOME`） |
| Android SDK | 需 `platforms;android-37.0`、`build-tools;36.0.0`、`platform-tools`（`ANDROID_HOME`） |
| Gradle | 仓库自带 wrapper 9.7.1，无需另装 |
| 签名 | `keystore.properties` 或环境变量 `F7_KEYSTORE_FILE` / `F7_STORE_PASSWORD` / `F7_KEY_ALIAS` / `F7_KEY_PASSWORD` |

`keystore.properties` 模板（**不要提交**）：

```properties
storeFile=C:/path/to/f7goods-release.jks
storePassword=...
keyAlias=f7goods
keyPassword=...
```

## 构建

```powershell
cd aggapp
powershell -ExecutionPolicy Bypass -File .\build-apk.ps1
```

产物：`aggapp/app/build/outputs/apk/release/app-release.apk`

依赖首次构建需联网下载（Google Maven、阿里云、jitpack、华为/荣耀镜像），约数百 MB。

## 构建校验

```powershell
$apk = 'aggapp/app/build/outputs/apk/release/app-release.apk'
& "$env:ANDROID_HOME\build-tools\36.0.0\aapt2.exe" dump badging $apk | Select-Object -First 1
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --print-certs $apk | Select-Object -First 2
```

期望：`versionCode='74' versionName='2.10.2'`，签名证书 `CN=f7goods`，SHA-256
`b30533da61126f95e8970b7aa2b08703e4922528caa2237dc1099a6594e72c3a`。

## 说明

- 贴吧模块来自 [FluxTie](https://github.com/makise2060/FluxTie)，已改为 Android library 并以 submodule 固定在
  `YS-yorigamishion/FluxTie` 的 `agg-f7goods` 分支。
- `aggapp/app/src/main/java/com/f7goods/agg/TiebaApi.java` 移植自 TiebaLite（GPL-3.0）。
- 旧的 WebView 外壳工程（包名 `com.f7goods.app`）不在本仓库，待后续决定归档方式。
- 发布与 Release 策略待定；GPL-3.0 要求分发 APK 时能提供对应源码。
