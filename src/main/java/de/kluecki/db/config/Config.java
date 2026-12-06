package de.kluecki.db.config;

import de.kluecki.ordinata.security.SicherheitsAusnahme;
import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibschutz;
import de.kluecki.ordinata.security.SicherheitsKontext;

/**
 * Pfadkonfiguration der Anwendung.
 *
 * <p>Seit ORD-SEC-01 stammen alle Pfade ausschliesslich aus der externen,
 * geprueften Sicherheitskonfiguration. Es gibt keine fest hinterlegten
 * Standardpfade und keinen Rueckfall auf Java Preferences mehr; fruehere
 * Preferences-Werte werden beim Start nur noch lesend verglichen.</p>
 */
public class Config {

    private Config() {
    }

    public static String getImageRootPath() {
        return SicherheitsKontext.aktuell().konfiguration().bilderWurzel().toString();
    }

    public static String getOcrPath() {
        return SicherheitsKontext.aktuell().konfiguration().ocrWurzel().toString();
    }

    public static String getExportPath() {
        return SicherheitsKontext.aktuell().konfiguration().exportWurzel().toString();
    }

    /**
     * Das App-Backup ist waehrend der Entwicklungsphase deaktiviert (ORD-QUAL-02d V3,
     * Entscheidung 5). Es gibt daher keinen konfigurierten Backup-Pfad.
     */
    public static String getBackupPath() {
        Schreibschutz.pruefe(Schreibeinstieg.DATENBANK_SICHERUNG);
        throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.KONFIGURATION, "Kein Backup-Pfad konfiguriert.");
    }

    /** Einstellungen werden ueber die externe Konfiguration verwaltet, nicht mehr in der Anwendung. */
    public static void setImageRootPath(String path) {
        Schreibschutz.pruefe(Schreibeinstieg.EINSTELLUNGEN_SPEICHERN);
    }

    /** Einstellungen werden ueber die externe Konfiguration verwaltet, nicht mehr in der Anwendung. */
    public static void setBackupPath(String path) {
        Schreibschutz.pruefe(Schreibeinstieg.EINSTELLUNGEN_SPEICHERN);
    }
}
