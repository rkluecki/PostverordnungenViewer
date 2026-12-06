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
 * Jede Verbindung wird vor der Rueckgabe vollstaendig auf Identitaet und
 * effektive Rechte geprueft und im Modus NUR_LESEN schreibgeschuetzt umhuellt.</p>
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
    private final Verbinder verbinder;
    private final Sicherheitsprotokoll log;
    private final String url;

    public VerbindungsFabrik(SicherheitsKonfiguration k, Zugangsdaten zugangsdaten,
                             Verbinder verbinder, Sicherheitsprotokoll log) {
        if (!k.anmeldung().equalsIgnoreCase(zugangsdaten.anmeldung())) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN,
                    "Der Anmeldename im Zugangsdateneintrag ('" + zugangsdaten.anmeldung()
                            + "') entspricht nicht der konfigurierten Anmeldung ('" + k.anmeldung() + "').");
        }
        this.konfiguration = k;
        this.zugangsdaten = zugangsdaten;
        this.verbinder = verbinder;
        this.log = log;
        this.url = baueUrl(k);
    }

    static String baueUrl(SicherheitsKonfiguration k) {
        StringBuilder sb = new StringBuilder("jdbc:sqlserver://")
                .append(k.dbHost()).append(':').append(k.dbPort())
                .append(";databaseName=").append(k.datenbankName())
                .append(";encrypt=").append(k.verschluesselung())
                .append(";trustServerCertificate=").append(k.serverzertifikatVertrauen())
                .append(";applicationName=Ordinata-").append(k.modus().name())
                .append(";loginTimeout=15")
                // ORD-SEC-01a.1 B02: keine transparente Wiederverbindung (Connection Resiliency,
                // Treiber-Standard 1). Jede neue physische Sitzung entsteht nur ueber oeffneGeprueft().
                .append(";connectRetryCount=0");
        if (k.modus() == Betriebsmodus.NUR_LESEN) {
            sb.append(";applicationIntent=ReadOnly");
        }
        return sb.append(';').toString();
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
     * ORD-SEC-01a, B02: Jede neue Verbindung wird vor der Freigabe vollstaendig
     * geprueft (Servername, Datenbank, Anmeldung, urspruengliche Anmeldung,
     * database_id, database_guid, create_date sowie effektive Rechte gegen das
     * minimale Leseprofil). Abweichende oder unbestimmte Ergebnisse schliessen die
     * Verbindung; der Aufrufer erhaelt eine SQLException mit SicherheitsAusnahme.
     */
    public GepruefteVerbindung oeffneGeprueft() throws SQLException {
        if (konfiguration.modus() != Betriebsmodus.NUR_LESEN) {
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
            EffektiveRechte rechte = EffektiveRechte.lese(echt);
            try {
                rechte.pruefeFuer(konfiguration.modus());
            } catch (SicherheitsAusnahme sa) {
                throw abgewiesen("RECHTE_ABGEWIESEN", sa);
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

    private SQLException abgewiesen(String ereignis, SicherheitsAusnahme sa) {
        log.schreibe(ereignis, sa.getMessage());
        return new SQLException(sa.getMessage(), "08004", sa);
    }
}
