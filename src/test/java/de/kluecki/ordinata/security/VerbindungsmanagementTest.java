package de.kluecki.ordinata.security;

import de.kluecki.db.model.Heft;
import de.kluecki.db.repository.HeftEintragRepository;
import de.kluecki.db.repository.HeftRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SEC-01a.3 (E4): Heft- und HeftEintrag-Repository oeffnen je Aufruf eine vollstaendig gepruefte
 * Verbindung und geben Connection, Statement und ResultSet zuverlaessig frei. Nur Treiberattrappe.
 */
class VerbindungsmanagementTest {

    @TempDir
    Path tmp;

    private FakeJdbc treiber;
    private final AtomicInteger geoeffnet = new AtomicInteger();
    private HeftRepository hefte;
    private HeftEintragRepository eintraege;

    @BeforeEach
    void starten() throws Exception {
        treiber = FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
        Path datei = new TestKonfiguration(tmp).schreibeDatei();
        SicherheitsStart.starte(datei, TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN), (url, p) -> {
            geoeffnet.incrementAndGet();
            return treiber.verbindung();
        }, Clock.systemDefaultZone());
        hefte = new HeftRepository();
        eintraege = new HeftEintragRepository();
    }

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    /** Momentaufnahme der Treiberzaehler. */
    private record Stand(int geoeffnet, long geschlossen, long vorbereitet, long anweisungZu, long ausgefuehrt,
                         long ergebnisZu, long identitaet, long zeitlimit) {
    }

    private Stand stand() {
        return new Stand(geoeffnet.get(), zaehle("Connection.close()"), zaehle("Connection.prepareStatement(String)"),
                zaehle("PreparedStatement.close()"), zaehle("PreparedStatement.executeQuery()"),
                zaehle("ResultSet.close()"),
                treiber.sqlTexte.stream().filter(DatenbankIdentitaet.ABFRAGE::equals).count(),
                zaehle("PreparedStatement.setQueryTimeout(int)"));
    }

    private long zaehle(String signatur) {
        return treiber.signaturen.stream().filter(signatur::equals).count();
    }

    private static Stand differenz(Stand a, Stand b) {
        return new Stand(b.geoeffnet - a.geoeffnet, b.geschlossen - a.geschlossen, b.vorbereitet - a.vorbereitet,
                b.anweisungZu - a.anweisungZu, b.ausgefuehrt - a.ausgefuehrt, b.ergebnisZu - a.ergebnisZu,
                b.identitaet - a.identitaet, b.zeitlimit - a.zeitlimit);
    }

    private String protokoll() throws Exception {
        return Files.readString(SicherheitsKontext.aktuell().protokoll().aktuelleDatei(), StandardCharsets.UTF_8);
    }

    private boolean anwendungsabfrageErreicht(int abIndex) {
        return treiber.sqlTexte.subList(abIndex, treiber.sqlTexte.size()).stream()
                .anyMatch(s -> !FakeJdbc.istPruefabfrage(s));
    }

    // ------------------------------------------------------------------------------------------

    @Test
    void jederAufrufOeffnetPruefteUndSchliesstSeineVerbindung() throws Exception {
        Stand vorher = stand();
        hefte.findByBand(1);
        hefte.hatHefteZuBand(1);
        hefte.findById(1);
        eintraege.findByHeft(1);
        eintraege.hatEintraegeZuHeft(1);
        eintraege.findByTitelContains("Post");
        eintraege.findAllTypen();
        // je Aufruf: 1 Verbindung, Identitaets- und Rechtepruefung (2 Anweisungen) + 1 Anwendungsabfrage
        assertEquals(new Stand(7, 7, 21, 21, 21, 21, 7, 7), differenz(vorher, stand()));
        assertFalse(protokoll().contains("SCHREIBSPERRE_JDBC"));
    }

    @Test
    void wiederholteAufrufeVerwendenKeineVerbindungWieder() throws Exception {
        Stand vorher = stand();
        for (int i = 0; i < 5; i++) {
            hefte.findByBand(i);
            eintraege.findByHeft(i);
        }
        assertEquals(new Stand(10, 10, 30, 30, 30, 30, 10, 10), differenz(vorher, stand()));
    }

    @Test
    void abgewieseneZielidentitaetGibtKeineVerbindungFrei() throws Exception {
        Map<String, Object> fremd = new HashMap<>(treiber.antworten.get(DatenbankIdentitaet.ABFRAGE));
        fremd.put("DatenbankGuid", "00000000-0000-0000-0000-000000000000");
        treiber.antwort(DatenbankIdentitaet.ABFRAGE, fremd);
        int sql = treiber.sqlTexte.size();
        Stand vorher = stand();
        assertTrue(hefte.findByBand(1).isEmpty());
        SQLException e = assertThrows(SQLException.class, () -> eintraege.findByTitelContains("Post"));
        assertEquals(SicherheitsAusnahme.Art.ZIEL, SicherheitsAusnahme.findeIn(e).art());
        Stand d = differenz(vorher, stand());
        assertEquals(2, d.geoeffnet());
        assertEquals(2, d.geschlossen(), "abgewiesene Verbindung nicht geschlossen");
        assertEquals(d.vorbereitet(), d.anweisungZu());
        assertFalse(anwendungsabfrageErreicht(sql), "Anwendungsabfrage trotz abgewiesenem Ziel");
        assertTrue(protokoll().contains("| ZIEL_ABGEWIESEN |"));
    }

    @Test
    void abgewieseneRechtepruefungGibtKeineVerbindungFrei() throws Exception {
        treiber.antwort(EffektiveRechte.ABFRAGE, FakeJdbc.rechte(0, 1, 30, 80, 1, 0, "ALTER auf DATABASE"));
        int sql = treiber.sqlTexte.size();
        Stand vorher = stand();
        assertThrows(Exception.class, () -> hefte.findById(1));
        assertTrue(eintraege.findByHeft(1).isEmpty());
        Stand d = differenz(vorher, stand());
        assertEquals(2, d.geoeffnet());
        assertEquals(2, d.geschlossen(), "abgewiesene Verbindung nicht geschlossen");
        assertEquals(d.vorbereitet(), d.anweisungZu());
        assertFalse(anwendungsabfrageErreicht(sql), "Anwendungsabfrage trotz abgewiesener Rechte");
        assertTrue(protokoll().contains("| RECHTE_ABGEWIESEN |"));
    }

    @Test
    void fehlerBeiVorbereitungBindungUndAbfrageGebenAlleRessourcenFrei() {
        SQLException vorbereitung = new SQLException("Vorbereitung");
        SQLException bindung = new SQLException("Bindung");
        SQLException abfrage = new SQLException("Abfrage");

        treiber.vorbereitungsFehler = vorbereitung;
        Stand vorher = stand();
        assertSame(vorbereitung, assertThrows(SQLException.class, () -> hefte.findById(1)));
        // 3 vorbereitet (2 Pruefungen + 1 fehlgeschlagen), 2 Anweisungen entstanden und geschlossen
        assertEquals(new Stand(1, 1, 3, 2, 2, 2, 1, 1), differenz(vorher, stand()));
        treiber.vorbereitungsFehler = null;

        treiber.bindungsFehler = bindung;
        vorher = stand();
        assertSame(bindung, assertThrows(SQLException.class, () -> hefte.findById(1)));
        assertEquals(new Stand(1, 1, 3, 3, 2, 2, 1, 1), differenz(vorher, stand()));
        treiber.bindungsFehler = null;

        treiber.ausfuehrungsFehler = abfrage;
        vorher = stand();
        assertSame(abfrage, assertThrows(SQLException.class, () -> eintraege.findByTitelContains("Post")));
        // executeQuery der Anwendungsabfrage erreichte den Treiber und schlug fehl: kein ResultSet
        assertEquals(new Stand(1, 1, 3, 3, 3, 2, 1, 1), differenz(vorher, stand()));
        // Methoden, die Fehler bisher protokollieren und leer zurueckgeben, behalten dieses Verhalten
        vorher = stand();
        assertTrue(hefte.findByBand(1).isEmpty());
        assertEquals(new Stand(1, 1, 3, 3, 3, 2, 1, 1), differenz(vorher, stand()));
        treiber.ausfuehrungsFehler = null;
    }

    @Test
    void schliessfehlerBleibenErhaltenAuchBeiVorausgehendemFehler() {
        SQLException schliessen = new SQLException("Schliessen");
        treiber.schliessFehler = schliessen;
        Stand vorher = stand();
        assertSame(schliessen, assertThrows(SQLException.class, () -> hefte.findById(1)));
        assertEquals(1, differenz(vorher, stand()).geschlossen());

        SQLException abfrage = new SQLException("Abfrage");
        treiber.ausfuehrungsFehler = abfrage;
        SQLException e = assertThrows(SQLException.class, () -> eintraege.findByTitelContains("Post"));
        assertSame(abfrage, e, "der vorausgehende Fehler bleibt massgeblich");
        assertTrue(Arrays.asList(e.getSuppressed()).contains(schliessen), "Schliessfehler ging verloren");
        treiber.ausfuehrungsFehler = null;
        treiber.schliessFehler = null;
    }

    @Test
    void sicherheitsgrenzenBleibenErhalten() throws Exception {
        // Schreibschutz greift vor jeder Verbindung
        int vorher = geoeffnet.get();
        assertThrows(SicherheitsAusnahme.class, () -> hefte.insert(new Heft()));
        assertThrows(SicherheitsAusnahme.class, () -> hefte.delete(1));
        assertEquals(vorher, geoeffnet.get(), "Schreibversuch oeffnete eine Verbindung");
        // keine transparente Wiederverbindung, Leseabsicht, Zeitlimit der Rechtepruefung
        String url = SicherheitsKontext.aktuell().verbindungsFabrik().urlOhneGeheimnisse();
        assertTrue(url.contains(";connectRetryCount=0;"), url);
        assertTrue(url.contains(";applicationIntent=ReadOnly;"), url);
        assertEquals(30, EffektiveRechte.ZEITLIMIT_SEKUNDEN);
        // keine langlebige Verbindung in den Repositories
        for (Class<?> repo : new Class<?>[]{HeftRepository.class, HeftEintragRepository.class}) {
            for (Field f : repo.getDeclaredFields()) {
                assertFalse(Connection.class.isAssignableFrom(f.getType()), repo.getSimpleName() + "." + f.getName());
            }
            for (Constructor<?> k : repo.getDeclaredConstructors()) {
                assertFalse(Arrays.asList(k.getParameterTypes()).contains(Connection.class), k.toString());
            }
        }
    }
}
