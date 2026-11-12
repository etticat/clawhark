package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicFacePriorityTest {
    @Test
    fun defaultAgentPriorityMatchesNormalCompanionPriority() {
        assertEquals(50, DynamicFacePriority.DEFAULT_AGENT_PRIORITY)
        assertEquals(25, DynamicFacePriority.MIN_AGENT_TAKEOVER_PRIORITY)
        assertEquals(
            DynamicFacePriority.DEFAULT_AGENT_PRIORITY,
            DynamicFacePriority.parseCompanionPriority("normal")
        )
    }

    @Test
    fun agentFaceSyncCadenceUsesBatteryProfile() {
        assertTrue(
            "Agent Face sync should preserve all-day mic capture by avoiding 10-minute polling",
            RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS >= 30 * 60 * 1000L
        )
    }

    @Test
    fun coerceKeepsPriorityOnOneToOneHundredScale() {
        assertEquals(1, DynamicFacePriority.coerce(-20))
        assertEquals(1, DynamicFacePriority.coerce(0))
        assertEquals(50, DynamicFacePriority.coerce(50))
        assertEquals(100, DynamicFacePriority.coerce(120))
    }

    @Test
    fun parsesCompanionPriorityAliasesAndIntegerStrings() {
        assertEquals(1, DynamicFacePriority.parseCompanionPriority("debug"))
        assertEquals(1, DynamicFacePriority.parseCompanionPriority("audit"))
        assertEquals(10, DynamicFacePriority.parseCompanionPriority("background"))
        assertEquals(10, DynamicFacePriority.parseCompanionPriority("info"))
        assertEquals(10, DynamicFacePriority.parseCompanionPriority("nice_to_know"))
        assertEquals(10, DynamicFacePriority.parseCompanionPriority("fyi"))
        assertEquals(25, DynamicFacePriority.parseCompanionPriority("low"))
        assertEquals(25, DynamicFacePriority.parseCompanionPriority("soft"))
        assertEquals(50, DynamicFacePriority.parseCompanionPriority("normal"))
        assertEquals(70, DynamicFacePriority.parseCompanionPriority("high"))
        assertEquals(80, DynamicFacePriority.parseCompanionPriority("important"))
        assertEquals(90, DynamicFacePriority.parseCompanionPriority("urgent"))
        assertEquals(100, DynamicFacePriority.parseCompanionPriority("critical"))
        assertEquals(80, DynamicFacePriority.parseCompanionPriority(" 80 "))
        assertEquals(1, DynamicFacePriority.parseCompanionPriority("-4"))
        assertEquals(100, DynamicFacePriority.parseCompanionPriority("120"))
        assertNull(DynamicFacePriority.parseCompanionPriority("80.0"))
        assertNull(DynamicFacePriority.parseCompanionPriority("later"))
    }

    @Test
    fun parsesOnlyIntegerNumericCompanionPriorities() {
        assertEquals(80, DynamicFacePriority.parseCompanionPriority(80))
        assertEquals(100, DynamicFacePriority.parseCompanionPriority(120))
        assertEquals(1, DynamicFacePriority.parseCompanionPriority(-5))
        assertNull(DynamicFacePriority.parseCompanionPriority(89.9))
        assertNull(DynamicFacePriority.parseCompanionPriority(Double.NaN))
    }

    @Test
    fun priorityHelpAndValidationMatchCompanionContract() {
        val help = DynamicFacePriority.priorityHelp()

        assertTrue(help.contains("integer 1-100"))
        assertTrue(help.contains("debug=1"))
        assertTrue(help.contains("important=80"))
        assertTrue(help.contains("critical=100"))
        assertTrue(help.contains("1=debug/audit only"))
        assertTrue(help.contains("80=important, beats mild HR 101 but loses to HR 110"))
        assertTrue(help.contains("90=urgent, local ties win"))
        assertTrue(help.contains("100=critical companion, still loses to mic safety and protected activity/safety modes"))
        assertTrue(DynamicFacePriority.isValidCompanionPriorityValue(null))
        assertTrue(DynamicFacePriority.isValidCompanionPriorityValue("urgent"))
        assertTrue(DynamicFacePriority.isValidCompanionPriorityValue(" 80 "))
        assertTrue(DynamicFacePriority.isValidCompanionPriorityValue(80))
        assertFalse(DynamicFacePriority.isValidCompanionPriorityValue(false))
        assertFalse(DynamicFacePriority.isValidCompanionPriorityValue(89.9))
        assertFalse(DynamicFacePriority.isValidCompanionPriorityValue("later"))
    }

    @Test
    fun companionPriorityStaysFullStrengthDuringFreshWindowThenDecays() {
        assertEquals(
            80,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 80,
                updatedAtMs = 0L,
                nowMs = DynamicFacePriority.DEFAULT_AGENT_FRESH_FOR_MS
            )
        )
        assertEquals(
            68,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 80,
                updatedAtMs = 0L,
                nowMs = DynamicFacePriority.DEFAULT_AGENT_FRESH_FOR_MS + 60 * 60 * 1000L
            )
        )
    }

    @Test
    fun customFreshWindowAndDecayControlCompanionPriority() {
        assertEquals(
            80,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 80,
                updatedAtMs = 0L,
                nowMs = 4 * 60 * 1000L,
                freshForMs = 5 * 60 * 1000L,
                decayPerHour = 60.0
            )
        )
        assertEquals(
            50,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 80,
                updatedAtMs = 0L,
                nowMs = 35 * 60 * 1000L,
                freshForMs = 5 * 60 * 1000L,
                decayPerHour = 60.0
            )
        )
    }

    @Test
    fun zeroRequestedDecayStillFadesAfterFreshWindowCap() {
        assertEquals(1.0, DynamicFacePriority.effectiveDecayPerHour(0.0), 0.001)
        assertEquals(1.0, DynamicFacePriority.effectiveDecayPerHour(0.25), 0.001)
        assertEquals(12.0, DynamicFacePriority.effectiveDecayPerHour(null), 0.001)

        assertEquals(
            68,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 80,
                updatedAtMs = 0L,
                nowMs = DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS + 12 * 60 * 60 * 1000L,
                freshForMs = Long.MAX_VALUE,
                decayPerHour = 0.0
            )
        )
    }

    @Test
    fun overlongFreshWindowIsCappedSoCompanionPriorityCannotStayFullStrengthForever() {
        assertEquals(
            80,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 80,
                updatedAtMs = 0L,
                nowMs = DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
                freshForMs = Long.MAX_VALUE
            )
        )
        assertEquals(
            68,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 80,
                updatedAtMs = 0L,
                nowMs = DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS + 60 * 60 * 1000L,
                freshForMs = Long.MAX_VALUE
            )
        )
    }

    @Test
    fun missingOrSmallFutureUpdatedAtDoesNotAccidentallyDecayCompanionPriority() {
        assertNull(DynamicFacePriority.companionAgeMs(updatedAtMs = null, nowMs = 100_000L))
        assertEquals(0L, DynamicFacePriority.companionAgeMs(updatedAtMs = 120_000L, nowMs = 100_000L))
        assertEquals(20_000L, DynamicFacePriority.futureSkewMs(updatedAtMs = 120_000L, nowMs = 100_000L))
        assertFalse(DynamicFacePriority.hasFutureTimestampFault(updatedAtMs = 120_000L, nowMs = 100_000L))
        assertEquals(
            90,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 90,
                updatedAtMs = null,
                nowMs = 100_000L
            )
        )
        assertEquals(
            90,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 90,
                updatedAtMs = 120_000L,
                nowMs = 100_000L
            )
        )
    }

    @Test
    fun farFutureUpdatedAtDecaysAsTimestampFaultInsteadOfStayingFresh() {
        val futureSkewMs = DynamicFacePriority.MAX_AGENT_FUTURE_SKEW_MS + 3 * 60 * 60 * 1000L

        assertEquals(
            DynamicFacePriority.DEFAULT_AGENT_FRESH_FOR_MS + 3 * 60 * 60 * 1000L,
            DynamicFacePriority.companionAgeMs(updatedAtMs = 100_000L + futureSkewMs, nowMs = 100_000L)
        )
        assertEquals(
            54,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 90,
                updatedAtMs = 100_000L + futureSkewMs,
                nowMs = 100_000L
            )
        )
        assertEquals(
            futureSkewMs,
            DynamicFacePriority.futureSkewMs(updatedAtMs = 100_000L + futureSkewMs, nowMs = 100_000L)
        )
        assertTrue(
            DynamicFacePriority.hasFutureTimestampFault(
                updatedAtMs = 100_000L + futureSkewMs,
                nowMs = 100_000L
            )
        )
    }

    @Test
    fun extremeFutureUpdatedAtSaturatesAgeInsteadOfWrappingFresh() {
        assertEquals(
            Long.MAX_VALUE,
            DynamicFacePriority.companionAgeMs(updatedAtMs = Long.MAX_VALUE, nowMs = 0L)
        )
        assertEquals(
            DynamicFacePriority.MIN_PRIORITY,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 90,
                updatedAtMs = Long.MAX_VALUE,
                nowMs = 0L
            )
        )
        assertTrue(DynamicFacePriority.hasFutureTimestampFault(updatedAtMs = Long.MAX_VALUE, nowMs = 0L))
    }

    @Test
    fun customFreshWindowDoesNotBypassFarFutureTimestampDecay() {
        val freshForMs = 24 * 60 * 60 * 1000L
        val futureSkewMs = DynamicFacePriority.MAX_AGENT_FUTURE_SKEW_MS + 3 * 60 * 60 * 1000L

        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS + 3 * 60 * 60 * 1000L,
            DynamicFacePriority.companionAgeMs(
                updatedAtMs = 100_000L + futureSkewMs,
                nowMs = 100_000L,
                freshForMs = freshForMs
            )
        )
        assertEquals(
            54,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 90,
                updatedAtMs = 100_000L + futureSkewMs,
                nowMs = 100_000L,
                freshForMs = freshForMs
            )
        )
    }

    @Test
    fun invalidFreshnessOverridesFallBackToDefaults() {
        assertEquals(
            68,
            DynamicFacePriority.effectiveCompanionPriority(
                basePriority = 80,
                updatedAtMs = 0L,
                nowMs = DynamicFacePriority.DEFAULT_AGENT_FRESH_FOR_MS + 60 * 60 * 1000L,
                freshForMs = -1L,
                decayPerHour = Double.NaN
            )
        )
    }
}
