package com.apate.android.ui

import android.net.Uri
import com.apate.android.core.LegacyInspection
import com.apate.android.operation.OperationError
import com.apate.android.operation.OperationProgress
import com.apate.android.operation.OutputMode
import com.apate.android.operation.RecoverySummary
import com.apate.android.storage.AccessCapability
import com.apate.android.storage.DocumentInfo

enum class ScreenAction {
    DISGUISE,
    REVEAL,
}

enum class MaskChoice {
    ONE_KEY,
    JPG,
    MOV,
    MP4,
    EXE,
    CUSTOM,
}

data class SelectedDocument(val document: DocumentInfo) {
    val displayName: String
        get() = document.displayName ?: "未命名文件"
}

sealed interface OperationUiState {
    data object Idle : OperationUiState
    data class Processing(val progress: OperationProgress? = null) : OperationUiState
    data class Success(
        val outputUri: Uri,
        val outputDisplayName: String?,
        val contentCommitted: Boolean,
        val renamePending: Boolean,
    ) : OperationUiState
    data class Error(
        val error: OperationError,
        val recoveryAvailable: Boolean,
        val outputUri: Uri? = null,
    ) : OperationUiState
}

/** Explicit startup/recovery loading state. Normal operations are safe only in [None]. */
sealed interface RecoveryState {
    data object Checking : RecoveryState
    data object None : RecoveryState
    data class Pending(val summary: RecoverySummary) : RecoveryState
    data class Unavailable(val error: OperationError) : RecoveryState
}

/** Result of the non-destructive Reveal precheck. */
sealed interface RevealPreflight {
    data object NotRequested : RevealPreflight
    data object Checking : RevealPreflight
    data class Valid(val inspection: LegacyInspection) : RevealPreflight
    data object Deferred : RevealPreflight
    data object Invalid : RevealPreflight
    data class Unavailable(val error: OperationError) : RevealPreflight
}

/** Keeps non-seekable Save As sources out of direct random-access inspection. */
internal object RevealPreflightPolicy {
    fun resolve(
        access: AccessCapability,
        inspectInPlaceSource: () -> RevealPreflight,
    ): RevealPreflight {
        if (access is AccessCapability.UNAVAILABLE) {
            return RevealPreflight.Unavailable(
                OperationError(com.apate.android.operation.OperationErrorCode.PERMISSION_DENIED, access.reason),
            )
        }
        return if (access == AccessCapability.IN_PLACE_READY) {
            inspectInPlaceSource()
        } else {
            RevealPreflight.Deferred
        }
    }
}

/** Android-free UI safety rules shared by ViewModel and composables. */
internal object ApateUiRules {
    fun normalOperationsAllowed(recoveryState: RecoveryState): Boolean = recoveryState is RecoveryState.None

    fun canExecuteInPlace(
        action: ScreenAction,
        access: AccessCapability,
        revealPreflight: RevealPreflight,
    ): Boolean = access is AccessCapability.IN_PLACE_READY &&
        (action != ScreenAction.REVEAL || revealPreflight is RevealPreflight.Valid)

    fun canStartReveal(
        access: AccessCapability,
        outputMode: OutputMode,
        revealPreflight: RevealPreflight,
    ): Boolean {
        if (access == AccessCapability.UNKNOWN || access is AccessCapability.UNAVAILABLE) return false
        return when (revealPreflight) {
            is RevealPreflight.Valid -> outputMode == OutputMode.SAVE_AS || access is AccessCapability.IN_PLACE_READY
            RevealPreflight.Deferred -> outputMode == OutputMode.SAVE_AS
            RevealPreflight.NotRequested,
            RevealPreflight.Checking,
            RevealPreflight.Invalid,
            is RevealPreflight.Unavailable -> false
        }
    }

    fun requiresRevealConfirmation(
        outputMode: OutputMode,
        revealPreflight: RevealPreflight,
    ): Boolean = when (revealPreflight) {
        RevealPreflight.Deferred -> true
        is RevealPreflight.Valid ->
            revealPreflight.inspection.confidence == com.apate.android.core.LegacyConfidence.STRUCTURE_ONLY ||
                outputMode == OutputMode.IN_PLACE
        else -> false
    }

}

data class ApateUiState(
    val action: ScreenAction = ScreenAction.DISGUISE,
    val source: SelectedDocument? = null,
    val maskChoice: MaskChoice = MaskChoice.ONE_KEY,
    val customMask: SelectedDocument? = null,
    val access: AccessCapability = AccessCapability.UNKNOWN,
    val outputMode: OutputMode = OutputMode.IN_PLACE,
    val revealPreflight: RevealPreflight = RevealPreflight.NotRequested,
    val confirmationRequired: Boolean = false,
    val showConfirmation: Boolean = false,
    val operation: OperationUiState = OperationUiState.Idle,
    val recoveryState: RecoveryState = RecoveryState.Checking,
)

sealed interface UiEvent {
    data object PickSource : UiEvent
    data object PickCustomMask : UiEvent
    data object PickRecoverySource : UiEvent
    data class CreateOutput(val suggestedName: String) : UiEvent
    data class OpenFile(val uri: Uri) : UiEvent
}
