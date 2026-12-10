package de.kluecki.db.config;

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

    // ORD-REST-05a: Backup-Pfad und Einstellungs-Setter entfernt (interne Backupfunktion entfernt,
    // Einstellungen nur noch ueber die externe Konfiguration).
}
