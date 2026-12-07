package de.kluecki.ordinata.security;

import java.util.List;
import java.util.Objects;

/**
 * Eine im zentralen SQL-Abfragekatalog registrierte Abfrage (ORD-SEC-01a.2, E1).
 *
 * <p>Die Abfrage besteht aus einer stabilen Kennung, dem vollstaendigen SQL-Text und
 * der geordneten Liste der Parametertypen. Werte werden ausschliesslich ueber die
 * Platzhalter {@code ?} gebunden; der SQL-Text enthaelt nie Nutzwerte.</p>
 *
 * @param kennung     stabile Kennung (z. B. {@code HEFT.NACH_BAND}); bei dynamischen Formen mit Variante
 * @param sql         vollstaendiger SQL-Text, wie er an den Treiber geht
 * @param parameter   Typ je Platzhalter in Reihenfolge
 * @param zugriffsart lesend oder (spaeter, ORD-SEC-02) schreibend
 * @param bereich     wer die Abfrage ausfuehrt
 */
public record RegistrierteAbfrage(String kennung, String sql, List<ParameterTyp> parameter,
                                  Zugriffsart zugriffsart, Bereich bereich) {

    /** Zulaessige Bindung je Platzhalter. Andere Bindungsformen werden in der Schutzhuelle abgewiesen. */
    public enum ParameterTyp {
        /** Nur {@code setInt}. */
        GANZZAHL,
        /** {@code setInt} oder {@code setObject} mit {@code Integer} bzw. {@code null}. */
        GANZZAHL_ODER_NULL,
        /** Nur {@code setString}. */
        TEXT
    }

    /**
     * Zugriffsart. Der Katalog nimmt in dieser Ausbaustufe ausschliesslich {@link #LESEN} auf.
     * {@link #SCHREIBEN} ist nur als Erweiterungspunkt fuer das spaetere Schreib-Gateway
     * (ORD-SEC-02) vorgesehen und wird bei der Registrierung abgewiesen.
     */
    public enum Zugriffsart {
        LESEN,
        SCHREIBEN
    }

    /** Ausfuehrender Bereich. */
    public enum Bereich {
        /** Fachliche Abfrage der Anwendung; nur diese passieren die Schutzhuelle. */
        ANWENDUNG,
        /**
         * Pruefabfrage des Security Core vor der Freigabe einer Verbindung (Identitaet, Rechte).
         * Sie laeuft ausschliesslich auf der noch nicht freigegebenen Treiberverbindung und wird
         * von der Schutzhuelle abgewiesen.
         */
        VERBINDUNGSPRUEFUNG
    }

    public RegistrierteAbfrage {
        Objects.requireNonNull(kennung, "kennung");
        Objects.requireNonNull(sql, "sql");
        parameter = List.copyOf(parameter);
        Objects.requireNonNull(zugriffsart, "zugriffsart");
        Objects.requireNonNull(bereich, "bereich");
    }

    /** ORD-SEC-01a.4: Zeitlimit fachlicher Abfragen in Sekunden. */
    public static final int ZEITLIMIT_STANDARD_SEKUNDEN = 15;
    /** ORD-SEC-01a.4: Zeitlimit der OCR-Volltextsuche (LIKE ueber SeitenOCR) in Sekunden. */
    public static final int ZEITLIMIT_OCR_SUCHE_SEKUNDEN = 30;

    /**
     * Abfragezeitlimit, das die Schutzhuelle beim Vorbereiten setzt. Bei Ueberschreitung bricht der
     * Treiber die Anweisung am Server ab (SQLTimeoutException); die Verbindung wird vom Aufrufer
     * geschlossen. Gelingt der Abbruch nicht, schliesst der Treiber die Verbindung
     * ({@code cancelQueryTimeout}, siehe {@link VerbindungsFabrik}).
     */
    public int zeitlimitSekunden() {
        return kennung.startsWith("OCRSUCHE.") ? ZEITLIMIT_OCR_SUCHE_SEKUNDEN : ZEITLIMIT_STANDARD_SEKUNDEN;
    }
}
