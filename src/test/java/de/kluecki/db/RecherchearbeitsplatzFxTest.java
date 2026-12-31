package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.model.SeitenOCR;
import de.kluecki.db.repository.OcrSuchabbruch;
import de.kluecki.db.repository.SeitenOCRRepository;
import de.kluecki.recherche.Bestand;
import de.kluecki.recherche.Bestand.Band;
import de.kluecki.recherche.Bestand.Eintrag;
import de.kluecki.recherche.Bestand.Seite;
import de.kluecki.recherche.Bestand.Seitenort;
import de.kluecki.recherche.Bestand.Stufe;
import de.kluecki.recherche.Suchanfrage;
import de.kluecki.recherche.Suchkern;
import de.kluecki.recherche.Treffer;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.stage.Screen;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** ORD-R05.2: Recherchearbeitsplatz mit Attrappen für Suchdienst und Hauptfenster, in einer Szene mit Skins. */
class RecherchearbeitsplatzFxTest {

    @BeforeAll
    static void toolkit() throws InterruptedException {
        assumeFalse(GraphicsEnvironment.isHeadless());
        CountDownLatch bereit = new CountDownLatch(1);
        try {
            Platform.startup(bereit::countDown);
        } catch (IllegalStateException bereitsGestartet) {
            Platform.runLater(bereit::countDown);
        }
        assertTrue(bereit.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    static final Band BAND7 = new Band(7, "Baden", 1838, null, null, "Regierungsblatt");
    static final Band BAND8 = new Band(8, "Baden", 1853, null, null, null);
    static final Band BAND9 = new Band(9, "Bayern", null, 1850, 1855, null);

    /** Steuerbare Attrappe: Bestand im Speicher, Blockade und Lesefehler je Band. */
    static final class Dienst implements Recherchearbeitsplatz.Suchdienst {
        final List<Band> baende = new ArrayList<>(List.of(BAND7, BAND8, BAND9));
        final List<Eintrag> hefteintraege = new ArrayList<>();
        final List<Eintrag> inhalte = new ArrayList<>();
        final java.util.Map<Integer, List<Seite>> seiten = new java.util.HashMap<>();
        final java.util.Set<Integer> unlesbar = new java.util.HashSet<>();
        volatile RuntimeException fehler;
        volatile RuntimeException inhaltsfehler;
        /** Hält den Lauf vor dem genannten Band an. */
        volatile CountDownLatch sperre;
        volatile int sperreVorBand = 7;
        volatile CountDownLatch ocrSperre;
        volatile CountDownLatch bildSperre;
        final CountDownLatch ocrGestartet = new CountDownLatch(1);
        final CountDownLatch bildGestartet = new CountDownLatch(1);
        final List<Integer> gelesen = new CopyOnWriteArrayList<>();
        final List<OcrSuchabbruch> abbrueche = new CopyOnWriteArrayList<>();
        final java.util.concurrent.atomic.AtomicInteger offen = new java.util.concurrent.atomic.AtomicInteger();
        final List<File> bilder;

        Dienst(List<File> bilder) {
            this.bilder = bilder;
            seiten.put(7, List.of(seite(1, "s001.jpg", null), seite(2, "s002.jpg", null), seite(3, "s003.jpg", null),
                    seite(4, "k004.jpg", "Korrigiert: Postamt, Postamt, Postamt.")));
            seiten.put(8, List.of(seite(11, "t001.jpg", null), new Seite(new Seitenort(0, 2, "t002.jpg", null), null, null)));
            seiten.put(9, List.of(seite(21, "u001.jpg", null)));
        }

        private static Seite seite(int id, String datei, String korrigiert) {
            return new Seite(new Seitenort(id, id % 10, datei, String.valueOf(id)), text(datei), korrigiert);
        }

        static String text(String datei) {
            return "Seite " + datei + ": Das Postamt und noch ein Postamt.";
        }

        private void warte(CountDownLatch l) throws InterruptedException {
            if (l != null) {
                assertTrue(l.await(10, TimeUnit.SECONDS));
            }
        }

        @Override
        public Bestand bestand(OcrSuchabbruch abbruch) {
            abbrueche.add(abbruch);
            offen.incrementAndGet();
            return new Bestand() {
                private <T> T pruefe(T wert, RuntimeException f) {
                    if (f != null) throw f;
                    return wert;
                }

                @Override public List<Band> baende() { return pruefe(baende, fehler); }
                @Override public List<Eintrag> hefteintraege() { return pruefe(hefteintraege, fehler); }
                @Override public List<Eintrag> inhalte() { return pruefe(inhalte, fehler != null ? fehler : inhaltsfehler); }

                @Override
                public void seiten(int bandId, Consumer<Seite> verarbeite) {
                    gelesen.add(bandId);
                    CountDownLatch l = bandId == sperreVorBand ? sperre : null;
                    // wie Statement.cancel(): ein Abbruch beendet die blockierte Anweisung
                    try {
                        while (l != null && !l.await(10, TimeUnit.MILLISECONDS)) {
                            if (abgebrochen(abbruch)) throw new CancellationException();
                        }
                    } catch (InterruptedException | ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                    if (unlesbar.contains(bandId)) throw new IllegalStateException("Testlesefehler");
                    seiten.getOrDefault(bandId, List.of()).forEach(verarbeite);
                }

                @Override public void close() { offen.decrementAndGet(); }
            };
        }

        @Override
        public SeitenOCR ocrSeite(int bandId, String dateiname) throws Exception {
            ocrGestartet.countDown();
            warte(ocrSperre);
            SeitenOCR seite = new SeitenOCR();
            var s = seiten.get(bandId).stream().filter(x -> x.ort().dateiname().equals(dateiname)).findFirst().orElseThrow();
            seite.setDateiname(dateiname);
            seite.setOcrText(s.original());
            seite.setOcrTextKorrigiert(s.korrigiert());
            return seite;
        }

        @Override
        public List<File> bilder(String gebiet, int bandId) throws Exception {
            bildGestartet.countDown();
            warte(bildSperre);
            return bilder;
        }
    }

    static final class Hauptfenster implements Recherchearbeitsplatz.Kontext {
        final List<Treffer> geoeffnet = new ArrayList<>();
        final List<Integer> fundstellen = new ArrayList<>();
        Suchkern kern;

        String gebiet = "Baden";
        int bandId = 7;

        @Override public String gebiet() { return gebiet; }
        @Override public int bandId() { return bandId; }
        @Override public List<String> gebiete() { return List.of("Baden", "Bayern"); }
        @Override public void oeffne(Treffer treffer, Suchkern kern, int fundstelle) {
            geoeffnet.add(treffer);
            fundstellen.add(fundstelle);
            this.kern = kern;
        }
    }

    private Dienst dienst;
    private Hauptfenster haupt;
    private Recherchearbeitsplatz platz;
    private Scene szene;

    @BeforeEach
    void aufbau() throws Throwable {
        List<File> bilder = List.of(new File("s001.jpg"), new File("s002.jpg"), new File("S003.JPG"), new File("k004.jpg"));
        dienst = new Dienst(bilder);
        haupt = new Hauptfenster();
        aufFx(() -> {
            platz = new Recherchearbeitsplatz(null, haupt, dienst,
                    new Seitenvorschau(datei -> new WritableImage(40, 60)));
            szene = new Scene(platz.wurzel(), 1280, 720);
            szene.getStylesheets().add(Gestaltung.stylesheetUrl());
            szene.getRoot().applyCss();
            szene.getRoot().layout();
        });
    }

    @AfterEach
    void abbau() throws Throwable {
        if (dienst.sperre != null) dienst.sperre.countDown();
        if (dienst.ocrSperre != null) dienst.ocrSperre.countDown();
        if (dienst.bildSperre != null) dienst.bildSperre.countDown();
        aufFx(() -> platz.close());
    }

    private static Eintrag eintrag(Stufe stufe, int id, String titel, int seite) {
        boolean tief = stufe != Stufe.HEFTEINTRAG;
        return new Eintrag(stufe, BAND7, 1, "2", tief ? 5 : id, tief ? (stufe == Stufe.ABSCHNITT ? 50 : id) : null,
                stufe == Stufe.ABSCHNITT ? id : null, tief ? "Verordnung" : null, "3", titel,
                tief ? null : java.time.LocalDate.of(1865, 2, 2), "Taxe", tief ? null : "Vermutung: Kurswechsel", seite, seite + 1);
    }

    private void suche(String begriff) {
        platz.suchfeld().setText(begriff);
        platz.suchtaste().fire();
    }

    private void sucheUndWarte(String begriff) throws Throwable {
        aufFx(() -> suche(begriff));
        warteBis(() -> !platz.laeuftProperty().get());
    }

    private List<Integer> kennungen() {
        return platz.tabelle().getItems().stream().map(Treffer::kennung).toList();
    }

    private void layout() {
        szene.getRoot().applyCss();
        szene.getRoot().layout();
    }

    // ------------------------------------------------------------------ Suchlauf: Fortschritt, Abbruch, Vollständigkeit

    @Test
    void trefferErscheinenWaehrendDesLaufsUndAbbruchBehaeltSie() throws Throwable {
        dienst.sperre = new CountDownLatch(1);
        dienst.sperreVorBand = 9;
        aufFx(() -> {
            platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.ALLE);
            suche("Postamt");
            assertTrue(platz.laeuftProperty().get());
            assertTrue(platz.fortschritt().isVisible());
            assertFalse(platz.abbruchtaste().isDisabled());
        });
        warteBis(() -> platz.status().getText().startsWith("Band 2 von 3"));
        aufFx(() -> {
            layout();
            assertEquals(List.of(1, 2, 3, 4, 11), kennungen(), "Treffer vor Abschluss sichtbar");
            assertEquals("Band 2 von 3 · 5 Treffer bisher · 5 Seiten durchsucht", platz.status().getText());
            assertEquals(2 / 3.0, platz.fortschritt().getProgress(), 0.001);
            platz.tabelle().getSelectionModel().select(1);
            abbild("01_suche_laeuft");
            platz.abbruchtaste().fire();
            assertFalse(platz.laeuftProperty().get());
            assertEquals("Abgebrochen nach Band 2 von 3 – Ergebnis unvollständig · 5 Treffer", platz.status().getText());
            assertTrue(platz.status().getStyleClass().contains("ord-meldung-warnung"));
            assertEquals(5, platz.tabelle().getItems().size());
            assertEquals(2, platz.tabelle().getSelectionModel().getSelectedItem().kennung(), "Auswahl bleibt");
            assertTrue(platz.erneutTaste().isVisible());
            layout();
            abbild("02_suche_abgebrochen");
        });
        assertTrue(abgebrochen(dienst.abbrueche.getFirst()), "Abbruchsignal erreicht die laufende SQL-Anweisung");
        warteBis(() -> dienst.offen.get() == 0);

        dienst.sperre = null;
        aufFx(() -> platz.erneutTaste().fire());
        warteBis(() -> !platz.laeuftProperty().get());
        aufFx(() -> {
            assertEquals(6, platz.tabelle().getItems().size());
            assertEquals("6 Treffer · 6 Seiten durchsucht, 1 ohne OCR-Text · alle Gebiete", platz.status().getText());
            assertTrue(platz.einzelheitenTaste().isVisible(), "Seiten ohne OCR-Text werden ausgewiesen");
            assertFalse(platz.erneutTaste().isVisible());
        });
    }

    @Test
    void neueSucheErsetztDieLaufendeUndNurDasNeuesteErgebnisGilt() throws Throwable {
        dienst.sperre = new CountDownLatch(1);
        aufFx(() -> suche("Postamt"));
        warteBis(() -> !dienst.gelesen.isEmpty());
        var erste = dienst.sperre;
        dienst.sperre = null;
        sucheUndWarte("s002");
        erste.countDown();
        Thread.sleep(100);
        aufFx(() -> assertEquals(List.of(2), kennungen()));
        assertTrue(abgebrochen(dienst.abbrueche.getFirst()), "die überholte Suche wurde abgebrochen");
        warteBis(() -> dienst.offen.get() == 0);
    }

    @Test
    void nichtLesbarerBandMachtDasErgebnisSichtbarUnvollstaendig() throws Throwable {
        dienst.unlesbar.add(8);
        aufFx(() -> platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.ALLE));
        sucheUndWarte("Postamt");
        aufFx(() -> {
            assertEquals(5, platz.tabelle().getItems().size(), "Treffer der übrigen Bände bleiben");
            assertTrue(platz.status().getText().startsWith("Baden 1853 nicht lesbar – Ergebnis unvollständig · 5 Treffer"),
                    platz.status().getText());
            assertTrue(platz.status().getStyleClass().contains("ord-meldung-warnung"));
            assertTrue(platz.einzelheitenTaste().isVisible());
            layout();
            abbild("03_band_nicht_lesbar");
        });
        sucheUndWarte("gibtesnicht");
        aufFx(() -> {
            assertFalse(platz.status().getText().startsWith("Keine Treffer"), "nie „keine Treffer“ bei Lesefehler");
            assertTrue(platz.tabelle().getPlaceholder().getStyleClass().contains("ord-listenzustand-fehler"));
        });
    }

    @Test
    void ladenLeerUndFehlerSindUnterscheidbar() throws Throwable {
        sucheUndWarte("nichts");
        aufFx(() -> {
            assertFalse(platz.tabelle().getPlaceholder().getStyleClass().contains("ord-listenzustand-fehler"));
            assertTrue(platz.status().getText().startsWith("Keine Treffer · 4 Seiten durchsucht"));
            assertTrue(platz.status().getStyleClass().contains("ord-meldung-neutral"));
        });
        dienst.fehler = new IllegalStateException("Verbindung unterbrochen");
        sucheUndWarte("kaputt");
        aufFx(() -> {
            Node fehler = platz.tabelle().getPlaceholder();
            assertTrue(fehler.getStyleClass().contains("ord-listenzustand-fehler"), "Fehler ist kein leeres Ergebnis");
            assertTrue(platz.status().getText().startsWith("Suche fehlgeschlagen"));
            assertTrue(platz.status().getStyleClass().contains("ord-meldung-fehler"));
            assertNotNull(fehler.lookup(".button"), "Erneut laden");
        });
    }

    // ------------------------------------------------------------------ Quellen, Klassen, Filter, Bereiche

    private void gemischterBestand() {
        dienst.hefteintraege.add(eintrag(Stufe.HEFTEINTRAG, 5, "Postordnung für Prinzbach", 2));
        dienst.inhalte.add(eintrag(Stufe.INHALTSEINHEIT, 50, "Taxe Prinzbach", 2));
        dienst.inhalte.add(eintrag(Stufe.ABSCHNITT, 60, "Bote nach Prinzbach", 3));
        dienst.seiten.put(7, List.of(
                new Seite(new Seitenort(1, 1, "s001.jpg", "1"), "Bote von Lahr nach Prinz\nbach täglich.", null),
                new Seite(new Seitenort(2, 2, "s002.jpg", "2"), "Der Bote geht von Lahr nach Prinz-\nbach und zurück.", null),
                new Seite(new Seitenort(3, 3, "s003.jpg", "3"), "Von Lahr nach Prinzbach.", "Von Lahr nach Prinzbach, 3 kr."),
                new Seite(new Seitenort(4, 4, "k004.jpg", "4"), "Pnnzbach", "Prinzbach und Lahr")));
    }

    @Test
    void gemeinsameListeOrdnetNachKlasseUndFiltertOhneNeueSuche() throws Throwable {
        gemischterBestand();
        sucheUndWarte("Prinzbach");
        aufFx(() -> {
            layout();
            assertEquals(List.of("Hefteintrag", "Inhaltseinheit", "Abschnitt", "OCR-korrigiert", "OCR-korrigiert",
                    "OCR-Original", "OCR-Original"), platz.tabelle().getItems().stream()
                    .map(t -> t.herkunft().text()).toList());
            assertEquals(List.of("wörtlich", "wörtlich", "wörtlich", "wörtlich · Original + korrigiert", "wörtlich",
                    "normalisiert: am Zeilenende getrennt", "Trennung vermutet: kein Trennstrich im Text"),
                    platz.tabelle().getItems().stream().map(Treffer::suchgrund).toList());
            assertEquals(List.of("Alle 7", "Hefteinträge 1", "Inhaltseinheiten 1", "Abschnitte 1", "OCR-Text 4"),
                    platz.filterwahl().getToggles().stream().map(t -> ((javafx.scene.control.ToggleButton) t).getText()).toList());
            platz.tabelle().getSelectionModel().select(5);
        });
        warteBis(() -> platz.trefferkontext().angezeigterText().contains("Prinz-\nbach"));
        aufFx(() -> {
            layout();
            assertEquals(1, platz.trefferkontext().anzahlMarkierungen());
            assertEquals("Suchgrund: normalisiert: am Zeilenende getrennt", platz.trefferkontext().suchgrund());
            assertEquals("Fundstelle 1 / 1", platz.trefferkontext().positionstext());
            abbild("04_gemeinsame_trefferliste");
            platz.tabelle().getSelectionModel().select(6);
        });
        warteBis(() -> platz.trefferkontext().angezeigterText().contains("täglich"));
        aufFx(() -> {
            layout();
            abbild("05_trennung_vermutet");
            int laeufe = dienst.abbrueche.size();
            platz.filterwahl().selectToggle(platz.filterwahl().getToggles().get(4));
            assertEquals(4, platz.tabelle().getItems().size());
            assertEquals(1, platz.tabelle().getSelectionModel().getSelectedItem().kennung(), "Auswahl bleibt im Filter");
            assertEquals(laeufe, dienst.abbrueche.size(), "Filter sucht nicht neu");
        });
    }

    @Test
    void suchquellenEinzelnWaehlbarUndForschungsnotizNurAufWunsch() throws Throwable {
        gemischterBestand();
        aufFx(() -> {
            platz.quelle(Treffer.Quelle.OCR).setSelected(false);
            platz.quelle(Treffer.Quelle.INHALTE).setSelected(false);
        });
        sucheUndWarte("Prinzbach");
        aufFx(() -> {
            assertEquals(List.of(5, 60), kennungen());
            assertEquals("2 Treffer · aktueller Band", platz.status().getText());
        });
        assertTrue(dienst.gelesen.isEmpty(), "OCR-Text wird nicht gelesen");
        sucheUndWarte("02.02.1865");
        aufFx(() -> assertEquals(List.of(5), kennungen()));
        sucheUndWarte("Kurswechsel");
        aufFx(() -> {
            assertEquals(List.of(), kennungen());
            ((javafx.scene.control.CheckBox) platz.wurzel().lookupAll(".check-box").stream()
                    .filter(k -> ((javafx.scene.control.CheckBox) k).getText().equals("Forschungsnotizen"))
                    .findFirst().orElseThrow()).setSelected(true);
        });
        sucheUndWarte("Kurswechsel");
        aufFx(() -> {
            assertEquals("wörtlich · nur in der Forschungsnotiz", platz.tabelle().getItems().getFirst().suchgrund());
            for (var q : Treffer.Quelle.values()) platz.quelle(q).setSelected(false);
            suche("Lahr");
            assertEquals("Bitte mindestens eine Suchquelle auswählen.", platz.status().getText());
            assertEquals(1, platz.tabelle().getItems().size(), "das bisherige Ergebnis bleibt stehen");
        });
    }

    @Test
    void fehlendesAbschnittsschemaMeldetUnvollstaendigStattLeer() throws Throwable {
        gemischterBestand();
        dienst.inhaltsfehler = new IllegalStateException("Spalte fehlt");
        sucheUndWarte("Prinzbach");
        aufFx(() -> {
            assertEquals(5, platz.tabelle().getItems().size());
            assertTrue(platz.status().getText().startsWith(
                    "Inhaltseinheiten und Abschnitte nicht lesbar – Ergebnis unvollständig"), platz.status().getText());
        });
    }

    @Test
    void bereichUndJahreWirkenUndDerGeoeffneteBandKommtZuerst() throws Throwable {
        haupt.bandId = 9;
        aufFx(() -> platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.ALLE));
        sucheUndWarte("Postamt");
        assertEquals(List.of(9, 7, 8), dienst.gelesen);
        aufFx(() -> {
            assertEquals(List.of(1, 2, 3, 4, 11, 21), kennungen(), "endgültige Reihenfolge nach Gebiet, Jahr, Seite");
            platz.jahrVon().setText("1853");
            platz.jahrBis().setText("1854");
        });
        dienst.gelesen.clear();
        sucheUndWarte("Postamt");
        assertEquals(List.of(9, 8), dienst.gelesen);
        aufFx(() -> {
            assertTrue(platz.status().getText().endsWith("alle Gebiete, Jahre 1853–1854"), platz.status().getText());
            platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.GEBIET);
            platz.gebietswahl().setValue("Baden");
        });
        dienst.gelesen.clear();
        sucheUndWarte("Postamt");
        assertEquals(List.of(8), dienst.gelesen);
        aufFx(() -> {
            platz.jahrVon().setText("1860");
            suche("Postamt");
            assertTrue(platz.status().getText().contains("darf nicht größer"));
            platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.BAND);
            assertTrue(platz.jahrVon().isDisabled(), "beim Band sichtbar abgeschaltet statt stillschweigend ignoriert");
        });
        dienst.gelesen.clear();
        sucheUndWarte("Postamt");
        assertEquals(List.of(9), dienst.gelesen);
    }

    @Test
    void bandjahrWirdNieFilterUndBewussteOffeneGrenzenBleiben() throws Throwable {
        aufFx(() -> {
            platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.GEBIET);
            assertEquals("Baden", platz.gebietswahl().getValue());
            assertEquals("", platz.jahrVon().getText());
            platz.jahrVon().setText("1838"); // bewusst gleich dem Bandjahr
            platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.BAND);
            assertEquals("", platz.jahrVon().getText());
            platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.ALLE);
            assertEquals("1838", platz.jahrVon().getText());
            assertEquals("", platz.jahrBis().getText());
        });
        sucheUndWarte("Post");
        aufFx(() -> {
            assertTrue(platz.status().getText().contains("1838–…"));
            platz.neueSuche();
            assertEquals("1838", platz.jahrVon().getText());
        });
    }

    @Test
    void mehrjahresbandMitOffenenGrenzen() {
        assertTrue(SeitenOCRRepository.imJahrbereich(1838, 1838, 1842, 1842, null));
        assertTrue(SeitenOCRRepository.imJahrbereich(1838, 1838, 1842, null, 1838));
        assertFalse(SeitenOCRRepository.imJahrbereich(1838, 1838, 1842, 1843, null));
        assertFalse(SeitenOCRRepository.imJahrbereich(1838, 1838, 1842, null, 1837));
    }

    // ------------------------------------------------------------------ ORD-SUCHE.03: Schreibung und Suchassistent

    private void ladeVarianten() throws Throwable {
        aufFx(() -> platz.ladeVarianten(Path.of("src/test/resources/recherche/ortsnamenvarianten.tsv")));
        warteBis(() -> platz.variantenstand().getText().contains("belegte Schreibweisen"));
    }

    @Test
    void klasseUndBegruendungBleibenImKontextUndNachDemOriginalsprung() throws Throwable {
        String text = "Der Bote nach Prinsbach,\nvon Brunspach über Lahr\nund von Prinz-\nbach bis Kehl. Haltestelle Prinz\nbach.";
        dienst.seiten.put(7, List.of(new Seite(new Seitenort(1, 1, "s001.jpg", "1"), text, null),
                new Seite(new Seitenort(2, 2, "s002.jpg", "2"), "Taxe Brunspach 4 kr.", null),
                new Seite(new Seitenort(3, 3, "s003.jpg", "3"), "Taxe Prinspach 4 kr.", null),
                new Seite(new Seitenort(4, 4, "k004.jpg", "4"), "Pnnzbach", "Taxe Prinzbach 4 kr.")));
        ladeVarianten();
        aufFx(() -> {
            platz.toleranz().setValue(2);
            platz.varianten().setSelected(true);
        });
        sucheUndWarte("Prinzbach");
        aufFx(() -> {
            assertEquals(List.of(4, 1, 2, 3), kennungen(), "wörtlich, normalisiert, Variante, Näherung");
            assertTrue(platz.status().getText().startsWith("4 Treffer (davon belegte Varianten: 1, Näherungen: 1)"),
                    platz.status().getText());
            assertTrue(platz.status().getText().endsWith("Abweichungen je Wort bis 2, mit belegten Varianten"));
            assertTrue(platz.einzelheitenTaste().isVisible());
            platz.tabelle().getSelectionModel().select(1);
        });
        warteBis(() -> platz.trefferkontext().angezeigterText().contains("Bote"));
        var gruende = List.of("Näherung: „Prinsbach“, 1 Abweichung von „Prinzbach“",
                "belegte Variante: „Brunspach“ zu Prinzbach (Baden, Ort 12), belegt", "normalisiert: am Zeilenende getrennt",
                "Trennung vermutet: kein Trennstrich im Text");
        aufFx(() -> {
            layout();
            assertEquals(text, platz.trefferkontext().angezeigterText(), "Originaltext unverändert");
            assertEquals("Fundstelle 3 / 4", platz.trefferkontext().positionstext(), "beginnt bei der besten Fundstelle");
            abbild("01_klassen_im_kontext");
            for (int i : new int[] {2, 3, 0, 1}) {
                assertEquals(i, platz.trefferkontext().aktuelleFundstelle());
                assertTrue(platz.trefferkontext().suchgrund().startsWith("Suchgrund: " + gruende.get(i)),
                        platz.trefferkontext().suchgrund());
                if (i != 1) platz.trefferkontext().weiterTaste().fire();
            }
            layout();
            abbild("02_belegte_variante");
            platz.imHauptfensterTaste().fire();
            assertEquals(List.of(1), haupt.fundstellen);
            var app = new PostverordnungenApp();
            var feld = new javafx.scene.control.TextArea();
            var info = new javafx.scene.control.Label();
            var seite = new SeitenOCR();
            seite.setOcrText(text);
            try {
                var art = PostverordnungenApp.class;
                for (var f : Map.of("txtOcrText", feld, "lblOcrTrefferInfo", info, "aktuelleSeitenOCR", seite).entrySet()) {
                    var ziel = art.getDeclaredField(f.getKey());
                    ziel.setAccessible(true);
                    ziel.set(app, f.getValue());
                }
                var anzeigen = art.getDeclaredMethod("zeigeOcrSuchfundstelle", Treffer.class, Suchkern.class, int.class);
                anzeigen.setAccessible(true);
                anzeigen.invoke(app, haupt.geoeffnet.getFirst(), haupt.kern, haupt.fundstellen.getFirst());
                var weiter = art.getDeclaredMethod("markiereNaechstenOcrTreffer");
                weiter.setAccessible(true);
                var stellen = List.of("Prinsbach", "Brunspach", "Prinz-\nbach", "Prinz\nbach");
                for (int i : new int[] {1, 2, 3, 0}) {
                    assertEquals(stellen.get(i), feld.getSelectedText());
                    assertTrue(info.getText().startsWith(gruende.get(i)), info.getText());
                    weiter.invoke(app);
                }
                assertEquals(text, feld.getText());
            } catch (ReflectiveOperationException fehler) {
                throw new AssertionError(fehler);
            }
            platz.tabelle().getSelectionModel().select(3);
        });
        warteBis(() -> platz.trefferkontext().angezeigterText().contains("Prinspach"));
        aufFx(() -> {
            layout();
            abbild("03_naeherung");
        });
    }

    @Test
    void herabgesetzteToleranzUndOrtswahlSindVorDerSucheSichtbar() throws Throwable {
        aufFx(() -> {
            assertEquals(0, platz.toleranz().getValue(), "Standard: genaue Suche");
            assertFalse(platz.schreibhinweis().isVisible());
            platz.toleranz().setValue(2);
            platz.suchfeld().setText("Lahr Prinzbach");
            assertEquals("Weniger Abweichungen als eingestellt – „Lahr“: höchstens 1 (4 Buchstaben)",
                    platz.schreibhinweis().getText());
            assertTrue(platz.schreibhinweis().isVisible());
            assertTrue(platz.schreibhinweis().getStyleClass().contains("ord-meldung-warnung"));
            platz.varianten().setSelected(true);
            platz.suchtaste().fire();
            assertTrue(platz.status().getText().contains("zuerst eine Variantendatei"), "keine stille Suche ohne Varianten");
        });
        ladeVarianten();
        dienst.seiten.put(7, List.of(new Seite(new Seitenort(1, 1, "s001.jpg", "1"), "Post nach Nova Civitas", null)));
        aufFx(() -> {
            platz.toleranz().setValue(0);
            platz.suchfeld().setText("Neustadt");
            assertTrue(platz.schreibhinweis().getText().contains("bitte Ort wählen"));
            assertTrue(platz.ortswahl().isVisible());
            assertEquals(List.of("„Neustadt“ bezeichnet:", "Neustadt (Baden, Ort 50)", "Neustadt (Sachsen, Ort 51)",
                    "ohne ausdrückliche Wahl"), platz.ortswahl().getItems().stream().map(MenuItem::getText).toList());
            layout();
            abbild("04_ortswahl");
        });
        sucheUndWarte("Neustadt");
        aufFx(() -> {
            assertEquals(List.of(), kennungen(), "ohne Ortswahl keine Variante");
            platz.ortswahl().getItems().get(1).fire();
            assertEquals("„Neustadt“ = Neustadt (Baden, Ort 50): auch Nova Civitas", platz.schreibhinweis().getText());
        });
        sucheUndWarte("Neustadt");
        aufFx(() -> {
            assertEquals(List.of(1), kennungen());
            assertTrue(platz.tabelle().getItems().getFirst().suchgrund().startsWith("belegte Variante: „Nova Civitas“"));
            platz.ladeVarianten(Path.of("pom.xml"));
        });
        warteBis(() -> platz.variantenstand().getText().startsWith("Variantendatei nicht übernommen"));
        aufFx(() -> assertTrue(platz.variantenstand().getText().endsWith("Die bisherige Datei bleibt in Gebrauch.")));
    }

    @Test
    void vorschlagErscheintNurNachVollstaendigemNulltrefferUndSuchtErstNachAuswahl() throws Throwable {
        dienst.seiten.put(7, List.of(new Seite(new Seitenort(1, 1, "s001.jpg", "1"), "Bote nach Prinsbach", null),
                new Seite(new Seitenort(2, 2, "s002.jpg", "2"), "von Prinsbach und Prinspach", null)));
        sucheUndWarte("Prinzbach");
        aufFx(() -> {
            layout();
            assertEquals(0, platz.tabelle().getItems().size(), "Vorschläge zählen nicht als Treffer");
            assertTrue(platz.status().getText().startsWith("Keine Treffer · 2 Seiten durchsucht"));
            assertEquals(List.of("Prinsbach (2)", "Prinspach (1)"), vorschlaege().stream().map(Button::getText).toList());
            assertEquals(1, dienst.abbrueche.size(), "keine automatische Mitsuche");
            abbild("05_suchassistent");
            vorschlaege().getFirst().fire();
            assertEquals("Prinsbach", platz.suchfeld().getText());
        });
        warteBis(() -> !platz.laeuftProperty().get());
        aufFx(() -> {
            assertEquals(List.of(1, 2), kennungen());
            assertEquals("wörtlich", platz.tabelle().getItems().getFirst().suchgrund());
            platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.ALLE);
        });
        dienst.unlesbar.add(8);
        sucheUndWarte("Prinzbach");
        aufFx(() -> {
            layout();
            assertEquals(List.of(), vorschlaege(), "Lesefehler: kein Vorschlag");
            assertTrue(platz.status().getText().contains("Ergebnis unvollständig"));
        });
        dienst.unlesbar.clear();
        dienst.sperre = new CountDownLatch(1);
        dienst.sperreVorBand = 9;
        aufFx(() -> suche("Prinzbach"));
        warteBis(() -> platz.status().getText().startsWith("Band 2 von 3"));
        aufFx(() -> {
            platz.abbruchtaste().fire();
            layout();
            assertEquals(List.of(), vorschlaege(), "Abbruch: kein Vorschlag");
            assertTrue(platz.status().getText().startsWith("Abgebrochen nach Band 2 von 3"));
        });
    }

    private List<Button> vorschlaege() {
        return platz.wurzel().lookupAll(".ord-suchvorschlag").stream().map(Button.class::cast).toList();
    }

    @Test
    void erweiterteOptionenBleibenImSchmalenFensterBedienbar() throws Throwable {
        ladeVarianten();
        aufFx(() -> {
            platz.toleranz().setValue(3);
            platz.varianten().setSelected(true);
            platz.suchfeld().setText("\"Lahr nach Prinzbach\" Neustadt");
            platz.wurzel().resize(900, 560);
            layout();
            for (var r : List.of(platz.toleranz(), platz.varianten(), platz.ortswahl())) {
                assertTrue(r.localToScene(r.getBoundsInLocal()).getMaxX() <= 900 && r.getWidth() >= r.prefWidth(-1) - 1,
                        r.toString());
            }
            assertTrue(platz.tabelle().getHeight() > 150, "Trefferliste bleibt nutzbar");
            abbild("06_schmales_fenster");
        });
    }

    // ------------------------------------------------------------------ Eingabe

    @Test
    void eingabefehlerWerdenVorDerSucheErklaertUndDieAnfrageWirdZurueckgelesen() throws Throwable {
        sucheUndWarte("Postamt");
        int laeufe = dienst.abbrueche.size();
        aufFx(() -> {
            suche("(Lahr ODER");
            assertTrue(platz.verstanden().getText().contains("Nach ODER fehlt"), platz.verstanden().getText());
            assertTrue(platz.status().getText().startsWith("Suche nicht gestartet"));
            assertEquals(4, platz.tabelle().getItems().size(), "das bisherige Ergebnis bleibt stehen");
            layout();
            abbild("06_eingabefehler");
            suche("Wort ".repeat(51));
            assertTrue(platz.status().getText().contains("höchstens 50"));
            platz.suchfeld().setText("Lahr ODER Biberach Porto");
            assertEquals("Verstanden als: „Lahr“ ODER („Biberach“ UND „Porto“)", platz.verstanden().getText());
            platz.suchfeld().setText("Lahr Porto");
            platz.suchfeld().selectRange(4, 5);
            platz.verknuepfen().getItems().stream().filter(m -> m.getText() != null && m.getText().startsWith("NAHE/5"))
                    .findFirst().orElseThrow().fire();
            assertEquals("Lahr NAHE/5 Porto", platz.suchfeld().getText());
        });
        assertEquals(laeufe, dienst.abbrueche.size(), "ungültige Eingaben starten keine Suche");
    }

    @Test
    void blaetternZeigtAlleTrefferGenauEinmalOhneNeueSuche() throws Throwable {
        int anzahl = Recherchearbeitsplatz.TREFFER_JE_SEITE * 2 + 7;
        dienst.seiten.put(7, java.util.stream.IntStream.rangeClosed(1, anzahl).mapToObj(i ->
                new Seite(new Seitenort(i, i, "s" + i + ".jpg", null), "Postamt", null)).toList());
        sucheUndWarte("Postamt");
        List<Integer> gesehen = new ArrayList<>();
        aufFx(() -> {
            assertTrue(platz.status().getText().startsWith("2.007 Treffer"), platz.status().getText());
            assertTrue(platz.vorherigeTreffer().isDisabled());
            while (true) {
                gesehen.addAll(kennungen());
                if (platz.weitereTreffer().isDisabled()) break;
                platz.weitereTreffer().fire();
            }
            assertEquals(7, platz.tabelle().getItems().size());
            platz.vorherigeTreffer().fire();
            assertEquals(1001, kennungen().getFirst());
        });
        assertEquals(java.util.stream.IntStream.rangeClosed(1, anzahl).boxed().toList(), gesehen);
        assertEquals(1, dienst.abbrueche.size(), "Blättern sucht nicht neu");
    }

    // ------------------------------------------------------------------ Einfach- und Doppelklick, Seitenidentität

    @Test
    void einfachklickZeigtKontextUndOriginalseiteDoppelklickSpringtGenauEinmal() throws Throwable {
        sucheUndWarte("Postamt");
        aufFx(() -> {
            layout();
            klicke(zeile(platz.tabelle(), 2), 1);
        });
        warteBis(() -> platz.trefferkontext().angezeigterText().contains("s003.jpg") && platz.vorschau().index() == 2);
        aufFx(() -> {
            layout();
            assertEquals(2, platz.trefferkontext().anzahlMarkierungen(), "alle Fundstellen markiert");
            assertEquals("Fundstelle 1 / 2", platz.trefferkontext().positionstext());
            platz.trefferkontext().weiterTaste().fire();
            assertEquals(1, platz.trefferkontext().aktuelleFundstelle());
            assertEquals("S003.JPG", platz.vorschau().datei().getName(), "Seitenidentität über den Dateinamen");
            assertNotNull(platz.vorschau().angezeigtesBild());
            assertTrue(haupt.geoeffnet.isEmpty(), "Einfachklick springt nicht im Hauptfenster");
            klicke(zeile(platz.tabelle(), 2), 2);
            assertEquals(1, haupt.geoeffnet.size(), "Doppelklick: genau ein Sprung");
            assertSame(platz.tabelle().getItems().get(2), haupt.geoeffnet.getFirst());
            platz.tabelle().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                    false, false, false, false));
            assertEquals(2, haupt.geoeffnet.size(), "Eingabetaste öffnet ebenfalls");
            klicke(zeile(platz.tabelle(), 3), 1);
        });
        warteBis(() -> platz.trefferkontext().angezeigterText().startsWith("Korrigiert"));
        aufFx(() -> {
            layout();
            assertEquals(3, platz.trefferkontext().anzahlMarkierungen(), "Kontext aus der Fassung des Treffers");
            assertEquals(3, platz.vorschau().index());
            platz.wurzel().resize(900, 560);
            layout();
            abbild("07_schmales_fenster");
        });
    }

    @Test
    void schaltflaecheDoppelklickUndEingabeOeffnenDieselbeFundstelleImVordergrund() throws Throwable {
        class Hauptstage extends javafx.stage.Stage {
            int vordergrundAufrufe;
            @Override public void toFront() {
                vordergrundAufrufe++;
                super.toFront();
            }
        }
        dienst.seiten.put(7, dienst.seiten.get(7).subList(2, 3));
        var stage = new java.util.concurrent.atomic.AtomicReference<Hauptstage>();
        try {
            aufFx(() -> {
                platz.close();
                stage.set(new Hauptstage());
                stage.get().setScene(new Scene(new javafx.scene.layout.Pane(), 400, 300));
                stage.get().show();
                platz = new Recherchearbeitsplatz(stage.get(), haupt, dienst,
                        new Seitenvorschau(datei -> new WritableImage(40, 60)));
                platz.zeige(Recherchearbeitsplatz.Einstieg.VOLLTEXT);
                szene = platz.fenster().getScene();
                suche("Postamt");
            });
            warteBis(() -> platz.trefferkontext().anzahlMarkierungen() == 2);
            aufFx(() -> {
                layout();
                platz.trefferkontext().weiterTaste().fire();
                stage.get().setIconified(true);
                int vorher = stage.get().vordergrundAufrufe;
                platz.imHauptfensterTaste().fire();
                var treffer = platz.tabelle().getItems().getFirst();
                assertEquals(List.of(treffer), haupt.geoeffnet);
                assertFalse(stage.get().isIconified());
                klicke(zeile(platz.tabelle(), 0), 2);
                platz.tabelle().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                        false, false, false, false));
                assertEquals(List.of(treffer, treffer, treffer), haupt.geoeffnet);
                assertEquals(List.of(1, 1, 1), haupt.fundstellen);
                assertEquals(vorher + 3, stage.get().vordergrundAufrufe);
            });
        } finally {
            aufFx(() -> {
                if (stage.get() != null) stage.get().close();
            });
        }
    }

    @Test
    void ausschlussInAndererFassungGiltAuchImKontextUndHauptfenster() throws Throwable {
        pruefeOcrSprung("(Lahr NICHT Kehl) ODER Porto", "Lahr Porto", "Kehl", "Porto", 1);
        pruefeOcrSprung("(Lahr NICHT Kehl) ODER Porto", "Kehl", "Lahr Porto", "Porto", 1);
    }

    @Test
    void wechselDerFundstelleZeigtDenJeweiligenSuchgrund() throws Throwable {
        pruefeOcrSprung("Prinzbach", "Prinzbach", "Prinzbach Prinz\r\nbach", "Prinzbach", 2);
    }

    private void pruefeOcrSprung(String anfrage, String original, String korrektur, String erwartet, int anzahl)
            throws Throwable {
        dienst.seiten.put(7, List.of(new Seite(new Seitenort(1, 1, "s001.jpg", "1"), original, korrektur)));
        sucheUndWarte(anfrage);
        aufFx(() -> platz.tabelle().getSelectionModel().selectFirst());
        warteBis(() -> platz.trefferkontext().positionstext().equals("Fundstelle 1 / " + anzahl));
        aufFx(() -> {
            layout();
            assertEquals(anzahl, platz.trefferkontext().anzahlMarkierungen());
            var app = new PostverordnungenApp();
            var text = new javafx.scene.control.TextArea();
            var info = new javafx.scene.control.Label();
            var seite = new SeitenOCR();
            seite.setOcrText(original);
            seite.setOcrTextKorrigiert(korrektur);
            try {
                var art = PostverordnungenApp.class;
                for (var feld : Map.of("txtOcrText", text, "lblOcrTrefferInfo", info, "aktuelleSeitenOCR", seite).entrySet()) {
                    var f = art.getDeclaredField(feld.getKey());
                    f.setAccessible(true);
                    f.set(app, feld.getValue());
                }
                var anzeigen = art.getDeclaredMethod("zeigeOcrSuchfundstelle", Treffer.class, Suchkern.class, int.class);
                anzeigen.setAccessible(true);
                var kern = new Suchkern(Suchanfrage.lies(anfrage, Suchanfrage.Optionen.STANDARD));
                anzeigen.invoke(app, platz.tabelle().getItems().getFirst(), kern, 0);
                assertEquals(platz.trefferkontext().angezeigterText(), text.getText());
                assertEquals(erwartet, text.getSelectedText());
                assertTrue(info.getText().startsWith("wörtlich · Treffer 1 von " + anzahl));
                if (anzahl == 2) {
                    var weiter = art.getDeclaredMethod("markiereNaechstenOcrTreffer");
                    weiter.setAccessible(true);
                    weiter.invoke(app);
                    assertEquals("Prinz\nbach", text.getSelectedText());
                    assertTrue(info.getText().startsWith("Trennung vermutet: kein Trennstrich im Text"));
                    var zurueck = art.getDeclaredMethod("markiereVorherigenOcrTreffer");
                    zurueck.setAccessible(true);
                    zurueck.invoke(app);
                    assertEquals(erwartet, text.getSelectedText());
                    assertTrue(info.getText().startsWith("wörtlich"));
                }
            } catch (ReflectiveOperationException fehler) {
                throw new AssertionError(fehler);
            }
        });
    }

    @Test
    void originalSuchfundstelleWirdImOriginalUndAnDerGewaehltenPositionMarkiert() throws Throwable {
        aufFx(() -> {
            var app = new PostverordnungenApp();
            var text = new javafx.scene.control.TextArea("Korrigierte Fassung ohne Treffer");
            var seite = new SeitenOCR();
            seite.setOcrText("Postamt und Poſt-\namt");
            seite.setOcrTextKorrigiert(text.getText());
            try {
                var textFeld = PostverordnungenApp.class.getDeclaredField("txtOcrText");
                textFeld.setAccessible(true);
                textFeld.set(app, text);
                var seitenFeld = PostverordnungenApp.class.getDeclaredField("aktuelleSeitenOCR");
                seitenFeld.setAccessible(true);
                seitenFeld.set(app, seite);
                var anzeigen = PostverordnungenApp.class.getDeclaredMethod(
                        "zeigeOcrSuchfundstelle", Treffer.class, Suchkern.class, int.class);
                anzeigen.setAccessible(true);
                var kern = new Suchkern(Suchanfrage.lies("Postamt", Suchanfrage.Optionen.STANDARD));
                anzeigen.invoke(app, new Treffer(Treffer.Herkunft.OCR_ORIGINAL, BAND7, null,
                        new Seitenort(3, 3, "s003.jpg", "3"), de.kluecki.recherche.Klasse.NORMALISIERT, 0, "", ""), kern, 1);
            } catch (ReflectiveOperationException fehler) {
                throw new AssertionError(fehler);
            }
            assertEquals("Postamt und Poſt-\namt", text.getText(), "Original unverändert");
            assertEquals(new javafx.scene.control.IndexRange(12, 21), text.getSelection());
        });
    }

    @Test
    void eintragstrefferZeigtSeiteUndUnbekannteDateiIstFehlerStattFalscherSeite() throws Throwable {
        gemischterBestand();
        sucheUndWarte("Postordnung");
        warteBis(() -> platz.vorschau().index() == 1);
        aufFx(() -> {
            layout();
            assertEquals("s002.jpg", platz.vorschau().datei().getName(), "Seite 2 = zweites Bild, wie im Hauptfenster");
            assertTrue(platz.trefferkontext().pfad().contains("Heft 2"));
            assertEquals(1, platz.trefferkontext().anzahlMarkierungen());
        });
        dienst.seiten.put(7, List.of(new Seite(new Seitenort(9, 9, "fehlt.jpg", null), "Postamt", null)));
        aufFx(() -> suche("Postamt"));
        warteBis(() -> platz.vorschau().inhalt() != null
                && platz.vorschau().inhalt().getStyleClass().contains("ord-listenzustand-fehler"));
        aufFx(() -> assertNull(platz.vorschau().angezeigtesBild(), "keine falsche Originalseite"));
    }

    @Test
    void schnellerTrefferwechselZeigtNurDenZuletztGewaehltenKontext() throws Throwable {
        aufFx(() -> suche("Postamt"));
        warteBis(() -> platz.trefferkontext().angezeigterText().contains("s001.jpg"));
        dienst.ocrSperre = new CountDownLatch(1);
        aufFx(() -> {
            platz.tabelle().getSelectionModel().select(1);
            platz.tabelle().getSelectionModel().select(0);
        });
        dienst.ocrSperre.countDown();
        Thread.sleep(150);
        aufFx(() -> {
            assertTrue(platz.trefferkontext().angezeigterText().contains("s001.jpg"));
            assertEquals(0, platz.vorschau().index());
        });
    }

    // ------------------------------------------------------------------ Fenster, Einklappen, Breiten

    @Test
    void einstiegBestimmtNurDieVorauswahlDerQuellen() throws Throwable {
        aufFx(() -> {
            szene.setRoot(new javafx.scene.layout.Pane());
            platz.zeige(Recherchearbeitsplatz.Einstieg.EINTRAEGE);
            assertFalse(platz.quelle(Treffer.Quelle.OCR).isSelected());
            platz.quelle(Treffer.Quelle.ABSCHNITTE).setSelected(false);
            platz.zeige(Recherchearbeitsplatz.Einstieg.VOLLTEXT);
            assertTrue(platz.quelle(Treffer.Quelle.OCR).isSelected());
            assertFalse(platz.quelle(Treffer.Quelle.ABSCHNITTE).isSelected(), "eigene Wahl bleibt");
        });
    }

    @Test
    void schliessenBeendetDieLaufendeSuche() throws Throwable {
        dienst.sperre = new CountDownLatch(1);
        aufFx(() -> {
            szene.setRoot(new javafx.scene.layout.Pane());
            platz.zeige(Recherchearbeitsplatz.Einstieg.VOLLTEXT);
            suche("Postamt");
        });
        warteBis(() -> !dienst.gelesen.isEmpty());
        aufFx(() -> platz.fenster().close());
        warteBis(() -> dienst.offen.get() == 0 && !platz.laeuftProperty().get());
        aufFx(() -> assertTrue(platz.status().getText().startsWith("Abgebrochen nach Band 0 von 1")));
    }

    @Test
    void einzelinstanzUndGespeicherteFensterlage() throws Throwable {
        Rectangle2D flaeche = Screen.getPrimary().getVisualBounds();
        Rectangle2D gespeichert = new Rectangle2D(flaeche.getMinX() + 30, flaeche.getMinY() + 20, 1000, 600);
        aufFx(() -> {
            szene.setRoot(new javafx.scene.layout.Pane());
            platz.ladeLage(gespeichert, false);
            platz.zeige(Recherchearbeitsplatz.Einstieg.EINTRAEGE);
            var erstes = platz.fenster();
            platz.zeige(Recherchearbeitsplatz.Einstieg.VOLLTEXT);
            assertSame(erstes, platz.fenster(), "Einzelinstanz");
            assertEquals(1, Window.getWindows().stream().filter(w -> w instanceof javafx.stage.Stage s
                    && Recherchearbeitsplatz.TITEL.equals(s.getTitle())).count());
            assertEquals(gespeichert.getMinX(), erstes.getX(), 0.5);
            assertEquals(gespeichert.getWidth(), erstes.getWidth(), 0.5);
            erstes.setX(gespeichert.getMinX() + 40);
        });
        aufFx(() -> {
            platz.merkeLage();
            assertEquals(gespeichert.getMinX() + 40, platz.lage().getMinX(), 0.5);
            assertFalse(platz.maximiert());
            platz.fenster().hide();
            platz.zeige(Recherchearbeitsplatz.Einstieg.EINTRAEGE);
            assertEquals(gespeichert.getMinX() + 40, platz.fenster().getX(), 0.5, "Lage bleibt erhalten");
        });
    }

    @Test
    void schliessenMerktMaximierungAuchBeiAusgeblendetemFenster() throws Throwable {
        aufFx(() -> {
            szene.setRoot(new javafx.scene.layout.Pane());
            platz.zeige(Recherchearbeitsplatz.Einstieg.VOLLTEXT);
            platz.fenster().setMaximized(true);
        });
        warteBis(() -> platz.fenster().isMaximized());
        aufFx(() -> {
            platz.fenster().close();
            platz.merkeLage();
            assertTrue(platz.maximiert());
            platz.zeige(Recherchearbeitsplatz.Einstieg.VOLLTEXT);
            assertTrue(platz.fenster().isMaximized());
            platz.fenster().setMaximized(false);
        });
        warteBis(() -> !platz.fenster().isMaximized());
        aufFx(() -> {
            platz.fenster().close();
            assertFalse(platz.maximiert());
            platz.zeige(Recherchearbeitsplatz.Einstieg.VOLLTEXT);
            assertFalse(platz.fenster().isMaximized());
        });
    }

    @Test
    void schliessenUndWiederoeffnenLaedtGewaehltenTextUndBildErneut() throws Throwable {
        dienst.seiten.put(7, dienst.seiten.get(7).subList(1, 2));
        dienst.ocrSperre = new CountDownLatch(1);
        dienst.bildSperre = new CountDownLatch(1);
        aufFx(() -> {
            szene.setRoot(new javafx.scene.layout.Pane());
            platz.zeige(Recherchearbeitsplatz.Einstieg.VOLLTEXT);
            suche("Postamt");
        });
        assertTrue(dienst.ocrGestartet.await(10, TimeUnit.SECONDS));
        assertTrue(dienst.bildGestartet.await(10, TimeUnit.SECONDS));
        aufFx(() -> {
            platz.fenster().close();
            assertNotNull(platz.tabelle().getSelectionModel().getSelectedItem());
            assertTrue(platz.trefferkontext().angezeigterText().isEmpty());
            assertEquals(-1, platz.vorschau().index());
            platz.zeige(Recherchearbeitsplatz.Einstieg.VOLLTEXT);
            assertTrue(platz.trefferkontext().angezeigterText().isEmpty());
            assertEquals(-1, platz.vorschau().index());
        });
        dienst.ocrSperre.countDown();
        dienst.bildSperre.countDown();
        warteBis(() -> platz.trefferkontext().angezeigterText().contains("s002.jpg")
                && platz.vorschau().index() == 1);
    }

    @Test
    void originalquelleIstEinklappbarUndBereicheBleibenBeiSchmalerBreiteBedienbar() throws Throwable {
        aufFx(() -> {
            assertEquals(3, platz.flaechen().getItems().size());
            platz.quelleSchalter().setSelected(false);
            assertEquals(2, platz.flaechen().getItems().size());
            platz.quelleSchalter().setSelected(true);
            assertEquals(3, platz.flaechen().getItems().size());
            for (double breite : new double[] {900, 1280, 1920}) {
                platz.wurzel().resize(breite, 640);
                layout();
                assertTrue(platz.suchfeld().getWidth() >= 150, "Suchfeld bei " + breite);
                for (Node bereich : platz.flaechen().getItems()) {
                    assertTrue(bereich.getLayoutBounds().getWidth() > 100, "Bereich bei " + breite);
                }
            }
        });
    }

    // ------------------------------------------------------------------ ORD-143, ORD-036, Ablösung

    @Test
    void symbolkopieIstEigeneInstanzDesselbenSymbols() throws Throwable {
        aufFx(() -> {
            Button taste = Symbole.taste(Symbole.Linie.PLUS, "Neu");
            MenuItem eintrag = new MenuItem("Neu", Symbole.kopie(taste.getGraphic()));
            assertNotNull(eintrag.getGraphic());
            assertNotSame(taste.getGraphic(), eintrag.getGraphic());
            assertEquals(taste.getGraphic().getProperties().get(Symbole.Linie.class),
                    eintrag.getGraphic().getProperties().get(Symbole.Linie.class));
            new Scene(new javafx.scene.layout.HBox(taste), 100, 40).getRoot().applyCss();
            assertNotNull(taste.getGraphic(), "Taste behält ihr Symbol");
            assertNull(Symbole.kopie(null));
            assertNull(Symbole.kopie(new javafx.scene.layout.Region()));
        });
    }

    @Test
    void suchbereichOhneInlineStileUndAlteDialogeAbgeloest() throws Exception {
        Pattern farbe = Pattern.compile("#[0-9A-Fa-f]{6}\\b");
        for (String datei : List.of("db/Recherchearbeitsplatz.java", "db/Trefferkontext.java", "db/Seitenvorschau.java",
                "ocr/OcrSuche.java", "ocr/Trefferpositionen.java")) {
            String quelltext = Files.readString(Path.of("src/main/java/de/kluecki", datei));
            assertFalse(quelltext.contains("setStyle("), datei);
            assertFalse(farbe.matcher(quelltext).find(), datei);
        }
        assertThrows(ClassNotFoundException.class, () -> Class.forName("de.kluecki.ocr.OcrSucheDialog"));
        assertThrows(ClassNotFoundException.class, () -> Class.forName("de.kluecki.db.UI.HeftEintragSucheDialog"));
        assertTrue(Recherchearbeitsplatz.suchhilfetext().contains("alle Gebiete"));
        assertTrue(Recherchearbeitsplatz.suchhilfetext().contains("Höchstens 50 Suchwörter"));
        assertTrue(Recherchearbeitsplatz.suchhilfetext().contains("Beim ersten Öffnen sind beide Felder leer."));
        assertFalse(Recherchearbeitsplatz.suchhilfetext().contains("Register"), "Suchhilfe beschreibt die gemeinsame Suche");
    }

    // ------------------------------------------------------------------ Hilfen

    /** Nachweisbilder nur mit ausdrücklich gesetztem Parameter {@code ordinata.r05.nachweis} (Ablageordner). */
    private void abbild(String name) {
        String ablage = System.getProperty("ordinata.r05.nachweis");
        if (ablage == null) return;
        try {
            var bild = platz.wurzel().snapshot(new javafx.scene.SnapshotParameters(), null);
            javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(bild, null), "png",
                    Path.of(ablage, name + ".png").toFile());
        } catch (java.io.IOException fehler) {
            throw new AssertionError(fehler);
        }
    }

    private static boolean abgebrochen(OcrSuchabbruch abbruch) throws ReflectiveOperationException {
        var feld = OcrSuchabbruch.class.getDeclaredField("abgebrochen");
        feld.setAccessible(true);
        return feld.getBoolean(abbruch);
    }

    private static Node zeile(TableView<?> tabelle, int index) {
        return tabelle.lookupAll(".table-row-cell").stream()
                .filter(k -> k instanceof javafx.scene.control.TableRow<?> r && !r.isEmpty() && r.getIndex() == index)
                .findFirst().orElseThrow();
    }

    private static void klicke(Node zeile, int anzahl) {
        Node zelle = zeile.lookup(".table-cell");
        var punkt = zelle.localToScene(5, 5);
        var pick = new PickResult(zelle, punkt.getX(), punkt.getY());
        for (var typ : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            zelle.fireEvent(new MouseEvent(typ, punkt.getX(), punkt.getY(), 5, 5, MouseButton.PRIMARY, anzahl,
                    false, false, false, false, typ == MouseEvent.MOUSE_PRESSED, false, false, false, false, true, pick));
        }
    }

    private static void aufFx(Runnable pruefung) throws Throwable {
        FutureTask<Void> auftrag = new FutureTask<>(pruefung, null);
        Platform.runLater(auftrag);
        try {
            auftrag.get(10, TimeUnit.SECONDS);
        } catch (ExecutionException fehler) {
            throw fehler.getCause();
        }
    }

    private static void warteBis(Callable<Boolean> bedingung) throws Throwable {
        long ende = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < ende) {
            FutureTask<Boolean> pruefung = new FutureTask<>(bedingung);
            Platform.runLater(pruefung);
            if (pruefung.get(10, TimeUnit.SECONDS)) return;
            Thread.sleep(10);
        }
        fail("Bedingung nicht erreicht");
    }

    // ------------------------------------------------------------------ Suchverlauf und reguläre Ausdrücke

    private List<MenuItem> verlauf() {
        var alle = platz.verlaufswahl().getItems();
        return alle.isEmpty() ? List.of() : alle.subList(2, alle.size());
    }

    @Test
    void verlaufSetztAlleEinstellungenWiederEinUndLoescht() throws Throwable {
        List<List<Suchverlauf.Eintrag>> abgelegt = new ArrayList<>();
        aufFx(() -> {
            platz.verbindeSuchverlauf(List.of(), abgelegt::add);
            assertTrue(platz.verlaufswahl().isDisabled());
            platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.GEBIET);
            platz.gebietswahl().setValue("Bayern");
            platz.jahrVon().setText("1850");
            platz.jahrBis().setText("1855");
            platz.ganzesWort().setSelected(true);
            platz.vermutete().setSelected(false);
            platz.forschungsnotizen().setSelected(true);
            platz.toleranz().setValue(2);
            platz.quelle(Treffer.Quelle.HEFTEINTRAEGE).setSelected(false);
        });
        sucheUndWarte("Post_amt ODER Postamt");
        aufFx(() -> {
            assertEquals(1, verlauf().size());
            String text = verlauf().getFirst().getText();
            assertFalse(verlauf().getFirst().isMnemonicParsing());
            assertTrue(text.startsWith("Post_amt ODER Postamt · Bayern · 1850–1855 · "), text);
            assertTrue(text.contains("ganzes Wort") && text.contains("Abweichungen bis 2")
                    && text.contains(platz.tabelle().getItems().size() + " Treffer"), text);
            platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.BAND);
            platz.ganzesWort().setSelected(false);
            platz.vermutete().setSelected(true);
            platz.forschungsnotizen().setSelected(false);
            platz.toleranz().setValue(0);
            platz.quelle(Treffer.Quelle.HEFTEINTRAEGE).setSelected(true);
        });
        sucheUndWarte("Porto");
        aufFx(() -> {
            assertEquals(2, verlauf().size());
            verlauf().get(1).fire();
            assertFalse(platz.laeuftProperty().get(), "Einsetzen sucht noch nicht");
            assertEquals("Post_amt ODER Postamt", platz.suchfeld().getText());
            assertEquals(Recherchearbeitsplatz.Suchbereich.GEBIET, platz.suchbereich().getValue());
            assertEquals("Bayern", platz.gebietswahl().getValue());
            assertEquals("1850", platz.jahrVon().getText());
            assertEquals("1855", platz.jahrBis().getText());
            assertTrue(platz.ganzesWort().isSelected() && platz.forschungsnotizen().isSelected());
            assertFalse(platz.vermutete().isSelected() || platz.quelle(Treffer.Quelle.HEFTEINTRAEGE).isSelected());
            assertEquals(2, platz.toleranz().getValue());
        });
        aufFx(() -> platz.suchtaste().fire());
        warteBis(() -> !platz.laeuftProperty().get());
        aufFx(() -> {
            assertEquals(2, verlauf().size(), "gleiche Anfrage steht nur einmal im Verlauf");
            assertTrue(verlauf().getFirst().getText().startsWith("Post_amt"));
            assertEquals(platz.suchverlauf().eintraege(), abgelegt.getLast());
            ((javafx.scene.control.Menu) platz.verlaufswahl().getItems().getFirst()).getItems().getFirst().fire();
            assertTrue(platz.verlaufswahl().isDisabled());
            assertEquals(List.of(), abgelegt.getLast(), "Löschen wirkt sofort auf die Ablage");
        });
    }

    @Test
    void verlaufNenntAbbruchUndGeloeschtesKehrtNichtZurueck() throws Throwable {
        dienst.sperre = new CountDownLatch(1);
        aufFx(() -> {
            suche("Postamt");
            assertTrue(verlauf().getFirst().getText().contains(Suchverlauf.NICHT_BEENDET));
            platz.abbruchtaste().fire();
            assertTrue(verlauf().getFirst().getText().contains("abgebrochen"));
            suche("Porto");
            platz.suchverlauf().loesche();
            platz.abbruchtaste().fire();
            assertTrue(platz.suchverlauf().eintraege().isEmpty());
        });
    }

    @Test
    void regulaererAusdruckNurNachWahlMitRechengrenzeUndAbbruch() throws Throwable {
        sucheUndWarte("Post[a-z]+");
        aufFx(() -> assertTrue(platz.tabelle().getItems().isEmpty(), "ohne Häkchen gewöhnlicher Text"));
        aufFx(() -> {
            platz.regulaer().setSelected(true);
            assertTrue(platz.toleranz().isDisabled() && platz.varianten().isDisabled() && platz.verknuepfen().isDisabled());
        });
        sucheUndWarte("Post[a-z]+");
        aufFx(() -> {
            assertEquals(4, platz.tabelle().getItems().size());
            assertEquals("regulärer Ausdruck", platz.tabelle().getItems().getLast().suchgrund().split(" · ")[0]);
            assertEquals(4, platz.tabelle().getItems().size());
            suche("(a");
            assertFalse(platz.laeuftProperty().get());
            assertTrue(platz.status().getText().contains("Klammer fehlt"), platz.status().getText());
        });
        dienst.seiten.put(7, List.of(new Seite(new Seitenort(1, 1, "s001.jpg", "1"), "x".repeat(3000), null),
                Dienst.seite(2, "s002.jpg", null)));
        sucheUndWarte("(x+x+)+y|Postamt");
        aufFx(() -> {
            assertTrue(platz.status().getText().contains("nicht vollständig durchsucht – Ergebnis unvollständig"),
                    platz.status().getText());
            assertEquals(List.of(2), kennungen(), "übrige Seiten werden geprüft");
            assertTrue(platz.einzelheitenTaste().isVisible());
            verlauf().getFirst().fire();
            assertTrue(platz.regulaer().isSelected());
        });
        // Abbruch wirkt zwischen zwei Seiten, auch wenn jede Seite die Grenze erreicht
        dienst.seiten.put(7, java.util.stream.IntStream.range(0, 19).mapToObj(i -> new Seite(
                new Seitenort(100 + i, i, "x" + i + ".jpg", ""), "x".repeat(3000), null)).toList());
        aufFx(() -> {
            suche("(x+x+)+y");
            platz.abbruchtaste().fire();
            assertFalse(platz.laeuftProperty().get());
        });
        warteBis(() -> dienst.offen.get() == 0);
    }

    @Test
    void lokaleSuchhilfeErklaertSuchformenUndTreffer() {
        String hilfe = Recherchearbeitsplatz.suchhilfetext().replaceAll("\\s+", " ");
        for (String text : List.of("ganzes Wort", "NAHE/5", "Trennung vermutet", "Forschungsnotizen",
                "Pfeilen im Trefferkontext", "Im Hauptfenster öffnen", "Abbrechen", "unvollständig", "regulärer Ausdruck", "Verlauf löschen")) {
            assertTrue(hilfe.contains(text), text);
        }
    }
}
