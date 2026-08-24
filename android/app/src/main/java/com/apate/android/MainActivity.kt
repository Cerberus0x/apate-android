package com.apate.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.apate.android.operation.AtomicOperationJournal
import com.apate.android.operation.OperationCoordinator
import com.apate.android.operation.RecoveryCoordinator
import com.apate.android.storage.AndroidDocumentGateway
import com.apate.android.storage.MaskRepository
import com.apate.android.storage.StagingStore
import com.apate.android.ui.ApateSplashScreen
import com.apate.android.ui.ApateScreen
import com.apate.android.ui.ApateViewModel
import com.apate.android.ui.ApateViewModelFactory
import com.apate.android.ui.UiEvent
import com.apate.android.ui.theme.ApateTheme
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex

class MainActivity : ComponentActivity() {
    private val viewModel: ApateViewModel by viewModels {
        val appContext = applicationContext
        val gateway = AndroidDocumentGateway(appContext)
        val stagingStore = StagingStore(appContext)
        val maskRepository = MaskRepository(appContext, stagingStore)
        val journal = AtomicOperationJournal(appContext)
        val operationMutex = Mutex()
        val coordinator = OperationCoordinator(gateway, maskRepository, stagingStore, journal, operationMutex = operationMutex)
        val recovery = RecoveryCoordinator(gateway, maskRepository, journal, operationMutex)
        ApateViewModelFactory(gateway, coordinator, recovery)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ApateTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                val sourceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    uri?.let(viewModel::onSourcePicked)
                }
                val maskLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    uri?.let(viewModel::onCustomMaskPicked)
                }
                val recoveryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    uri?.let(viewModel::onRecoverySourcePicked)
                }
                val outputLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/octet-stream"),
                ) { uri ->
                    uri?.let(viewModel::onOutputPicked)
                }
                val context = LocalContext.current
                var showBranding by rememberSaveable { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    viewModel.events.collect { event ->
                        when (event) {
                            UiEvent.PickSource -> sourceLauncher.launch(arrayOf("*/*"))
                            UiEvent.PickCustomMask -> maskLauncher.launch(arrayOf("*/*"))
                            UiEvent.PickRecoverySource -> recoveryLauncher.launch(arrayOf("*/*"))
                            is UiEvent.CreateOutput -> outputLauncher.launch(event.suggestedName)
                            is UiEvent.OpenFile -> {
                                try {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW)
                                            .setData(event.uri)
                                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                    )
                                } catch (_: Exception) {
                                    // The completed file remains visible in the provider even without a viewer.
                                }
                            }
                        }
                    }
                }
                if (showBranding) {
                    ApateSplashScreen { showBranding = false }
                } else {
                    ApateScreen(
                        state = state,
                        onActionChanged = viewModel::setAction,
                        onChooseSource = viewModel::chooseSource,
                        onChooseCustomMask = viewModel::chooseCustomMask,
                        onMaskChoiceChanged = viewModel::setMaskChoice,
                        onOutputModeChanged = viewModel::setOutputMode,
                        onStart = viewModel::requestStart,
                        onConfirm = viewModel::confirmStart,
                        onDismissConfirmation = viewModel::dismissConfirmation,
                        onRecover = viewModel::recover,
                        onChooseRecoverySource = viewModel::chooseRecoverySource,
                        onOpenFile = viewModel::openResult,
                    )
                }
            }
        }
    }
}
