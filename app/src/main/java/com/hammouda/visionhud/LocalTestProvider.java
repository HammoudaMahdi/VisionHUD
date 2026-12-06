package com.hammouda.visionhud;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic offline test double; not an LLM. No network or credentials. */
final class LocalTestProvider implements AiProvider {
    private static final Pattern DESTINATION = Pattern.compile(
            "^(?:bitte\\s+)?(?:fahr(?:e)?\\s+mich\\s+(?:nach|zu[mr]?)|navigiere\\s+(?:mich\\s+)?(?:nach|zu[mr]?)|ich\\s+(?:möchte|will)\\s+nach|suche|nach|zum|zur)\\s+(.+)$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    @Override public Reply respond(Request request) {
        String text = request.transcript.trim().replaceAll("[.!?]+$", "").trim();
        String lower = text.toLowerCase(Locale.GERMAN);
        if (lower.matches("(abbrechen|stopp|stop|abbruch|vergiss es|doch nicht|nein danke)"))
            return new Reply(Action.CANCEL, "", "Abgebrochen.");
        if (lower.matches(".*\\b(zoom|zoome|anrufen|rufe|telefon|route stoppen|top view)\\b.*"))
            return new Reply(Action.CLARIFY, "", "Diese Funktion ist noch nicht verfügbar. Welches Ziel möchtest du suchen?");
        Matcher m = DESTINATION.matcher(text);
        if (m.matches()) return destination(m.group(1));
        if (lower.startsWith("nein, ich meinte ")) return destination(text.substring(17));
        if (lower.startsWith("nein ich meinte ")) return destination(text.substring(16));
        // Explicit destination prompt already shown by the app. Accept a short
        // standalone place name as a test query, not as a verified address.
        if (text.length() >= 3 && text.length() <= 250
                && !lower.matches(".*\\b(hallo|danke|keine ahnung|weiß nicht|wie|warum|was|kannst|oder)\\b.*"))
            return destination(text);
        return new Reply(Action.CLARIFY, "", "Welches Ziel meinst du? Bitte nenne den Ort oder die Adresse.");
    }

    private Reply destination(String query) {
        String q = query.trim();
        if (q.length() < 3 || q.length() > 250)
            return new Reply(Action.CLARIFY, "", "Bitte nenne ein eindeutiges Ziel.");
        return new Reply(Action.SEARCH_DESTINATION, q, "Ich suche nach " + q + ".");
    }
}
