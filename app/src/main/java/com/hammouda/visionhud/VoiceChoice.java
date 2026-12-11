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
    /** Match a saved address only when the entire utterance expresses that destination. */
    static String savedDestination(String value) {
        String n = normalize(value)
                .replaceFirst("^(?:(?:hey bmw|kannst du|könntest du|würdest du|bitte) )+", "")
                .replaceAll("(^| )bitte(?= |$)", " ").trim().replaceAll(" +", " ");
        n = n.replaceFirst("^(?:mich|uns) (.+) (?:fahren|bringen|navigieren)$", "$1");
        n = n.replaceFirst("^(?:fahr(?:e)?(?: mich| uns)?|bring(?:e)?(?: mich| uns)?|navigier(?:e)?(?: mich| uns)?|ich (?:möchte|will)|route|starte (?:die )?navigation|such(?:e)?|zeig(?:e)? mir (?:den weg|die route)) +", "");
        if (n.matches("(?:nach |zu mir nach |zu uns nach )?(?:hause|haus|zuhause|zu hause|heim)|(?:zu )?mir nach hause")) return "home";
        if (n.matches("(?:zur |zu meiner |zu unserer |auf die |in die )?arbeit|(?:zum |zu meinem )?arbeitsplatz|(?:ins |in mein |in das )?büro")) return "work";
        return null;
    }
    /** Only explicit wake prefix plus a complete saved-address command. */
    static String savedWakeDestination(String value) {
        String n = normalize(value);
        String remainder = n.replaceFirst("^(?:hey|hei|hi) (?:bmw|b m w|beemwe|bemwe|b m we|be em we) +", "");
        if (remainder.equals(n)) return null;
        return savedDestination(remainder);
    }
    static String savedDestinationAlias(String key) {
        return "home".equals(key) ? "Zuhause" : "Arbeit";
    }
    static int scroll(String value) {
        String n = normalize(value);
        if (n.matches("(?:(?:bitte|kannst du) )*(?:weiter|nach unten|(?:scroll|scrolle|scrollen)(?: nach)? (?:unten|runter|weiter))(?: bitte)?")) return 1;
        if (n.matches("(?:(?:bitte|kannst du) )*(?:zurück|nach oben|(?:scroll|scrolle|scrollen)(?: nach)? (?:oben|rauf|hoch|zurück))(?: bitte)?")) return -1;
        return 0;
    }
}
