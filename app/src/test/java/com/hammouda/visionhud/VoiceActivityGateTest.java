package com.hammouda.visionhud;

import org.junit.Test;
import static org.junit.Assert.*;

public class VoiceActivityGateTest {
    private VoiceActivityGate calibrated() {
        VoiceActivityGate gate = new VoiceActivityGate();
        for (int i = 0; i < 30; i++) assertFalse(gate.accept(-48, .8));
        return gate;
    }
    @Test public void stableResidualPlaybackDoesNotTrigger() {
        VoiceActivityGate gate = calibrated();
        for (int i = 0; i < 200; i++) assertFalse(gate.accept(-48, .9));
    }
    @Test public void isolatedPeakAndNonSpeechDoNotTrigger() {
        VoiceActivityGate gate = calibrated();
        assertFalse(gate.accept(-20, .9));
        for (int i = 0; i < 50; i++) assertFalse(gate.accept(-20, .2));
    }
    @Test public void sustainedVoicedSignalTriggers() {
        VoiceActivityGate gate = calibrated();
        for (int i = 0; i < 11; i++) assertFalse(gate.accept(-24, .8));
        assertTrue(gate.accept(-24, .8));
    }
}
