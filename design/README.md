# Apate Android UI Design Package

本目录是脱离 Figma 的 UI 设计交付包，不属于 Android 正式实现，不修改 `android/` 中的业务代码。

## 视觉基准

- 方向：Candidate C 最终版。
- 参考画板：390 × 844。
- 品牌标题：Outfit Black（900）。
- 中文标题与动作：Noto Sans SC SemiBold（600）。
- 中文正文：Noto Sans SC Regular（400）。
- 数字和英文标签：Outfit Medium（500）。
- 风格：近黑到钴蓝背景、蓝色玻璃文件主体、烟黑半透明面板、长椭圆主操作按钮。

## 目录

- `prototype/`：可操作的移动端高保真预览。
- `exports/`：可直接查看或交接的 PNG。
- `tokens.json`：颜色、排版、间距、圆角和尺寸的工程基准。
- `ui-spec.md`：布局、组件、状态和无障碍规则。
- `compose-handoff.md`：给 Android/Jetpack Compose 实现者的映射说明。

## 本地预览

```bash
cd design/prototype
npm ci
npm run dev -- --host 0.0.0.0 --port 4173 --strictPort
```

预览包含可交互的：伪装/还原切换、格式选择、输出位置、处理中与成功状态。文件操作仅为视觉模拟，不读取或修改真实文件。

## 关键导出

- `exports/main-reference-390x844.png`：最终静态视觉基准。
- `exports/main-screen-pixel-427x952.png`：Pixel 10 实际适配预览。
- `exports/restore-success-pixel-427x952.png`：还原成功状态。
- `exports/app-icon-1024.png`：App 图标源稿。
- `exports/adaptive-icon-foreground-1024.png`：Android Adaptive Icon 前景层。
- `exports/adaptive-icon-background-1024.png`：Android Adaptive Icon 背景层。
- `exports/adaptive-icon-monochrome-1024.png`：Android 13+ 主题图标蒙版。
- `exports/splash-390x844.png`：开屏页源稿。

## 边界

- UI 不定义或改变 Apate 文件格式。
- UI 不创建 Safe V2、新加密模式或不兼容 Windows 的流程。
- 所有“兼容 Windows Apate v1.4.x”提示必须以核心兼容性测试结果为准；测试失败时不得显示成功文案。
