package de.kluecki.db;

import de.kluecki.ordinata.security.Betriebsmodus;

/**
 * ORD-SEC-02c.10: Darstellung des Betriebsmodus in Titel- und Statusleiste. Reine Anzeige, ohne
 * Einfluss auf Sicherheitsmechanismen. Technische Angaben stehen jederzeit im Dialog Sicherheitsstatus.
 * <ul>
 *   <li>REGELBETRIEB: kein Hinweis, Titel ohne technische Angaben</li>
 *   <li>NUR_LESEN: gelb, KORREKTUR: orange</li>
 *   <li>TEMPTEST: rot, mit Zielidentitaet</li>
 * </ul>
 */
public final class ModusHinweis {

    private static final String BASIS = "-fx-font-weight: bold; -fx-padding: 2 10 2 10; "
            + "-fx-background-radius: 3; -fx-cursor: hand; ";

    private ModusHinweis() {
    }

    public static boolean sichtbar(Betriebsmodus modus) {
        return modus != Betriebsmodus.REGELBETRIEB;
    }

    /** Titelleiste; {@code zielAnzeige} = Modus, Datenbank und Server (nur ausserhalb des Regelbetriebs). */
    public static String fenstertitel(Betriebsmodus modus, String titel, String zielAnzeige) {
        return modus == Betriebsmodus.REGELBETRIEB ? titel : titel + "   —   " + zielAnzeige;
    }

    public static String text(Betriebsmodus modus, String zielAnzeige) {
        return modus == Betriebsmodus.TEMPTEST ? zielAnzeige : modus.anzeige();
    }

    public static String stil(Betriebsmodus modus) {
        return BASIS + switch (modus) {
            case NUR_LESEN -> "-fx-background-color: #f2c200; -fx-text-fill: black;";
            case KORREKTUR -> "-fx-background-color: #e07000; -fx-text-fill: white;";
            case TEMPTEST -> "-fx-background-color: #c00000; -fx-text-fill: white; -fx-font-size: 13px;";
            case REGELBETRIEB -> "";
        };
    }

    public static String tooltip(Betriebsmodus modus, String zielAnzeige) {
        String wirkung = switch (modus) {
            case NUR_LESEN -> "Änderungen sind gesperrt.";
            case KORREKTUR -> "Nur freigegebene Korrekturen sind möglich.";
            case TEMPTEST -> "Temporäre Testdatenbank.";
            case REGELBETRIEB -> "";
        };
        return zielAnzeige + " – " + wirkung + " Klick: Sicherheitsstatus";
    }
}
