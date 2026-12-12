package com.hammouda.visionhud;

import org.junit.Test;
import static org.junit.Assert.*;

public class SavedDestinationTest {
    @Test public void homeAliases() {
        for (String phrase : new String[]{"Bring mich nach Hause", "Fahre mich nach Hause", "nach Haus", "Hause", "Zuhause", "Kannst du mich nach Hause bringen?", "Bitte navigiere nach Hause", "Ich möchte heim"}) {
            assertEquals(phrase, "home", VoiceChoice.savedDestination(phrase));
        }
    }

    @Test public void workAliases() {
        for (String phrase : new String[]{"Fahre mich zur Arbeit", "Bring mich zur Arbeit", "Arbeit", "zur Arbeit", "Navigiere zum Arbeitsplatz", "Ich will ins Büro", "Bitte fahre mich zur Arbeit!"}) {
            assertEquals(phrase, "work", VoiceChoice.savedDestination(phrase));
        }
    }

    @Test public void ordinaryDestinationsAndQuestions() {
        for (String phrase : new String[]{"Fahre mich nach München", "Was ist Arbeit?", "Wo ist mein Zuhause?", "Fahre mich zur Arbeit von Peter", "Haus der Kunst", "Arbeit in München"}) {
            assertNull(phrase, VoiceChoice.savedDestination(phrase));
        }
    }

    @Test public void wakeAndSavedDestinationInOneUtterance() {
        assertEquals("home", VoiceChoice.savedWakeDestination("Hey BMW, bring mich nach Hause."));
        assertEquals("work", VoiceChoice.savedWakeDestination("Hey BMW fahre mich zur Arbeit"));
        assertNull(VoiceChoice.savedWakeDestination("Hey BMW"));
        assertNull(VoiceChoice.savedWakeDestination("Bring mich nach Hause"));
        assertNull(VoiceChoice.savedWakeDestination("Hey BMW was ist Arbeit?"));
    }

    @Test public void flexibleKeywordsAndGuardrails() {
        for (String phrase : new String[]{"Fahre mich jetzt bitte direkt nach Hause zurück",
                "Kannst du bitte für mich die Route nach Hause starten",
                "Ich würde gerne so schnell wie möglich nach Hause fahren",
                "Hey BMW bring uns doch jetzt nach Hause", "Nach Hause bitte"}) {
            assertEquals(phrase, "home", VoiceChoice.savedDestination(phrase));
        }
        for (String phrase : new String[]{"Ich muss jetzt gleich zur Arbeit",
                "Kannst du mich bitte schnell zur Arbeit bringen",
                "Fahre mich bitte direkt zur Arbeit", "Arbeit bitte"}) {
            assertEquals(phrase, "work", VoiceChoice.savedDestination(phrase));
        }
        for (String phrase : new String[]{"Ich möchte nicht nach Hause",
                "Was bedeutet Arbeit", "Wie lange dauert der Weg nach Hause",
                "Fahre mich nach Hause oder zur Arbeit", "Fahre mich zur Arbeit von Peter"}) {
            assertNull(phrase, VoiceChoice.savedDestination(phrase));
        }
    }

    @Test public void expandedSavedDestinationCommands() {
        assertEquals("home", VoiceChoice.savedDestination("Bitte bring mich zu mir nach Hause"));
        assertEquals("home", VoiceChoice.savedDestination("Leite mich heim"));
        assertEquals("work", VoiceChoice.savedDestination("Bring mich zu meinem Arbeitsplatz"));
        assertEquals("work", VoiceChoice.savedDestination("Führe mich zu meiner Firma"));
        assertEquals("work", VoiceChoice.savedWakeDestination("Hey BMW, bring mich ins Büro"));
        assertNull(VoiceChoice.savedDestination("Bring mich nicht nach Hause"));
    }

    @Test public void providerPreservesAlias() {
        assertEquals("Zuhause", GemmaLocalProvider.destinationSearch("Bring mich nach Hause").query);
        assertEquals("Arbeit", GemmaLocalProvider.destinationSearch("Fahre mich zur Arbeit").query);
    }
}
