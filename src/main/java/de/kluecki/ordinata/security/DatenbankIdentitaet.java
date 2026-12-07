package de.kluecki.ordinata.security;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * Tatsaechlich festgestellte Identitaet des Datenbankziels und ihre Pruefung
 * gegen die externe Konfiguration (ORD-ENT-012). Fehlende oder abweichende
 * Merkmale fuehren zum Abbruch; es gibt keine schwaechere Ersatzpruefung.
 */
public record DatenbankIdentitaet(
        String servername,
        String datenbank,
        String anmeldung,
        String ursprungsAnmeldung,
        Integer datenbankId,
        String datenbankGuid,
        LocalDateTime erstelltAm
) {

    static final String ABFRAGE = """
            SELECT @@SERVERNAME AS Servername,
                   DB_NAME() AS Datenbank,
                   SUSER_SNAME() AS Anmeldung,
                   ORIGINAL_LOGIN() AS UrsprungsAnmeldung,
                   d.database_id AS DatenbankId,
                   CONVERT(varchar(36), rs.database_guid) AS DatenbankGuid,
                   d.create_date AS ErstelltAm
            FROM sys.databases AS d
            LEFT JOIN sys.database_recovery_status AS rs ON rs.database_id = d.database_id
            WHERE d.database_id = DB_ID()
            """;

    /** ORD-SEC-01a.4: Zeitlimit der Identitaetsabfrage in Sekunden (Abfrage ist trivial; Ueberschreitung = Abweisung). */
    static final int ZEITLIMIT_SEKUNDEN = 5;

    private static PreparedStatement vorbereitet(Connection verbindung) throws SQLException {
        PreparedStatement ps = verbindung.prepareStatement(ABFRAGE);
        try {
            ps.setQueryTimeout(ZEITLIMIT_SEKUNDEN);
            return ps;
        } catch (SQLException | RuntimeException e) {
            try {
                ps.close();
            } catch (SQLException | RuntimeException schliessfehler) {
                e.addSuppressed(schliessfehler);
            }
            throw e;
        }
    }

    public static DatenbankIdentitaet lese(Connection verbindung) throws SQLException {
        try (PreparedStatement ps = vorbereitet(verbindung);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                return new DatenbankIdentitaet(null, null, null, null, null, null, null);
            }
            Timestamp ts = rs.getTimestamp("ErstelltAm");
            // getObject statt getInt/wasNull: wasNull bezoege sich sonst auf die zuletzt gelesene Spalte
            Object id = rs.getObject("DatenbankId");
            return new DatenbankIdentitaet(
                    rs.getString("Servername"),
                    rs.getString("Datenbank"),
                    rs.getString("Anmeldung"),
                    rs.getString("UrsprungsAnmeldung"),
                    id instanceof Number zahl ? zahl.intValue() : null,
                    rs.getString("DatenbankGuid"),
                    ts == null ? null : ts.toLocalDateTime());
        }
    }

    /** Prueft alle Merkmale; wirft beim ersten Fehler eine SicherheitsAusnahme (Art ZIEL). */
    public void pruefeGegen(SicherheitsKonfiguration k) {
        pruefeGegen(k, k.anmeldung());
    }

    /** ORD-SEC-02b: wie {@link #pruefeGegen(SicherheitsKonfiguration)}, mit ausdruecklich erwarteter Anmeldung. */
    public void pruefeGegen(SicherheitsKonfiguration k, String erwarteteAnmeldung) {
        pflichtGleich("Servername", k.erwarteterServername(), servername, true);
        pflichtGleich("Datenbank", k.datenbankName(), datenbank, true);
        pflichtGleich("Anmeldung", erwarteteAnmeldung, anmeldung, true);
        // ORD-SEC-01a B02: kein Identitaetswechsel (EXECUTE AS) innerhalb der Sitzung
        pflichtGleich("Urspruengliche Anmeldung", erwarteteAnmeldung, ursprungsAnmeldung, true);
        if (datenbankId == null) {
            throw ziel("Die database_id des Ziels ist nicht ermittelbar.");
        }
        if (datenbankGuid == null || datenbankGuid.isBlank()) {
            throw ziel("Die database_guid des Ziels ist nicht ermittelbar. Ohne GUID ist kein Betrieb zulaessig.");
        }
        pflichtGleich("database_guid", k.datenbankGuid(), datenbankGuid.trim(), true);
        if (erstelltAm == null) {
            throw ziel("Das Erstellungsdatum (create_date) des Ziels ist nicht ermittelbar.");
        }
        if (!k.datenbankErstelltAm().equals(erstelltAm)) {
            throw ziel("create_date weicht ab: erwartet " + k.datenbankErstelltAm() + ", gefunden " + erstelltAm
                    + ". Moegliche Ursache: Wiederherstellung. Neue Identitaet nur bewusst in der Konfiguration bestaetigen.");
        }
    }

    private static void pflichtGleich(String merkmal, String erwartet, String gefunden, boolean ohneGrossKlein) {
        if (gefunden == null) {
            throw ziel(merkmal + " des Ziels ist nicht ermittelbar.");
        }
        boolean gleich = ohneGrossKlein
                ? erwartet.toUpperCase(Locale.ROOT).equals(gefunden.toUpperCase(Locale.ROOT))
                : erwartet.equals(gefunden);
        if (!gleich) {
            throw ziel(merkmal + " weicht ab: erwartet '" + erwartet + "', gefunden '" + gefunden + "'.");
        }
    }

    private static SicherheitsAusnahme ziel(String meldung) {
        return new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZIEL, "Zielpruefung fehlgeschlagen: " + meldung);
    }
}
