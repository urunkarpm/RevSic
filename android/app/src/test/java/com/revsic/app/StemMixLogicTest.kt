package com.revsic.app

import org.junit.Assert.assertEquals
import org.junit.Test

class StemMixLogicTest {
    @Test fun normalMixUsesEachStemGain() {
        assertEquals(0.65f, StemMixLogic.effectiveGain(0.65f, false, false, false), 0.0001f)
    }

    @Test fun muteAlwaysWins() {
        assertEquals(0f, StemMixLogic.effectiveGain(1f, true, true, true), 0.0001f)
    }

    @Test fun soloSilencesNonSoloStems() {
        assertEquals(0f, StemMixLogic.effectiveGain(0.8f, false, false, true), 0.0001f)
        assertEquals(0.8f, StemMixLogic.effectiveGain(0.8f, false, true, true), 0.0001f)
    }

    @Test fun gainIsClamped() {
        assertEquals(1f, StemMixLogic.effectiveGain(1.8f, false, false, false), 0.0001f)
        assertEquals(0f, StemMixLogic.effectiveGain(-0.2f, false, false, false), 0.0001f)
    }
}
