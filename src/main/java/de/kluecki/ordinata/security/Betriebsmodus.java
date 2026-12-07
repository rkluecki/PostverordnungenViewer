package de.kluecki.ordinata.security;

/**
 * Betriebsmodi des Ordinata Security Core (ORD-QUAL-02d V3, Abschnitt 2.1).
 *
 * <p>Seit ORD-SEC-02b sind {@link #NUR_LESEN}, {@link #KORREKTUR} und {@link #REGELBETRIEB}
 * aktivierbar. Schreibende Modi benoetigen eine eigene Schreibanmeldung, ein verfuegbares
 * Sicherheitsprotokoll und ein Schreibjournal ohne offene Vorgaenge (sonst bleiben alle
 * Schreibeinstiege gesperrt). {@link #TEMPTEST} bleibt beim Laden abgewiesen.</p>
 */
public enum Betriebsmodus {

    /** Standard: nur lesen, DB-seitig ueber eine Leseanmeldung erzwungen. */
    NUR_LESEN("NUR LESEN", true, false),

    /** Zeitlich und fachlich begrenzte, freigegebene Aenderungen (Einstiegsliste mit Ablaufdatum). */
    KORREKTUR("KORREKTUR", true, true),

    /** Destruktive Tests ausschliesslich gegen eine temporaere Testdatenbank (nicht aktivierbar). */
    TEMPTEST("TEMPTEST", false, true),

    /** Normale Erfassung: R1 und R2 erlaubt, R3 nur mit Freigabe. */
    REGELBETRIEB("REGELBETRIEB", true, true);

    private final String anzeige;
    private final boolean inAktuellerPhaseAktivierbar;
    private final boolean schreibend;

    Betriebsmodus(String anzeige, boolean inAktuellerPhaseAktivierbar, boolean schreibend) {
        this.anzeige = anzeige;
        this.inAktuellerPhaseAktivierbar = inAktuellerPhaseAktivierbar;
        this.schreibend = schreibend;
    }

    public String anzeige() {
        return anzeige;
    }

    public boolean istInAktuellerPhaseAktivierbar() {
        return inAktuellerPhaseAktivierbar;
    }

    /** true fuer Modi, in denen grundsaetzlich geschrieben werden kann (Schreibanmeldung erforderlich). */
    public boolean istSchreibend() {
        return schreibend;
    }
}
