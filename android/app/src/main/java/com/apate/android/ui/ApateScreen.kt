package com.apate.android.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import com.apate.android.R
import com.apate.android.core.LegacyConfidence
import com.apate.android.operation.JournalPhase
import com.apate.android.operation.OperationError
import com.apate.android.operation.OperationProgress
import com.apate.android.operation.OutputMode
import com.apate.android.operation.RecoveryAction
import com.apate.android.operation.RecoverySummary
import com.apate.android.storage.AccessCapability
import com.apate.android.ui.theme.ApateColors
import com.apate.android.ui.theme.ApateShapes
import com.apate.android.ui.theme.ApateSpacing
import com.apate.android.ui.theme.ApateTypography

/** Candidate C's single-page presentation layer. Business decisions remain in [ApateViewModel]. */
@Composable
fun ApateScreen(
    state: ApateUiState,
    onActionChanged: (ScreenAction) -> Unit,
    onChooseSource: () -> Unit,
    onChooseCustomMask: () -> Unit,
    onMaskChoiceChanged: (MaskChoice) -> Unit,
    onOutputModeChanged: (OutputMode) -> Unit,
    onStart: () -> Unit,
    onConfirm: () -> Unit,
    onDismissConfirmation: () -> Unit,
    onRecover: (RecoveryAction) -> Unit,
    onChooseRecoverySource: () -> Unit,
    onOpenFile: (Uri) -> Unit,
) {
    val scrollState = rememberScrollState()
    val busy = state.operation is OperationUiState.Processing
    val normalOperationsAllowed = ApateUiRules.normalOperationsAllowed(state.recoveryState)
    val normalControlsEnabled = !busy && normalOperationsAllowed

    ApateBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(scrollState)
                .padding(horizontal = ApateSpacing.lg)
                .padding(top = ApateSpacing.md, bottom = ApateSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(ApateSpacing.lg),
        ) {
            ApateHeader(
                selected = state.action,
                enabled = normalControlsEnabled,
                onSelected = onActionChanged,
            )

            RecoverySurface(
                state = state.recoveryState,
                enabled = !busy,
                onRecover = onRecover,
                onChooseRecoverySource = onChooseRecoverySource,
            )

            SelectedFileHero(
                source = state.source,
                access = state.access,
                enabled = normalControlsEnabled,
                onChoose = onChooseSource,
            )

            FormatSelector(
                action = state.action,
                selected = state.maskChoice,
                customMask = state.customMask,
                enabled = normalControlsEnabled,
                onSelected = onMaskChoiceChanged,
                onChooseCustomMask = onChooseCustomMask,
            )

            OutputPanel(
                state = state,
                controlsEnabled = normalControlsEnabled,
                onOutputModeChanged = onOutputModeChanged,
                onStart = onStart,
            )
            OperationStatusSurface(state.operation, onOpenFile)
            CerberusSignature(modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(ApateSpacing.xs))
        }
    }

    ConfirmationDialog(state = state, onConfirm = onConfirm, onDismiss = onDismissConfirmation)
}

@Composable
private fun ApateBackground(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ApateColors.Background, ApateColors.DeepBackground, ApateColors.Background),
                ),
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(ApateColors.Ambient.copy(alpha = 0.76f), Color.Transparent),
                        radius = 780f,
                    ),
                ),
        )
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
            CompositionLocalProvider(LocalContentColor provides ApateColors.TextPrimary) {
                content()
            }
        }
    }
}

@Composable
private fun ApateHeader(selected: ScreenAction, enabled: Boolean, onSelected: (ScreenAction) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Apate", style = ApateTypography.brand, maxLines = 1)
            Text("兼容 Windows Apate v1.4.x", style = ApateTypography.chineseBody, color = ApateColors.TextSecondary)
        }
        ActionModeSwitch(selected = selected, enabled = enabled, onSelected = onSelected)
    }
}

@Composable
private fun ActionModeSwitch(selected: ScreenAction, enabled: Boolean, onSelected: (ScreenAction) -> Unit) {
    Surface(
        modifier = Modifier.widthIn(min = 136.dp, max = 150.dp).height(48.dp),
        shape = ApateShapes.pill,
        color = ApateColors.Control,
        border = BorderStroke(1.dp, ApateColors.BorderSubtle),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(3.dp)) {
            val indicatorWidth = maxWidth / 2
            val indicatorOffset = animateDpAsState(
                targetValue = if (selected == ScreenAction.DISGUISE) 0.dp else indicatorWidth,
                animationSpec = tween(durationMillis = 240),
                label = "actionIndicatorOffset",
            )
            Box(
                Modifier
                    .offset { IntOffset(indicatorOffset.value.roundToPx(), 0) }
                    .width(indicatorWidth)
                    .fillMaxHeight()
                    .clip(ApateShapes.pill)
                    .background(ApateColors.Primary),
            )
            Row(Modifier.fillMaxSize()) {
                ModeOption(
                    action = ScreenAction.DISGUISE,
                    selected = selected == ScreenAction.DISGUISE,
                    enabled = enabled,
                    onClick = { onSelected(ScreenAction.DISGUISE) },
                    modifier = Modifier.testTag("apate_mode_disguise"),
                )
                ModeOption(
                    action = ScreenAction.REVEAL,
                    selected = selected == ScreenAction.REVEAL,
                    enabled = enabled,
                    onClick = { onSelected(ScreenAction.REVEAL) },
                    modifier = Modifier.testTag("apate_mode_reveal"),
                )
            }
        }
    }
}

@Composable
private fun RowScope.ModeOption(
    action: ScreenAction,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = if (action == ScreenAction.DISGUISE) "伪装" else "还原"
    Box(
        modifier = modifier
            .weight(1f)
            .fillMaxSize()
            .clip(ApateShapes.pill)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .semantics {
                this.selected = selected
                this.role = Role.Tab
                stateDescription = if (selected) "已选择" else "未选择"
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = ApateTypography.primaryAction.copy(fontSize = 16.sp), color = if (selected) ApateColors.TextPrimary else ApateColors.TextSecondary)
    }
}

@Composable
private fun SelectedFileHero(source: SelectedDocument?, access: AccessCapability, enabled: Boolean, onChoose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(232.dp)
            .semantics {
                contentDescription = source?.let { "已选择文件 ${it.displayName}" } ?: "尚未选择文件"
            }
            .testTag("apate_selected_file"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = androidx.compose.ui.res.painterResource(R.drawable.apate_hero),
            contentDescription = "Apate 文件主体",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .weight(0.57f)
                .fillMaxSize()
                .padding(end = ApateSpacing.sm)
                .graphicsLayer {
                    scaleX = 1.42f
                    scaleY = 1.42f
                    translationY = 10.dp.toPx()
                },
        )
        Column(
            modifier = Modifier.weight(0.43f).padding(start = ApateSpacing.sm),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start,
        ) {
            if (source == null) {
                Text("尚未选择文件", style = ApateTypography.chineseHeading.copy(fontSize = 18.sp), color = ApateColors.TextSecondary)
                Spacer(Modifier.height(ApateSpacing.sm))
                OutlinedButton(
                    onClick = onChoose,
                    enabled = enabled,
                    modifier = Modifier.height(48.dp).semantics { contentDescription = "选择文件" },
                    shape = ApateShapes.pill,
                    border = BorderStroke(1.dp, ApateColors.BorderAccent),
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(ApateSpacing.xs))
                    Text("选择文件", style = ApateTypography.primaryAction.copy(fontSize = 14.sp))
                }
            } else {
                Text(
                    source.displayName,
                    style = ApateTypography.fileTitle.copy(fontSize = 21.sp),
                    color = ApateColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${source.document.size?.let(::formatByteSize) ?: "大小未知"} · ${source.document.providerDescription}",
                    style = ApateTypography.chineseBody,
                    color = ApateColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(ApateSpacing.md))
                Text(
                    if (access == AccessCapability.IN_PLACE_READY) "支持快速原地处理" else "将创建新的输出文件",
                    style = ApateTypography.chineseBody.copy(fontSize = 11.sp),
                    color = ApateColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(ApateSpacing.xs))
                OutlinedButton(
                    onClick = onChoose,
                    enabled = enabled,
                    modifier = Modifier.height(48.dp),
                    shape = ApateShapes.pill,
                    border = BorderStroke(1.dp, ApateColors.BorderAccent),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(ApateSpacing.xs))
                    Text("更换", style = ApateTypography.primaryAction.copy(fontSize = 14.sp))
                }
            }
        }
    }
}

private data class FormatItem(val choice: MaskChoice, val label: String)

@Composable
private fun FormatSelector(
    action: ScreenAction,
    selected: MaskChoice,
    customMask: SelectedDocument?,
    enabled: Boolean,
    onSelected: (MaskChoice) -> Unit,
    onChooseCustomMask: () -> Unit,
) {
    val disguiseItems = listOf(
        FormatItem(MaskChoice.ONE_KEY, "一键伪装"),
        FormatItem(MaskChoice.JPG, "JPG"),
        // Candidate C's visual order is MP4 then MOV; callbacks retain the real enum mapping.
        FormatItem(MaskChoice.MP4, "MP4"),
        FormatItem(MaskChoice.MOV, "MOV"),
        FormatItem(MaskChoice.EXE, "EXE"),
        FormatItem(MaskChoice.CUSTOM, "自定义"),
    )
    AnimatedContent(
        targetState = action,
        modifier = Modifier.fillMaxWidth().testTag("apate_format_selector"),
        transitionSpec = {
            val enteringFromRight = targetState == ScreenAction.REVEAL
            val enter = slideInHorizontally(tween(280)) { width -> if (enteringFromRight) width else -width } + fadeIn(tween(220))
            val exit = slideOutHorizontally(tween(280)) { width -> if (enteringFromRight) -width else width } + fadeOut(tween(180))
            (enter togetherWith exit).using(SizeTransform(clip = false))
        },
        label = "formatModeTransition",
    ) { displayedAction ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(ApateSpacing.md),
        ) {
            Text(
                if (displayedAction == ScreenAction.REVEAL) "还原方式" else "伪装方式",
                style = ApateTypography.chineseHeading,
                modifier = Modifier.semantics { heading() },
            )
            if (displayedAction == ScreenAction.REVEAL) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    FormatChoice(
                        item = FormatItem(MaskChoice.ONE_KEY, "自动识别"),
                        selected = true,
                        enabled = false,
                        onClick = {},
                        modifier = Modifier.width(96.dp).testTag("apate_reveal_auto_detect"),
                    )
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    disguiseItems.forEach { item ->
                        FormatChoice(
                            item = item,
                            selected = item.choice == selected,
                            enabled = enabled,
                            onClick = { onSelected(item.choice) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            if (displayedAction == ScreenAction.DISGUISE && selected == MaskChoice.CUSTOM) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ApateShapes.control,
                    color = ApateColors.Control,
                    border = BorderStroke(1.dp, ApateColors.BorderSubtle),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = ApateSpacing.lg, vertical = ApateSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Description, contentDescription = null, tint = ApateColors.TextAccent)
                        Spacer(Modifier.width(ApateSpacing.sm))
                        Text(
                            customMask?.displayName ?: "尚未选择面具文件",
                            modifier = Modifier.weight(1f),
                            style = ApateTypography.chineseBody,
                            color = if (customMask == null) ApateColors.TextSecondary else ApateColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        OutlinedButton(
                            onClick = onChooseCustomMask,
                            enabled = enabled,
                            modifier = Modifier.height(48.dp).semantics { contentDescription = "选择面具文件" },
                            shape = ApateShapes.pill,
                            border = BorderStroke(1.dp, ApateColors.BorderAccent),
                        ) { Text("选择面具文件", style = ApateTypography.primaryAction.copy(fontSize = 14.sp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatChoice(item: FormatItem, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .height(84.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics {
                this.selected = selected
                this.role = Role.RadioButton
                stateDescription = if (selected) "已选择" else "未选择"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ApateSpacing.xs),
    ) {
        Box(
            modifier = Modifier
                .size(43.dp)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) ApateColors.Primary else ApateColors.BorderSubtle,
                    shape = CircleShape,
                )
                .background(if (selected) ApateColors.Primary.copy(alpha = 0.16f) else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (selected) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) ApateColors.TextPrimary else ApateColors.TextSecondary,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            item.label,
            style = ApateTypography.latinLabel.copy(fontSize = 12.sp),
            color = if (enabled || selected) ApateColors.TextSecondary else ApateColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier.width(28.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (selected) ApateColors.Primary else Color.Transparent),
        )
    }
}

@Composable
private fun OutputPanel(
    state: ApateUiState,
    controlsEnabled: Boolean,
    onOutputModeChanged: (OutputMode) -> Unit,
    onStart: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ApateShapes.panel,
        color = ApateColors.Panel,
        border = BorderStroke(1.dp, ApateColors.BorderSubtle),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = ApateSpacing.xl, vertical = ApateSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(ApateSpacing.lg),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("输出位置", style = ApateTypography.chineseHeading)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Default.Description, contentDescription = null, tint = ApateColors.TextAccent, modifier = Modifier.size(18.dp))
            }
            OutputModeSwitch(state = state, enabled = controlsEnabled, onSelected = onOutputModeChanged)
            CapabilityNotice(state.access)
            SafetyNotice(state)
            HorizontalDivider(color = ApateColors.BorderSubtle)
            PrimaryOperationButton(state, controlsEnabled, onStart)
        }
    }
}

@Composable
private fun OutputModeSwitch(state: ApateUiState, enabled: Boolean, onSelected: (OutputMode) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = ApateShapes.control,
        color = ApateColors.Control.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, ApateColors.BorderSubtle),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(2.dp)) {
            val indicatorWidth = maxWidth / 2
            val indicatorOffset = animateDpAsState(
                targetValue = if (state.outputMode == OutputMode.IN_PLACE) 0.dp else indicatorWidth,
                animationSpec = tween(durationMillis = 240),
                label = "outputIndicatorOffset",
            )
            Box(
                Modifier
                    .offset { IntOffset(indicatorOffset.value.roundToPx(), 0) }
                    .width(indicatorWidth)
                    .fillMaxHeight()
                    .clip(ApateShapes.control)
                    .background(ApateColors.Primary.copy(alpha = 0.36f)),
            )
            Row(Modifier.fillMaxSize()) {
                OutputModeOption(
                    mode = OutputMode.IN_PLACE,
                    selected = state.outputMode == OutputMode.IN_PLACE,
                    enabled = enabled,
                    onClick = { onSelected(OutputMode.IN_PLACE) },
                    modifier = Modifier.testTag("apate_output_in_place"),
                )
                OutputModeOption(
                    mode = OutputMode.SAVE_AS,
                    selected = state.outputMode == OutputMode.SAVE_AS,
                    enabled = enabled,
                    onClick = { onSelected(OutputMode.SAVE_AS) },
                    modifier = Modifier.testTag("apate_output_save_as"),
                )
            }
        }
    }
}

@Composable
private fun RowScope.OutputModeOption(
    mode: OutputMode,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val label = if (mode == OutputMode.IN_PLACE) "原地处理" else "另存为"
    Box(
        modifier = modifier
            .weight(1f)
            .height(48.dp)
            .clip(ApateShapes.control)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics {
                this.selected = selected
                this.role = Role.RadioButton
                stateDescription = if (selected) "已选择" else "未选择"
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
            if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = ApateColors.TextPrimary, modifier = Modifier.size(18.dp))
            else if (mode == OutputMode.SAVE_AS) Icon(Icons.Default.Download, contentDescription = null, tint = ApateColors.TextSecondary, modifier = Modifier.size(18.dp))
            Text(
                label,
                style = ApateTypography.primaryAction.copy(fontSize = 16.sp),
                color = when {
                    selected -> ApateColors.TextPrimary
                    enabled -> ApateColors.TextSecondary
                    else -> ApateColors.TextMuted
                },
            )
        }
    }
}

@Composable
private fun CapabilityNotice(access: AccessCapability) {
    val (icon, text, color) = when (access) {
        AccessCapability.UNKNOWN -> Triple(Icons.Default.Info, "正在检测文件能力…", ApateColors.TextSecondary)
        AccessCapability.IN_PLACE_READY -> Triple(Icons.Default.Check, "只修改必要字节，大文件也可快速完成", ApateColors.TextSecondary)
        is AccessCapability.SAVE_AS_ONLY -> Triple(Icons.Default.CloudUpload, "当前文件来源仅支持另存，可能需要完整复制：${access.reason}", ApateColors.TextSecondary)
        is AccessCapability.READ_ONLY -> Triple(Icons.Default.Download, "当前文件来源仅可读取，将创建新的输出文件：${access.reason}", ApateColors.TextSecondary)
        is AccessCapability.UNAVAILABLE -> Triple(Icons.Default.ErrorOutline, "当前文件暂不可用，无法开始操作：${access.reason}", ApateColors.Error)
    }
    Row(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = text },
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(ApateSpacing.sm),
    ) {
        Icon(icon, contentDescription = null, tint = if (access == AccessCapability.IN_PLACE_READY) ApateColors.Primary else color, modifier = Modifier.size(18.dp))
        Text(text, style = ApateTypography.chineseBody, color = color)
    }
}

@Composable
private fun SafetyNotice(state: ApateUiState) {
    val text = when {
        state.access is AccessCapability.UNAVAILABLE -> "请重新选择可访问的文件。"
        state.action == ScreenAction.REVEAL && state.revealPreflight == RevealPreflight.Deferred -> "当前来源需要在另存时完整读取并验证。源文件不会被修改。"
        state.action == ScreenAction.REVEAL && state.revealPreflight == RevealPreflight.Invalid -> "文件结构无效，不能执行还原。"
        state.action == ScreenAction.REVEAL && state.revealPreflight == RevealPreflight.Checking && state.source != null -> "正在检查文件结构。"
        state.action == ScreenAction.REVEAL && state.revealPreflight is RevealPreflight.Unavailable -> "当前文件无法读取或验证，不能执行还原：${state.revealPreflight.error.detail}"
        state.action == ScreenAction.REVEAL && (state.revealPreflight as? RevealPreflight.Valid)?.inspection?.confidence == LegacyConfidence.STRUCTURE_ONLY -> "此文件仅符合 Legacy V1 结构，不能确认来源。请先确认并优先另存。"
        state.action == ScreenAction.REVEAL && state.outputMode == OutputMode.IN_PLACE -> "原地还原会改写所选文件；请确认已保留副本。"
        state.action == ScreenAction.REVEAL && state.revealPreflight == RevealPreflight.NotRequested -> "选择文件后将自动识别 Windows Apate v1.4.x 数据。"
        state.outputMode == OutputMode.SAVE_AS -> "将创建新的输出文件；源文件不会被修改。"
        else -> "输出严格兼容 Windows Apate v1.4.x Legacy V1。"
    }
    val isError = state.access is AccessCapability.UNAVAILABLE || state.revealPreflight == RevealPreflight.Invalid || state.revealPreflight is RevealPreflight.Unavailable
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ApateSpacing.sm), verticalAlignment = Alignment.Top) {
        Icon(if (isError) Icons.Default.WarningAmber else Icons.Default.Info, contentDescription = null, tint = if (isError) ApateColors.Error else ApateColors.TextAccent, modifier = Modifier.size(18.dp))
        Text(text, style = ApateTypography.chineseBody, color = if (isError) ApateColors.Error else ApateColors.TextSecondary)
    }
}

private enum class PrimaryCtaVisual {
    IDLE,
    PROCESSING,
    SUCCESS,
    ERROR,
}

private data class PrimaryCtaPresentation(
    val visual: PrimaryCtaVisual,
    val label: String,
    val contentDescription: String,
    val stateDescription: String,
    val enabled: Boolean,
    val gradient: List<Color>,
)

private fun primaryCtaPresentation(state: ApateUiState, controlsEnabled: Boolean): PrimaryCtaPresentation {
    val actionName = if (state.action == ScreenAction.DISGUISE) "伪装" else "还原"
    val startLabel = "开始$actionName"
    val disabledGradient = listOf(ApateColors.DisabledActionStart, ApateColors.DisabledAction, ApateColors.DisabledActionEnd)
    return when (state.operation) {
        OperationUiState.Idle -> {
            val startEnabled = controlsEnabled && canStartFromUi(state)
            PrimaryCtaPresentation(
                visual = PrimaryCtaVisual.IDLE,
                label = startLabel,
                contentDescription = startLabel,
                stateDescription = if (startEnabled) "可用" else "不可用",
                enabled = startEnabled,
                gradient = if (startEnabled) listOf(ApateColors.DeepAction, ApateColors.Primary, ApateColors.Bright) else disabledGradient,
            )
        }
        is OperationUiState.Processing -> PrimaryCtaPresentation(
            visual = PrimaryCtaVisual.PROCESSING,
            label = "正在处理…",
            // Keep the stable action description while stateDescription announces busy status.
            contentDescription = startLabel,
            stateDescription = "正在处理",
            enabled = false,
            gradient = disabledGradient,
        )
        is OperationUiState.Success -> PrimaryCtaPresentation(
            visual = PrimaryCtaVisual.SUCCESS,
            label = "文件已成功$actionName",
            contentDescription = "文件已成功$actionName",
            stateDescription = "操作成功",
            enabled = false,
            gradient = listOf(ApateColors.Success, ApateColors.Success, ApateColors.Bright),
        )
        is OperationUiState.Error -> {
            val retryLabel = "重试$actionName"
            val retryEnabled = controlsEnabled && !state.operation.recoveryAvailable && canStartFromUi(state)
            PrimaryCtaPresentation(
                visual = PrimaryCtaVisual.ERROR,
                label = retryLabel,
                contentDescription = retryLabel,
                stateDescription = if (retryEnabled) "可重试" else "不可用",
                enabled = retryEnabled,
                gradient = if (retryEnabled) {
                    listOf(ApateColors.Error.copy(alpha = 0.76f), ApateColors.Error.copy(alpha = 0.9f), ApateColors.Error)
                } else {
                    disabledGradient
                },
            )
        }
    }
}

@Composable
private fun PrimaryOperationButton(state: ApateUiState, controlsEnabled: Boolean, onStart: () -> Unit) {
    val presentation = primaryCtaPresentation(state, controlsEnabled)
    val gradientStart = animateColorAsState(presentation.gradient[0], tween(220), label = "primaryCtaStart")
    val gradientCenter = animateColorAsState(presentation.gradient[1], tween(220), label = "primaryCtaCenter")
    val gradientEnd = animateColorAsState(presentation.gradient[2], tween(220), label = "primaryCtaEnd")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(66.dp)
            .clip(ApateShapes.pill)
            .background(Brush.horizontalGradient(listOf(gradientStart.value, gradientCenter.value, gradientEnd.value)))
            .clickable(
                enabled = presentation.enabled,
                role = Role.Button,
                onClick = onStart,
            )
            .testTag("apate_primary_action")
            .semantics {
                role = Role.Button
                contentDescription = presentation.contentDescription
                stateDescription = presentation.stateDescription
                if (!presentation.enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (presentation.visual == PrimaryCtaVisual.PROCESSING) {
                CircularProgressIndicator(
                    modifier = Modifier.size(21.dp),
                    color = ApateColors.TextSecondary,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(ApateSpacing.sm))
            } else if (presentation.visual == PrimaryCtaVisual.SUCCESS) {
                Icon(Icons.Default.Check, contentDescription = null, tint = ApateColors.TextPrimary, modifier = Modifier.size(21.dp))
                Spacer(Modifier.width(ApateSpacing.sm))
            }
            Text(
                presentation.label,
                style = ApateTypography.primaryAction,
                color = if (presentation.enabled || presentation.visual == PrimaryCtaVisual.SUCCESS) {
                    ApateColors.TextPrimary
                } else {
                    ApateColors.TextSecondary
                },
            )
        }
    }
}

private fun canStartFromUi(state: ApateUiState): Boolean {
    if (state.source == null || state.operation is OperationUiState.Processing) return false
    if (state.recoveryState !is RecoveryState.None) return false
    if (state.access == AccessCapability.UNKNOWN || state.access is AccessCapability.UNAVAILABLE) return false
    if (state.access is AccessCapability.READ_ONLY || state.access is AccessCapability.SAVE_AS_ONLY) {
        if (state.outputMode != OutputMode.SAVE_AS) return false
    }
    return if (state.action == ScreenAction.DISGUISE) {
        state.maskChoice != MaskChoice.CUSTOM || state.customMask != null
    } else {
        ApateUiRules.canStartReveal(state.access, state.outputMode, state.revealPreflight)
    }
}

@Composable
private fun OperationStatusSurface(operation: OperationUiState, onOpenFile: (Uri) -> Unit) {
    when (operation) {
        OperationUiState.Idle -> Unit
        is OperationUiState.Processing -> ProcessingSurface(operation.progress)
        is OperationUiState.Success -> SuccessSurface(operation, onOpenFile)
        is OperationUiState.Error -> ErrorSurface(operation)
    }
}

@Composable
private fun ProcessingSurface(progress: OperationProgress?) {
    Surface(
        modifier = Modifier.fillMaxWidth().semantics {
            liveRegion = LiveRegionMode.Polite
            stateDescription = progress?.stage ?: "正在处理"
        },
        shape = ApateShapes.control,
        color = ApateColors.Control,
        border = BorderStroke(1.dp, ApateColors.BorderSubtle),
    ) {
        Column(Modifier.padding(ApateSpacing.lg), verticalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
            Text("正在处理", style = MaterialTheme.typography.titleMedium)
            progress?.let {
                Text(it.stage, style = ApateTypography.chineseBody, color = ApateColors.TextSecondary)
                val fraction = if (it.totalBytes > 0) (it.completedBytes.toFloat() / it.totalBytes.toFloat()).coerceIn(0f, 1f) else null
                if (fraction == null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ApateColors.Primary)
                } else {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = ApateColors.Primary)
                }
            } ?: LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ApateColors.Primary)
        }
    }
}

@Composable
private fun SuccessSurface(operation: OperationUiState.Success, onOpenFile: (Uri) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("apate_operation_result").semantics { contentDescription = "操作成功" },
        shape = ApateShapes.control,
        color = ApateColors.Success.copy(alpha = 0.58f),
        border = BorderStroke(1.dp, ApateColors.TextAccent.copy(alpha = 0.42f)),
    ) {
        Column(Modifier.padding(ApateSpacing.lg), verticalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
                Icon(Icons.Default.Check, contentDescription = null, tint = ApateColors.TextPrimary)
                Text(if (operation.contentCommitted) "内容处理完成" else "恢复操作完成", style = MaterialTheme.typography.titleMedium)
            }
            Text(operation.outputDisplayName ?: "文件已完成", style = ApateTypography.fileTitle.copy(fontSize = 18.sp))
            if (operation.renamePending) Text("内容已完成，文件名未修改，可稍后重试。", style = ApateTypography.chineseBody, color = ApateColors.TextSecondary)
            OutlinedButton(onClick = { onOpenFile(operation.outputUri) }, modifier = Modifier.height(48.dp), shape = ApateShapes.pill, border = BorderStroke(1.dp, ApateColors.TextAccent)) {
                Icon(Icons.AutoMirrored.Filled.Launch, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(ApateSpacing.xs))
                Text("打开文件", style = ApateTypography.primaryAction.copy(fontSize = 14.sp))
            }
        }
    }
}

@Composable
private fun ErrorSurface(operation: OperationUiState.Error) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("apate_operation_result"),
        shape = ApateShapes.control,
        color = ApateColors.Error.copy(alpha = 0.2f),
        border = BorderStroke(1.dp, ApateColors.Error.copy(alpha = 0.62f)),
    ) {
        Column(Modifier.padding(ApateSpacing.lg), verticalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = ApateColors.Error)
                Text("处理失败", style = MaterialTheme.typography.titleMedium, color = ApateColors.TextPrimary)
            }
            Text(operation.error.detail, style = ApateTypography.chineseBody, color = ApateColors.TextPrimary)
            if (operation.recoveryAvailable) Text("存在待恢复任务，请先完成恢复。", style = ApateTypography.chineseBody, color = ApateColors.TextSecondary)
            if (operation.outputUri != null) Text("请检查或删除未验证的输出文件后重试。", style = ApateTypography.chineseBody, color = ApateColors.TextSecondary)
        }
    }
}

@Composable
private fun RecoverySurface(state: RecoveryState, enabled: Boolean, onRecover: (RecoveryAction) -> Unit, onChooseRecoverySource: () -> Unit) {
    when (state) {
        RecoveryState.Checking -> RecoveryCheckingSurface()
        RecoveryState.None -> Unit
        is RecoveryState.Pending -> RecoveryPendingSurface(state.summary, enabled, onRecover, onChooseRecoverySource)
        is RecoveryState.Unavailable -> RecoveryUnavailableSurface(state.error)
    }
}

@Composable
private fun RecoveryCheckingSurface() {
    Surface(modifier = Modifier.fillMaxWidth(), shape = ApateShapes.control, color = ApateColors.Control, border = BorderStroke(1.dp, ApateColors.BorderSubtle)) {
        Row(Modifier.padding(ApateSpacing.lg), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ApateColors.TextAccent)
            Spacer(Modifier.width(ApateSpacing.sm))
            Text("正在检查安全操作记录…", style = ApateTypography.chineseBody, color = ApateColors.TextSecondary)
        }
    }
}

@Composable
private fun RecoveryPendingSurface(recovery: RecoverySummary, enabled: Boolean, onRecover: (RecoveryAction) -> Unit, onChooseRecoverySource: () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = ApateShapes.panel, color = ApateColors.Control, border = BorderStroke(1.dp, ApateColors.BorderAccent)) {
        Column(Modifier.padding(ApateSpacing.xl), verticalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
                Icon(Icons.Default.WarningAmber, contentDescription = null, tint = ApateColors.TextAccent)
                Text("检测到待恢复任务", style = ApateTypography.chineseHeading.copy(fontSize = 18.sp))
            }
            Text("阶段：${recovery.phase}", style = ApateTypography.chineseBody, color = ApateColors.TextSecondary)
            if (recovery.permissionLost) {
                Text("原文件权限可能已丢失。请选择同一文件重新绑定；内容不会在匹配前写入。", style = ApateTypography.chineseBody, color = ApateColors.TextSecondary)
                OutlinedButton(onClick = onChooseRecoverySource, enabled = enabled, modifier = Modifier.height(48.dp), shape = ApateShapes.pill, border = BorderStroke(1.dp, ApateColors.BorderAccent)) {
                    Text("重新选择文件", style = ApateTypography.primaryAction.copy(fontSize = 14.sp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
                if (recovery.phase == JournalPhase.RECOVERY_DURABLE) {
                    OutlinedButton(onClick = { onRecover(RecoveryAction.ROLLBACK) }, enabled = enabled, modifier = Modifier.height(48.dp), shape = ApateShapes.pill) {
                        Text("回滚", style = ApateTypography.primaryAction.copy(fontSize = 14.sp))
                    }
                    if (recovery.canContinue) {
                        Button(onClick = { onRecover(RecoveryAction.CONTINUE) }, enabled = enabled, modifier = Modifier.height(48.dp), shape = ApateShapes.pill) {
                            Text(if (recovery.kind.name == "REVEAL") "继续还原" else "继续伪装", style = ApateTypography.primaryAction.copy(fontSize = 14.sp))
                        }
                    }
                } else {
                    Button(onClick = { onRecover(recovery.defaultAction) }, enabled = enabled, modifier = Modifier.height(48.dp), shape = ApateShapes.pill) {
                        Text("继续恢复", style = ApateTypography.primaryAction.copy(fontSize = 14.sp))
                    }
                    if (recovery.phase == JournalPhase.RENAME_PENDING) {
                        OutlinedButton(onClick = { onRecover(RecoveryAction.ACCEPT_CURRENT_NAME) }, enabled = enabled, modifier = Modifier.height(48.dp), shape = ApateShapes.pill) {
                            Text("保留当前文件名", style = ApateTypography.primaryAction.copy(fontSize = 14.sp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecoveryUnavailableSurface(error: OperationError) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = ApateShapes.panel, color = ApateColors.Error.copy(alpha = 0.2f), border = BorderStroke(1.dp, ApateColors.Error.copy(alpha = 0.62f))) {
        Column(Modifier.padding(ApateSpacing.xl), verticalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ApateSpacing.sm)) {
                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = ApateColors.Error)
                Text("安全操作记录不可用", style = ApateTypography.chineseHeading.copy(fontSize = 18.sp))
            }
            Text("安全操作记录无法读取。为避免覆盖恢复信息，已禁止开始新任务。", style = ApateTypography.chineseBody, color = ApateColors.TextPrimary)
            Text(error.detail, style = ApateTypography.chineseBody, color = ApateColors.TextSecondary)
        }
    }
}

@Composable
private fun ConfirmationDialog(state: ApateUiState, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    if (!state.showConfirmation) return
    val text = when {
        state.action == ScreenAction.REVEAL && state.revealPreflight == RevealPreflight.Deferred -> "当前来源需要在另存时完整读取并验证。源文件不会被修改。"
        state.action == ScreenAction.REVEAL && state.outputMode == OutputMode.IN_PLACE -> "请确认这是Apate 文件；原地还原会改写所选文件。"
        state.action == ScreenAction.REVEAL -> "请确认这是Apate 文件；另存为不会修改源文件。"
        state.outputMode == OutputMode.SAVE_AS -> "将创建新的输出文件；源文件不会被修改。"
        else -> "将按 Windows Apate v1.4.x Legacy V1 格式处理文件。"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认操作", style = ApateTypography.chineseHeading.copy(fontSize = 19.sp)) },
        text = { Text(text, style = ApateTypography.chineseBody) },
        confirmButton = { Button(onClick = onConfirm, shape = ApateShapes.pill, modifier = Modifier.height(48.dp)) { Text("确认", style = ApateTypography.primaryAction.copy(fontSize = 15.sp)) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.height(48.dp)) { Text("取消", style = ApateTypography.primaryAction.copy(fontSize = 15.sp)) } },
        containerColor = ApateColors.PanelStrong,
        titleContentColor = ApateColors.TextPrimary,
        textContentColor = ApateColors.TextSecondary,
    )
}

private fun formatByteSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KiB"
    else -> "${bytes / (1024 * 1024)} MiB"
}
