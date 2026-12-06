package com.hammouda.visionhud;
import org.junit.Test;
import java.util.Collections;
import static org.junit.Assert.*;
public class LocalTestProviderTest {
    private AiProvider.Reply reply(String text) {
        return new LocalTestProvider().respond(new AiProvider.Request(text, Collections.emptyList()));
    }
    @Test public void extractsDestination() {
        assertEquals("BMW Welt", reply("Fahr mich zur BMW Welt").query);
    }
    @Test public void cancels() { assertEquals(AiProvider.Action.CANCEL, reply("Abbrechen").action); }
    @Test public void unsupportedAction() { assertEquals(AiProvider.Action.CLARIFY, reply("Zoom out").action); }
    @Test(expected=IllegalArgumentException.class) public void rejectsInvalidAction() {
        new AiProvider.Reply(AiProvider.Action.SEARCH_DESTINATION,"","ok");
    }
}
