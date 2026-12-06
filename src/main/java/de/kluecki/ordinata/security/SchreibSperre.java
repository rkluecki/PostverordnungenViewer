package de.kluecki.ordinata.security;

/**
 * Zentrale Schreibsperre (Grundfunktion ORD-SEC-01).
 *
 * <p>Regeln je Modus (KORREKTUR/REGELBETRIEB/TEMPTEST nur vorbereitet, in
 * ORD-SEC-01 nicht aktivierbar):</p>
 * <ul>
 *   <li>NUR_LESEN: nur R0, also keine Schreibeinstiege.</li>
 *   <li>KORREKTUR: nur mit gueltiger Freigabe (SEC-02) - hier stets gesperrt.</li>
 *   <li>REGELBETRIEB: R1 und R2; R3 nur mit Freigabe (SEC-02) - hier gesperrt.</li>
 *   <li>TEMPTEST: alles, ausschliesslich gegen eine temporaere Testdatenbank.</li>
 * </ul>
 * Einstiege mit Entwicklungsphasen-Sperre (z. B. App-Backup) sind immer gesperrt.
 */
public final class SchreibSperre {

    private final Betriebsmodus modus;
    private final Sicherheitsprotokoll log;

    public SchreibSperre(Betriebsmodus modus, Sicherheitsprotokoll log) {
        this.modus = modus;
        this.log = log;
    }

    public boolean istErlaubt(Schreibeinstieg einstieg) {
        if (einstieg.istInEntwicklungsphaseDeaktiviert()) {
            return false;
        }
        return switch (modus) {
            case NUR_LESEN -> einstieg.risikoklasse() == Risikoklasse.R0_LESEN;
            case KORREKTUR -> false;
            case REGELBETRIEB -> einstieg.risikoklasse() == Risikoklasse.R1_ERFASSUNG
                    || einstieg.risikoklasse() == Risikoklasse.R2_MASSENOPERATION;
            case TEMPTEST -> true;
        };
    }

    /** Wirft eine SicherheitsAusnahme (SCHREIBSPERRE) und protokolliert, wenn der Einstieg gesperrt ist. */
    public void pruefe(Schreibeinstieg einstieg) {
        if (!istErlaubt(einstieg)) {
            protokolliereAbweisung(einstieg);
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.SCHREIBSPERRE, meldung(einstieg));
        }
    }

    public void protokolliereAbweisung(Schreibeinstieg einstieg) {
        if (log != null) {
            log.schreibe("SCHREIBSPERRE", einstieg.name() + " (" + einstieg.risikoklasse() + ") im Modus " + modus);
        }
    }

    public String meldung(Schreibeinstieg einstieg) {
        if (einstieg.istInEntwicklungsphaseDeaktiviert()) {
            return "\"" + einstieg.beschreibung() + "\" ist waehrend der Entwicklungsphase deaktiviert.";
        }
        return "\"" + einstieg.beschreibung() + "\" ist im Betriebsmodus " + modus.anzeige()
                + " gesperrt. Es werden keine Daten veraendert.";
    }

    public Betriebsmodus modus() {
        return modus;
    }
}
