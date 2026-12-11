package com.hammouda.visionhud;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Contextual, deterministic German voice controls, never model-generated. */
final class VoiceChoice {
    private VoiceChoice() {}
    static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.GERMAN)
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }
    private static final Pattern CHOICE = Pattern.compile(
            "^(?:(?:bitte|doch|lieber|dann|nimm|nehme|wähle|auswählen|ich nehme|ich möchte|das|den|die|nummer|ziel|treffer|ergebnis)\\s+)*"
            + "(1|2|3|4|5|6|eins|ein|eine|zwei|drei|vier|fünf|sechs|erste[nrs]?|zweite[nrs]?|dritte[nrs]?|vierte[nrs]?|fünfte[nrs]?|sechste[nrs]?)"
            + "(?:\\s+(?:bitte|aus|auswählen|nehmen|ziel|treffer|ergebnis))*$");
    static int index(String value) {
        Matcher m = CHOICE.matcher(normalize(value));
        if (!m.matches()) return -1;
        String n = m.group(1);
        if (n.matches("[1-6]")) return Integer.parseInt(n);
        if (n.matches("eins?|eine|erste[nrs]?")) return 1;
        if (n.matches("zwei|zweite[nrs]?")) return 2;
        if (n.matches("drei|dritte[nrs]?")) return 3;
        if (n.matches("vier|vierte[nrs]?")) return 4;
        if (n.matches("fünf|fünfte[nrs]?")) return 5;
        if (n.matches("sechs|sechste[nrs]?")) return 6;
        return -1;
    }
    static int scroll(String value) {
        String n = normalize(value);
        if (n.matches("(?:(?:bitte|kannst du) )*(?:weiter|nach unten|(?:scroll|scrolle|scrollen)(?: nach)? (?:unten|runter|weiter))(?: bitte)?")) return 1;
        if (n.matches("(?:(?:bitte|kannst du) )*(?:zurück|nach oben|(?:scroll|scrolle|scrollen)(?: nach)? (?:oben|rauf|hoch|zurück))(?: bitte)?")) return -1;
        return 0;
    }
}
