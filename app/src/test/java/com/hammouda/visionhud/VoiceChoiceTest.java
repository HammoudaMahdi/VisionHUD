package com.hammouda.visionhud;

import org.junit.Test;
import static org.junit.Assert.*;

public class VoiceChoiceTest {
    @Test public void digitAndOrdinalVariants() {
        for (String text : new String[]{"1", "eins", "das erste", "Nummer eins", "Nimm das erste bitte", "doch lieber das erste", "wähle den ersten Treffer"}) {
            assertEquals(text, 1, VoiceChoice.index(text));
        }
        assertEquals(2, VoiceChoice.index("Nummer zwei"));
        assertEquals(3, VoiceChoice.index("Nimm das dritte"));
        assertEquals(6, VoiceChoice.index("6."));
    }
    @Test public void normalQuestionsDoNotBecomeSelections() {
        assertEquals(-1, VoiceChoice.index("Was bedeutet eins?"));
        assertEquals(-1, VoiceChoice.index("München 1"));
        assertEquals(-1, VoiceChoice.index("7"));
        assertEquals(-1, VoiceChoice.index("erste Straße"));
    }
    @Test public void scrolling() {
        assertEquals(1, VoiceChoice.scroll("scroll runter"));
        assertEquals(-1, VoiceChoice.scroll("scroll rauf"));
        assertEquals(-1, VoiceChoice.scroll("bitte scrolle nach oben"));
        assertEquals(0, VoiceChoice.scroll("Wo liegt oben?"));
    }
    @Test public void interruptionEchoGuard() {
        assertFalse(PersonalAssistant.isInterruption("Sage eins", "Sage eins für den ersten Treffer."));
        assertTrue(PersonalAssistant.isInterruption("Und wann kam das erste Auto?", "BMW wurde 1916 gegründet."));
        assertFalse(PersonalAssistant.isInterruption("BMW wurde 1916 gegründet", "BMW wurde 1916 gegründet."));
        assertTrue(PersonalAssistant.isInterruption("Nummer zwei", "Ich suche das Ziel."));
        assertFalse(PersonalAssistant.isInterruption("1", "Sage eins für den ersten Treffer."));
    }
    @Test public void generatedDialogueIsNotSpoken() {
        AiProvider.Reply reply = GemmaLocalProvider.parseConversation("GPS nutzt Satelliten.\nNutzer: Und jetzt?");
        assertEquals("GPS nutzt Satelliten.", reply.message);
        assertTrue(GemmaLocalProvider.isEchoedAnswer(
                new AiProvider.Reply(AiProvider.Action.ANSWER, "", "Was ist GPS?"), "Was ist GPS?"));
    }
}
