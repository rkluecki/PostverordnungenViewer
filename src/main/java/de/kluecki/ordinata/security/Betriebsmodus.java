package de.kluecki.ordinata.security;

/**
 * Betriebsmodi des Ordinata Security Core (ORD-QUAL-02d V3, Abschnitt 2.1).
 *
 * <p>In der aktuellen Entwicklungsphase (ORD-SEC-01) ist ausschliesslich
 * {@link #NUR_LESEN} aktivierbar. Die uebrigen Modi sind vorbereitet, werden
 * aber beim Laden der Konfiguration abgewiesen.</p>
 */
public enum Betriebsmodus {

    /** Standard der Entwicklungsphase: nur lesen, DB-seitig ueber eine Leseanmeldung erzwungen. */
    NUR_LESEN("NUR LESEN", true),

    /** Zeitlich und fachlich begrenzte, freigegebene Bestandsaenderung (Freischaltung in SEC-02). */
    KORREKTUR("KORREKTUR", false),

    /** Destruktive Tests ausschliesslich gegen eine temporaere Testdatenbank (nur bei Bedarf). */
    TEMPTEST("TEMPTEST", false),

    /** Spaetere normale Erfassung nach Freigabe der Anwendung. */
    REGELBETRIEB("REGELBETRIEB", false);

    private final String anzeige;
    private final boolean inAktuellerPhaseAktivierbar;

    Betriebsmodus(String anzeige, boolean inAktuellerPhaseAktivierbar) {
        this.anzeige = anzeige;
        this.inAktuellerPhaseAktivierbar = inAktuellerPhaseAktivierbar;
    }

    public String anzeige() {
        return anzeige;
    }

    public boolean istInAktuellerPhaseAktivierbar() {
        return inAktuellerPhaseAktivierbar;
    }
}
