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
        protokoll.schreibe("START", AppInfo.KURZINFO + ", konfigurierter Modus " + k.modus() + ", Konfiguration "
                + k.quelle() + ", SHA-256 " + k.pruefsummeSha256());

        Zugangsdaten zugang = null;
        Zugangsdaten schreibZugang = null;
        Schreibjournal journal = null;
        try {
            PfadWaechter pfadWaechter = new PfadWaechter(k, protokoll);
            warnungen.addAll(pfadWaechter.pruefeWurzeln());
            warnungen.addAll(praeferenzAbweichungen(k));

            zugang = zugangsdatenQuelle.lese(k.zugangsdatenZiel());
            // ORD-SEC-02b: Schreibjournal (in allen Modi gelesen, damit offene Vorgaenge sichtbar sind).
            // ORD-SEC-02b.1 (K2): schreibende Modi setzen vor dem Lesen die exklusive Instanzsperre.
            journal = k.modus().istSchreibend()
                    ? Schreibjournal.oeffneExklusiv(k.protokollWurzel(), uhr, k.datenbankGuid())
                    : new Schreibjournal(k.protokollWurzel(), uhr);
            String startSperrgrund = null;
            if (k.modus().istSchreibend()) {
                if (!protokoll.istVerfuegbar()) {
                    startSperrgrund = "Sicherheitsprotokoll nicht verfuegbar (" + protokoll.grundNichtVerfuegbar() + ").";
                }
                try {
                    schreibZugang = zugangsdatenQuelle.lese(k.zugangsdatenZielSchreiben());
                } catch (SicherheitsAusnahme e) {
                    startSperrgrund = "Schreib-Zugangsdaten nicht lesbar: " + e.getMessage();
                }
            }
            if (k.modus().istSchreibend() ? journal.istGesperrt() : !journal.sperrendeVorgaenge().isEmpty()) {
                warnungen.add(journal.sperrgrund());
            }
            VerbindungsFabrik fabrik = new VerbindungsFabrik(k, zugang, schreibZugang, verbinder, protokoll);

            DatenbankIdentitaet identitaet;
            boolean stabilesSeitenschema;
            // Identitaet und Rechte prueft die Fabrik bei jeder Verbindung (ORD-SEC-01a, B02).
            try {
                VerbindungsFabrik.GepruefteVerbindung geprueft = fabrik.oeffneGeprueft();
                try (Connection c = geprueft.verbindung()) {
                    identitaet = geprueft.identitaet();
                    stabilesSeitenschema = pruefeSeitenschema(c);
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
            protokoll.schreibe("RECHTE_BESTAETIGT", "Leseanmeldung: Leserecht vorhanden, keine effektiven Schreibrechte");
            if (!stabilesSeitenschema) {
                startSperrgrund = "Das Datenbankschema passt nicht zu dieser Programmversion (stabile Seitenidentitaet, "
                        + "Abschnitte). Ordinata arbeitet lesend.";
            }
            if (k.modus().istSchreibend() && startSperrgrund == null) {
                // Rechtepruefung der Schreibanmeldung beim Programmstart (Identitaet + Schreibprofil)
                try (Connection c = fabrik.oeffneSchreibend()) {
                    protokoll.schreibe("ZIEL_BESTAETIGT_SCHREIBEN", k.anmeldungSchreiben());
                } catch (SQLException | RuntimeException e) {
                    startSperrgrund = "Schreibanmeldung abgewiesen: " + e.getMessage();
                }
            }
            if (startSperrgrund != null) {
                warnungen.add(startSperrgrund + " Alle Schreibeinstiege bleiben gesperrt.");
            }
            if (k.modus().istSchreibend()) {
                protokoll.schreibe("FREIGABE", "Einstiege " + k.freigabeEinstiege() + ", gueltig bis "
                        + (k.freigabeBis() == null ? "unbefristet" : k.freigabeBis())
                        + (startSperrgrund == null ? "" : " - nicht wirksam, Schreibeinstiege gesperrt"));
            }
            for (String w : warnungen) {
                protokoll.schreibe("WARNUNG", w);
            }

            SicherheitsKontext kontext = new SicherheitsKontext(k, identitaet, protokoll,
                    new SchreibSperre(stabilesSeitenschema ? k.modus() : Betriebsmodus.NUR_LESEN,
                            protokoll, k.freigabeEinstiege(), k.freigabeBis(), uhr, journal,
                            startSperrgrund), pfadWaechter,
                    new NetzWaechter(k.netzErlaubt(), protokoll), fabrik, warnungen, journal, stabilesSeitenschema);
            SicherheitsKontext.setze(kontext);
            // ORD-040.1a (R1): wirksamer, nicht konfigurierter Modus
            protokoll.schreibe("BEREIT", "Betriebsmodus " + kontext.modus().anzeige()
                    + (kontext.modus() == k.modus() ? "" : " (konfiguriert: " + k.modus().anzeige() + ")")
                    + (k.modus().istSchreibend() && (startSperrgrund != null || journal.istGesperrt())
                    ? ", alle Schreibeinstiege gesperrt" : ""));
            return kontext;
        } catch (SicherheitsAusnahme e) {
            if (zugang != null) {
                zugang.loeschen();
            }
            if (schreibZugang != null) {
                schreibZugang.loeschen();
            }
            if (journal != null) {
                journal.freigeben();
            }
            protokoll.schreibe("START_ABGEBROCHEN", e.art() + ": " + e.getMessage());
            throw e;
        }
    }

    private static boolean pruefeSeitenschema(Connection c) {
        return schemaVorhanden(c, LeseAbfrage.STABILE_SEITENIDENTITAET_SCHEMA.sql())
                && schemaVorhanden(c, LeseAbfrage.ABSCHNITT_SCHEMA.sql());
    }

    /** Jeder Fehler (z. B. fehlende Spalte, unpassender Indexfilter) verweigert die Schreibfreigabe. */
    private static boolean schemaVorhanden(Connection c, String sql) {
        try (var ps = c.prepareStatement(sql); var rs = ps.executeQuery()) {
            return rs.next() && rs.getInt("SchemaVorhanden") == 1;
        } catch (SQLException e) {
            return false;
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
