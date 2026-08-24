package com.apate.android.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.apate.android.core.BuiltInMask
import com.apate.android.core.InvalidLegacyFormat
import com.apate.android.core.InvalidMaskLength
import com.apate.android.core.LegacyApateCodec
import com.apate.android.operation.JournalUnavailable
import com.apate.android.operation.OperationCoordinator
import com.apate.android.operation.OperationError
import com.apate.android.operation.OperationErrorCode
import com.apate.android.operation.OperationKind
import com.apate.android.operation.OperationProgress
import com.apate.android.operation.OperationRequest
import com.apate.android.operation.OperationResult
import com.apate.android.operation.OutputMode
import com.apate.android.operation.RecoveryAction
import com.apate.android.operation.RecoveryCoordinator
import com.apate.android.storage.AccessCapability
import com.apate.android.storage.DocumentGateway
import com.apate.android.storage.MaskReference
import com.apate.android.storage.StorageFailure
import com.apate.android.storage.StorageFailureKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ApateViewModel(
    private val gateway: DocumentGateway,
    private val coordinator: OperationCoordinator,
    private val recoveryCoordinator: RecoveryCoordinator,
) : ViewModel() {
    private val _state = MutableStateFlow(ApateUiState())
    val state: StateFlow<ApateUiState> = _state.asStateFlow()

    private val eventChannel = Channel<UiEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            refreshRecovery()
        }
    }

    fun chooseSource() {
        eventChannel.trySend(UiEvent.PickSource)
    }

    fun chooseCustomMask() {
        eventChannel.trySend(UiEvent.PickCustomMask)
    }

    fun onSourcePicked(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val source = SelectedDocument(gateway.captureDocument(uri))
                selectSource(source)
            } catch (_: Exception) {
                setError(com.apate.android.operation.OperationErrorCode.PERMISSION_DENIED, "无法读取该文件", false)
            }
        }
    }

    fun onCustomMaskPicked(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val mask = SelectedDocument(gateway.captureDocument(uri))
                _state.update { it.copy(customMask = mask, operation = OperationUiState.Idle) }
            } catch (_: Exception) {
                setError(com.apate.android.operation.OperationErrorCode.PERMISSION_DENIED, "无法读取面具文件", false)
            }
        }
    }

    fun setAction(action: ScreenAction) {
        _state.update { current ->
            current.copy(
                action = action,
                revealPreflight = if (action == ScreenAction.REVEAL && current.source != null) {
                    RevealPreflight.Checking
                } else {
                    RevealPreflight.NotRequested
                },
                confirmationRequired = false,
                showConfirmation = false,
                operation = OperationUiState.Idle,
            )
        }
        _state.value.source?.let { source ->
            viewModelScope.launch(Dispatchers.IO) { refreshSourceState(source) }
        }
    }

    fun setMaskChoice(choice: MaskChoice) {
        _state.update { it.copy(maskChoice = choice, operation = OperationUiState.Idle) }
    }

    fun setOutputMode(mode: OutputMode) {
        _state.update { current ->
            current.copy(
                // Output mode is a reversible user preference. The start gates below remain
                // authoritative when the selected source cannot safely use that mode.
                outputMode = mode,
                confirmationRequired = current.action == ScreenAction.REVEAL &&
                    ApateUiRules.requiresRevealConfirmation(mode, current.revealPreflight),
            )
        }
    }

    fun requestStart() {
        val snapshot = _state.value
        if (!canStart(snapshot)) return
        if (snapshot.confirmationRequired) {
            _state.update { it.copy(showConfirmation = true) }
        } else {
            continueStart()
        }
    }

    fun confirmStart() {
        _state.update { it.copy(showConfirmation = false) }
        continueStart()
    }

    fun dismissConfirmation() {
        _state.update { it.copy(showConfirmation = false) }
    }

    fun onOutputPicked(uri: Uri) {
        startOperation(uri)
    }

    fun recover(action: RecoveryAction) {
        if (_state.value.recoveryState !is RecoveryState.Pending) return
        _state.update { it.copy(operation = OperationUiState.Processing()) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = recoveryCoordinator.execute(action, ::updateProgress)
            publishResult(result)
            refreshRecovery()
        }
    }

    fun chooseRecoverySource() {
        if (_state.value.recoveryState !is RecoveryState.Pending) return
        eventChannel.trySend(UiEvent.PickRecoverySource)
    }

    fun onRecoverySourcePicked(uri: Uri) {
        if (_state.value.recoveryState !is RecoveryState.Pending) return
        viewModelScope.launch(Dispatchers.IO) {
            val result = recoveryCoordinator.rebind(uri)
            publishResult(result)
            refreshRecovery()
        }
    }

    fun openResult(uri: Uri) {
        eventChannel.trySend(UiEvent.OpenFile(uri))
    }

    private fun selectSource(source: SelectedDocument) {
        _state.update {
            it.copy(
                source = source,
                revealPreflight = if (it.action == ScreenAction.REVEAL) RevealPreflight.Checking else RevealPreflight.NotRequested,
                access = AccessCapability.UNKNOWN,
                operation = OperationUiState.Idle,
            )
        }
        refreshSourceState(source)
    }

    private fun refreshSourceState(source: SelectedDocument) {
        val action = _state.value.action
        val access = try {
            gateway.probeInPlace(source.document.uri)
        } catch (_: Exception) {
            AccessCapability.UNAVAILABLE("无法检测文件能力")
        }
        val revealPreflight = if (action == ScreenAction.REVEAL) {
            inspectRevealPreflight(source, access)
        } else {
            RevealPreflight.NotRequested
        }
        _state.update { current ->
            if (current.source?.document?.uri != source.document.uri || current.action != action) return@update current
            current.copy(
                access = access,
                revealPreflight = revealPreflight,
                confirmationRequired = action == ScreenAction.REVEAL &&
                    ApateUiRules.requiresRevealConfirmation(current.outputMode, revealPreflight),
            )
        }
    }

    private fun continueStart() {
        val snapshot = _state.value
        if (!canStart(snapshot)) return
        if (snapshot.outputMode == OutputMode.SAVE_AS) {
            eventChannel.trySend(UiEvent.CreateOutput(defaultOutputName(snapshot)))
        } else {
            startOperation(null)
        }
    }

    private fun startOperation(outputUri: Uri?) {
        val snapshot = _state.value
        if (!canStart(snapshot)) return
        val source = snapshot.source ?: return
        val mask = maskReference(snapshot)
        if (snapshot.action == ScreenAction.DISGUISE && mask == null) return
        _state.update { it.copy(operation = OperationUiState.Processing()) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = coordinator.execute(
                OperationRequest(
                    kind = if (snapshot.action == ScreenAction.DISGUISE) OperationKind.DISGUISE else OperationKind.REVEAL,
                    source = source.document,
                    outputMode = snapshot.outputMode,
                    mask = mask,
                    outputUri = outputUri,
                ),
                ::updateProgress,
            )
            publishResult(result)
            refreshRecovery()
        }
    }

    private fun updateProgress(progress: OperationProgress) {
        _state.update { it.copy(operation = OperationUiState.Processing(progress)) }
    }

    private fun publishResult(result: OperationResult) {
        _state.update { current ->
            when (result) {
                is OperationResult.Success -> current.copy(
                    operation = OperationUiState.Success(
                        result.outputUri,
                        result.outputDisplayName,
                        result.contentCommitted,
                        result.renamePending,
                    ),
                )
                is OperationResult.Failure -> current.copy(
                    operation = OperationUiState.Error(result.error, result.recoveryAvailable, result.outputUri),
                )
            }
        }
    }

    private fun refreshRecovery() {
        val recoveryState = try {
            recoveryCoordinator.summary()?.let(RecoveryState::Pending) ?: RecoveryState.None
        } catch (_: JournalUnavailable) {
            unavailableRecoveryState()
        } catch (_: Exception) {
            // Never translate an unreadable or otherwise failed recovery load into "no record".
            unavailableRecoveryState()
        }
        _state.update { it.copy(recoveryState = recoveryState) }
    }

    private fun maskReference(state: ApateUiState): MaskReference? = when (state.maskChoice) {
        MaskChoice.ONE_KEY -> MaskReference.BuiltIn(BuiltInMask.ONE_KEY)
        MaskChoice.JPG -> MaskReference.BuiltIn(BuiltInMask.JPG)
        MaskChoice.MOV -> MaskReference.BuiltIn(BuiltInMask.MOV)
        MaskChoice.MP4 -> MaskReference.BuiltIn(BuiltInMask.MP4)
        MaskChoice.EXE -> MaskReference.BuiltIn(BuiltInMask.EXE)
        MaskChoice.CUSTOM -> state.customMask?.let { MaskReference.Custom(it.document) }
    }

    private fun canStart(state: ApateUiState): Boolean = ApateUiRules.normalOperationsAllowed(state.recoveryState) &&
        state.source != null &&
        state.operation !is OperationUiState.Processing &&
        (state.action != ScreenAction.DISGUISE || maskReference(state) != null) &&
        (state.action != ScreenAction.REVEAL ||
            ApateUiRules.canStartReveal(state.access, state.outputMode, state.revealPreflight))

    private fun defaultOutputName(state: ApateUiState): String {
        val name = state.source?.document?.displayName ?: "apate-output"
        return if (state.action == ScreenAction.REVEAL) {
            val dot = name.lastIndexOf('.')
            if (dot > 0) name.substring(0, dot) else "$name.restored"
        } else {
            val extension = when (state.maskChoice) {
                MaskChoice.ONE_KEY, MaskChoice.MP4 -> ".mp4"
                MaskChoice.JPG -> ".jpg"
                MaskChoice.MOV -> ".mov"
                MaskChoice.EXE -> ".exe"
                MaskChoice.CUSTOM -> customExtension(state.customMask?.document?.displayName) ?: ".disguised"
            }
            name + extension
        }
    }

    private fun customExtension(name: String?): String? {
        val dot = name?.lastIndexOf('.') ?: return null
        return if (dot > 0 && dot < name.length) name.substring(dot) else null
    }

    private fun setError(
        code: com.apate.android.operation.OperationErrorCode,
        detail: String,
        recoveryAvailable: Boolean,
    ) {
        _state.update {
            it.copy(operation = OperationUiState.Error(com.apate.android.operation.OperationError(code, detail), recoveryAvailable))
        }
    }

    private fun inspectRevealPreflight(
        source: SelectedDocument,
        access: AccessCapability,
    ): RevealPreflight = RevealPreflightPolicy.resolve(access) {
        try {
            gateway.openReader(source.document.uri).use { RevealPreflight.Valid(LegacyApateCodec().inspect(it)) }
        } catch (_: InvalidLegacyFormat) {
            RevealPreflight.Invalid
        } catch (_: InvalidMaskLength) {
            RevealPreflight.Invalid
        } catch (error: Exception) {
            unavailableRevealPreflight(error)
        }
    }

    private fun unavailableRecoveryState(): RecoveryState.Unavailable = RecoveryState.Unavailable(
        OperationError(OperationErrorCode.JOURNAL_UNAVAILABLE, "安全操作记录无法读取"),
    )

    private fun unavailableRevealPreflight(error: Exception): RevealPreflight.Unavailable {
        val operationError = when (error) {
            is StorageFailure -> when (error.kind) {
                StorageFailureKind.PERMISSION_DENIED -> OperationError(OperationErrorCode.PERMISSION_DENIED, "无法读取该文件")
                StorageFailureKind.STORAGE_UNAVAILABLE -> OperationError(OperationErrorCode.STORAGE_UNAVAILABLE, "存储已断开")
                else -> OperationError(OperationErrorCode.READ_WRITE_FAILURE, "无法读取该文件")
            }
            else -> OperationError(OperationErrorCode.READ_WRITE_FAILURE, "无法读取该文件")
        }
        return RevealPreflight.Unavailable(operationError)
    }
}

class ApateViewModelFactory(
    private val gateway: DocumentGateway,
    private val coordinator: OperationCoordinator,
    private val recoveryCoordinator: RecoveryCoordinator,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(ApateViewModel::class.java)) {
            throw IllegalArgumentException("Unknown ViewModel class")
        }
        return ApateViewModel(gateway, coordinator, recoveryCoordinator) as T
    }
}
