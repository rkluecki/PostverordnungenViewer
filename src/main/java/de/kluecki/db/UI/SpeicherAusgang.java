package de.kluecki.db.UI;

import de.kluecki.ordinata.security.SchreibFehler;

/**
 * ORD-SEC-02b.2e (W9): Bewertung des Speicherausgangs fuer die Heft- und HeftEintrag-Dialoge.
 *
 * <ul>
 *   <li>{@link #GESPEICHERT}: Commit bestaetigt (auch bei unvollstaendigem Journal, das dann sperrt) -
 *       Modellwerte uebernehmen, Dialog schliessen.</li>
 *   <li>{@link #NICHT_GESPEICHERT}: nachweislich nichts gespeichert - Eingaben behalten, erneutes Speichern
 *       erlaubt, Modell unveraendert.</li>
 *   <li>{@link #UNKLAR}: Ausgang ungeklaert - Eingaben behalten, Speichern gesperrt, Modell unveraendert
 *       (letzter bestaetigter Stand), keine Erfolgsanzeige.</li>
 * </ul>
 */
public enum SpeicherAusgang {
    GESPEICHERT, NICHT_GESPEICHERT, UNKLAR;

    /** Hinweis im Dialog bei ungeklaertem Ausgang. */
    public static final String HINWEIS_UNKLAR = "Speicherstatus ungeklaert: Ob die Aenderung in der Datenbank "
            + "gespeichert wurde, ist nicht bestaetigt. Ihre Eingaben bleiben zum Abgleich sichtbar; Speichern ist "
            + "gesperrt, bis der Vorgang geprueft und im Schreibjournal aufgehoben ist. Die Anzeige zeigt den "
            + "letzten bestaetigten Stand.";

    /** Fehlerfrei ({@code null}) = gespeichert. */
    public static SpeicherAusgang von(Throwable fehler) {
        if (fehler == null) {
            return GESPEICHERT;
        }
        if (SchreibFehler.istNachweislichNichtGespeichert(fehler)) {
            return NICHT_GESPEICHERT;
        }
        SchreibFehler sf = SchreibFehler.findeIn(fehler);
        return sf != null && sf.istGespeichert() ? GESPEICHERT : UNKLAR;
    }

    /** Speichern, das eine Ausnahme werfen darf. */
    @FunctionalInterface
    public interface Speichern {
        void ausfuehren() throws Exception;
    }

    /**
     * Aendert ein Modellobjekt fuer die Speicherung und behaelt die neuen Werte nur bei bestaetigter
     * Speicherung; sonst werden die alten Werte wiederhergestellt.
     */
    public static Ergebnis aendere(Runnable neueWerte, Runnable alteWerte, Speichern speichern) {
        neueWerte.run();
        try {
            speichern.ausfuehren();
            return new Ergebnis(GESPEICHERT, null);
        } catch (Exception e) {
            SpeicherAusgang a = von(e);
            if (a != GESPEICHERT) {
                alteWerte.run();
            }
            return new Ergebnis(a, e);
        }
    }

    /** Ausgang und (bei Fehler) Ursache fuer die Fehleranzeige. */
    public record Ergebnis(SpeicherAusgang ausgang, Exception fehler) {
    }
}
