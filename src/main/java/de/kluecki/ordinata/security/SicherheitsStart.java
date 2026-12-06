package de.kluecki.ordinata.security;

import de.kluecki.db.core.AppInfo;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

/**
 * Gepruefter Start des Security Core (ORD-QUAL-02d V3, Abschnitt 7, Schritt 4):
 * Konfiguration -> Protokoll -> Pfade -> Zugangsdaten -> Verbindung ->
 * Zielidentifikation -> effektive Rechte -> Kontext. Jeder Fehler beendet den
 * Start; es gibt keinen Rueckfall.
 */
public final class SicherheitsStart {

    /** Frueherer Preferences-Knoten (de.kluecki.db.config.Config); wird nur noch gelesen. */
    static final String PREFERENCES_KNOTEN = "/de/kluecki/db/config";

    private SicherheitsStart() {
    }

    public static SicherheitsKontext starteStandard() {
        Path pfad = KonfigurationLader.ermittlePfad(
                System.getProperty(KonfigurationLader.SYSTEM_EIGENSCHAFT),
                System.getenv(KonfigurationLader.UMGEBUNGSVARIABLE));
        return starte(pfad, new WindowsAnmeldeinformationen(), VerbindungsFabrik.TREIBER, Clock.systemDefaultZone());
    }

    public static SicherheitsKontext starte(Path konfigurationsdatei, ZugangsdatenQuelle zugangsdatenQuelle,
                                            VerbindungsFabrik.Verbinder verbinder, Clock uhr) {
        SicherheitsKonfiguration k = KonfigurationLader.lade(konfigurationsdatei);
        Sicherheitsprotokoll protokoll = new Sicherheitsprotokoll(k.protokollWurzel(), uhr);
        List<String> warnungen = new ArrayList<>();
        if (!protokoll.istVerfuegbar()) {
            warnungen.add("Sicherheitsprotokoll nicht verfuegbar: " + protokoll.grundNichtVerfuegbar()
                    + ". Betrieb nur im Modus NUR LESEN.");
        }
        protokoll.schreibe("START", AppInfo.KURZINFO + ", Modus " + k.modus() + ", Konfiguration "
                + k.quelle() + ", SHA-256 " + k.pruefsummeSha256());

        Zugangsdaten zugang = null;
        try {
            PfadWaechter pfadWaechter = new PfadWaechter(k, protokoll);
            warnungen.addAll(pfadWaechter.pruefeWurzeln());
            warnungen.addAll(praeferenzAbweichungen(k));

            zugang = zugangsdatenQuelle.lese(k.zugangsdatenZiel());
            VerbindungsFabrik fabrik = new VerbindungsFabrik(k, zugang, verbinder, protokoll);

            DatenbankIdentitaet identitaet;
            // Identitaet und Rechte prueft die Fabrik bei jeder Verbindung (ORD-SEC-01a, B02).
            try {
                VerbindungsFabrik.GepruefteVerbindung geprueft = fabrik.oeffneGeprueft();
                try (Connection c = geprueft.verbindung()) {
                    identitaet = geprueft.identitaet();
                }
            } catch (SQLException e) {
                SicherheitsAusnahme sa = SicherheitsAusnahme.findeIn(e);
                if (sa != null) {
                    throw sa;
                }
                if (istAnmeldungAbgelehnt(e)) {
                    throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN,
                            "Der SQL Server hat die Anmeldung '" + k.anmeldung() + "' abgelehnt (Fehler 18456). "
                                    + "Haeufigste Ursache: Das Passwort im Eintrag '" + k.zugangsdatenZiel()
                                    + "' der Windows-Anmeldeinformationsverwaltung stimmt nicht mit dem SQL-Login "
                                    + "ueberein. Den genauen Grund nennt das Windows-Anwendungsprotokoll "
                                    + "(Quelle MSSQL$<Instanz>, Ereignis 18456).", e);
                }
                throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZIEL,
                        "Datenbankverbindung oder Zielpruefung fehlgeschlagen: " + e.getMessage(), e);
            }
            protokoll.schreibe("ZIEL_BESTAETIGT", identitaet.servername() + " / " + identitaet.datenbank()
                    + " / " + identitaet.anmeldung() + " / GUID " + identitaet.datenbankGuid());
            protokoll.schreibe("RECHTE_BESTAETIGT", "Leserecht vorhanden, keine effektiven Schreibrechte");
            for (String w : warnungen) {
                protokoll.schreibe("WARNUNG", w);
            }

            SicherheitsKontext kontext = new SicherheitsKontext(k, identitaet, protokoll,
                    new SchreibSperre(k.modus(), protokoll), pfadWaechter,
                    new NetzWaechter(k.netzErlaubt(), protokoll), fabrik, warnungen);
            SicherheitsKontext.setze(kontext);
            protokoll.schreibe("BEREIT", "Betriebsmodus " + k.modus().anzeige());
            return kontext;
        } catch (SicherheitsAusnahme e) {
            if (zugang != null) {
                zugang.loeschen();
            }
            protokoll.schreibe("START_ABGEBROCHEN", e.art() + ": " + e.getMessage());
            throw e;
        }
    }

    /** SQL-Server-Fehler 18456 (Login failed) irgendwo in der Kette. */
    static boolean istAnmeldungAbgelehnt(SQLException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException s && s.getErrorCode() == 18456) {
                return true;
            }
        }
        return false;
    }

    /** Vergleicht die frueheren Preferences-Werte nur lesend mit der Konfiguration. */
    static List<String> praeferenzAbweichungen(SicherheitsKonfiguration k) {
        List<String> abweichungen = new ArrayList<>();
        try {
            // nodeExists statt node(): node() wuerde einen fehlenden Knoten anlegen (Schreibzugriff).
            if (!Preferences.userRoot().nodeExists(PREFERENCES_KNOTEN)) {
                return abweichungen;
            }
            Preferences prefs = Preferences.userRoot().node(PREFERENCES_KNOTEN);
            String bilder = prefs.get("imageRootPath", null);
            if (bilder != null && !Path.of(bilder.trim()).normalize().equals(k.bilderWurzel())) {
                abweichungen.add("Frueher in den Einstellungen gespeicherte Bildwurzel (" + bilder
                        + ") weicht von pfad.bilder (" + k.bilderWurzel() + ") ab. Massgeblich ist die Konfiguration.");
            }
        } catch (BackingStoreException | RuntimeException e) {
            abweichungen.add("Fruehere Einstellungen nicht lesbar: " + e.getMessage());
        }
        return abweichungen;
    }
}
