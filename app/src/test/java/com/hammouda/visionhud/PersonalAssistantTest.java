package com.hammouda.visionhud;

import org.junit.Test;
import static org.junit.Assert.*;

public class PersonalAssistantTest {
    @Test public void speaksGermanYearsWithoutMixedDigits() {
        assertEquals("neunzehnhundertzweiunddreißig", PersonalAssistant.spokenText("1932"));
        assertEquals("neunzehnhunderteinundzwanzig", PersonalAssistant.spokenText("1921"));
        assertEquals("zweitausendsechsundzwanzig", PersonalAssistant.spokenText("2026"));
        assertEquals("neunzehnhundertzweiunddreißig", PersonalAssistant.spokenText("eintausend neunhundert 32"));
        assertEquals("3,1932 und iX3", PersonalAssistant.spokenText("3,1932 und iX3"));
    }

    @Test public void verifiedKnowledgeIsNarrowAndVersionSpecific() {
        assertTrue(VerifiedKnowledge.answer("Wie hoch ist die Reichweite vom iX3?").contains("806"));
        assertTrue(VerifiedKnowledge.answer("Wann wurde BMW gegründet?").contains("1916"));
        assertTrue(VerifiedKnowledge.answer("Wo wurde das erste BMW-Auto produziert?").contains("Berlin-Johannisthal"));
        assertNull(VerifiedKnowledge.answer("Wie hoch ist die Reichweite vom alten iX3?"));
        assertNull(VerifiedKnowledge.answer("Wie weit ist es noch bis zum Ziel?"));
        assertNull(VerifiedKnowledge.answer("Wie hoch ist der Preis vom iX3?"));
    }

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
