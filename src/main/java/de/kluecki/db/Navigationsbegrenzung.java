package de.kluecki.db;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * ORD-NAV-04 Schritt 1 (NAV-03 Abschnitt 2, T1–T5, R1–R14): die Navigationsbegrenzung als eigener Zustand, getrennt
 * von Auswahl und Synchronisierung. Es gibt keine oder genau eine Begrenzung; sie bezieht sich auf einen Datensatz
 * (Ebene, ID), nicht auf die Auswahl. Sie entsteht nur ausdrücklich ({@link #setze}); programmgesteuert ändert sie
 * sich nur nach R6 ({@link #vorSprung}), R9 und R10 ({@link #aktualisiere}) und beim Bandwechsel (R13).
 * Reine Lesefunktion ohne Speicherung (R1, R14). Alle Methoden laufen im FX-Thread.
 */
final class Navigationsbegrenzung {

    /** Anlass einer Änderung. Nur Änderungen, die der Nutzer nicht selbst auslöst, werden gemeldet (T5). */
    enum Grund { NUTZER, ZIEL_AUSSERHALB, BEZUG_GEAENDERT, BEZUG_ENTFALLEN, BANDWECHSEL }

    /** Ereignisarten des zentralen Sprungwegs (NAV-03 Abschnitt 4; Bestandsaufnahme ORD-NAV-04.0). */
    enum Sprungart { BLAETTERN, EXPLORERSPRUNG, SPRUNG_VON_AUSSEN, FOLGESPRUNG, BANDLADEN }

    /** Bezugsdatensatz einer Begrenzung mit dem aus ihm gelesenen Bereich. */
    record Bezug(QuellenAuswahl.Ebene ebene, int id, String bezeichnung, QuellenAuswahl.Bereich bereich) {
        Bezug {
            if (!List.of(QuellenAuswahl.Ebene.HEFT, QuellenAuswahl.Ebene.HEFTEINTRAG, QuellenAuswahl.Ebene.INHALT,
                    QuellenAuswahl.Ebene.ABSCHNITT).contains(ebene)) {
                throw new IllegalArgumentException(
                        "Begrenzung nur auf Heft, Hefteintrag, Inhaltseinheit oder Abschnitt: " + ebene);
            }
            Objects.requireNonNull(bereich, "bereich");
            Objects.requireNonNull(bezeichnung, "bezeichnung");
        }

        /** Text der Begrenzungsleiste, z. B. „Heft VII · Seiten 42–45“. */
        String text() {
            return bezeichnung + " · " + seitentext(bereich);
        }
    }

    /** Änderungsereignis; {@code zielseite} nur bei {@link Grund#ZIEL_AUSSERHALB}. */
    record Aenderung(Bezug vorher, Bezug nachher, Grund grund, Integer zielseite) {

        /** Statusmeldung nach T5, {@code null} bei Änderungen durch den Nutzer oder ohne neuen Bereich. */
        String statusmeldung() {
            return switch (grund) {
                case ZIEL_AUSSERHALB -> "Begrenzung auf " + vorher.bezeichnung() + " aufgehoben – Ziel S. " + zielseite
                        + " lag außerhalb.";
                case BEZUG_GEAENDERT -> nachher != null && !nachher.bereich().equals(vorher.bereich())
                        ? "Begrenzung an geänderten Bereich angepasst (" + kurz(nachher.bereich()) + ")." : null;
                case BEZUG_ENTFALLEN -> "Begrenzung auf " + vorher.bezeichnung()
                        + " aufgehoben – der Datensatz oder sein Seitenbereich ist entfallen.";
                case NUTZER, BANDWECHSEL -> null;
            };
        }
    }

    private Bezug bezug;
    private final List<Consumer<Aenderung>> beobachter = new ArrayList<>();

    void beobachte(Consumer<Aenderung> beobachter) {
        this.beobachter.add(beobachter);
    }

    Bezug bezug() {
        return bezug;
    }

    boolean aktiv() {
        return bezug != null;
    }

    boolean betrifft(QuellenAuswahl.Ebene ebene, int id) {
        return bezug != null && bezug.ebene() == ebene && bezug.id() == id;
    }

    /** R2: ausdrückliches Setzen; eine neue Begrenzung ersetzt die alte. */
    void setze(QuellenAuswahl.Ebene ebene, int id, String bezeichnung, QuellenAuswahl.Bereich bereich) {
        Bezug neu = new Bezug(ebene, id, bezeichnung, bereich);
        if (neu.equals(bezug)) return;
        melde(bezug, neu, Grund.NUTZER, null);
    }

    /** R3, R13, R10: Aufheben; ohne aktive Begrenzung wirkungslos. */
    boolean hebeAuf(Grund grund) {
        return hebeAuf(grund, null);
    }

    private boolean hebeAuf(Grund grund, Integer zielseite) {
        if (bezug == null) return false;
        melde(bezug, null, grund, zielseite);
        return true;
    }

    /**
     * R9/R10: Der Bezugsdatensatz wurde gespeichert oder neu gelesen. Der Bereich folgt dem gespeicherten Stand;
     * fehlt der Datensatz oder sein Bereich ({@code bereich == null}), wird die Begrenzung aufgehoben.
     * Andere Datensätze lassen die Begrenzung unverändert (F5).
     *
     * @return ob sich die Begrenzung geändert hat
     */
    boolean aktualisiere(QuellenAuswahl.Ebene ebene, int id, String bezeichnung, QuellenAuswahl.Bereich bereich) {
        if (!betrifft(ebene, id)) return false;
        if (bereich == null) return hebeAuf(Grund.BEZUG_ENTFALLEN);
        Bezug neu = new Bezug(ebene, id, bezeichnung == null ? bezug.bezeichnung() : bezeichnung, bereich);
        if (neu.equals(bezug)) return false;
        melde(bezug, neu, Grund.BEZUG_GEAENDERT, null);
        return true;
    }

    /** Navigationsbereich für das Blättern; ohne Begrenzung der ganze Band (R1). */
    QuellenAuswahl.Bereich bereich(int bildzahl) {
        return bezug == null ? new QuellenAuswahl.Bereich(1, bildzahl) : bezug.bereich();
    }

    boolean enthaelt(int seite) {
        return bezug == null || (seite >= bezug.bereich().von() && seite <= bezug.bereich().bis());
    }

    /**
     * Regel des zentralen Sprungwegs vor jedem Seitenwechsel. Blättern bleibt im Bereich (W8) und Bandladen folgt
     * auf eine Aufhebung (R13). Ausdrückliche Sprünge aus der Begrenzung heraus heben sie mit Meldung auf (R6).
     * Ein Folgesprung nach außerhalb unterbleibt (R7).
     *
     * @return ob gesprungen werden darf
     */
    boolean vorSprung(int seite, Sprungart art) {
        if (bezug == null || enthaelt(seite) || art == Sprungart.BLAETTERN || art == Sprungart.BANDLADEN) return true;
        if (art == Sprungart.FOLGESPRUNG) return false;
        hebeAuf(Grund.ZIEL_AUSSERHALB, seite);
        return true;
    }

    private void melde(Bezug vorher, Bezug nachher, Grund grund, Integer zielseite) {
        bezug = nachher;
        Aenderung aenderung = new Aenderung(vorher, nachher, grund, zielseite);
        for (Consumer<Aenderung> b : List.copyOf(beobachter)) b.accept(aenderung);
    }

    static String seitentext(QuellenAuswahl.Bereich bereich) {
        return bereich.von() == bereich.bis() ? "Seite " + bereich.von() : "Seiten " + bereich.von() + "–" + bereich.bis();
    }

    static String kurz(QuellenAuswahl.Bereich bereich) {
        return bereich.von() == bereich.bis() ? "S. " + bereich.von() : "S. " + bereich.von() + "–" + bereich.bis();
    }
}
