[English](README.md) · [简体中文](README.zh-CN.md)

# Apate Android

> 在手机上轻巧完成文件伪装与还原，与 Windows 版 Apate 无缝互通。

Apate Android 将熟悉的 Windows Apate 体验带到移动端，以原生应用打造流畅简洁的使用体验。Android 与 Windows 生成的 Legacy V1 文件可跨端双向还原，兼容性已通过官方 Windows Apate v1.4.2 实测验证。

---

## 核心特色

- **跨端无缝互通** — 手机伪装、电脑还原，或电脑伪装、手机还原，双向兼容 Windows Apate Legacy V1 格式。
- **内置与自定义面具** — 既可直接使用内置面具快速上手，也支持选用你自己的自定义面具。
- **灵活保存方式** — 支持另存为新文件；在系统支持直接改写的存储位置，也可原地完成转换，更省空间。
- **纯粹离线、隐私优先** — 仅通过 Android 系统文件选择器读取你选定的文件，全程离线运行，不申请网络权限，也不索要全盘存储权限。

> **温馨提示**：Legacy V1 属于文件伪装而非加密。若文件涉及机密或隐私，请先自行加密后再伪装；还原前也请确认文件由兼容版本的 Apate 生成。

---

## 下载安装

前往 [GitHub Releases](https://github.com/Cerberus0x/apate-android/releases) 下载正式签名 APK。  
支持 **Android 8.0 及以上版本**。

## 从源码构建

采用 Kotlin 与 Jetpack Compose 构建（需要 JDK 17 与 Android SDK 36）。  
详细构建步骤、签名配置与兼容性验证记录请参阅 [`android/README.md`](android/README.md)。

## 开源许可与致谢

本项目基于 [`rippod/apate`](https://github.com/rippod/apate) 开发，遵循 [GPL-3.0-or-later](LICENSE) 开源协议。  
第三方组件与字体声明请参阅 [`android/NOTICE.md`](android/NOTICE.md)。
