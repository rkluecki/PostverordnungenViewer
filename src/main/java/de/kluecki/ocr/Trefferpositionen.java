package de.kluecki.ocr;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ORD-R05.2: Fundstellen eines Suchbegriffs in einem Text, je Suchart. Unveränderte Logik aus dem
 * Hauptfenster (bis R04c {@code PostverordnungenApp.ermittleOcrTrefferPositionen*}); Hauptfenster und
 * Trefferkontext des Recherchearbeitsplatzes verwenden dieselbe Ermittlung.
 */
public final class Trefferpositionen {

    /** Beginn und Länge einer Fundstelle im Text. */
    public record Fundstelle(int start, int laenge) {
        public int ende() {
            return start + laenge;
        }
    }

    private Trefferpositionen() {
    }

    public static List<Fundstelle> ermittle(String text, String suchbegriff, String suchart) {
        List<Fundstelle> fundstellen = new ArrayList<>();
        if (text == null || text.isBlank() || suchbegriff == null || suchbegriff.isBlank()) {
            return fundstellen;
        }
        if ("enthält alle Wörter".equals(suchart)) {
            alleWoerter(text, suchbegriff, fundstellen);
        } else if ("exakt".equals(suchart)) {
            muster(text, "(?<![\\p{L}\\p{N}])" + Pattern.quote(suchbegriff) + "(?![\\p{L}\\p{N}])", fundstellen);
        } else if ("beginnt mit".equals(suchart)) {
            muster(text, "(?<![\\p{L}\\p{N}])" + Pattern.quote(suchbegriff), fundstellen);
        } else if ("endet mit".equals(suchart)) {
            muster(text, Pattern.quote(suchbegriff) + "(?![\\p{L}\\p{N}])", fundstellen);
        } else if ("Wildcard".equals(suchart)) {
            muster(text, likeMusterZuRegex(suchbegriff), fundstellen);
        } else {
            enthaelt(text, suchbegriff, fundstellen);
        }
        return fundstellen;
    }

    private static void enthaelt(String text, String suchbegriff, List<Fundstelle> fundstellen) {
        String textKlein = text.toLowerCase();
        String suchbegriffKlein = suchbegriff.toLowerCase();
        int position = 0;
        while ((position = textKlein.indexOf(suchbegriffKlein, position)) >= 0) {
            fundstellen.add(new Fundstelle(position, suchbegriff.length()));
            position += suchbegriffKlein.length();
        }
    }

    private static void alleWoerter(String text, String suchbegriffe, List<Fundstelle> fundstellen) {
        String textKlein = text.toLowerCase();
        Set<String> woerter = new LinkedHashSet<>(Arrays.asList(suchbegriffe.trim().toLowerCase().split("\\s+")));
        List<Fundstelle> alle = new ArrayList<>();
        for (String wort : woerter) {
            int position = 0;
            while ((position = textKlein.indexOf(wort, position)) >= 0) {
                alle.add(new Fundstelle(position, wort.length()));
                position += wort.length();
            }
        }
        alle.sort(Comparator.comparingInt(Fundstelle::start));
        fundstellen.addAll(alle);
    }

    private static void muster(String text, String regex, List<Fundstelle> fundstellen) {
        Matcher matcher = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text);
        while (matcher.find()) {
            if (matcher.start() == matcher.end()) {
                continue;
            }
            fundstellen.add(new Fundstelle(matcher.start(), matcher.end() - matcher.start()));
        }
    }

    static String likeMusterZuRegex(String muster) {
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < muster.length(); i++) {
            char zeichen = muster.charAt(i);
            if (zeichen == '%') {
                regex.append("[\\p{L}\\p{N}]*");
            } else if (zeichen == '_') {
                regex.append("[\\p{L}\\p{N}]");
            } else {
                regex.append(Pattern.quote(String.valueOf(zeichen)));
            }
        }
        return regex.toString();
    }
}
