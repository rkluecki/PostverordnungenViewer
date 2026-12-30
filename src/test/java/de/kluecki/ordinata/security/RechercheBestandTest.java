package de.kluecki.ordinata.security;

import de.kluecki.db.repository.OcrSuchabbruch;
import de.kluecki.db.repository.RechercheRepository;
import de.kluecki.recherche.Bestand;
import de.kluecki.recherche.Suchanfrage;
import de.kluecki.recherche.Suchkern;
import de.kluecki.recherche.Suchlauf;
import de.kluecki.recherche.Treffer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-SUCHE.02 (P3, P6): Suchlauf über Repository, Schutzhülle und Treiberattrappe. */
class RechercheBestandTest {

    @TempDir
    Path tmp;
    private FakeJdbc treiber;

    @BeforeEach
    void starte() throws Exception {
        treiber = FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
        SicherheitsStart.starte(new TestKonfiguration(tmp).schreibeDatei(),
                TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN), (url, p) -> treiber.verbindung(),
                Clock.systemDefaultZone());
        treiber.mehrzeilig.put(LeseAbfrage.OCRSUCHE_BAENDE.sql(), List.of(band(5), band(6)));
        treiber.mehrzeilig.put(LeseAbfrage.OCRSUCHE_BANDSEITEN.sql(), List.of(
                seite(1, "Prinz-\r\nbach", null), seite(2, "nichts", "Prinzbach"), seite(0, null, null)));
        Map<String, Object> e = band(5);
        e.putAll(Map.of("HeftEintragID", 11, "HeftID", 3, "HeftNummer", "7", "Titel", "Taxe Prinzbach", "SeiteVon", 4));
        treiber.mehrzeilig.put(LeseAbfrage.HEFTEINTRAG_SUCHBESTAND.sql(), List.of(e));
        Map<String, Object> i = new HashMap<>(e);
        i.putAll(Map.of("InhaltseinheitID", 21, "Ueberschrift", "Prinzbach", "LfdNr", 1));
        Map<String, Object> a = new HashMap<>(i);
        a.putAll(Map.of("InhaltseinheitID", 22, "ParentInhaltseinheitID", 21, "ElternUeberschrift", "Prinzbach"));
        treiber.mehrzeilig.put(LeseAbfrage.INHALTSEINHEIT_SUCHBESTAND.sql(), List.of(i, a));
    }

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    private static Map<String, Object> band(int id) {
        return new HashMap<>(Map.of("BandID", id, "Land", "Baden", "Jahr", 1860 + id));
    }

    private static Map<String, Object> seite(int id, String original, String korrigiert) {
        Map<String, Object> z = new HashMap<>(Map.of("SeitenOCRID", id, "BildIndex", id, "Dateiname", "s" + id + ".jpg"));
        z.put("OCRText", original);
        z.put("OCRTextKorrigiert", korrigiert);
        return z;
    }

    private static Suchlauf.Auftrag auftrag(Set<Treffer.Quelle> quellen) {
        return new Suchlauf.Auftrag(new Suchkern(Suchanfrage.lies("Prinzbach", Suchanfrage.Optionen.STANDARD)), quellen,
                b -> true, false, null);
    }

    @Test
    void alleQuellenMitStabilenKennungenUeberEineVerbindungUndNurLesend() {
        int vorher = treiber.signaturen.size();
        List<Suchlauf.Fortschritt> stand = new ArrayList<>();
        Suchlauf.Ergebnis e;
        try (Bestand b = new RechercheRepository(new OcrSuchabbruch())) {
            e = Suchlauf.starte(b, auftrag(EnumSet.allOf(Treffer.Quelle.class)), () -> { }, stand::add);
        }
        assertTrue(e.vollstaendig());
        assertEquals(4, e.seiten());
        assertEquals(2, e.ohneOcr());
        assertEquals(List.of("Baden 1865: 1", "Baden 1866: 1"), e.luecken());
        assertEquals(List.of("HEFTEINTRAG 11", "INHALTSEINHEIT 21", "ABSCHNITT 22", "OCR_KORRIGIERT 2", "OCR_KORRIGIERT 2",
                "OCR_ORIGINAL 1", "OCR_ORIGINAL 1"), e.treffer().stream()
                .sorted(java.util.Comparator.comparing(Treffer::klasse).thenComparing(Treffer::herkunft))
                .map(t -> t.herkunft() + " " + t.kennung())
                .sorted(java.util.Comparator.comparingInt(s -> List.of("H", "I", "A", "OCR_K", "OCR_O").indexOf(
                        s.startsWith("OCR") ? s.substring(0, 5) : s.substring(0, 1)))).toList());
        var abschnitt = e.treffer().stream().filter(t -> t.herkunft() == Treffer.Herkunft.ABSCHNITT).findFirst().orElseThrow().eintrag();
        assertEquals(List.of(3, 11, 21, 22), List.of(abschnitt.heftId(), abschnitt.heftEintragId(), abschnitt.inhaltId(), abschnitt.abschnittId()));
        assertEquals(e.treffer().size(), stand.stream().mapToInt(f -> f.neue().size()).sum(), "jeder Treffer genau einmal gemeldet");
        assertEquals(1, treiber.signaturen.subList(vorher, treiber.signaturen.size()).stream()
                .filter(s -> s.startsWith("Connection.setReadOnly")).count(), "eine Verbindung für den ganzen Lauf");
    }

    @Test
    void lesefehlerJeBandWirdFestgehaltenUndTotalausfallIstEinFehler() {
        treiber.ausfuehrungsFehler = new SQLTimeoutException("The query has timed out");
        try (Bestand b = new RechercheRepository(new OcrSuchabbruch())) {
            assertThrows(IllegalStateException.class, () -> Suchlauf.starte(b, auftrag(Set.of(Treffer.Quelle.OCR)), () -> { }, f -> { }));
        }
        // Fehler erst ab dem zweiten Band
        treiber.ausfuehrungsFehler = null;
        try (Bestand b = new RechercheRepository(new OcrSuchabbruch())) {
            var e = Suchlauf.starte(b, auftrag(Set.of(Treffer.Quelle.OCR)), () -> { }, f -> {
                if (f.baende() == 1) treiber.ausfuehrungsFehler = new SQLException("Verbindung unterbrochen");
            });
            assertFalse(e.vollstaendig());
            assertEquals("Baden 1866", e.fehler().getFirst().was());
            assertEquals(2, e.treffer().size(), "Treffer des ersten Bands bleiben");
        }
    }

    @Test
    void nachMehrerenUnlesbarenBaendenWirdNichtWeiterVersucht() {
        treiber.mehrzeilig.put(LeseAbfrage.OCRSUCHE_BAENDE.sql(), java.util.stream.IntStream.range(0, 10).mapToObj(RechercheBestandTest::band).toList());
        try (Bestand b = new RechercheRepository(new OcrSuchabbruch())) {
            int[] aufrufe = {0};
            var e = Suchlauf.starte(b, auftrag(Set.of(Treffer.Quelle.OCR)), () -> { }, f -> {
                aufrufe[0]++;
                treiber.ausfuehrungsFehler = new SQLException("Verbindung unterbrochen");
            });
            assertEquals(10, e.fehler().size(), "jeder ungelesene Band ist genannt");
            assertEquals(4, aufrufe[0], "Beginn und drei Versuche");
        }
    }

    @Test
    void abbruchIstKeinErgebnisUndKeinLesefehler() {
        var abbruch = new OcrSuchabbruch();
        try (Bestand b = new RechercheRepository(abbruch)) {
            assertThrows(CancellationException.class, () -> Suchlauf.starte(b, auftrag(Set.of(Treffer.Quelle.OCR)), () -> { },
                    f -> {
                        if (f.baende() == 1) abbruch.abbrechen();
                    }));
        }
    }
}
