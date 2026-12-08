package com.hammouda.visionhud;

import org.junit.Test;
import static org.junit.Assert.*;

public class PersonalAssistantTest {
    @Test public void recognizesCancellationVariants() {
        for (String phrase : new String[] {"Abbruch", "Bitte abbrechen!", "Abbrechen.",
                "Gespräch beenden", "Nein, danke.", "Das war alles"}) {
            assertTrue(phrase, PersonalAssistant.isCancelCommand(phrase));
        }
    }

    @Test public void ordinaryQueriesAreNotCancellation() {
        assertFalse(PersonalAssistant.isCancelCommand("Was bedeutet Abbruch?"));
        assertFalse(PersonalAssistant.isCancelCommand("Navigiere nach München"));
    }

    @Test public void explicitAbortCanInterruptSpeechButNotItsOwnEcho() {
        assertTrue(PersonalAssistant.isInterruption("Abbruch", "Kann ich dir sonst noch helfen?"));
        assertFalse(PersonalAssistant.isInterruption("Abbruch", "Sage Abbruch zum Beenden."));
        assertTrue(PersonalAssistant.isInterruption("Stopp", "Die Antwort lautet München."));
        assertFalse(PersonalAssistant.isInterruption("Nein", "Die Antwort lautet München."));
    }
}
