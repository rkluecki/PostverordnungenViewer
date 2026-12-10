package de.kluecki.ordinata.security;

import de.kluecki.db.InhaltTabellenEintrag;
import de.kluecki.db.repository.InhaltseinheitRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-REST-03 (ORD-057): Aendern und Loeschen von Inhaltseinheiten ueber die stabile InhaltseinheitID mit
 * Pruefung von Hefteintrag und angezeigter laufender Nummer. Attrappen ohne Datenbank; kein Integrationsnachweis
 * gegen SQL Server.
 */
class InhaltseinheitIdentitaetTest {

    private static final int BAND = 7;
    private static final int HEFTEINTRAG = 4;
    private static final int ID = 11;
    private static final String IDENTITAET = "SELECT HeftEintragID, LfdNr FROM dbo.Inhaltseinheit WITH (UPDLOCK, HOLDLOCK)";
    private static final String NUMMER = "SELECT InhaltseinheitID FROM dbo.Inhaltseinheit WITH (UPDLOCK, HOLDLOCK)";

    @TempDir
    Path tmp;

    private SchreibFake schreibFake;

    @BeforeEach
    void zentraleSperreImTempDir() {
        Schreibjournal.zentraleWurzel = tmp.resolve("pd").resolve("Ordinata").resolve("Schreibsperre");
    }

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    private static FakeJdbc leseFake() {
        return FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
    }

    private void starteKorrektur(SchreibFake fake, FakeJdbc lesen, String einstiege) throws Exception {
        schreibFake = fake;
        Path dateiCfg = new TestKonfiguration(tmp).setze("ordinata.modus", "KORREKTUR")
                .setze("db.login.schreiben", SchreibbetriebTest.SCHREIBER)
                .setze("zugangsdaten.ziel.schreiben", SchreibbetriebTest.ZIEL_SCHREIBEN)
                .setze("freigabe.einstiege", einstiege)
                .setze("freigabe.bis", "2026-12-31").schreibeDatei();
        ZugangsdatenQuelle quelle = ziel -> ziel.equals(SchreibbetriebTest.ZIEL_SCHREIBEN)
                ? new Zugangsdaten(SchreibbetriebTest.SCHREIBER, "geheim-Schreiben".toCharArray())
                : new Zugangsdaten(TestKonfiguration.LOGIN, "geheim-Lesen".toCharArray());
        SicherheitsStart.starte(dateiCfg, quelle, (url, p) -> url.contains("-Schreiben")
                ? schreibFake.verbindung() : lesen.verbindung(), SchreibRestkorrekturTest.HEUTE);
    }

    private void starteKorrektur(SchreibFake fake, String einstiege) throws Exception {
        starteKorrektur(fake, leseFake(), einstiege);
    }

    private static Map<String, Object> zeile(Object... spaltenUndWerte) {
        Map<String, Object> z = new LinkedHashMap<>();
        for (int i = 0; i < spaltenUndWerte.length; i += 2) {
            z.put((String) spaltenUndWerte[i], spaltenUndWerte[i + 1]);
        }
        return z;
    }

    /** Bestand: Inhaltseinheit {@code ID} im Hefteintrag {@code heft} mit Nummer {@code nr}; weitere Regeln vorrangig. */
    private static SchreibFake bestand(int heft, Integer nr, Function<String, List<Map<String, Object>>> sonder) {
        SchreibFake f = SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0);
        f.antwortFunktion = sql -> {
            String s = sql.strip();
            List<Map<String, Object>> a = sonder.apply(s);
            if (a != null) {
                return a;
            }
            if (s.startsWith(IDENTITAET)) {
                return List.of(zeile("HeftEintragID", heft, "LfdNr", nr));
            }
            if (s.startsWith("SELECT QuelleID FROM dbo.Quelle")) {
                return List.of(Map.of("QuelleID", BAND));
            }
            if (s.startsWith("SELECT COUNT(*) FROM dbo.Quelle")) {
                return List.of(Map.of("n", 1));
            }
            if (s.startsWith("SELECT COUNT(*) FROM dbo.SeitenMapping")) {
                return List.of(Map.of("n", 0));
            }
            if (s.startsWith("SELECT BandID FROM dbo.HeftEintrag")) {
                return List.of(Map.of("BandID", BAND));
            }
            return null;
        };
        return f;
    }

    private static SchreibFake bestand(int heft, Integer nr) {
        return bestand(heft, nr, s -> null);
    }

    private static List<String> aenderungen(SchreibFake f, String praefix) {
        return f.ausfuehrungen.stream().filter(a -> a.startsWith(praefix)).toList();
    }

    private static void aendere(int id, int bisher, int neu) {
        new InhaltseinheitRepository().update(id, HEFTEINTRAG, bisher, neu, "Ue", 2, 5, null, null);
    }

    // ------------------------------------------------------------------ eindeutige Identifikation

    @Test
    void aendernTrifftGenauDieIdUndPrueftElternUndNummer() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 3);
        starteKorrektur(f, "INHALT_AENDERN");
        aendere(ID, 3, 3);
        List<String> u = aenderungen(f, "UPDATE Inhaltseinheit");
        assertEquals(1, u.size(), f.ausfuehrungen.toString());
        // Parameter in Bindungsreihenfolge: LfdNr, Ueberschrift, Typ, SeiteVon, Bemerkung(null fehlt), Band, ..., ID, Heft, alteNr, Band
        assertTrue(u.get(0).endsWith("" + ID + ", " + HEFTEINTRAG + ", " + BAND + ", 3]"), u.get(0));
        String sql = f.sqlTexte.stream().filter(s -> s.strip().startsWith("UPDATE Inhaltseinheit")).findFirst().orElseThrow();
        assertTrue(sql.contains("WHERE InhaltseinheitID = ? AND HeftEintragID = ? AND BandID = ? AND LfdNr = ?"), sql);
        assertTrue(f.ereignisse.contains("commit"));
    }

    @Test
    void loeschenTrifftGenauDieIdUndPrueftElternUndNummer() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 3);
        starteKorrektur(f, "INHALT_LOESCHEN");
        new InhaltseinheitRepository().delete(ID, HEFTEINTRAG, 3);
        assertEquals(List.of("DELETE FROM Inhaltseinheit [" + ID + ", " + HEFTEINTRAG + ", 3]"),
                aenderungen(f, "DELETE"));
        assertTrue(f.sqlTexte.stream().anyMatch(s -> s.strip().startsWith(IDENTITAET + " WHERE InhaltseinheitID = ?")));
        assertTrue(f.ereignisse.contains("commit"));
    }

    // ------------------------------------------------------------------ gleiche laufende Nummern

    @Test
    void gleicheNummerEinesAnderenDatensatzesWirdBeimAendernNichtGetroffen() throws Exception {
        // Ein zweiter Datensatz mit derselben Nr. 3 existiert; geaendert wird nur ueber ID 11.
        SchreibFake f = bestand(HEFTEINTRAG, 3, s -> s.startsWith(NUMMER)
                ? List.of(zeile("InhaltseinheitID", ID), zeile("InhaltseinheitID", 12)) : null);
        starteKorrektur(f, "INHALT_AENDERN,INHALT_LOESCHEN");
        aendere(ID, 3, 3);
        new InhaltseinheitRepository().delete(ID, HEFTEINTRAG, 3);
        assertTrue(aenderungen(f, "UPDATE Inhaltseinheit").get(0).endsWith(ID + ", " + HEFTEINTRAG + ", " + BAND + ", 3]"));
        assertTrue(aenderungen(f, "DELETE").get(0).contains("[" + ID + ", "));
        assertTrue(f.ausfuehrungen.stream().noneMatch(a -> a.contains("12")), f.ausfuehrungen.toString());
    }

    @Test
    void umnummerierungAufBelegteNummerWirdAbgewiesen() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 3, s -> s.startsWith(NUMMER) ? List.of(zeile("InhaltseinheitID", 12)) : null);
        starteKorrektur(f, "INHALT_AENDERN");
        var fehler = assertThrows(RuntimeException.class, () -> aendere(ID, 3, 5));
        assertTrue(fehler.getMessage().contains("bereits vergeben"), fehler::getMessage);
        assertTrue(aenderungen(f, "UPDATE").isEmpty());
        assertTrue(f.ereignisse.contains("rollback"));
    }

    @Test
    void umnummerierungAufFreieNummerSetztNeueUndPrueftAlteNummer() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 3);
        starteKorrektur(f, "INHALT_AENDERN");
        aendere(ID, 3, 5);
        String u = aenderungen(f, "UPDATE Inhaltseinheit").get(0);
        assertTrue(u.contains("[5, Ue,"), u);                                  // SET LfdNr = neu
        assertTrue(u.endsWith(ID + ", " + HEFTEINTRAG + ", " + BAND + ", 3]"), u); // WHERE LfdNr = bisher
        assertTrue(f.ereignisse.contains("commit"));
    }

    @Test
    void anlegenMitBelegterNummerWirdAbgewiesen() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 3, s -> s.startsWith(NUMMER) ? List.of(zeile("InhaltseinheitID", 12)) : null);
        starteKorrektur(f, "INHALT_ANLEGEN");
        var fehler = assertThrows(RuntimeException.class,
                () -> new InhaltseinheitRepository().insert(HEFTEINTRAG, 3, "Ue", 2, 5, null, null));
        assertTrue(fehler.getMessage().contains("bereits vergeben"), fehler::getMessage);
        assertTrue(aenderungen(f, "INSERT").isEmpty());
    }

    // ------------------------------------------------------------------ veraltete Anzeige / fehlende Datensaetze

    @Test
    void geaenderteNummerSeitDerAnzeigeWirdAbgewiesen() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 5);   // Datensatz traegt inzwischen Nr. 5, angezeigt war Nr. 3
        starteKorrektur(f, "INHALT_AENDERN,INHALT_LOESCHEN");
        var aendern = assertThrows(RuntimeException.class, () -> aendere(ID, 3, 3));
        assertTrue(aendern.getMessage().contains("veraltet"), aendern::getMessage);
        var loeschen = assertThrows(RuntimeException.class, () -> new InhaltseinheitRepository().delete(ID, HEFTEINTRAG, 3));
        assertTrue(loeschen.getMessage().contains("veraltet"), loeschen::getMessage);
        assertTrue(aenderungen(f, "UPDATE").isEmpty());
        assertTrue(aenderungen(f, "DELETE").isEmpty());
        assertFalse(f.ereignisse.contains("commit"));
    }

    @Test
    void fehlenderDatensatzWirdAbgewiesen() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 3, s -> s.startsWith(IDENTITAET) ? List.of() : null);
        starteKorrektur(f, "INHALT_AENDERN,INHALT_LOESCHEN");
        var aendern = assertThrows(RuntimeException.class, () -> aendere(ID, 3, 3));
        assertTrue(aendern.getMessage().contains("nicht (mehr) vorhanden"), aendern::getMessage);
        var loeschen = assertThrows(RuntimeException.class, () -> new InhaltseinheitRepository().delete(ID, HEFTEINTRAG, 3));
        assertTrue(loeschen.getMessage().contains("nicht (mehr) vorhanden"), loeschen::getMessage);
        assertTrue(aenderungen(f, "UPDATE").isEmpty());
        assertTrue(aenderungen(f, "DELETE").isEmpty());
    }

    @Test
    void fehlendeIdWirdVorJedemDatenbankzugriffAbgewiesen() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 3);
        starteKorrektur(f, "INHALT_AENDERN,INHALT_LOESCHEN");
        int vorher = f.sqlTexte.size();
        assertThrows(IllegalArgumentException.class, () -> aendere(0, 3, 3));
        assertThrows(IllegalArgumentException.class, () -> new InhaltseinheitRepository().delete(0, HEFTEINTRAG, 3));
        assertThrows(IllegalArgumentException.class, () -> new InhaltseinheitRepository().delete(ID, 0, 3));
        assertEquals(vorher, f.sqlTexte.size(), "keine Anweisung an die Schreibverbindung");
    }

    @Test
    void zeilenzahlAbweichungFuehrtWeiterhinZumRollback() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 3);
        f.aenderungen = sql -> sql.strip().startsWith("UPDATE Inhaltseinheit") ? 0 : 1;
        starteKorrektur(f, "INHALT_AENDERN");
        assertThrows(RuntimeException.class, () -> aendere(ID, 3, 3));
        assertTrue(f.ereignisse.contains("rollback"));
        assertFalse(f.ereignisse.contains("commit"));
    }

    // ------------------------------------------------------------------ widerspruechliche Elternbeziehung

    @Test
    void datensatzEinesAnderenHefteintragsWirdAbgewiesen() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG + 1, 3);
        starteKorrektur(f, "INHALT_AENDERN,INHALT_LOESCHEN");
        var aendern = assertThrows(RuntimeException.class, () -> aendere(ID, 3, 3));
        assertTrue(aendern.getMessage().contains("anderen Hefteintrag"), aendern::getMessage);
        var loeschen = assertThrows(RuntimeException.class, () -> new InhaltseinheitRepository().delete(ID, HEFTEINTRAG, 3));
        assertTrue(loeschen.getMessage().contains("anderen Hefteintrag"), loeschen::getMessage);
        assertTrue(aenderungen(f, "UPDATE").isEmpty());
        assertTrue(aenderungen(f, "DELETE").isEmpty());
    }

    @Test
    void sperrreihenfolgeBandVorHefteintragVorInhaltseinheit() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 3);
        starteKorrektur(f, "INHALT_AENDERN");
        aendere(ID, 3, 3);
        List<String> t = f.sqlTexte.stream().map(String::strip).toList();
        int band = indexVon(t, "SELECT QuelleID FROM dbo.Quelle WITH (UPDLOCK, HOLDLOCK)");
        int eltern = indexVon(t, "SELECT BandID FROM dbo.HeftEintrag WITH (UPDLOCK, HOLDLOCK)");
        int inhalt = indexVon(t, IDENTITAET);
        assertTrue(band >= 0 && band < eltern && eltern < inhalt, t.toString());
    }

    // ------------------------------------------------------------------ Schreibschutz bleibt wirksam

    @Test
    void schreibfreigabenBleibenWirksam() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 3);
        starteKorrektur(f, "INHALT_ANLEGEN");
        assertThrows(RuntimeException.class, () -> aendere(ID, 3, 3));
        assertThrows(RuntimeException.class, () -> new InhaltseinheitRepository().delete(ID, HEFTEINTRAG, 3));
        assertTrue(f.sqlTexte.stream().noneMatch(s -> s.contains("dbo.Inhaltseinheit") || s.contains("Inhaltseinheit\n")),
                f.sqlTexte.toString());
        assertTrue(f.ausfuehrungen.isEmpty());
    }

    // ------------------------------------------------------------------ Lesepfad liefert die ID

    @Test
    void lesepfadUebernimmtIdUndHefteintrag() throws Exception {
        FakeJdbc lesen = leseFake();
        lesen.mehrzeilig.put(LeseAbfrage.INHALTSEINHEIT_NACH_HEFTEINTRAG.sql(), List.of(
                zeile("InhaltseinheitID", 21, "LfdNr", 1, "Ueberschrift", "A", "SeiteVon", 5, "SeiteBis", null,
                        "InhaltstypID", 2, "Typ", "T", "Bemerkung", null, "Gebiet", "Baden", "BandJahr", 1838),
                zeile("InhaltseinheitID", 22, "LfdNr", 1, "Ueberschrift", "B", "SeiteVon", 6, "SeiteBis", 7,
                        "InhaltstypID", 2, "Typ", "T", "Bemerkung", null, "Gebiet", "Baden", "BandJahr", 1838)));
        starteKorrektur(SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0), lesen, "INHALT_AENDERN");
        List<InhaltTabellenEintrag> l = new InhaltseinheitRepository().findByHeftEintragId(HEFTEINTRAG);
        assertEquals(2, l.size());
        assertEquals(21, l.get(0).getInhaltseinheitId());
        assertEquals(22, l.get(1).getInhaltseinheitId());
        assertEquals("1", l.get(1).getNr(), "gleiche Nummer bleibt fuer die Anzeige erhalten");
        assertEquals(HEFTEINTRAG, l.get(1).getHeftEintragId());
        assertTrue(LeseAbfrage.INHALTSEINHEIT_NACH_HEFTEINTRAG.sql().contains("ORDER BY ie.LfdNr, ie.InhaltseinheitID"));
    }

    // ------------------------------------------------------------------ ORD-REST-03b: NULL und 0

    private static void aendereOhneNr(int neu) {
        new InhaltseinheitRepository().update(ID, HEFTEINTRAG, null, neu, "Ue", 2, 5, null, null);
    }

    private static String sqlMit(SchreibFake f, String praefix) {
        return f.sqlTexte.stream().map(String::strip).filter(s -> s.startsWith(praefix)).findFirst().orElseThrow();
    }

    @Test
    void lesepfadUnterscheidetSqlNullUndZahlNull() throws Exception {
        FakeJdbc lesen = leseFake();
        lesen.mehrzeilig.put(LeseAbfrage.INHALTSEINHEIT_NACH_HEFTEINTRAG.sql(), List.of(
                zeile("InhaltseinheitID", 21, "LfdNr", 0, "Ueberschrift", "A", "SeiteVon", 5, "SeiteBis", null,
                        "InhaltstypID", 2, "Typ", "T", "Bemerkung", null, "Gebiet", "Baden", "BandJahr", 1838),
                zeile("InhaltseinheitID", 22, "LfdNr", null, "Ueberschrift", "B", "SeiteVon", 6, "SeiteBis", 7,
                        "InhaltstypID", 2, "Typ", "T", "Bemerkung", null, "Gebiet", "Baden", "BandJahr", 1838)));
        starteKorrektur(SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0), lesen, "INHALT_AENDERN");
        List<InhaltTabellenEintrag> l = new InhaltseinheitRepository().findByHeftEintragId(HEFTEINTRAG);
        assertEquals("0", l.get(0).getNr());
        assertEquals(0, l.get(0).getLfdNrWert());
        assertEquals("0", l.get(0).getNrAnzeige());
        assertEquals(null, l.get(1).getNr(), "SQL NULL wird nicht zu 0");
        assertEquals(null, l.get(1).getLfdNrWert());
        assertEquals("–", l.get(1).getNrAnzeige());
    }

    @Test
    void eintragOhneNummerErhaeltBeimAendernEineFreieNummer() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, null);
        starteKorrektur(f, "INHALT_AENDERN");
        aendereOhneNr(4);
        String sql = sqlMit(f, "UPDATE Inhaltseinheit");
        assertTrue(sql.contains("AND BandID = ? AND LfdNr IS NULL"), sql);
        assertTrue(f.sqlTexte.stream().anyMatch(s -> s.strip().startsWith(NUMMER)), "Nummer wird auf Belegung geprueft");
        String u = aenderungen(f, "UPDATE Inhaltseinheit").get(0);
        assertTrue(u.startsWith("UPDATE Inhaltseinheit [4, Ue,"), u);
        assertTrue(u.endsWith(ID + ", " + HEFTEINTRAG + ", " + BAND + "]"), u);
        assertTrue(f.ereignisse.contains("commit"));
    }

    @Test
    void eintragOhneNummerAufBelegteNummerWirdAbgewiesen() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, null, s -> s.startsWith(NUMMER) ? List.of(zeile("InhaltseinheitID", 12)) : null);
        starteKorrektur(f, "INHALT_AENDERN");
        var fehler = assertThrows(RuntimeException.class, () -> aendereOhneNr(4));
        assertTrue(fehler.getMessage().contains("bereits vergeben"), fehler::getMessage);
        assertTrue(aenderungen(f, "UPDATE").isEmpty());
    }

    @Test
    void eintragOhneNummerWirdUeberIsNullGeloescht() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, null);
        starteKorrektur(f, "INHALT_LOESCHEN");
        new InhaltseinheitRepository().delete(ID, HEFTEINTRAG, null);
        assertTrue(sqlMit(f, "DELETE FROM Inhaltseinheit").endsWith("AND LfdNr IS NULL"));
        assertEquals(List.of("DELETE FROM Inhaltseinheit [" + ID + ", " + HEFTEINTRAG + "]"), aenderungen(f, "DELETE"));
        assertTrue(f.ereignisse.contains("commit"));
    }

    @Test
    void sqlNullUndZahlNullWerdenNichtVerwechselt() throws Exception {
        // angezeigt "ohne Nr.", in der Datenbank 0
        SchreibFake f = bestand(HEFTEINTRAG, 0);
        starteKorrektur(f, "INHALT_AENDERN,INHALT_LOESCHEN");
        var a = assertThrows(RuntimeException.class, () -> aendereOhneNr(4));
        assertTrue(a.getMessage().contains("die Nr. 0 statt ohne Nr."), a::getMessage);
        assertThrows(RuntimeException.class, () -> new InhaltseinheitRepository().delete(ID, HEFTEINTRAG, null));
        assertTrue(f.ausfuehrungen.isEmpty());

        // angezeigt 0, in der Datenbank NULL
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        SchreibFake g = bestand(HEFTEINTRAG, null);
        starteKorrektur(g, "INHALT_AENDERN,INHALT_LOESCHEN");
        var b = assertThrows(RuntimeException.class, () -> aendere(ID, 0, 0));
        assertTrue(b.getMessage().contains("keine Nr. statt 0"), b::getMessage);
        assertThrows(RuntimeException.class, () -> new InhaltseinheitRepository().delete(ID, HEFTEINTRAG, 0));
        assertTrue(g.ausfuehrungen.isEmpty());
    }

    @Test
    void zahlNullIstEineGueltigeNummer() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, 0);
        starteKorrektur(f, "INHALT_AENDERN");
        aendere(ID, 0, 0);
        assertTrue(sqlMit(f, "UPDATE Inhaltseinheit").contains("AND BandID = ? AND LfdNr = ?"));
        assertTrue(aenderungen(f, "UPDATE Inhaltseinheit").get(0).endsWith(BAND + ", 0]"));
        assertTrue(f.sqlTexte.stream().noneMatch(s -> s.strip().startsWith(NUMMER)), "Nummer unveraendert, keine Belegungspruefung");
    }

    @Test
    void veralteteAuswahlMitNummerGegenNullImBestandWirdAbgewiesen() throws Exception {
        SchreibFake f = bestand(HEFTEINTRAG, null);
        starteKorrektur(f, "INHALT_AENDERN,INHALT_LOESCHEN");
        var a = assertThrows(RuntimeException.class, () -> aendere(ID, 3, 3));
        assertTrue(a.getMessage().contains("veraltet"), a::getMessage);
        assertThrows(RuntimeException.class, () -> new InhaltseinheitRepository().delete(ID, HEFTEINTRAG, 3));
        assertTrue(f.ausfuehrungen.isEmpty());
        assertFalse(f.ereignisse.contains("commit"));
    }

    private static int indexVon(List<String> texte, String praefix) {
        for (int i = 0; i < texte.size(); i++) {
            if (texte.get(i).startsWith(praefix)) {
                return i;
            }
        }
        return -1;
    }
}
