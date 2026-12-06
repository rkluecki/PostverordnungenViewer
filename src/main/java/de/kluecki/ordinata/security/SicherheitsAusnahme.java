package de.kluecki.ordinata.security;

/**
 * Basisausnahme des Security Core. Sie ist bewusst ungeprueft, damit sie
 * vorhandene, zu breit fangende catch-Bloecke nicht stillschweigend umgeht:
 * Sicherheitspruefungen stehen grundsaetzlich VOR solchen Bloecken.
 */
public class SicherheitsAusnahme extends RuntimeException {

    private final Art art;

    public enum Art {
        KONFIGURATION,
        ZUGANGSDATEN,
        ZIEL,
        RECHTE,
        SCHREIBSPERRE,
        /** Unbekannte Abfragekennung im SQL-Abfragekatalog (ORD-SEC-01a.2). */
        ABFRAGEKATALOG,
        PFAD,
        NETZ,
        NICHT_INITIALISIERT
    }

    public SicherheitsAusnahme(Art art, String meldung) {
        super(meldung);
        this.art = art;
    }

    public SicherheitsAusnahme(Art art, String meldung, Throwable ursache) {
        super(meldung, ursache);
        this.art = art;
    }

    public Art art() {
        return art;
    }

    /** Sucht eine SicherheitsAusnahme in der Ursachenkette. */
    public static SicherheitsAusnahme findeIn(Throwable t) {
        Throwable aktuell = t;
        int tiefe = 0;
        while (aktuell != null && tiefe < 20) {
            if (aktuell instanceof SicherheitsAusnahme sa) {
                return sa;
            }
            aktuell = aktuell.getCause();
            tiefe++;
        }
        return null;
    }
}
