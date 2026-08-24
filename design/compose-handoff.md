# Jetpack Compose Handoff

## 1. Ownership boundary

Compose 层只负责展示和发送用户意图，不读写 Apate 文件格式。文件选择、Provider 能力、兼容性验证、事务状态和失败恢复由现有 Android domain/data 层拥有。

建议状态输入：

```text
UiState
├── mode: Disguise | Reveal
├── selectedFile: FileSummary?
├── availableFormats: List<FormatCapability>
├── selectedFormat: FormatId
├── providerCapability: Checking | RandomAccess | CopyRequired | Unsupported
├── outputMode: InPlace | SaveAs
├── operation: Idle | Confirming | Processing(progress?) | Success | Error
└── recoveryStatus: None | Pending | Recoverable | RecoveryFailed
```

## 2. Recommended composables

```text
ApateRoute
└── ApateScreen
    ├── ApateHeader
    ├── SelectedFileHero
    ├── FormatSelector
    ├── OutputPanel
    ├── SafetyNotice
    └── PrimaryOperationButton
```

- `ApateRoute` 收集 ViewModel 状态并处理一次性系统动作，如 SAF 选择器。
- `ApateScreen` 只接收不可变状态和事件回调，必须可截图测试。
- `SelectedFileHero` 使用提供的 raster 资产，不使用 Compose Canvas 临摹 3D 图标。
- 图标优先使用 Material Symbols 或已批准的矢量库；不使用 Unicode 字符代替图标。

## 3. Event contract

```text
SelectMode(mode)
PickSourceFile
SelectFormat(formatId)
SelectOutputMode(mode)
StartOperation
ConfirmInPlace
CancelConfirmation
RetryOperation
DismissResult
```

UI 不得在 `StartOperation` 后自行假设成功。成功文案只能由 domain 层返回的已验证结果触发。

## 4. Token mapping

- 将 `tokens.json` 映射为 `ApateColors`、`ApateTypography`、`ApateSpacing` 和 `ApateShapes`。
- 英文品牌标题使用 Outfit 900；英文标签使用 Outfit 500。
- 中文标题与动作使用 Noto Sans SC 600；正文使用 400。
- 主 CTA 使用 `RoundedCornerShape(percent = 50)`，高度 66dp。
- 面板使用 28dp 圆角，低透明度蓝灰描边；不要用默认 Material 3 surface 配色覆盖定稿色。

## 5. Compatibility-sensitive UI rules

- Windows v1.4.x 双向样本未通过前，成功页不得写“完全兼容”。
- `providerCapability == CopyRequired` 时锁定 `SaveAs`，并解释 Provider 不支持可靠原地写入。
- `providerCapability == Unsupported` 时禁用 CTA，保留重新选取文件入口。
- 原地修改必须经过确认状态；取消确认不得改变文件。
- App 被杀后发现 pending journal 时，优先进入恢复提示，不直接回到普通主屏。

## 6. Screenshot test anchors

至少保留以下稳定语义：

- `apate_mode_disguise`
- `apate_mode_reveal`
- `apate_selected_file`
- `apate_format_selector`
- `apate_output_in_place`
- `apate_output_save_as`
- `apate_primary_action`
- `apate_operation_result`

截图基线应覆盖 390 × 844 设计画板、Pixel 10 427 × 952 和系统字体 1.3 倍。

## 7. Icon and splash mapping

- Android Adaptive Icon 使用 `adaptive-icon-foreground-1024.png` 和 `adaptive-icon-background-1024.png` 两层，不直接把 `app-icon-1024.png` 当作前景层。
- Android 13+ themed icon 使用 `adaptive-icon-monochrome-1024.png` 作为蒙版来源，最终颜色交给系统主题。
- Android 12+ 冷启动优先使用系统 SplashScreen API：背景色 `#02040D`，中央使用 Adaptive Icon。
- `splash-390x844.png` 是品牌视觉参考或可选的应用内过渡画面，不应为了展示它而人为延迟首次可交互时间。
