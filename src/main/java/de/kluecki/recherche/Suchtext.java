package de.kluecki.recherche;

import java.util.ArrayList;
import java.util.List;

/**
 * Anzeigetext eines erfassten Eintrags. Feldnamen sind angezeigt, aber nicht durchsuchbar; Wortfolgen und
 * Wortabstände reichen nicht über Feldgrenzen.
 */
public final class Suchtext {
    private final StringBuilder text = new StringBuilder();
    private final List<int[]> gesperrt = new ArrayList<>();
    private int notizAb = Integer.MAX_VALUE;

    /** Fügt ein Feld an; leere Werte entfallen. */
    public Suchtext feld(String name, String wert) {
        if (wert == null || wert.isBlank()) {
            return this;
        }
        int start = text.length();
        if (start > 0) {
            text.append('\n');
        }
        if (name != null) {
            text.append(name).append(": ");
        }
        if (text.length() > start) {
            gesperrt.add(new int[] {start, text.length()});
        }
        text.append(einheitlicheZeilenenden(wert));
        return this;
    }

    /** Forschungsnotiz (S3): stammt nicht aus der Quelle und wird deshalb gesondert ausgewiesen. */
    public Suchtext forschungsnotiz(String wert) {
        if (wert != null && !wert.isBlank()) {
            notizAb = text.length();
            feld("Forschungsnotiz (keine Quellenangabe)", wert);
        }
        return this;
    }

    /** Nur angezeigt, nicht durchsucht. */
    public Suchtext anzeige(String name, String wert) {
        int start = text.length();
        feld(name, wert);
        if (text.length() > start) {
            gesperrt.add(new int[] {start, text.length()});
        }
        return this;
    }

    boolean nurInNotiz(List<Fundstelle> stellen) {
        return !stellen.isEmpty() && stellen.stream().allMatch(s -> s.start() >= notizAb);
    }

    List<int[]> gesperrt() {
        return List.copyOf(gesperrt);
    }

    Vergleichstext vergleichstext() {
        return new Vergleichstext(text(), gesperrt);
    }

    public String text() {
        return text.toString();
    }

    /**
     * Zeilenende einheitlich als {@code \n}. JavaFX-Textfelder entfernen {@code \r}; Fundstellen gelten deshalb
     * überall für diese Form. Der gespeicherte Text bleibt unberührt.
     */
    public static String einheitlicheZeilenenden(String text) {
        return text == null || text.indexOf('\r') < 0 ? text : text.replace("\r\n", "\n").replace('\r', '\n');
    }
}
