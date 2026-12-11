package com.hammouda.visionhud;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure speech formatting; never changes the displayed or stored answer. */
final class SpeechNumbers {
    private static final String[] SMALL = {"", "ein", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun",
            "zehn", "elf", "zwölf", "dreizehn", "vierzehn", "fünfzehn", "sechzehn", "siebzehn", "achtzehn", "neunzehn"};
    private static final String[] TENS = {"", "", "zwanzig", "dreißig", "vierzig", "fünfzig", "sechzig", "siebzig", "achtzig", "neunzig"};
    private static final Pattern MIXED = Pattern.compile(
            "(?i)\\b(?:ein\\s*tausend|tausend)\\s*neun\\s*hundert\\s*(\\d{1,2})(?![\\p{L}\\d]|[.,]\\d)");
    private static final Pattern YEARS = Pattern.compile("(?<![\\p{L}\\d.,])(?:1\\d{3}|20\\d{2})(?![\\p{L}\\d]|[.,]\\d)");
    private static String under100(int n) {
        if (n < 20) return n == 1 ? "eins" : SMALL[n];
        return (n % 10 == 0 ? "" : SMALL[n % 10] + "und") + TENS[n / 10];
    }
    private static String year(int n) {
        if (n >= 2000) return "zweitausend" + under100(n % 100);
        if (n == 1000) return "eintausend";
        return SMALL[n / 100] + "hundert" + under100(n % 100);
    }
    static String normalize(String text) {
        Matcher mixed = MIXED.matcher(text);
        StringBuffer first = new StringBuffer();
        while (mixed.find()) mixed.appendReplacement(first, Matcher.quoteReplacement(year(1900 + Integer.parseInt(mixed.group(1)))));
        mixed.appendTail(first);
        Matcher years = YEARS.matcher(first.toString());
        StringBuffer result = new StringBuffer();
        while (years.find()) years.appendReplacement(result, Matcher.quoteReplacement(year(Integer.parseInt(years.group()))));
        years.appendTail(result);
        return result.toString();
    }
    private SpeechNumbers() {}
}
