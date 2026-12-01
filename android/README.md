# Apate Android 第一版

这是 Windows Apate Legacy V1 的 Android 单文件实现。唯一输出格式是与 Windows Apate v1.4.1/v1.4.2 兼容的 Legacy V1；不包含 Safe V2、加密、密码、Rust/JNI/NDK、全盘存储权限或网络权限。

## 本地构建

需要 JDK 17 和 Android SDK Platform 36。将 `JAVA_HOME` 指向 JDK 17，并设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`。首次运行 Gradle Wrapper 会下载 Gradle 和项目依赖。

```bash
cd android
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。上述命令会编译设备测试 APK，执行设备测试需使用模拟器。

## 正式发布签名

正式 Release 构建只从进程环境读取签名信息，仓库不保存 keystore、密码或属性文件。构建前设置：

- `APATE_RELEASE_STORE_FILE`：项目目录外的 keystore 绝对路径
- `APATE_RELEASE_STORE_PASSWORD`：keystore 密码
- `APATE_RELEASE_KEY_ALIAS`：发布 key alias
- `APATE_RELEASE_KEY_PASSWORD`：发布 key 密码

随后运行：

```bash
./gradlew clean :app:testDebugUnitTest :app:lintDebug :app:assembleRelease :app:bundleRelease
```

也可以在本机交互式运行 `scripts/build_release.sh`。脚本默认使用 `$HOME/.android-keys/apate-release.jks` 和 alias `apate-release`，只在终端静默读取密码，不写入文件，并使用 `--no-daemon` 构建。若 JDK 17 或 Android SDK 未配置，请先设置 `JAVA_HOME` 以及 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`。

只要构建任务图包含 Release 任务而四个变量未全部提供，构建就会在执行前失败，不会生成未签名的发布产物。密钥必须位于仓库外并长期备份；后续更新必须沿用同一应用签名证书。

## Windows 黑盒兼容状态

本版本可表述为“兼容 Windows Apate v1.4.x（已用官方 v1.4.2 验证）”。已验证范围包括：

- 10 个固定合成 case 的 Windows v1.4.2 → Android Reveal，以及 Android 生成结果与 Windows official output 的逐字节比对；JPG/EXE nested 链按层还原通过。
- 8 个由 Android Debug 应用经 API 36 模拟器和系统 SAF 实际生成的输出，均经官方 Windows Apate v1.4.2 Reveal 还原到预期 original；`08-nested-layer2` 的两次 Reveal 均逐字节匹配。
- 外部提供的真实视频伪装样本已在 Android 端还原，并与预期大小和 SHA-256 一致。

运行本地构建一节中的单元测试，可用仓库内的[固定测试样例及哈希清单](app/src/test/resources/golden/windows-v1.4.2/manifest.json)重复执行 Windows v1.4.2 的逐字节兼容检查。兼容结论限于已测试的版本、case 和运行路径。

## 私有恢复 journal 升级边界

本版本的 App 私有 operation journal 使用 schema v2；这不改变任何 Windows Apate Legacy V1 用户文件格式。此前未验收的 Debug APK 若存在待恢复操作，必须先使用对应旧 APK 完成恢复；active journal 存在时不得直接覆盖升级或清除 App 数据。此说明仅适用于开发阶段未验收安装，不构成对正式用户的兼容承诺。

## 设备安全

只有 `scripts/emulator_adb.sh` 可以执行设备命令；它只接受唯一在线的 `emulator-*`。不得使用实体机，也不得运行 `connectedDebugAndroidTest`。
