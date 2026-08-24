package com.apate.android.ui

import com.apate.android.operation.JournalPhase
import com.apate.android.operation.OperationError
import com.apate.android.operation.OperationErrorCode
import com.apate.android.operation.OperationKind
import com.apate.android.operation.OutputMode
import com.apate.android.operation.RecoveryAction
import com.apate.android.operation.RecoverySummary
import com.apate.android.storage.AccessCapability
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApateUiRulesTest {
    @Test
    fun `unavailable recovery state disables normal calls to action`() {
        assertFalse(
            ApateUiRules.normalOperationsAllowed(
                RecoveryState.Unavailable(OperationError(OperationErrorCode.JOURNAL_UNAVAILABLE, "cannot read")),
            ),
        )
    }

    @Test
    fun `pending recovery state disables normal calls to action`() {
        assertFalse(
            ApateUiRules.normalOperationsAllowed(
                RecoveryState.Pending(
                    RecoverySummary(
                        operationIdPrefix = "12345678",
                        kind = OperationKind.REVEAL,
                        phase = JournalPhase.TRUNCATING,
                        canContinue = false,
                        defaultAction = RecoveryAction.RETRY,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `deferred reveal enables only confirmed save as`() {
        assertTrue(
            ApateUiRules.canStartReveal(
                AccessCapability.SAVE_AS_ONLY("provider requires staging"),
                OutputMode.SAVE_AS,
                RevealPreflight.Deferred,
            ),
        )
        assertTrue(ApateUiRules.requiresRevealConfirmation(OutputMode.SAVE_AS, RevealPreflight.Deferred))
    }

    @Test
    fun `deferred reveal cannot execute in place`() {
        assertFalse(
            ApateUiRules.canExecuteInPlace(
                ScreenAction.REVEAL,
                AccessCapability.IN_PLACE_READY,
                RevealPreflight.Deferred,
            ),
        )
        assertFalse(
            ApateUiRules.canStartReveal(
                AccessCapability.IN_PLACE_READY,
                OutputMode.IN_PLACE,
                RevealPreflight.Deferred,
            ),
        )
    }

    @Test
    fun `invalid reveal disables the call to action`() {
        assertFalse(
            ApateUiRules.canStartReveal(
                AccessCapability.IN_PLACE_READY,
                OutputMode.SAVE_AS,
                RevealPreflight.Invalid,
            ),
        )
    }
}
