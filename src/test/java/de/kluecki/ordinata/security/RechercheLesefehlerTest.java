package de.kluecki.ordinata.security;

import de.kluecki.db.Lesefehler;
import de.kluecki.db.repository.HeftRepository;
import de.kluecki.db.repository.InhaltseinheitRepository;
import de.kluecki.db.repository.OcrSuchabbruch;
import de.kluecki.db.repository.SeitenOCRRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-REST-04: OCR-Suche, Titelsuche und Listen ueber den echten Pfad Repository -> Schutzhuelle -> Treiberattrappe.
 * Treffer, keine Treffer, technischer Fehler, Zeitueberschreitung, Abbruch, Sonderzeichen, Mehrwortsuche.
 */
class RechercheLesefehlerTest {

    @TempDir
    Path tmp;

    private FakeJdbc treiber;
    private final SeitenOCRRepository repo = new SeitenOCRRepository();

    @BeforeEach
    void starte() throws Exception {
        treiber = FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
        Path datei = new TestKonfiguration(tmp).schreibeDatei();
        SicherheitsStart.starte(datei, TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN),
                (url, p) -> treiber.verbindung(), Clock.systemDefaultZone());
    }

    @AfterEach
    void zuruecksetzen() {
        Lesefehler.setzeAnzeige(null);
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    private static Map<String, Object> seite(int id, String text) {
        Map<String, Object> z = new HashMap<>();
        z.put("SeitenOCRID", id);
        z.put("BandID", 5);
        z.put("BildIndex", id);
        z.put("Dateiname", "s" + id + ".jpg");
        z.put("LogischeSeite", String.valueOf(id));
        z.put("OCRQuelle", "Q");
        z.put("OCRFormat", "txt");
        z.put("OCRText", text);
        z.put("OCRTextKorrigiert", null);
        z.put("Land", "Bayern");
        z.put("Jahr", 1850);
        z.put("JahrVon", null);
        z.put("JahrBis", null);
        return z;
    }

    private List<String> bindungenAb(int vorher) {
        return new ArrayList<>(treiber.bindungen.subList(vorher, treiber.bindungen.size()));
    }

    // ------------------------------------------------------------------ Treffer / keine Treffer

    @Test
    void sucheMitTreffernUndOhneTrefferIstErfolgreich() {
        treiber.mehrzeilig.put(LeseAbfrage.OCRSUCHE_BAND.sql(), List.of(
                seite(1, "Das Postamt in Lindau"), seite(2, "Posthorn")));
        var block = repo.sucheOcrTextBlock(5, "Postamt", "exakt", 0, 1000, new OcrSuchabbruch());
        assertEquals(1, block.treffer().size(), "Nachfilter: nur ganze Woerter");
        assertFalse(block.weitere());

        var leer = repo.sucheOcrTextBlock(5, "Brief", "enthält", 0, 1000, new OcrSuchabbruch());
        assertTrue(leer.treffer().isEmpty(), "erfolgreiche Suche ohne Treffer");
    }

    // ------------------------------------------------------------------ technische Fehler

    @Test
    void fehlgeschlageneSucheLiefertKeineLeereListe() {
        treiber.ausfuehrungsFehler = new SQLException("Verbindung unterbrochen");
        for (Runnable r : List.<Runnable>of(
                () -> repo.sucheOcrText(5, "Post", "enthält", 0, 50),
                () -> repo.sucheOcrTextImGebiet("Bayern", "Post Amt", "enthält alle Wörter", null, null, 0, 50),
                () -> repo.sucheOcrTextAlleGebiete("Post", "exakt", 0, 50))) {
            var a = assertThrows(Lesefehler.Ausnahme.class, r::run);
            assertFalse(a.istZeitueberschreitung());
            assertTrue(a.getMessage().startsWith("OCR-Suche:"), a.getMessage());
        }
    }

    @Test
    void zeitueberschreitungWirdAlsSolcheGemeldet() {
        treiber.ausfuehrungsFehler = new SQLTimeoutException("The query has timed out.");
        var a = assertThrows(Lesefehler.Ausnahme.class, () -> repo.sucheOcrTextAlleGebiete("Post", "enthält", 0, 50));
        assertTrue(a.istZeitueberschreitung());
        assertTrue(a.getMessage().contains("Zeitüberschreitung"));
    }

    @Test
    void abgebrocheneSucheIstAbbruchUndKeinFehler() {
        var abbruch = new OcrSuchabbruch();
        abbruch.abbrechen();
        int vorher = treiber.sqlTexte.size();
        assertThrows(CancellationException.class,
                () -> repo.sucheOcrTextBlock(5, "Post", "enthält", 0, 50, abbruch));
        assertEquals(vorher, treiber.sqlTexte.size(), "keine Abfrage nach Abbruch");
    }

    @Test
    void fehlgeschlagenesLadenDerHefteintraegeIstKeinLeererBestand() {
        var repository = new de.kluecki.db.repository.HeftEintragRepository();
        assertTrue(repository.findByHeft(7).isEmpty());
        treiber.ausfuehrungsFehler = new SQLException("weg");
        var fehler = assertThrows(Lesefehler.Ausnahme.class, () -> repository.findByHeft(7));
        assertTrue(fehler.getMessage().startsWith("Hefteinträge:"));
    }

    @Test
    void fehlgeschlagenesLadenDerInhaltseintraegeIstKeinLeererInhalt() {
        treiber.ausfuehrungsFehler = new SQLException("weg");
        var a = assertThrows(Lesefehler.Ausnahme.class, () -> new InhaltseinheitRepository().findByHeftEintragId(7));
        assertTrue(a.getMessage().startsWith("Inhaltseinträge:"));
    }

    @Test
    void aeltereListenmethodenMeldenDenFehlerSichtbar() {
        List<String> angezeigt = new ArrayList<>();
        Lesefehler.setzeAnzeige(angezeigt::add);
        treiber.ausfuehrungsFehler = new SQLException("weg");
        assertTrue(new HeftRepository().findByBand(3).isEmpty());
        assertEquals(1, angezeigt.size());
        assertTrue(angezeigt.get(0).startsWith("HeftRepository.findByBand:"), angezeigt.get(0));
    }

    // ------------------------------------------------------------------ Sonderzeichen / Mehrwortsuche

    @Test
    void sonderzeichenWerdenAlsParameterMaskiertUndGefunden() {
        treiber.mehrzeilig.put(LeseAbfrage.OCRSUCHE_BAND.sql(), List.of(seite(1, "Porto [Anm. d. Red.] 50% ermaessigt")));
        int vorher = treiber.bindungen.size();
        var block = repo.sucheOcrTextBlock(5, "[Anm.", "enthält", 0, 1000, new OcrSuchabbruch());
        assertEquals(1, block.treffer().size());
        assertTrue(bindungenAb(vorher).contains("setString(2)=%[[]Anm.%"), bindungenAb(vorher).toString());

        vorher = treiber.bindungen.size();
        assertEquals(1, repo.sucheOcrTextBlock(5, "50%", "endet mit", 0, 1000, new OcrSuchabbruch()).treffer().size());
        assertTrue(bindungenAb(vorher).contains("setString(2)=%50[%]%"), bindungenAb(vorher).toString());

        vorher = treiber.bindungen.size();
        repo.sucheOcrTextBlock(5, "Por_o", "Wildcard", 0, 1000, new OcrSuchabbruch());
        assertTrue(bindungenAb(vorher).contains("setString(2)=%Por_o%"), "Wildcard unveraendert");
    }

    @Test
    void mehrwortsucheFindetNichtZusammenhaengendeWoerterInAllenBereichen() {
        var getrennt = seite(1, "Amtsblatt fuer Bayern. Die Post wird ...");
        var nurEines = seite(2, "Amtsblatt ohne das andere Wort");
        treiber.mehrzeilig.put(LeseAbfrage.OCRSUCHE_BAND.sql(), List.of(getrennt, nurEines));
        treiber.mehrzeilig.put(LeseAbfrage.OCRSUCHE_ALLE_GEBIETE.sql(), List.of(getrennt, nurEines));
        treiber.mehrzeilig.put(OcrGebietssuche.alleWoerter(2).sql(), List.of(getrennt, nurEines));

        int vorher = treiber.bindungen.size();
        var band = repo.sucheOcrTextBlock(5, "Post Amtsblatt", "enthält alle Wörter", 0, 1000, new OcrSuchabbruch());
        assertEquals(1, band.treffer().size());
        assertTrue(bindungenAb(vorher).contains("setString(2)=%Amtsblatt%"), "Vorfilter: laengstes Wort, nicht die Phrase");

        assertEquals(1, repo.sucheOcrTextAlleGebieteBlock("Post Amtsblatt", "enthält alle Wörter", 0, 1000,
                new OcrSuchabbruch()).treffer().size());

        assertEquals(1, repo.sucheOcrTextImGebietBlock("Bayern", "Post Amtsblatt", "enthält alle Wörter", null, null,
                0, 1000, new OcrSuchabbruch()).treffer().size());

        // % und _ sind in der Mehrwortsuche normaler Text: je Wort maskiert, fachlich kein Treffer
        vorher = treiber.bindungen.size();
        assertEquals(0, repo.sucheOcrTextImGebietBlock("Bayern", "Post Amts_blatt%", "enthält alle Wörter", null, null,
                0, 1000, new OcrSuchabbruch()).treffer().size());
        assertTrue(bindungenAb(vorher).contains("setString(7)=%Amts[_]blatt[%]%"), bindungenAb(vorher).toString());
    }

    // ------------------------------------------------------------------ ORD-REST-04a: Nutzerentscheidungen 10.12.2026

    @Test
    void titelsucheBehandeltProzentUnterstrichUndKlammerAlsText() throws Exception {
        var repo = new de.kluecki.db.repository.HeftEintragRepository();
        int vorher = treiber.bindungen.size();
        repo.findByTitelContains("50%_[a]");
        repo.findByTitelContainsAndBandId("50%_[a]", 3);
        repo.findByTitelContainsAndGebiet("50%_[a]", "Bayern");
        List<String> b = bindungenAb(vorher);
        String literal = "%50[%][_][[]a]%";
        assertEquals(7, b.stream().filter(x -> x.endsWith("=" + literal)).count(), b.toString());
        assertTrue(b.contains("setString(3)=50%_[a]"), "Gleichheitsvergleich der Nummer unveraendert: " + b);
        assertTrue(treiber.sqlTexte.stream().noneMatch(s -> s.contains("50%")), "Suchtext nie im SQL-Text");
    }

    @Test
    void wildcardDerOcrSucheBleibtUnveraendert() {
        int vorher = treiber.bindungen.size();
        repo.sucheOcrTextBlock(5, "Po_t%[", "Wildcard", 0, 1000, new OcrSuchabbruch());
        assertTrue(bindungenAb(vorher).contains("setString(2)=%Po_t%[[]%"), bindungenAb(vorher).toString());
    }

    @Test
    void mehrwortsucheImGebietBleibtAufFuenfzigWoerterBegrenztOhneKuerzung() {
        String fuenfzig = String.join(" ", java.util.Collections.nCopies(50, "w"));
        repo.sucheOcrTextImGebietBlock("Bayern", fuenfzig, "enthält alle Wörter", null, null, 0, 1000,
                new OcrSuchabbruch());
        int vorher = treiber.sqlTexte.size();
        var fehler = assertThrows(IllegalArgumentException.class, () -> repo.sucheOcrTextImGebietBlock("Bayern",
                fuenfzig + " w", "enthält alle Wörter", null, null, 0, 1000, new OcrSuchabbruch()));
        assertTrue(fehler.getMessage().contains("1 bis 50"), fehler.getMessage());
        assertEquals(vorher, treiber.sqlTexte.size(), "keine (gekuerzte) Abfrage bei 51 Woertern");
        assertEquals(50, OcrGebietssuche.MAX_SUCHWOERTER);
    }

    @Test
    void erzeugteAbfragenBleibenRegistriertLesendUndParametrisiert() {
        int vorher = treiber.sqlTexte.size();
        repo.sucheOcrText(5, "[x'; DELETE --", "enthält", 0, 50);
        repo.sucheOcrTextImGebiet("Bayern", "a b", "enthält alle Wörter", null, null, 0, 50);
        repo.sucheOcrTextAlleGebiete("a b", "enthält alle Wörter", 0, 50);
        List<String> sql = treiber.sqlTexte.subList(vorher, treiber.sqlTexte.size()).stream()
                .filter(s -> s.contains("dbo.SeitenOCR")).toList();   // ohne Identitaetspruefung je Verbindung
        assertEquals(3, sql.size());
        for (String s : sql) {
            assertTrue(SqlLeseKlassifizierer.istLesend(s), s);
            assertFalse(s.contains("DELETE") || s.contains("[x"), s);
            assertTrue(s.matches("(?s).*ORDER BY.*SeitenOCRID\\s+OFFSET.*"), "eindeutige Sortierung fuer OFFSET: " + s);
        }
    }

    // ------------------------------------------------------------------ ORD-R05.2 (E4)

    private static Map<String, Object> band(int id, Integer jahr, Integer von, Integer bis) {
        Map<String, Object> z = seite(id, "Postamt");
        z.put("Jahr", jahr);
        z.put("JahrVon", von);
        z.put("JahrBis", bis);
        return z;
    }

    @Test
    void jahrbereichGiltAuchUeberAlleGebieteMitDerRegelDerGebietssuche() {
        treiber.mehrzeilig.put(LeseAbfrage.OCRSUCHE_ALLE_GEBIETE.sql(), List.of(
                band(1, 1850, null, null),      // vor dem Bereich
                band(2, 1853, null, null),      // im Bereich
                band(3, null, 1850, 1854),      // Zeitraum überschneidet den Bereich
                band(4, null, 1856, 1860),      // nach dem Bereich
                band(5, null, null, null)));    // ohne Jahresangabe: fällt wie im SQL heraus
        int vorher = treiber.bindungen.size();
        var block = repo.sucheOcrTextAlleGebieteBlock("Postamt", "enthält", 1853, 1855, 0, 1000, new OcrSuchabbruch());
        assertEquals(List.of(2, 3), block.treffer().stream().map(t -> t.getSeitenOCRID()).toList());
        assertFalse(bindungenAb(vorher).stream().anyMatch(b -> b.contains("=1853") || b.contains("=1855")),
                "registrierte Abfrage unverändert: Jahre nur im Nachfilter, nicht als SQL-Parameter");

        var ohne = repo.sucheOcrTextAlleGebieteBlock("Postamt", "enthält", 0, 1000, new OcrSuchabbruch());
        assertEquals(5, ohne.treffer().size(), "ohne Jahrbereich unverändert alle Treffer");

        var nurVon = repo.sucheOcrTextAlleGebieteBlock("Postamt", "enthält", 1854, null, 0, 1000, new OcrSuchabbruch());
        assertEquals(List.of(3, 4), nurVon.treffer().stream().map(t -> t.getSeitenOCRID()).toList());

        var ueberDenArbeitsablauf = de.kluecki.ocr.OcrSuche.suche(repo, de.kluecki.ocr.OcrSuche.Anfrage.erste(
                "Postamt", "enthält", de.kluecki.ocr.OcrSuche.ALLE_GEBIETE, 1853, 1855), 0, null, null,
                new OcrSuchabbruch());
        assertEquals(2, ueberDenArbeitsablauf.treffer().size(), "der Arbeitsplatz gibt den Jahrbereich weiter");
    }

    @Test
    void jahrbereichsregelEntsprichtDerRegistriertenGebietsabfrage() {
        // COALESCE(JahrBis, Jahr, JahrVon) >= von  und  COALESCE(JahrVon, Jahr, JahrBis) <= bis
        assertTrue(SeitenOCRRepository.imJahrbereich(1850, null, null, null, null));
        assertTrue(SeitenOCRRepository.imJahrbereich(1850, null, null, 1850, 1850));
        assertFalse(SeitenOCRRepository.imJahrbereich(1849, null, null, 1850, null));
        assertFalse(SeitenOCRRepository.imJahrbereich(1851, null, null, null, 1850));
        assertTrue(SeitenOCRRepository.imJahrbereich(1840, 1840, 1860, 1855, 1856), "Zeitraum hat Vorrang vor Jahr");
        assertTrue(SeitenOCRRepository.imJahrbereich(null, 1850, null, 1850, 1850), "nur JahrVon");
        assertFalse(SeitenOCRRepository.imJahrbereich(null, null, null, 1850, null));
        assertFalse(SeitenOCRRepository.imJahrbereich(null, null, null, null, 1850));
    }
}
