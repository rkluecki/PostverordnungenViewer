package de.kluecki.ordinata.security;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Properties;

/**
 * Einzige Stelle, an der Ordinata Datenbankverbindungen oeffnet.
 *
 * <p>Die URL wird aus validierten Einzelwerten gebaut (kein Freitext, keine
 * Windows-Authentifizierung, Passwort nur in den Verbindungseigenschaften).
 * Jede Verbindung wird vor der Rueckgabe auf Identitaet geprueft (effektive Rechte
 * einmal je Programmlauf, ORD-SEC-01a.4) und schreibgeschuetzt umhuellt. Leseverbindungen nutzen in
 * allen Modi die Leseanmeldung mit {@code applicationIntent=ReadOnly}. ORD-SEC-02b: Schreibverbindungen
 * ({@link #oeffneSchreibend()}) nur in schreibenden Modi, ausschliesslich mit der Schreibanmeldung,
 * Identitaet je Verbindung, Schreibprofil einmal je Programmlauf. Sie werden nur von
 * {@link Schreibvorgang} angefordert.</p>
 *
 * <p>ORD-SEC-02b.1 (W8) Betriebsregel: Rechteaenderungen an Lese- oder Schreibanmeldung nur bei beendetem
 * Ordinata. Die Rechtepruefung erfolgt bewusst einmal je Programmlauf; eine Aenderung waehrend des Laufs
 * wird erst beim naechsten Start geprueft.</p>
 */
public final class VerbindungsFabrik {

    /** Austauschbar fuer Tests. */
    @FunctionalInterface
    public interface Verbinder {
        Connection verbinde(String url, Properties eigenschaften) throws SQLException;
    }

    public static final Verbinder TREIBER = DriverManager::getConnection;

    private final SicherheitsKonfiguration konfiguration;
    private final Zugangsdaten zugangsdaten;
    private final Zugangsdaten schreibZugangsdaten;
    private final Verbinder verbinder;
    private final Sicherheitsprotokoll log;
    private final String url;
    private final String urlSchreiben;
    /** Ergebnis der bestandenen Schreibprofilpruefung dieses Programmlaufs. */
    private volatile EffektiveRechte gepruefteSchreibrechte;
    /** Ergebnis der bestandenen Rechtepruefung dieses Programmlaufs; null bis zur ersten Verbindung. */
    private volatile EffektiveRechte gepruefteRechte;

    public VerbindungsFabrik(SicherheitsKonfiguration k, Zugangsdaten zugangsdaten,
                             Verbinder verbinder, Sicherheitsprotokoll log) {
        this(k, zugangsdaten, null, verbinder, log);
    }

    public VerbindungsFabrik(SicherheitsKonfiguration k, Zugangsdaten zugangsdaten, Zugangsdaten schreibZugangsdaten,
                             Verbinder verbinder, Sicherheitsprotokoll log) {
        if (schreibZugangsdaten != null && (k.anmeldungSchreiben() == null
                || !k.anmeldungSchreiben().equalsIgnoreCase(schreibZugangsdaten.anmeldung()))) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN,
                    "Der Anmeldename im Schreib-Zugangsdateneintrag entspricht nicht db.login.schreiben.");
        }
        if (!k.anmeldung().equalsIgnoreCase(zugangsdaten.anmeldung())) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN,
                    "Der Anmeldename im Zugangsdateneintrag ('" + zugangsdaten.anmeldung()
                            + "') entspricht nicht der konfigurierten Anmeldung ('" + k.anmeldung() + "').");
        }
        this.konfiguration = k;
        this.zugangsdaten = zugangsdaten;
        this.schreibZugangsdaten = schreibZugangsdaten;
        this.verbinder = verbinder;
        this.log = log;
        this.url = baueUrl(k);
        this.urlSchreiben = baueSchreibUrl(k);
    }

    /** URL der Leseverbindungen (in allen Modi mit applicationIntent=ReadOnly). */
    static String baueUrl(SicherheitsKonfiguration k) {
        return basisUrl(k, "Ordinata-" + k.modus().name()).append(";applicationIntent=ReadOnly").append(';').toString();
    }

    /** URL der Schreibverbindungen (eigener Anwendungsname, ohne ReadOnly-Absicht). */
    static String baueSchreibUrl(SicherheitsKonfiguration k) {
        return basisUrl(k, "Ordinata-" + k.modus().name() + "-Schreiben").append(';').toString();
    }

    private static StringBuilder basisUrl(SicherheitsKonfiguration k, String anwendung) {
        StringBuilder sb = new StringBuilder("jdbc:sqlserver://")
                .append(k.dbHost()).append(':').append(k.dbPort())
                .append(";databaseName=").append(k.datenbankName())
                .append(";encrypt=").append(k.verschluesselung())
                .append(";trustServerCertificate=").append(k.serverzertifikatVertrauen())
                .append(";applicationName=").append(anwendung)
                .append(";loginTimeout=15")
                // ORD-SEC-01a.1 B02: keine transparente Wiederverbindung (Connection Resiliency,
                // Treiber-Standard 1). Jede neue physische Sitzung entsteht nur ueber oeffneGeprueft().
                .append(";connectRetryCount=0")
                // ORD-SEC-01a.4: Wird ein Abbruch nach Abfragezeitlimit nicht binnen 10 s bestaetigt,
                // schliesst der Treiber die Verbindung.
                .append(";cancelQueryTimeout=10");
        return sb;
    }

    public String urlOhneGeheimnisse() {
        return url;
    }

    /** Verbindung mit den bei ihrer Freigabe festgestellten und geprueften Merkmalen. */
    public record GepruefteVerbindung(Connection verbindung, DatenbankIdentitaet identitaet, EffektiveRechte rechte) {
    }

    public Connection oeffne() throws SQLException {
        return oeffneGeprueft().verbindung();
    }

    /**
     * ORD-SEC-01a, B02: Jede neue Verbindung wird vor der Freigabe auf ihre Identitaet
     * geprueft (Servername, Datenbank, Anmeldung, urspruengliche Anmeldung,
     * database_id, database_guid, create_date). Die effektiven Rechte gegen das minimale
     * Leseprofil werden seit ORD-SEC-01a.4 einmal je Programmlauf bei der ersten Verbindung
     * (Programmstart) geprueft; die Anmeldung ist durch die Identitaetspruefung je Verbindung
     * dieselbe. Abweichende oder unbestimmte Ergebnisse schliessen die Verbindung; der
     * Aufrufer erhaelt eine SQLException mit SicherheitsAusnahme.
     */
    public GepruefteVerbindung oeffneGeprueft() throws SQLException {
        if (!konfiguration.modus().istInAktuellerPhaseAktivierbar()) {
            throw new SQLException("Betriebsmodus " + konfiguration.modus() + " ist nicht freigeschaltet.");
        }
        Properties eigenschaften = new Properties();
        eigenschaften.setProperty("user", konfiguration.anmeldung());
        char[] pw = zugangsdaten.passwortKopie();
        try {
            eigenschaften.setProperty("password", new String(pw));
        } finally {
            Arrays.fill(pw, '\0');
        }
        Connection echt = verbinder.verbinde(url, eigenschaften);
        eigenschaften.clear();
        if (echt == null) {
            throw new SQLException("Der Treiber lieferte keine Verbindung.");
        }
        try {
            echt.setReadOnly(true);
            DatenbankIdentitaet identitaet = DatenbankIdentitaet.lese(echt);
            try {
                identitaet.pruefeGegen(konfiguration);
            } catch (SicherheitsAusnahme sa) {
                throw abgewiesen("ZIEL_ABGEWIESEN", sa);
            }
            // ORD-SEC-01a.4: umfassende Rechtepruefung einmal je Programmlauf (erste Verbindung, d. h. beim
            // Start in SicherheitsStart). Identitaet und Anmeldung werden weiterhin je Verbindung geprueft.
            EffektiveRechte rechte = gepruefteRechte;
            if (rechte == null) {
                rechte = EffektiveRechte.lese(echt);
                try {
                    rechte.pruefeLeseprofil();
                } catch (SicherheitsAusnahme sa) {
                    throw abgewiesen("RECHTE_ABGEWIESEN", sa);
                }
                gepruefteRechte = rechte;
            }
            Connection geschuetzt = SchreibgeschuetzteVerbindung.umhuelle(echt,
                    grund -> log.schreibe("SCHREIBSPERRE_JDBC", grund));
            return new GepruefteVerbindung(geschuetzt, identitaet, rechte);
        } catch (SQLException | RuntimeException e) {
            try {
                echt.close();
            } catch (SQLException | RuntimeException schliessfehler) {
                // Der urspruengliche Fehler bleibt massgeblich; der Schliessfehler bleibt nachvollziehbar.
                e.addSuppressed(schliessfehler);
                log.schreibe("VERBINDUNG_SCHLIESSEN_FEHLGESCHLAGEN", schliessfehler.getClass().getSimpleName()
                        + ": " + schliessfehler.getMessage());
            }
            throw e;
        }
    }

    /** true, wenn diese Fabrik Schreibverbindungen herstellen kann (schreibender Modus mit Schreib-Zugangsdaten). */
    public boolean kannSchreiben() {
        return konfiguration.modus().istSchreibend() && konfiguration.modus().istInAktuellerPhaseAktivierbar()
                && schreibZugangsdaten != null;
    }

    /**
     * ORD-SEC-02b: Schreibverbindung mit der Schreibanmeldung. Identitaet (Server, Datenbank,
     * Anmeldung = db.login.schreiben, urspruengliche Anmeldung, database_id, GUID, create_date) je
     * Verbindung; Schreibprofil einmal je Programmlauf. Die Verbindung ist NICHT schreibgeschuetzt
     * umhuellt und darf nur von {@link Schreibvorgang} verwendet werden.
     */
    Connection oeffneSchreibend() throws SQLException {
        if (!kannSchreiben()) {
            throw new SQLException("Schreibverbindungen sind im Betriebsmodus " + konfiguration.modus()
                    + " bzw. ohne Schreib-Zugangsdaten nicht verfuegbar.");
        }
        Properties eigenschaften = new Properties();
        eigenschaften.setProperty("user", konfiguration.anmeldungSchreiben());
        char[] pw = schreibZugangsdaten.passwortKopie();
        try {
            eigenschaften.setProperty("password", new String(pw));
        } finally {
            Arrays.fill(pw, '\0');
        }
        Connection echt = verbinder.verbinde(urlSchreiben, eigenschaften);
        eigenschaften.clear();
        if (echt == null) {
            throw new SQLException("Der Treiber lieferte keine Schreibverbindung.");
        }
        try {
            DatenbankIdentitaet identitaet = DatenbankIdentitaet.lese(echt);
            try {
                identitaet.pruefeGegen(konfiguration, konfiguration.anmeldungSchreiben());
            } catch (SicherheitsAusnahme sa) {
                throw abgewiesen("ZIEL_ABGEWIESEN_SCHREIBEN", sa);
            }
            if (gepruefteSchreibrechte == null) {
                EffektiveRechte rechte = EffektiveRechte.leseSchreibprofil(echt);
                try {
                    rechte.pruefeSchreibprofil();
                } catch (SicherheitsAusnahme sa) {
                    throw abgewiesen("RECHTE_ABGEWIESEN_SCHREIBEN", sa);
                }
                gepruefteSchreibrechte = rechte;
                log.schreibe("RECHTE_BESTAETIGT_SCHREIBEN", konfiguration.anmeldungSchreiben()
                        + ": Lese- und Schreibprofil vollstaendig, keine weiteren Rechte");
            }
            return echt;
        } catch (SQLException | RuntimeException e) {
            try {
                echt.close();
            } catch (SQLException | RuntimeException schliessfehler) {
                e.addSuppressed(schliessfehler);
            }
            throw e;
        }
    }

    private SQLException abgewiesen(String ereignis, SicherheitsAusnahme sa) {
        log.schreibe(ereignis, sa.getMessage());
        return new SQLException(sa.getMessage(), "08004", sa);
    }
}
