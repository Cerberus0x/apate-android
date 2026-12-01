# Apate Android

Apate Android 是 Windows Apate 的原生 Android 移植版，可以在手机上伪装和还原文件。Android 与 Windows 生成的 Legacy V1 文件可以相互还原，双向兼容性已用官方 Windows Apate v1.4.2 验证。

- 支持内置和自定义面具。
- 可以另存输出。文件提供方支持随机写入时，也可以原地处理。
- 通过 Android 系统文件选择器访问文件，无需联网或全盘存储权限。

Legacy V1 采用文件伪装。需要保密的文件请另行加密。还原前，请确认文件由兼容版本的 Apate 生成。

**下载**　从 [GitHub Releases](https://github.com/huynhanhmai58996-del/apate-android/releases) 获取正式签名 APK，支持 Android 8.0 及以上版本。

**构建**　项目使用 Kotlin 和 Jetpack Compose，构建需要 JDK 17 与 Android SDK 36。构建步骤和兼容性验证见 [`android/README.md`](android/README.md)。

**许可证**　项目基于 [`rippod/apate`](https://github.com/rippod/apate)，按 [GPL-3.0-or-later](LICENSE) 发布。第三方组件和字体声明见 [`android/NOTICE.md`](android/NOTICE.md)。
