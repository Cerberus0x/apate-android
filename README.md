# Apate Android

Apate 文件伪装器的 Android 原生移植，保持与 Windows Apate v1.4.x Legacy V1 文件格式的双向兼容。兼容性已使用官方 Windows Apate v1.4.2 的固定测试集、嵌套案例和真实视频样本验证。

本项目使用 Kotlin、Jetpack Compose 与 Android Storage Access Framework，不需要网络权限、全盘存储权限、Rust、JNI 或 NDK。它只实现 Windows 兼容格式，不引入新的文件格式或加密模式。

## 项目结构

- `android/`：可构建的 Android 应用、测试、兼容性工具与许可证说明
- `design/`：第一版 UI 设计规范、视觉资产与交互原型

构建、签名环境变量和已验证兼容范围请参阅 [`android/README.md`](android/README.md)。

## 安全边界

Apate 会根据用户选择原地修改文件或另存输出。应用通过私有 operation journal、恢复入口和写入顺序约束降低异常中断风险；云端或第三方 DocumentsProvider 的能力可能不同，无法承诺所有 Provider 都支持原地随机写入。

Legacy V1 不包含可验证的文件标记。还原前应确认输入确实由兼容版本的 Apate 生成。

## 许可证与来源

本 Android 实现是 Windows Apate 的 GPL-3.0-or-later 兼容移植：

- 上游项目：<https://github.com/rippod/apate>
- 审计的上游 revision：`6d4821016f781386e5b4cf3a95ced5ee8ec4634f`

项目代码依据 [GNU GPL v3 或更高版本](LICENSE)发布。第三方字体依据 SIL Open Font License 1.1 分发，完整声明见 `android/licenses/fonts/` 与 `android/NOTICE.md`。

