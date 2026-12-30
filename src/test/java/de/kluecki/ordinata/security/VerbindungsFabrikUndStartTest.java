package de.kluecki.ordinata.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** S02, S03, S04, S06, S17, S23, S24: Verbindungsfabrik und gepruefter Start mit Attrappen. */
class VerbindungsFabrikUndStartTest {

    @TempDir
    Path tmp;

    @AfterEach
    void kontextZuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    private FakeJdbc korrektesZiel() {
        return FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB, TestKonfiguration.LOGIN,
                TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
    }

    @Test
    void urlEnthaeltWederPasswortNochWindowsAuthentifizierung() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        String url = VerbindungsFabrik.baueUrl(k);
        assertTrue(url.startsWith("jdbc:sqlserver://localhost:1433;databaseName=TestDB;"));
        assertTrue(url.contains("applicationIntent=ReadOnly"));
        assertFalse(url.toLowerCase().contains("password"));
        assertFalse(url.toLowerCase().contains("integratedsecurity"));
    }

    /**
     * B02: Transparente Wiederverbindung (Connection Resiliency) ist aus. mssql-jdbc 12.8.1 hat
     * connectRetryCount=1 als Standard; nur 0 verhindert eine neue physische Sitzung ohne Pruefung.
     * Der Wert kommt nicht aus der Konfiguration und kann daher nicht ueberschrieben werden.
     */
    @Test
    void transparenteWiederverbindungIstAbgeschaltet() throws Exception {
        String url = VerbindungsFabrik.baueUrl(new TestKonfiguration(tmp).lade());
        assertTrue(url.contains(";connectRetryCount=0;"), url);
        assertTrue(url.contains(";cancelQueryTimeout=10;"), "ORD-SEC-01a.4: Abbruchsicherung: " + url);
        assertEquals(1, url.split("(?i)connectRetryCount=", -1).length - 1, "genau eine Angabe: " + url);
        assertFalse(url.toLowerCase().contains("connectretryinterval"), url);
    }

    /** B02: Ein Fehler beim Schliessen einer abgewiesenen Verbindung geht nicht verloren. */
    @Test
    void schliessfehlerBeiAbgewiesenerVerbindungBleibtErhalten() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        FakeJdbc ziel = korrektesZiel();
        ziel.antworten.get(DatenbankIdentitaet.ABFRAGE).put("DatenbankGuid", "AAAAAAAA-2222-3333-4444-555555555555");
        ziel.schliessFehler = new SQLException("Socket bereits getrennt");
        Sicherheitsprotokoll log = new Sicherheitsprotokoll(tmp, Clock.systemDefaultZone());
        VerbindungsFabrik f = new VerbindungsFabrik(k, new Zugangsdaten(TestKonfiguration.LOGIN, "pw".toCharArray()),
                (url, p) -> ziel.verbindung(), log);
        SQLException e = assertThrows(SQLException.class, f::oeffne);
        assertEquals(SicherheitsAusnahme.Art.ZIEL, SicherheitsAusnahme.findeIn(e).art(), "Ursache bleibt massgeblich");
        assertEquals(1, e.getSuppressed().length);
        assertSame(ziel.schliessFehler, e.getSuppressed()[0]);
        String protokoll = Files.readString(log.aktuelleDatei(), StandardCharsets.UTF_8);
        assertTrue(protokoll.contains("| VERBINDUNG_SCHLIESSEN_FEHLGESCHLAGEN |"));
    }

    @Test
    void passwortNurInDenVerbindungseigenschaften() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        List<Properties> gesehen = new ArrayList<>();
        FakeJdbc ziel = korrektesZiel();
        VerbindungsFabrik f = new VerbindungsFabrik(k, new Zugangsdaten(TestKonfiguration.LOGIN, "pw".toCharArray()),
                (url, p) -> {
                    Properties kopie = new Properties();
                    kopie.putAll(p);
                    gesehen.add(kopie);
                    assertFalse(url.contains("pw"));
                    return ziel.verbindung();
                }, new Sicherheitsprotokoll(tmp, Clock.systemDefaultZone()));
        try (Connection c = f.oeffne()) {
            assertThrows(SQLException.class, () -> c.prepareStatement("DELETE FROM t"));
        }
        assertEquals("pw", gesehen.get(0).getProperty("password"));
        assertEquals(TestKonfiguration.LOGIN, gesehen.get(0).getProperty("user"));
        assertEquals(Boolean.TRUE, ziel.nurLesen);
    }

    /**
     * Nachweis zum Protokollbefund SCHREIBSPERRE_JDBC: Die Anweisung wird im
     * vollstaendigen Pfad VerbindungsFabrik.oeffne -> SchreibgeschuetzteVerbindung
     * abgewiesen und protokolliert, bevor die (hier attrappierte) Treiberverbindung
     * sie erhaelt. Ausschliesslich mit Attrappe, nie gegen die produktive Verbindung.
     */
    @Test
    void protokollierteSchreibsperreErreichtDenTreiberNicht() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        FakeJdbc treiber = korrektesZiel();
        Sicherheitsprotokoll log = new Sicherheitsprotokoll(tmp, Clock.systemDefaultZone());
        VerbindungsFabrik f = new VerbindungsFabrik(k, new Zugangsdaten(TestKonfiguration.LOGIN, "pw".toCharArray()),
                (url, p) -> treiber.verbindung(), log);
        try (Connection c = f.oeffne()) {
            int aufrufeVorher = treiber.aufrufe.size();
            SQLException e = assertThrows(SQLException.class,
                    () -> c.prepareStatement("UPDATE dbo.Heft SET Ort = Ort WHERE 1 = 0"));
            assertEquals(SicherheitsAusnahme.Art.SCHREIBSPERRE, SicherheitsAusnahme.findeIn(e).art());
            assertEquals(aufrufeVorher, treiber.aufrufe.size(),
                    "Nach der Abweisung darf kein Aufruf die Treiberverbindung erreichen");
            assertFalse(treiber.aufrufe.stream().anyMatch(a -> a.contains("UPDATE")));
        }
        String protokoll = Files.readString(log.aktuelleDatei(), StandardCharsets.UTF_8);
        assertTrue(protokoll.contains("| SCHREIBSPERRE_JDBC |"));
        assertTrue(protokoll.contains("UPDATE dbo.Heft SET Ort = Ort WHERE 1 = 0"));
    }

    @Test
    void falschesZielJeVerbindungWirdGeschlossenUndAbgewiesen() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        FakeJdbc falsch = korrektesZiel();
        falsch.antworten.get(DatenbankIdentitaet.ABFRAGE).put("Datenbank", "QuellenDB");
        VerbindungsFabrik f = new VerbindungsFabrik(k, new Zugangsdaten(TestKonfiguration.LOGIN, "pw".toCharArray()),
                (url, p) -> falsch.verbindung(), new Sicherheitsprotokoll(tmp, Clock.systemDefaultZone()));
        SQLException e = assertThrows(SQLException.class, f::oeffne);
        assertEquals(SicherheitsAusnahme.Art.ZIEL, SicherheitsAusnahme.findeIn(e).art());
        assertTrue(falsch.geschlossen);
    }

    private SicherheitsKontext gestartet(FakeJdbc ziel) throws Exception {
        Path datei = new TestKonfiguration(tmp).schreibeDatei();
        return SicherheitsStart.starte(datei, TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN),
                (url, p) -> ziel.verbindung(), Clock.systemDefaultZone());
    }

    @Test
    void altesSeitenschemaErhaeltGeschuetztenLesebetrieb() throws Exception {
        FakeJdbc ziel = korrektesZiel();
        ziel.antwort(LeseAbfrage.STABILE_SEITENIDENTITAET_SCHEMA.sql(), Map.of("SchemaVorhanden", 0));
        SicherheitsKontext kontext = gestartet(ziel);
        assertFalse(kontext.hatStabilesSeitenschema());
        assertEquals(Betriebsmodus.NUR_LESEN, kontext.modus());
        try (Connection c = kontext.verbindungsFabrik().oeffne()) {
            assertTrue(c.toString().startsWith("Schreibgeschuetzt"));
        }
    }

    /** ORD-040.1a (R1/R2): fehlerhafte Schutzobjekte verweigern das Schreiben; das Protokoll nennt den wirksamen Modus. */
    @Test
    void fehlerhafteAbschnittsstrukturSperrtUndProtokolliertWirksamenModus() throws Exception {
        for (Integer antwort : new Integer[]{1, 0, null}) {   // null = Abfrage liefert keine Zeile
            SicherheitsKontext.zuruecksetzenNurFuerTests();
            Schreibjournal.zentraleWurzel = tmp.resolve("pd" + antwort);
            Path ordner = java.nio.file.Files.createDirectories(tmp.resolve("lauf" + antwort));
            Path datei = new TestKonfiguration(ordner).setze("ordinata.modus", "REGELBETRIEB")
                    .setze("db.login.schreiben", SchreibbetriebTest.SCHREIBER)
                    .setze("zugangsdaten.ziel.schreiben", SchreibbetriebTest.ZIEL_SCHREIBEN).schreibeDatei();
            FakeJdbc ziel = korrektesZiel();
            if (antwort == null) {
                ziel.antworten.remove(LeseAbfrage.ABSCHNITT_SCHEMA.sql());
            } else {
                ziel.antwort(LeseAbfrage.ABSCHNITT_SCHEMA.sql(), Map.of("SchemaVorhanden", antwort));
            }
            SicherheitsKontext k = SicherheitsStart.starte(datei, z -> z.equals(SchreibbetriebTest.ZIEL_SCHREIBEN)
                            ? new Zugangsdaten(SchreibbetriebTest.SCHREIBER, "geheim-Schreiben".toCharArray())
                            : new Zugangsdaten(TestKonfiguration.LOGIN, "geheim-Lesen".toCharArray()),
                    (url, p) -> url.contains("-Schreiben")
                            ? SchreibFake.gueltig(SchreibbetriebTest.SCHREIBER, 1, 0).verbindung() : ziel.verbindung(),
                    Clock.systemDefaultZone());
            String protokoll = Files.readString(k.protokoll().aktuelleDatei(), StandardCharsets.UTF_8);
            if (Integer.valueOf(1).equals(antwort)) {
                assertEquals(Betriebsmodus.REGELBETRIEB, k.modus());
                k.schreibSperre().pruefe(Schreibeinstieg.INHALT_AENDERN);
                assertTrue(protokoll.lines().anyMatch(l -> l.endsWith("| BEREIT | Betriebsmodus REGELBETRIEB")), protokoll);
            } else {
                assertEquals(Betriebsmodus.NUR_LESEN, k.modus());
                for (Schreibeinstieg e : Schreibeinstieg.values()) {
                    assertThrows(SicherheitsAusnahme.class, () -> k.schreibSperre().pruefe(e), e.name());
                }
                assertTrue(protokoll.contains("| BEREIT | Betriebsmodus NUR LESEN (konfiguriert: REGELBETRIEB), "
                        + "alle Schreibeinstiege gesperrt"), protokoll);
            }
        }
    }

    /** B02: Jede neue Verbindung nach dem Start wird erneut vollstaendig geprueft (Identitaet). */
    @Test
    void identitaetswechselNachErfolgreichemStartWirdAbgewiesen() throws Exception {
        FakeJdbc ziel = korrektesZiel();
        SicherheitsKontext k = gestartet(ziel);
        try (Connection c = k.verbindungsFabrik().oeffne()) {
            assertTrue(c.toString().startsWith("Schreibgeschuetzt"), "unveraendertes Ziel wird freigegeben");
        }
        String[][] wechsel = {
                {"DatenbankGuid", "AAAAAAAA-2222-3333-4444-555555555555"},
                {"Servername", "ANDERER\\SQLEXPRESS"},
                {"Anmeldung", "sa"},
                {"UrsprungsAnmeldung", "sa"},
                {"Datenbank", "QuellenDB_Kopie"}
        };
        Map<String, Object> zeile = ziel.antworten.get(DatenbankIdentitaet.ABFRAGE);
        for (String[] w : wechsel) {
            Object vorher = zeile.put(w[0], w[1]);
            ziel.geschlossen = false;
            SQLException e = assertThrows(SQLException.class, () -> k.verbindungsFabrik().oeffne(), w[0]);
            assertEquals(SicherheitsAusnahme.Art.ZIEL, SicherheitsAusnahme.findeIn(e).art(), w[0]);
            assertTrue(ziel.geschlossen, "Verbindung muss geschlossen werden: " + w[0]);
            zeile.put(w[0], vorher);
        }
        // Zeitstempel und fehlende Identitaetszeile
        zeile.put("ErstelltAm", java.sql.Timestamp.valueOf(TestKonfiguration.ERSTELLT.plusDays(1)));
        assertThrows(SQLException.class, () -> k.verbindungsFabrik().oeffne());
        ziel.antworten.remove(DatenbankIdentitaet.ABFRAGE);
        assertThrows(SQLException.class, () -> k.verbindungsFabrik().oeffne());
        String protokoll = Files.readString(k.protokoll().aktuelleDatei(), StandardCharsets.UTF_8);
        assertTrue(protokoll.contains("| ZIEL_ABGEWIESEN |"));
    }

    /** B02/B03: Rechteaenderung nach dem Start oder unbestimmte Rechtepruefung sperrt neue Verbindungen. */
    @Test
    void unzulaessigeOderUnbestimmteRechteWerdenBeiDerErstenVerbindungAbgewiesen() throws Exception {
        SicherheitsKonfiguration konf = new TestKonfiguration(tmp).lade();
        Sicherheitsprotokoll log = new Sicherheitsprotokoll(tmp, Clock.systemDefaultZone());
        List<Map<String, Object>> faelle = List.of(
                FakeJdbc.rechte(0, 1, 30, 80, 1, 0, "VERSTOSS OBJECT dbo.Heft UPDATE"),
                FakeJdbc.rechte(0, 1, 30, 80, 1, 0, "VERSTOSS OBJECT dbo.Prozedur EXECUTE"),
                FakeJdbc.rechte(1, 1, 30, 80, 0, 0, null),
                FakeJdbc.rechte(0, 1, 30, 80, 0, 3, "UNBESTIMMT OBJECT dbo.Sicht SELECT"),
                FakeJdbc.rechte(0, null, 30, 80, 0, 0, null),
                FakeJdbc.rechte(null, 1, 30, 80, 0, 0, null),
                FakeJdbc.rechte(0, 1, null, null, null, null, null));
        FakeJdbc ohneZeile = korrektesZiel();
        ohneZeile.antworten.remove(EffektiveRechte.ABFRAGE);
        List<FakeJdbc> ziele = new java.util.ArrayList<>();
        for (Map<String, Object> rechte : faelle) {
            ziele.add(korrektesZiel().antwort(EffektiveRechte.ABFRAGE, rechte));
        }
        ziele.add(ohneZeile);
        for (FakeJdbc ziel : ziele) {
            VerbindungsFabrik f = new VerbindungsFabrik(konf, new Zugangsdaten(TestKonfiguration.LOGIN,
                    "pw".toCharArray()), (url, p) -> ziel.verbindung(), log);
            // ORD-SEC-01a.4: abgewiesen wird die erste Verbindung (Programmstart); auch jede weitere,
            // solange keine Rechtepruefung bestanden ist
            for (int versuch = 0; versuch < 2; versuch++) {
                ziel.geschlossen = false;
                SQLException e = assertThrows(SQLException.class, f::oeffne, ziel.antworten.toString());
                assertEquals(SicherheitsAusnahme.Art.RECHTE, SicherheitsAusnahme.findeIn(e).art());
                assertTrue(ziel.geschlossen);
            }
        }
        String protokoll = Files.readString(log.aktuelleDatei(), StandardCharsets.UTF_8);
        assertTrue(protokoll.contains("| RECHTE_ABGEWIESEN |"));
    }

    /** ORD-SEC-01a.4: Rechte einmal je Programmlauf, Identitaet weiterhin je Verbindung. */
    @Test
    void rechteEinmalJeProgrammlaufIdentitaetJeVerbindung() throws Exception {
        FakeJdbc ziel = korrektesZiel();
        SicherheitsKontext k = gestartet(ziel);
        long rechteVorher = ziel.sqlTexte.stream().filter(EffektiveRechte.ABFRAGE::equals).count();
        long identitaetVorher = ziel.sqlTexte.stream().filter(DatenbankIdentitaet.ABFRAGE::equals).count();
        assertEquals(1, rechteVorher, "Rechtepruefung beim Start");
        for (int i = 0; i < 3; i++) {
            k.verbindungsFabrik().oeffne().close();
        }
        assertEquals(rechteVorher, ziel.sqlTexte.stream().filter(EffektiveRechte.ABFRAGE::equals).count());
        assertEquals(identitaetVorher + 3, ziel.sqlTexte.stream().filter(DatenbankIdentitaet.ABFRAGE::equals).count());
        // abweichende Identitaet wird auch nach dem Start je Verbindung abgewiesen
        Map<String, Object> fremd = new java.util.HashMap<>(ziel.antworten.get(DatenbankIdentitaet.ABFRAGE));
        fremd.put("Anmeldung", "sa");
        ziel.antwort(DatenbankIdentitaet.ABFRAGE, fremd);
        SQLException e = assertThrows(SQLException.class, () -> k.verbindungsFabrik().oeffne());
        assertEquals(SicherheitsAusnahme.Art.ZIEL, SicherheitsAusnahme.findeIn(e).art());
    }

    /** B02: Ein Fehler waehrend der Pruefung (unbestimmt) schliesst die Verbindung ohne Freigabe. */
    @Test
    void fehlerWaehrendDerPruefungSchliesstDieVerbindung() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        FakeJdbc ziel = korrektesZiel();
        VerbindungsFabrik f = new VerbindungsFabrik(k, new Zugangsdaten(TestKonfiguration.LOGIN, "pw".toCharArray()),
                (url, p) -> {
                    Connection echt = ziel.verbindung();
                    return (Connection) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                            new Class<?>[]{Connection.class}, (proxy, m, a) -> {
                                if (m.getName().equals("prepareStatement")
                                        && EffektiveRechte.ABFRAGE.equals(a[0])) {
                                    throw new SQLException("Zeitueberschreitung");
                                }
                                try {
                                    return m.invoke(echt, a);
                                } catch (java.lang.reflect.InvocationTargetException ex) {
                                    throw ex.getCause();
                                }
                            });
                }, new Sicherheitsprotokoll(tmp, Clock.systemDefaultZone()));
        assertThrows(SQLException.class, f::oeffne);
        assertTrue(ziel.geschlossen);
    }

    @Test
    void anmeldenameDerZugangsdatenMussPassen() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        assertThrows(SicherheitsAusnahme.class, () -> new VerbindungsFabrik(k,
                new Zugangsdaten("sa", "pw".toCharArray()), (u, p) -> null,
                new Sicherheitsprotokoll(tmp, Clock.systemDefaultZone())));
    }

    @Test
    void erfolgreicherStartSetztKontextUndProtokolliert() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp);
        Path datei = t.schreibeDatei();
        FakeJdbc ziel = korrektesZiel();
        SicherheitsKontext k = SicherheitsStart.starte(datei, TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN),
                (url, p) -> ziel.verbindung(), Clock.systemDefaultZone());
        assertEquals(Betriebsmodus.NUR_LESEN, k.modus());
        assertTrue(SicherheitsKontext.istInitialisiert());
        String protokoll = Files.readString(k.protokoll().aktuelleDatei(), StandardCharsets.UTF_8);
        assertTrue(protokoll.contains("| START |"));
        assertTrue(protokoll.contains("| ZIEL_BESTAETIGT |"));
        assertTrue(protokoll.contains("| BEREIT |"));
        assertFalse(protokoll.contains("geheim-Test"), "Kein Passwort im Protokoll");
        for (Schreibeinstieg e : Schreibeinstieg.values()) {
            assertFalse(Schreibschutz.istErlaubt(e), e.name());
        }
        assertThrows(SicherheitsAusnahme.class, () -> SicherheitsKontext.setze(k), "Kontext nicht ersetzbar");
    }

    @Test
    void abweichendeGuidVerhindertStartUndKontext() throws Exception {
        Path datei = new TestKonfiguration(tmp)
                .setze("db.guid", "AAAAAAAA-2222-3333-4444-555555555555").schreibeDatei();
        FakeJdbc ziel = korrektesZiel();
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, () -> SicherheitsStart.starte(datei,
                TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN), (url, p) -> ziel.verbindung(),
                Clock.systemDefaultZone()));
        assertEquals(SicherheitsAusnahme.Art.ZIEL, e.art());
        assertFalse(SicherheitsKontext.istInitialisiert());
        assertTrue(ziel.geschlossen);
        try (var zeilen = Files.list(tmp.resolve("protokoll"))) {
            String text = Files.readString(zeilen.findFirst().orElseThrow(), StandardCharsets.UTF_8);
            assertTrue(text.contains("START_ABGEBROCHEN"));
        }
    }

    @Test
    void anmeldungMitSchreibrechtenVerhindertStart() throws Exception {
        Path datei = new TestKonfiguration(tmp).schreibeDatei();
        FakeJdbc ziel = korrektesZiel().antwort(EffektiveRechte.ABFRAGE,
                FakeJdbc.rechte(0, 1, 30, 80, 2, 0, "VERSTOSS DATABASE TestDB INSERT, VERSTOSS DATABASE TestDB ALTER"));
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, () -> SicherheitsStart.starte(datei,
                TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN), (url, p) -> ziel.verbindung(),
                Clock.systemDefaultZone()));
        assertEquals(SicherheitsAusnahme.Art.RECHTE, e.art());
        assertFalse(SicherheitsKontext.istInitialisiert());
    }

    @Test
    void fehlendeZugangsdatenVerhindernStartOhneRueckfall() throws Exception {
        Path datei = new TestKonfiguration(tmp).schreibeDatei();
        List<String> verbindungsversuche = new ArrayList<>();
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, () -> SicherheitsStart.starte(datei,
                ziel -> {
                    throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN, "Kein Eintrag");
                },
                (url, p) -> {
                    verbindungsversuche.add(url);
                    return null;
                }, Clock.systemDefaultZone()));
        assertEquals(SicherheitsAusnahme.Art.ZUGANGSDATEN, e.art());
        assertTrue(verbindungsversuche.isEmpty(), "Ohne Zugangsdaten kein Verbindungsversuch");
    }

    @Test
    void abgelehnteAnmeldungWirdAlsZugangsdatenfehlerGemeldet() throws Exception {
        Path datei = new TestKonfiguration(tmp).schreibeDatei();
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, () -> SicherheitsStart.starte(datei,
                TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN),
                (url, p) -> {
                    throw new SQLException("Login failed for user", "S0001", 18456);
                }, Clock.systemDefaultZone()));
        assertEquals(SicherheitsAusnahme.Art.ZUGANGSDATEN, e.art());
        assertTrue(e.getMessage().contains("18456"));
        assertFalse(e.getMessage().contains("geheim-Test"), "Kein Passwort in der Meldung");
        assertFalse(SicherheitsKontext.istInitialisiert());
    }

    @Test
    void fehlendeBildwurzelVerhindertStart() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp);
        Path datei = t.setze("pfad.bilder", TestKonfiguration.slash(tmp.resolve("fehlt"))).schreibeDatei();
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, () -> SicherheitsStart.starte(datei,
                TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN), (url, p) -> null, Clock.systemDefaultZone()));
        assertEquals(SicherheitsAusnahme.Art.PFAD, e.art());
    }

    @Test
    void nichtVerfuegbaresProtokollErlaubtNurLesenMitWarnung() throws Exception {
        TestKonfiguration t = new TestKonfiguration(tmp);
        Path datei = t.setze("pfad.protokoll", TestKonfiguration.slash(tmp.resolve("kein-protokoll"))).schreibeDatei();
        FakeJdbc ziel = korrektesZiel();
        SicherheitsKontext k = SicherheitsStart.starte(datei, TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN),
                (url, p) -> ziel.verbindung(), Clock.systemDefaultZone());
        assertFalse(k.protokoll().istVerfuegbar());
        assertTrue(k.warnungen().stream().anyMatch(w -> w.contains("Sicherheitsprotokoll nicht verfuegbar")));
    }

    /** S17: Der Start veraendert die Java Preferences nicht. */
    @Test
    void startVeraendertDiePreferencesNicht() throws Exception {
        boolean vorher = Preferences.userRoot().nodeExists(SicherheitsStart.PREFERENCES_KNOTEN);
        String[] schluesselVorher = vorher
                ? Preferences.userRoot().node(SicherheitsStart.PREFERENCES_KNOTEN).keys() : new String[0];
        Path datei = new TestKonfiguration(tmp).schreibeDatei();
        FakeJdbc ziel = korrektesZiel();
        SicherheitsStart.starte(datei, TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN),
                (url, p) -> ziel.verbindung(), Clock.systemDefaultZone());
        boolean nachher = Preferences.userRoot().nodeExists(SicherheitsStart.PREFERENCES_KNOTEN);
        assertEquals(vorher, nachher);
        if (nachher) {
            String[] schluesselNachher = Preferences.userRoot().node(SicherheitsStart.PREFERENCES_KNOTEN).keys();
            Arrays.sort(schluesselVorher);
            Arrays.sort(schluesselNachher);
            assertEquals(Arrays.asList(schluesselVorher), Arrays.asList(schluesselNachher));
        }
    }

    @Test
    void ohneInitialisierungKeinZugriff() {
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, SicherheitsKontext::aktuell);
        assertEquals(SicherheitsAusnahme.Art.NICHT_INITIALISIERT, e.art());
        assertThrows(SicherheitsAusnahme.class, () -> Schreibschutz.pruefe(Schreibeinstieg.HEFT_ANLEGEN));
        assertFalse(Schreibschutz.istErlaubt(Schreibeinstieg.HEFT_ANLEGEN));
    }
}
