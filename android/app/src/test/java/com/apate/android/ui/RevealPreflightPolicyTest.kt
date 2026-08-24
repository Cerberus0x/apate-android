package com.apate.android.ui

import com.apate.android.core.BuiltInMask
import com.apate.android.core.LegacyConfidence
import com.apate.android.core.LegacyInspection
import com.apate.android.operation.OutputMode
import com.apate.android.storage.AccessCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RevealPreflightPolicyTest {
    @Test
    fun `save as only non seekable source defers without direct inspection`() {
        var directInspectionCalls = 0

        val preflight = RevealPreflightPolicy.resolve(
            AccessCapability.SAVE_AS_ONLY("non-seekable reader reports size 0"),
        ) {
            directInspectionCalls++
            throw AssertionError("Save As-only input must not be opened for direct inspection")
        }

        assertSame(RevealPreflight.Deferred, preflight)
        assertEquals(0, directInspectionCalls)
        assertTrue(
            ApateUiRules.canStartReveal(
                AccessCapability.SAVE_AS_ONLY("non-seekable reader reports size 0"),
                OutputMode.SAVE_AS,
                preflight,
            ),
        )
        assertTrue(ApateUiRules.requiresRevealConfirmation(OutputMode.SAVE_AS, preflight))
    }

    @Test
    fun `transient session readable save as only source defers and disables in place`() {
        var directInspectionCalls = 0
        val access = AccessCapability.SAVE_AS_ONLY("current session read grant without persistable write")

        val preflight = RevealPreflightPolicy.resolve(access) {
            directInspectionCalls++
            throw AssertionError("Transient Save As-only input must not be directly inspected")
        }

        assertSame(RevealPreflight.Deferred, preflight)
        assertEquals(0, directInspectionCalls)
        assertFalse(ApateUiRules.canExecuteInPlace(ScreenAction.REVEAL, access, preflight))
        assertFalse(ApateUiRules.canStartReveal(access, OutputMode.IN_PLACE, preflight))
    }

    @Test
    fun `in place ready valid source is directly inspected`() {
        var directInspectionCalls = 0
        val expected = RevealPreflight.Valid(validInspection)

        val preflight = RevealPreflightPolicy.resolve(AccessCapability.IN_PLACE_READY) {
            directInspectionCalls++
            expected
        }

        assertSame(expected, preflight)
        assertEquals(1, directInspectionCalls)
    }

    @Test
    fun `in place ready stable invalid source remains invalid`() {
        var directInspectionCalls = 0

        val preflight = RevealPreflightPolicy.resolve(AccessCapability.IN_PLACE_READY) {
            directInspectionCalls++
            RevealPreflight.Invalid
        }

        assertSame(RevealPreflight.Invalid, preflight)
        assertEquals(1, directInspectionCalls)
    }

    @Test
    fun `unavailable source remains unavailable and disables reveal`() {
        var directInspectionCalls = 0
        val access = AccessCapability.UNAVAILABLE("source cannot be read")

        val preflight = RevealPreflightPolicy.resolve(access) {
            directInspectionCalls++
            throw AssertionError("Unavailable input must not be directly inspected")
        }

        assertTrue(preflight is RevealPreflight.Unavailable)
        assertEquals(0, directInspectionCalls)
        assertFalse(ApateUiRules.canStartReveal(access, OutputMode.SAVE_AS, preflight))
    }

    private companion object {
        val validInspection = LegacyInspection(
            disguisedLength = 9,
            maskLength = 4,
            originalLength = 1,
            savedHeadLength = 1,
            tailStart = 4,
            confidence = LegacyConfidence.KNOWN_MASK,
            recognizedMask = BuiltInMask.JPG,
        )
    }
}
