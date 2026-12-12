package com.hammouda.visionhud;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Contextual, deterministic German voice controls, never model-generated. */
final class VoiceChoice {
    private VoiceChoice() {}
    static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.GERMAN)
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim()
                .replaceAll("\\bnachhause\\b", "nach hause")
                .replaceAll("\\bzurarbeit\\b", "zur arbeit");
    }
    private static final Pattern CHOICE = Pattern.compile(
            "^(?:(?:bitte|doch|lieber|dann|nimm|nehme|wähl|wähle|auswählen|ich nehme|ich möchte|ich hätte gerne|kannst du|das|den|die|nummer|nr|ziel|treffer|ergebnis)\\s+)*"
            + "(1|2|3|4|5|6|eins|ein|eine|zwei|zwo|drei|vier|fünf|sechs|erste[nrs]?|zweite[nrs]?|dritte[nrs]?|vierte[nrs]?|fünfte[nrs]?|sechste[nrs]?)"
            + "(?:\\s+(?:bitte|aus|auswählen|nehmen|nehmen wir|ziel|treffer|ergebnis|option|davon))*$");
    static int index(String value) {
        Matcher m = CHOICE.matcher(normalize(value));
        if (!m.matches()) return -1;
        String n = m.group(1);
        if (n.matches("[1-6]")) return Integer.parseInt(n);
        if (n.matches("eins?|eine|erste[nrs]?")) return 1;
        if (n.matches("zwei|zwo|zweite[nrs]?")) return 2;
        if (n.matches("drei|dritte[nrs]?")) return 3;
        if (n.matches("vier|vierte[nrs]?")) return 4;
        if (n.matches("fünf|fünfte[nrs]?")) return 5;
        if (n.matches("sechs|sechste[nrs]?")) return 6;
        return -1;
    }
    private static final Pattern HOME_WORDS = Pattern.compile("\\b(?:nach (?:hause|haus|zuhause)|zu hause|zuhause|daheim|heim|zu mir nach hause|zu mir nach haus|zu mir heim|heimwärts)\\b");
    private static final Pattern WORK_WORDS = Pattern.compile("\\b(?:zur arbeit|zu (?:meiner|unserer) arbeit|auf die arbeit|in die arbeit|zum arbeitsplatz|zu meinem arbeitsplatz|ins büro|in mein büro|zu meinem büro|zur firma|zu meiner firma)\\b");
    // Android Pattern does not support UNICODE_CHARACTER_CLASS. Use explicit
    // Unicode letter classes instead; normalize() already separates words.
    private static final Pattern NAV_WORDS = Pattern.compile("(?:^| )(?:fahr\\p{L}*|bring\\p{L}*|navigier\\p{L}*|leit\\p{L}*|führ\\p{L}*|route|navigation|weg|möchte|will|muss|gehen|geh|ziel)(?= |$)");
    /** Match keywords anywhere in a navigation request, not just fixed sentence forms. */
    static String savedDestination(String value) {
        String n = normalize(value).replaceFirst("^(?:hey|hei|hi) (?:bmw|b m w|beemwe|bemwe) +", "");
        if (n.isEmpty()) return null;
        // Never start a route on a negation, information question or ambiguous pair.
        if (n.matches(".*\\b(?:nicht|kein(?:e|en|em|er|es)?|niemals|statt|anstatt|abbrechen|abbruch)\\b.*")
                || n.matches("^(?:was|warum|wieso|weshalb|wann|wo|wer|wie|welche[nrs]?)\\b.*")
                || n.matches(".*\\b(?:arbeit|arbeitsplatz|büro|hause|haus|zuhause|heim) (?:von|in|bei)\\b.*"))
            return null;
        boolean home = HOME_WORDS.matcher(n).find() || n.matches("(?:bitte )?(?:hause|haus)(?: bitte)?");
        boolean work = WORK_WORDS.matcher(n).find() || n.matches("(?:bitte )?(?:arbeit|arbeitsplatz|büro)(?: bitte)?");
        boolean navigation = NAV_WORDS.matcher(n).find();
        if (navigation) {
            home |= n.matches(".*\\b(?:hause|zuhause|daheim|heim)\\b.*");
            work |= n.matches(".*\\b(?:arbeit|arbeitsplatz|büro|firma)\\b.*");
        }
        if (home == work) return null;
        // A clipped initial verb is a common STT result. Accept only the
        // complete, narrowly scoped saved-address fragment, never a question.
        if (n.matches("(?:bitte )?mich (?:bitte |jetzt |direkt |einfach )*(?:nach (?:hause|haus|zuhause)|zu hause|zuhause|heim|daheim|zur arbeit|zum arbeitsplatz|ins büro)(?: bitte| jetzt| direkt| zurück)*"))
            return home ? "home" : "work";
        if (navigation || n.matches("(?:bitte |jetzt |direkt |einfach |dann |schnell )*(?:nach (?:hause|haus|zuhause)|zu hause|zuhause|heim|hause|haus|zur arbeit|arbeit|arbeitsplatz|zum arbeitsplatz|ins büro|büro)(?: bitte| jetzt| direkt| zurück| fahren| navigieren| bringen)*"))
            return home ? "home" : "work";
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
