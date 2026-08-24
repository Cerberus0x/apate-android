package com.apate.android.ui

import android.net.Uri
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.apate.android.operation.OperationError
import com.apate.android.operation.OperationErrorCode
import com.apate.android.operation.OperationProgress
import com.apate.android.operation.RecoveryAction
import com.apate.android.operation.RecoverySummary
import com.apate.android.core.BuiltInMask
import com.apate.android.core.LegacyConfidence
import com.apate.android.core.LegacyInspection
import com.apate.android.storage.AccessCapability
import com.apate.android.storage.DocumentInfo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ApateScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var renderedState: MutableState<ApateUiState>? = null

    @Test
    fun outputPreferenceIsReversibleWithoutASelectedFile() {
        val localState = mutableStateOf(ApateUiState(recoveryState = RecoveryState.None))
        composeRule.setContent {
            com.apate.android.ui.theme.ApateTheme {
                ApateScreen(
                    state = localState.value,
                    onActionChanged = {},
                    onChooseSource = {},
                    onChooseCustomMask = {},
                    onMaskChoiceChanged = {},
                    onOutputModeChanged = { mode -> localState.value = localState.value.copy(outputMode = mode) },
                    onStart = {},
                    onConfirm = {},
                    onDismissConfirmation = {},
                    onRecover = {},
                    onChooseRecoverySource = {},
                    onOpenFile = {},
                )
            }
        }

        composeRule.onNodeWithTag("apate_output_save_as").performScrollTo().performClick().assertIsSelected()
        composeRule.onNodeWithTag("apate_output_in_place").performClick().assertIsSelected()
        composeRule.onNodeWithContentDescription("开始伪装").assertIsNotEnabled()
    }

    @Test
    fun emptySelectedSaveAsCustomBusySuccessErrorAndRecoveryStatesAreVisible() {
        render(ApateUiState())
        composeRule.onNodeWithText("尚未选择文件").assertIsDisplayed()

        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.SAVE_AS_ONLY("不支持随机访问"),
                outputMode = com.apate.android.operation.OutputMode.SAVE_AS,
            ),
        )
        composeRule.onNodeWithText("source.bin").assertIsDisplayed()
        composeRule.onNodeWithText("当前文件来源仅支持另存，可能需要完整复制：不支持随机访问").assertIsDisplayed()

        render(
            ApateUiState(
                source = selected(),
                maskChoice = MaskChoice.CUSTOM,
                access = AccessCapability.IN_PLACE_READY,
            ),
        )
        composeRule.onNodeWithText("尚未选择面具文件").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("开始伪装").assertIsNotEnabled()

        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                operation = OperationUiState.Processing(OperationProgress("写入面具", 1, 4)),
            ),
        )
        composeRule.onNodeWithText("正在处理").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("开始伪装").assertIsNotEnabled()

        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                operation = OperationUiState.Success(Uri.parse("content://test/out"), "out.jpg", true, false),
            ),
        )
        composeRule.onNodeWithText("内容处理完成").performScrollTo().assertIsDisplayed()

        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                operation = OperationUiState.Error(OperationError(OperationErrorCode.VERIFICATION_FAILURE, "文件写入校验失败"), false),
            ),
        )
        composeRule.onNodeWithText("文件写入校验失败").performScrollTo().assertIsDisplayed()

        render(
            ApateUiState(
                source = selected(),
                recoveryState = RecoveryState.Pending(
                    RecoverySummary(
                        operationIdPrefix = "abcdef12",
                        kind = com.apate.android.operation.OperationKind.DISGUISE,
                        phase = com.apate.android.operation.JournalPhase.RECOVERY_DURABLE,
                        canContinue = true,
                        defaultAction = RecoveryAction.ROLLBACK,
                    ),
                ),
            ),
        )
        composeRule.onNodeWithText("检测到待恢复任务").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("回滚").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("开始伪装").assertIsNotEnabled()
    }

    @Test
    fun unavailableRecoveryBlocksNormalCtaAndDeferredRevealAllowsConfirmedSaveAsOnly() {
        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                recoveryState = RecoveryState.Unavailable(
                    OperationError(OperationErrorCode.JOURNAL_UNAVAILABLE, "安全操作记录无法读取"),
                ),
            ),
        )
        composeRule.onNodeWithText("安全操作记录无法读取。为避免覆盖恢复信息，已禁止开始新任务。").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("开始伪装").assertIsNotEnabled()

        render(
            ApateUiState(
                action = ScreenAction.REVEAL,
                source = selected(),
                access = AccessCapability.SAVE_AS_ONLY("需要 staging"),
                outputMode = com.apate.android.operation.OutputMode.SAVE_AS,
                revealPreflight = RevealPreflight.Deferred,
                confirmationRequired = true,
                recoveryState = RecoveryState.None,
            ),
        )
        composeRule.onNodeWithText("当前来源需要在另存时完整读取并验证。源文件不会被修改。").assertIsDisplayed()
        composeRule.onNodeWithText("原地处理").assertIsEnabled()
        composeRule.onNodeWithContentDescription("开始还原").assertIsEnabled()

        render(
            ApateUiState(
                action = ScreenAction.REVEAL,
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                outputMode = com.apate.android.operation.OutputMode.SAVE_AS,
                revealPreflight = RevealPreflight.Invalid,
                recoveryState = RecoveryState.None,
            ),
        )
        composeRule.onNodeWithContentDescription("开始还原").assertIsNotEnabled()
    }

    @Test
    fun revealShowsOnlyCenteredAutoDetectAndOutputChoiceRemainsReversible() {
        render(
            ApateUiState(
                action = ScreenAction.REVEAL,
                source = selected(),
                maskChoice = MaskChoice.JPG,
                access = AccessCapability.IN_PLACE_READY,
                outputMode = com.apate.android.operation.OutputMode.SAVE_AS,
                revealPreflight = RevealPreflight.Invalid,
                recoveryState = RecoveryState.None,
            ),
        )

        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("apate_reveal_auto_detect").assertIsDisplayed()
        composeRule.onNodeWithText("自动识别").assertIsDisplayed()
        composeRule.onNodeWithText("JPG").assertDoesNotExist()
        composeRule.onNodeWithText("MP4").assertDoesNotExist()
        composeRule.onNodeWithText("MOV").assertDoesNotExist()
        composeRule.onNodeWithText("EXE").assertDoesNotExist()
        composeRule.onNodeWithText("自定义").assertDoesNotExist()
        composeRule.onNodeWithTag("apate_output_in_place").assertIsEnabled()
        composeRule.onNodeWithContentDescription("开始还原").assertIsNotEnabled()
    }

    @Test
    fun candidateCStableAnchorsAndSuccessResultAreRendered() {
        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                recoveryState = RecoveryState.None,
            ),
        )
        listOf(
            "apate_mode_disguise",
            "apate_mode_reveal",
            "apate_selected_file",
            "apate_format_selector",
            "apate_output_in_place",
            "apate_output_save_as",
            "apate_primary_action",
        ).forEach { tag -> composeRule.onNodeWithTag(tag).assertExists() }
        composeRule.onNodeWithTag("apate_primary_action").performScrollTo().assertIsEnabled().assertIsDisplayed()
        composeRule.onNodeWithTag("apate_cerberus_signature").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("BUILT BY CERBERUS").assertCountEquals(1)

        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                recoveryState = RecoveryState.None,
                operation = OperationUiState.Success(Uri.parse("content://test/out"), "out.mp4", true, true),
            ),
        )
        composeRule.onNodeWithTag("apate_operation_result").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("内容已完成，文件名未修改，可稍后重试。").assertIsDisplayed()
    }

    @Test
    fun readOnlySaveAsKeepsCopyNoticeAllowsPreferenceSwitchAndEnablesSaveAsCta() {
        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.READ_ONLY("Provider 只读"),
                outputMode = com.apate.android.operation.OutputMode.SAVE_AS,
                recoveryState = RecoveryState.None,
            ),
        )
        composeRule.onNodeWithText("当前文件来源仅可读取，将创建新的输出文件：Provider 只读").assertIsDisplayed()
        composeRule.onNodeWithTag("apate_output_in_place").assertIsEnabled()
        composeRule.onNodeWithContentDescription("开始伪装").assertIsEnabled()
    }

    @Test
    fun inPlaceRevealConfirmationUsesPublicCopyOnly() {
        render(
            ApateUiState(
                action = ScreenAction.REVEAL,
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                outputMode = com.apate.android.operation.OutputMode.IN_PLACE,
                revealPreflight = RevealPreflight.Valid(
                    LegacyInspection(
                        disguisedLength = 9,
                        maskLength = 4,
                        originalLength = 1,
                        savedHeadLength = 1,
                        tailStart = 4,
                        confidence = LegacyConfidence.KNOWN_MASK,
                        recognizedMask = BuiltInMask.JPG,
                    ),
                ),
                confirmationRequired = true,
                showConfirmation = true,
                recoveryState = RecoveryState.None,
            ),
        )

        composeRule.onNodeWithText("请确认这是Apate 文件；原地还原会改写所选文件。").assertIsDisplayed()
        composeRule.onAllNodesWithText("Legacy V1", substring = true).assertCountEquals(0)
    }

    @Test
    fun unavailableAccessShowsReasonAndBlocksCta() {
        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.UNAVAILABLE("Provider 已断开"),
                recoveryState = RecoveryState.None,
            ),
        )
        composeRule.onNodeWithText("当前文件暂不可用，无法开始操作：Provider 已断开").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("开始伪装").assertIsNotEnabled()
    }

    @Test
    fun revealPreflightCheckingInvalidAndUnavailableStatesBlockCta() {
        render(
            ApateUiState(
                action = ScreenAction.REVEAL,
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                outputMode = com.apate.android.operation.OutputMode.SAVE_AS,
                revealPreflight = RevealPreflight.Checking,
                recoveryState = RecoveryState.None,
            ),
        )
        composeRule.onNodeWithText("正在检查文件结构。").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("开始还原").assertIsNotEnabled()

        render(
            ApateUiState(
                action = ScreenAction.REVEAL,
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                outputMode = com.apate.android.operation.OutputMode.SAVE_AS,
                revealPreflight = RevealPreflight.Invalid,
                recoveryState = RecoveryState.None,
            ),
        )
        composeRule.onNodeWithText("文件结构无效，不能执行还原。").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("开始还原").assertIsNotEnabled()

        render(
            ApateUiState(
                action = ScreenAction.REVEAL,
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                outputMode = com.apate.android.operation.OutputMode.SAVE_AS,
                revealPreflight = RevealPreflight.Unavailable(
                    OperationError(OperationErrorCode.READ_WRITE_FAILURE, "读取超时"),
                ),
                recoveryState = RecoveryState.None,
            ),
        )
        composeRule.onNodeWithText("当前文件无法读取或验证，不能执行还原：读取超时").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("开始还原").assertIsNotEnabled()
    }

    @Test
    fun deferredRevealShowsConfirmationAndAllowsConfirmedSaveAs() {
        render(
            ApateUiState(
                action = ScreenAction.REVEAL,
                source = selected(),
                access = AccessCapability.SAVE_AS_ONLY("需要 staging"),
                outputMode = com.apate.android.operation.OutputMode.SAVE_AS,
                revealPreflight = RevealPreflight.Deferred,
                confirmationRequired = true,
                showConfirmation = true,
                recoveryState = RecoveryState.None,
            ),
        )
        composeRule.onNodeWithContentDescription("开始还原").assertIsEnabled()
        composeRule.onNodeWithText("确认操作").assertIsDisplayed()
        composeRule.onAllNodesWithText("当前来源需要在另存时完整读取并验证。源文件不会被修改。")
            .assertCountEquals(2)
    }

    @Test
    fun recoveryCheckingAndPermissionLostPendingRecoveryBlockNormalCta() {
        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                recoveryState = RecoveryState.Checking,
            ),
        )
        composeRule.onNodeWithText("正在检查安全操作记录…").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("开始伪装").assertIsNotEnabled()

        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                recoveryState = RecoveryState.Pending(
                    RecoverySummary(
                        operationIdPrefix = "permission",
                        kind = com.apate.android.operation.OperationKind.DISGUISE,
                        phase = com.apate.android.operation.JournalPhase.RECOVERY_DURABLE,
                        canContinue = true,
                        defaultAction = RecoveryAction.ROLLBACK,
                        permissionLost = true,
                    ),
                ),
            ),
        )
        composeRule.onNodeWithText("原文件权限可能已丢失。请选择同一文件重新绑定；内容不会在匹配前写入。").assertIsDisplayed()
        composeRule.onNodeWithText("重新选择文件").assertIsDisplayed()
        composeRule.onNodeWithText("继续伪装").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("开始伪装").assertIsNotEnabled()
    }

    @Test
    fun operationSuccessMapsCtaAndKeepsResultDetailsForBothActions() {
        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                recoveryState = RecoveryState.None,
                operation = OperationUiState.Success(Uri.parse("content://test/out"), "out.jpg", true, true),
            ),
        )
        composeRule.onNodeWithText("文件已成功伪装").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("文件已成功伪装").assertIsNotEnabled()
        composeRule.onNodeWithTag("apate_operation_result").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("out.jpg").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("内容已完成，文件名未修改，可稍后重试。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("打开文件").performScrollTo().assertIsDisplayed()

        render(
            ApateUiState(
                action = ScreenAction.REVEAL,
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                recoveryState = RecoveryState.None,
                operation = OperationUiState.Success(Uri.parse("content://test/restored"), "restored.bin", true, false),
            ),
        )
        composeRule.onNodeWithText("文件已成功还原").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("文件已成功还原").assertIsNotEnabled()
    }

    @Test
    fun operationErrorKeepsPartialOutputDetailsAndOffersRetryWhenSafe() {
        render(
            ApateUiState(
                source = selected(),
                access = AccessCapability.IN_PLACE_READY,
                recoveryState = RecoveryState.None,
                operation = OperationUiState.Error(
                    OperationError(OperationErrorCode.VERIFICATION_FAILURE, "输出校验失败"),
                    recoveryAvailable = false,
                    outputUri = Uri.parse("content://test/partial"),
                ),
            ),
        )
        composeRule.onNodeWithText("输出校验失败").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("请检查或删除未验证的输出文件后重试。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("重试伪装").performScrollTo().assertIsEnabled()
    }

    @Test
    fun primaryActionRemainsReachableAtLargeFontScale() {
        val state = ApateUiState(
            source = selected(),
            access = AccessCapability.IN_PLACE_READY,
            recoveryState = RecoveryState.None,
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.3f)) {
                com.apate.android.ui.theme.ApateTheme {
                    ApateScreen(
                        state = state,
                        onActionChanged = {},
                        onChooseSource = {},
                        onChooseCustomMask = {},
                        onMaskChoiceChanged = {},
                        onOutputModeChanged = {},
                        onStart = {},
                        onConfirm = {},
                        onDismissConfirmation = {},
                        onRecover = {},
                        onChooseRecoverySource = {},
                        onOpenFile = {},
                    )
                }
            }
        }
        composeRule.onNodeWithTag("apate_primary_action").performScrollTo().assertIsDisplayed()
    }

    private fun render(state: ApateUiState) {
        val currentState = renderedState
        if (currentState == null) {
            val firstState = mutableStateOf(state)
            renderedState = firstState
            composeRule.setContent {
                com.apate.android.ui.theme.ApateTheme {
                    ApateScreen(
                        state = firstState.value,
                        onActionChanged = {},
                        onChooseSource = {},
                        onChooseCustomMask = {},
                        onMaskChoiceChanged = {},
                        onOutputModeChanged = {},
                        onStart = {},
                        onConfirm = {},
                        onDismissConfirmation = {},
                        onRecover = {},
                        onChooseRecoverySource = {},
                        onOpenFile = {},
                    )
                }
            }
        } else {
            composeRule.runOnIdle { currentState.value = state }
        }
    }

    private fun selected(): SelectedDocument = SelectedDocument(
        DocumentInfo(Uri.parse("content://test/source"), "source.bin", 10, "内容提供方"),
    )
}
