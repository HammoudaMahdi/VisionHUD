package com.hammouda.visionhud;

import org.junit.Test;
import static org.junit.Assert.*;

public class DestinationSearchTest {
    @Test public void cityAloneIsSufficient() {
        for (String city : new String[] {"München", "Augsburg", "Berlin", "Frankfurt am Main", "Nacha"}) {
            AiProvider.Reply reply = GemmaLocalProvider.destinationSearch(city);
            assertEquals(AiProvider.Action.SEARCH_DESTINATION, reply.action);
            assertEquals(city, reply.query);
        }
    }

    @Test public void stripsNavigationPrefixWithoutInventingAddress() {
        assertEquals("München", GemmaLocalProvider.destinationSearch("Navigiere mich nach München").query);
        assertEquals("Aichach", GemmaLocalProvider.destinationSearch("Nach Aichach.").query);
        assertEquals("BMW Welt", GemmaLocalProvider.destinationSearch("Suche BMW Welt").query);
    }

    @Test public void abortAndEmptyInputDoNotStartSearch() {
        assertEquals(AiProvider.Action.CANCEL, GemmaLocalProvider.destinationSearch("Abbruch").action);
        assertEquals(AiProvider.Action.CLARIFY, GemmaLocalProvider.destinationSearch("").action);
    }
}
