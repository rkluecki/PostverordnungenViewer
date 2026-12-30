package de.kluecki.ordinata.security;

import de.kluecki.db.repository.OcrSuchabbruch;
import de.kluecki.db.repository.RechercheRepository;
import de.kluecki.recherche.Bestand;
import de.kluecki.recherche.Suchanfrage;
import de.kluecki.recherche.Suchkern;
import de.kluecki.recherche.Suchlauf;
import de.kluecki.recherche.Treffer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.sql.Connection;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SUCHE.02a (Auflage A1): die vier Suchbestand-Abfragen gegen einen echten SQL Server, nur lesend. Nur gegen
 * {@code QuellenDB_TMP_R06}. {@code -Dordinata.suche.schema=ALT} vor, {@code NEU} nach der Migration ORD-040.1 und
 * {@code werkzeuge-manuell/ORD-SUCHE.02a_Testdaten.sql}. Aufruf sonst wie {@link AbschnittSqlServerTest}.
 */
@Tag("tempTest")
class RechercheSqlServerTest {

    private static SicherheitsKontext kontext;
    private static boolean neu;

    @BeforeAll
    static void start() throws Exception {
        String datei = System.getProperty("ordinata.testkonfiguration");
        Assumptions.assumeTrue(datei != null && !datei.isBlank(), "Keine Testkonfiguration");
        SicherheitsKonfiguration k = KonfigurationLader.lade(Path.of(datei));
        assertEquals("QuellenDB_TMP_R06", k.datenbankName());
        assertNotEquals("EDD25FC7-A58A-4D81-9B3F-33049090C499", k.datenbankGuid().toUpperCase());
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        kontext = SicherheitsStart.starte(Path.of(datei), new WindowsAnmeldeinformationen(), VerbindungsFabrik.TREIBER,
                Clock.systemDefaultZone());
        assertEquals("QuellenDB_TMP_R06", kontext.identitaet().datenbank());
        assertTrue(k.datenbankGuid().equalsIgnoreCase(kontext.identitaet().datenbankGuid()));
        neu = "NEU".equals(System.getProperty("ordinata.suche.schema"));
        assertEquals(neu, kontext.hatStabilesSeitenschema(), "erwarteter Schemastand");
    }

    @AfterAll
    static void ende() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    private static int zahl(Connection c, String sql) throws Exception {
        try (var s = c.prepareStatement(sql); var rs = s.executeQuery()) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    /** Die Schutzhülle lässt nur registrierte Abfragen zu; Gegenzählungen laufen über die Testanmeldung Schreiben. */
    private static Connection direkt() throws Exception {
        return kontext.verbindungsFabrik().oeffneSchreibend();
    }

    private static Suchlauf.Auftrag auftrag(String anfrage, Set<Treffer.Quelle> quellen, boolean notizen) {
        return new Suchlauf.Auftrag(new Suchkern(Suchanfrage.lies(anfrage, Suchanfrage.Optionen.STANDARD)), quellen,
                b -> true, notizen, null);
    }

    private static Suchlauf.Ergebnis suche(String anfrage, boolean notizen) {
        try (Bestand b = new RechercheRepository(new OcrSuchabbruch())) {
            return Suchlauf.starte(b, auftrag(anfrage, EnumSet.allOf(Treffer.Quelle.class), notizen), () -> { }, f -> { });
        }
    }

    @Test
    void altschemaVorDerMigrationIstVollstaendigLesbar() {
        Assumptions.assumeFalse(neu);
        try (Bestand b = new RechercheRepository(new OcrSuchabbruch())) {
            assertEquals(5, b.baende().size());
            assertEquals(3, b.hefteintraege().size());
            assertEquals(5, b.inhalte().size());
        }
        var e = suche("Größe", false);
        assertTrue(e.vollstaendig(), e.fehler().toString());
        assertEquals(1, e.treffer().size());
    }

    @Test
    void vierAbfragenLiefernJedeZeileGenauEinmal() throws Exception {
        Assumptions.assumeTrue(neu);
        try (Bestand b = new RechercheRepository(new OcrSuchabbruch()); Connection c = direkt()) {
            var baende = b.baende();
            assertEquals(zahl(c, "SELECT COUNT(*) FROM dbo.Quelle WHERE EbeneTyp = 'BAND'"), baende.size());
            assertEquals(baende.size(), baende.stream().map(Bestand.Band::id).distinct().count());
            int seiten = 0;
            int ocr = 0;
            for (var band : baende) {
                List<Bestand.Seite> gelesen = new ArrayList<>();
                b.seiten(band.id(), gelesen::add);
                assertEquals(zahl(c, "SELECT COUNT(*) FROM dbo.SeitenMapping WHERE BandID = " + band.id()), gelesen.size());
                assertEquals(gelesen.size(), gelesen.stream().map(s -> s.ort().dateiname()).distinct().count());
                seiten += gelesen.size();
                ocr += (int) gelesen.stream().filter(s -> s.ort().ocrId() != 0).count();
            }
            assertEquals(158, seiten);
            assertEquals(zahl(c, "SELECT COUNT(*) FROM dbo.SeitenOCR"), ocr, "jede OCR-Zeile genau einmal");

            var eintraege = b.hefteintraege();
            assertEquals(zahl(c, "SELECT COUNT(*) FROM dbo.HeftEintrag"), eintraege.size());
            assertEquals(eintraege.size(), eintraege.stream().map(Bestand.Eintrag::heftEintragId).distinct().count());
            var bote = eintraege.stream().filter(x -> "17".equals(x.nummer())).findFirst().orElseThrow();
            assertEquals(LocalDate.of(1850, 3, 2), bote.datum());
            assertEquals("Kurswechsel vermutet", bote.forschungsnotiz());
            assertEquals(List.of(1850, 1850, 1855), List.of(bote.band().jahr(), bote.band().jahrVon(), bote.band().jahrBis()));
            assertNull(eintraege.stream().filter(x -> "16".equals(x.nummer())).findFirst().orElseThrow().datum());

            var inhalte = b.inhalte();
            assertEquals(zahl(c, "SELECT COUNT(*) FROM dbo.Inhaltseinheit"), inhalte.size());
            assertEquals(zahl(c, "SELECT COUNT(*) FROM dbo.Inhaltseinheit WHERE ParentInhaltseinheitID IS NOT NULL"),
                    inhalte.stream().filter(x -> x.stufe() == Bestand.Stufe.ABSCHNITT).count());
            var abschnitt = inhalte.stream().filter(x -> "Bote bis Prinzbach".equals(x.titel())).findFirst().orElseThrow();
            assertEquals(zahl(c, "SELECT ParentInhaltseinheitID FROM dbo.Inhaltseinheit WHERE Ueberschrift = N'Bote bis Prinzbach'"),
                    abschnitt.inhaltId());
            assertEquals(bote.heftEintragId(), abschnitt.heftEintragId());
            assertNull(abschnitt.seiteBis());
            assertEquals("Botenordnung Prinzbach › Taxe nach Prinzbach", abschnitt.uebergeordnet());
        }
    }

    @Test
    void sucheUeberAlleQuellenFindetGenauDieErwartetenTreffer() {
        Assumptions.assumeTrue(neu);
        var e = suche("Prinzbach", false);
        assertTrue(e.vollstaendig(), e.fehler().toString());
        assertEquals(7, e.seiten());
        assertEquals(151, e.ohneOcr());
        assertEquals(List.of(
                "OCR_ORIGINAL 1848 12 wörtlich",
                "OCR_ORIGINAL 1850 5 wörtlich",
                "OCR_KORRIGIERT 1850 4 wörtlich",
                "OCR_ORIGINAL 1850 2 normalisiert: am Zeilenende getrennt",
                "OCR_ORIGINAL 1850 3 Trennung vermutet: kein Trennstrich im Text").stream().sorted().toList(),
                e.treffer().stream().filter(t -> t.seite() != null).map(t -> t.herkunft() + " " + t.band().jahr() + " "
                        + t.seite().bildIndex() + " " + t.suchgrund()).sorted().toList());
        assertEquals(List.of("ABSCHNITT Bote bis Prinzbach", "HEFTEINTRAG Botenordnung Prinzbach",
                "INHALTSEINHEIT Taxe nach Prinzbach"), e.treffer().stream().filter(t -> t.seite() == null)
                .map(t -> t.herkunft() + " " + t.eintrag().titel()).sorted().toList());
        // Zeichen aus nvarchar: langes s, Umlaut, Ersatzzeichenpaar, frühere LIKE-Sonderzeichen
        assertEquals(1, suche("Post Größe Ende", false).treffer().size());
        assertEquals(1, suche("[x]_y", false).treffer().size());
        assertEquals(2, suche("\"100 %\"", false).treffer().size());
        assertEquals(0, suche("Kurswechsel", false).treffer().size());
        assertEquals(1, suche("Kurswechsel", true).treffer().size());
        assertEquals(1, suche("02.03.1850", false).treffer().size());
    }

    /** P6: Der Abbruch beendet eine auf dem Server blockierte Anweisung; die Sperre hält nur die Testanmeldung. */
    @Test
    void abbruchBeendetDieLaufendeAnweisungAufDemServer() throws Exception {
        Assumptions.assumeTrue(neu);
        try (Connection sperre = direkt()) {
            sperre.setAutoCommit(false);
            try (var s = sperre.prepareStatement("UPDATE dbo.SeitenOCR SET OCRQuelle = OCRQuelle")) {
                assertTrue(s.executeUpdate() > 0);
            }
            var abbruch = new OcrSuchabbruch();
            try (Bestand b = new RechercheRepository(abbruch)) {
                var lauf = CompletableFuture.supplyAsync(() -> Suchlauf.starte(b,
                        auftrag("Prinzbach", Set.of(Treffer.Quelle.OCR), false), () -> { }, f -> { }));
                Thread.sleep(1000);
                assertTrue(!lauf.isDone(), "Lauf wartet auf dem Server");
                long start = System.nanoTime();
                abbruch.abbrechen();
                var fehler = assertThrows(ExecutionException.class, () -> lauf.get(5, TimeUnit.SECONDS));
                assertInstanceOf(CancellationException.class, fehler.getCause());
                System.out.println("ABBRUCH nach ms: " + (System.nanoTime() - start) / 1_000_000);
            } finally {
                sperre.rollback();
            }
        }
        assertTrue(suche("Prinzbach", false).vollstaendig(), "nächste Suche ist wieder vollständig");
    }
}
