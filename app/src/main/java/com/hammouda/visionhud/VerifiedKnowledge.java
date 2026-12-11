package com.hammouda.visionhud;

import java.util.Locale;

/** Small, curated offline reference for explicit questions. Not a live search engine. */
final class VerifiedKnowledge {
    static String answer(String transcript) {
        String q = transcript.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        if (q.matches("wann (?:wurde bmw gegründet|ist bmw gegründet worden)"))
            return "BMW nennt den 7. März 1916 als Gründungsdatum.";
        if (q.matches("wo wurde das erste bmw auto (?:produziert|gebaut|hergestellt)")
                || q.matches("wann wurde das erste bmw auto (?:produziert|gebaut|hergestellt)"))
            return "Der erste BMW 3/15 PS rollte im März 1929 in Berlin-Johannisthal vom Band.";
        if (q.matches("was war das erste bmw (?:auto|automobil|fahrzeug)"))
            return "Das erste BMW-Automobil war der BMW 3/15 PS von 1929.";
        if (q.matches("wie (?:hoch|groß|weit) ist die reichweite (?:vom|des|beim|von) (?:bmw )?(?:ix3|i x 3)(?: 50 xdrive)?")
                || q.matches("welche reichweite hat der (?:bmw )?(?:ix3|i x 3)(?: 50 xdrive)?"))
            return "Der neue BMW iX3 50 xDrive erreicht laut BMW bis zu 806 Kilometer nach WLTP, Stand Dezember 2026. Die tatsächliche Reichweite hängt von Ausstattung und Bedingungen ab. Andere iX3-Varianten haben andere Werte.";
        return null;
    }
    private VerifiedKnowledge() {}
}
