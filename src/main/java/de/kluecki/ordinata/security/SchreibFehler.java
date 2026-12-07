package de.kluecki.ordinata.security;

/**
 * Fehler eines Schreibvorgangs (ORD-SEC-02b). Unterscheidet, ob die Aenderung sicher nicht,
 * moeglicherweise oder sicher gespeichert wurde. Ungeprueft, damit Repositories sie ohne
 * Signaturaenderung weitergeben; die Oberflaeche zeigt {@link #getMessage()} an.
 */
public class SchreibFehler extends RuntimeException {

    public enum Art {
        /** Journal vor Beginn nicht schreibbar oder gesperrt: nichts geaendert. */
        JOURNAL_VOR_BEGINN,
        /** Fehler vor dem Commit, Rollback ausgefuehrt: nichts geaendert. */
        NICHT_GESPEICHERT,
        /** Fehler vor dem Commit, Rollback selbst fehlgeschlagen: nicht bestaetigt, Sitzung verworfen. */
        ROLLBACK_FEHLGESCHLAGEN,
        /** Commit-Fehler: Ausgang unbekannt. Weitere Schreibvorgaenge gesperrt, keine Wiederholung. */
        AUSGANG_UNKLAR,
        /** Commit erfolgreich, Journalabschluss fehlgeschlagen: gespeichert, weitere Schreibvorgaenge gesperrt. */
        GESPEICHERT_JOURNAL_UNVOLLSTAENDIG,
        /** Erwartete Zeilenzahl nicht erreicht (z. B. Datensatz nicht vorhanden oder Abhaengigkeiten). */
        ZEILENZAHL,
        /** Datenbank- und Dateisystemoperation nur teilweise ausgefuehrt bzw. ausgeglichen. */
        INKONSISTENZ
    }

    private final Art art;

    public SchreibFehler(Art art, String meldung, Throwable ursache) {
        super(meldung, ursache);
        this.art = art;
    }

    public Art art() {
        return art;
    }

    /** true nur, wenn die Aenderung nachweislich in der Datenbank gespeichert ist. */
    public boolean istGespeichert() {
        return art == Art.GESPEICHERT_JOURNAL_UNVOLLSTAENDIG;
    }

    /**
     * ORD-SEC-02b.1: true nur, wenn nach dem Fehler nachweislich keine Datenbankaenderung besteht
     * (Rollback bestaetigt, Zeilenzahl abgelehnt, Journal vor Beginn oder Sperre vor Beginn). Nur dann
     * darf eine Oberflaeche dieselbe Eingabe zur erneuten Speicherung anbieten.
     */
    public static boolean istNachweislichNichtGespeichert(Throwable t) {
        SchreibFehler sf = findeIn(t);
        if (sf != null) {
            return sf.art == Art.NICHT_GESPEICHERT || sf.art == Art.ZEILENZAHL || sf.art == Art.JOURNAL_VOR_BEGINN;
        }
        return SicherheitsAusnahme.findeIn(t) != null;
    }

    /** Sucht einen SchreibFehler in der Ursachenkette. */
    public static SchreibFehler findeIn(Throwable t) {
        Throwable aktuell = t;
        for (int tiefe = 0; aktuell != null && tiefe < 20; tiefe++) {
            if (aktuell instanceof SchreibFehler sf) {
                return sf;
            }
            aktuell = aktuell.getCause();
        }
        return null;
    }
}
