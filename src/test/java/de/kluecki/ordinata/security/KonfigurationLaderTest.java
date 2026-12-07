package de.kluecki.ordinata.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** S01, S02: Konfiguration ohne Standardwerte und ohne unzulaessige Parameter. */
class KonfigurationLaderTest {

    @TempDir
    Path tmp;

    @Test
    void gueltigeKonfigurationWirdVollstaendigGeladen() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        assertEquals(Betriebsmodus.NUR_LESEN, k.modus());
        assertEquals("TESTRECHNER\\SQLEXPRESS", k.erwarteterServername());
        assertEquals(TestKonfiguration.GUID, k.datenbankGuid());
        assertEquals(TestKonfiguration.ERSTELLT, k.datenbankErstelltAm());
        assertFalse(k.netzErlaubt());
        assertTrue(k.bilderWurzel().isAbsolute());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ordinata.modus", "db.host", "db.port", "db.servername", "db.name", "db.login",
            "db.guid", "db.erstelltAm", "db.verschluesselung", "db.serverzertifikatVertrauen",
            "zugangsdaten.quelle", "zugangsdaten.ziel", "pfad.bilder", "pfad.ocr", "pfad.export",
            "pfad.protokoll", "netz.erlaubt"})
    void jederFehlendePflichtwertFuehrtZumAbbruch(String schluessel) throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp).setze(schluessel, null);
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, t::lade);
        assertEquals(SicherheitsAusnahme.Art.KONFIGURATION, e.art());
    }

    @Test
    void unbekannterSchluesselWirdAbgewiesen() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp).setze("db.failoverPartner", "anderer");
        assertThrows(SicherheitsAusnahme.class, t::lade);
    }

    @ParameterizedTest
    @ValueSource(strings = {"db.integratedSecurity", "integratedSecurity", "db.authenticationScheme"})
    void windowsAuthentifizierungIstUnzulaessig(String schluessel) throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp).setze(schluessel, "true");
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, t::lade);
        assertTrue(e.getMessage().contains("Windows-Authentifizierung"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"db.password", "db.passwort", "kennwort"})
    void zugangsdatenInDerDateiSindUnzulaessig(String schluessel) throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp).setze(schluessel, "x");
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, t::lade);
        assertTrue(e.getMessage().contains("Zugangsdaten"));
    }

    @ParameterizedTest
    // ORD-SEC-02b: KORREKTUR und REGELBETRIEB sind aktivierbar, aber nur mit Schreibanmeldung (ohne -> Abbruch);
    // positive Faelle in SchreibbetriebTest.
    @ValueSource(strings = {"KORREKTUR", "TEMPTEST", "REGELBETRIEB", "nur_lesen", "UNBEKANNT"})
    void ohneSchreibkonfigurationNurNurLesenAktivierbar(String modus) throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp).setze("ordinata.modus", modus);
        assertThrows(SicherheitsAusnahme.class, t::lade);
    }

    @Test
    void netzzugriffImModusNurLesenUnzulaessig() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp).setze("netz.erlaubt", "true");
        assertThrows(SicherheitsAusnahme.class, t::lade);
    }

    @ParameterizedTest
    @ValueSource(strings = {"relativ/bilder", "//server/freigabe/bilder", "\\\\\\\\server\\\\freigabe"})
    void relativeUndUncPfadeSindUnzulaessig(String pfad) throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp).setze("pfad.bilder", pfad);
        assertThrows(SicherheitsAusnahme.class, t::lade);
    }

    @ParameterizedTest
    @ValueSource(strings = {"localhost;integratedSecurity=true", "host name", "a{b}"})
    void hostMitSteuerzeichenWirdAbgewiesen(String host) throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp).setze("db.host", host);
        assertThrows(SicherheitsAusnahme.class, t::lade);
    }

    @ParameterizedTest
    @ValueSource(strings = {"QuellenDB;user=sa", "Quellen DB", "x'--"})
    void datenbanknameMitSteuerzeichenWirdAbgewiesen(String name) throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp).setze("db.name", name);
        assertThrows(SicherheitsAusnahme.class, t::lade);
    }

    @Test
    void ungueltigeGuidWirdAbgewiesen() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp).setze("db.guid", "keine-guid");
        assertThrows(SicherheitsAusnahme.class, t::lade);
    }

    @Test
    void ohneSystemeigenschaftUndUmgebungsvariableKeinStart() {
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class,
                () -> KonfigurationLader.ermittlePfad(null, null));
        assertEquals(SicherheitsAusnahme.Art.KONFIGURATION, e.art());
        assertThrows(SicherheitsAusnahme.class, () -> KonfigurationLader.ermittlePfad(" ", ""));
    }

    @Test
    void relativerKonfigurationspfadWirdAbgewiesen() {
        assertThrows(SicherheitsAusnahme.class, () -> KonfigurationLader.ermittlePfad("ordinata.properties", null));
    }

    @Test
    void fehlendeDateiFuehrtZumAbbruch() {
        assertThrows(SicherheitsAusnahme.class, () -> KonfigurationLader.lade(tmp.resolve("fehlt.properties")));
    }

    @Test
    void dateiWirdMitPruefsummeGeladen() throws Exception {
        Path datei = new TestKonfiguration(tmp).schreibeDatei();
        SicherheitsKonfiguration k = KonfigurationLader.lade(datei);
        assertEquals(64, k.pruefsummeSha256().length());
        assertEquals(datei, k.quelle());
    }
}
