package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.model.HeftEintrag;
import de.kluecki.db.model.SeitenOCR;
import de.kluecki.db.model.SeitenOCRSuchtreffer;
import de.kluecki.db.repository.OcrSuchabbruch;
import de.kluecki.db.repository.SeitenOCRRepository;
import de.kluecki.ocr.OcrSuche;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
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

    /** Steuerbare Attrappe: Ergebnisse, Fehler und Blockade je Aufruf. */
    static final class Dienst implements Recherchearbeitsplatz.Suchdienst {
        volatile List<HeftEintrag> titel = List.of();
        volatile SeitenOCRRepository.Trefferblock block = new SeitenOCRRepository.Trefferblock(List.of(), 0, 0, false);
        volatile Exception fehler;
        volatile CountDownLatch sperre;
        volatile CountDownLatch ocrSperre;
        volatile CountDownLatch bildSperre;
        final CountDownLatch ocrGestartet = new CountDownLatch(1);
        final CountDownLatch bildGestartet = new CountDownLatch(1);
        final List<String> volltextbereiche = new CopyOnWriteArrayList<>();
        final List<OcrSuche.Anfrage> anfragen = new CopyOnWriteArrayList<>();
        final List<OcrSuchabbruch> abbrueche = new CopyOnWriteArrayList<>();
        final List<String> titelaufrufe = new CopyOnWriteArrayList<>();
        final List<File> bilder;

        Dienst(List<File> bilder) {
            this.bilder = bilder;
        }

        private void warte(CountDownLatch l) throws InterruptedException {
            if (l != null) {
                assertTrue(l.await(10, TimeUnit.SECONDS));
            }
        }

        @Override
        public List<HeftEintrag> titel(String text, Recherchearbeitsplatz.Titelbereich bereich, String gebiet, int bandId)
                throws Exception {
            titelaufrufe.add(text + "|" + bereich + "|" + gebiet + "|" + bandId);
            warte(sperre);
            if (fehler != null) throw fehler;
            return titel;
        }

        @Override
        public SeitenOCRRepository.Trefferblock volltext(OcrSuche.Anfrage anfrage, int bandId, String gebiet,
                                                         String bandAnzeige, OcrSuchabbruch abbruch) throws Exception {
            volltextbereiche.add(gebiet + "|" + bandId + "|" + bandAnzeige);
            anfragen.add(anfrage);
            abbrueche.add(abbruch);
            CountDownLatch l = sperre;
            // wie Statement.cancel(): ein Abbruch beendet die blockierte Anweisung
            while (l != null && !l.await(10, TimeUnit.MILLISECONDS)) {
                if (abgebrochen(abbruch)) throw new java.util.concurrent.CancellationException();
            }
            if (fehler != null) throw fehler;
            return block;
        }

        @Override
        public SeitenOCR ocrSeite(int bandId, String dateiname) throws Exception {
            ocrGestartet.countDown();
            warte(ocrSperre);
            SeitenOCR seite = new SeitenOCR();
            seite.setDateiname(dateiname);
            seite.setOcrText("Seite " + dateiname + ": Das Postamt und noch ein Postamt.");
            seite.setOcrTextKorrigiert(dateiname.startsWith("k") ? "Korrigiert: Postamt, Postamt, Postamt." : null);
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
        final List<Object> geoeffnet = new ArrayList<>();
        final List<Integer> fundstellen = new ArrayList<>();

        String gebiet = "Baden";
        int bandId = 7;

        @Override public String gebiet() { return gebiet; }
        @Override public int bandId() { return bandId; }
        @Override public String bandAnzeige() { return gebiet + " – 1838"; }
        @Override public Integer jahr() { return 1838; }
        @Override public List<String> gebiete() { return List.of("Baden", "Bayern"); }
        @Override public void oeffneTitel(HeftEintrag eintrag) { geoeffnet.add(eintrag); }
        @Override public void oeffneVolltext(SeitenOCRSuchtreffer treffer, int fundstelle) {
            geoeffnet.add(treffer);
            fundstellen.add(fundstelle);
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

    private static SeitenOCRSuchtreffer treffer(int id, String datei, String art) {
        var t = new SeitenOCRSuchtreffer();
        t.setSeitenOCRID(id);
        t.setBandID(7);
        t.setDateiname(datei);
        t.setLogischeSeite(String.valueOf(id));
        t.setGebiet("Baden");
        t.setBandAnzeige("1838");
        t.setTrefferArt(art);
        t.setSuchbegriff("Postamt");
        t.setSuchart("enthält");
        t.setTextAusschnitt("… Postamt …");
        return t;
    }

    private static HeftEintrag eintrag(int id, String band, String heft, int seite, String titel) {
        var e = new HeftEintrag();
        e.setHeftEintragID(id);
        e.setBandID(7);
        e.setGebietAnzeige("Baden");
        e.setBandJahrAnzeige(band);
        e.setHeftNummerAnzeige(heft);
        e.setSeiteVon(seite);
        e.setSeiteBis(seite + 1);
        e.setNro("N" + id);
        e.setTitel(titel);
        return e;
    }

    private void suche(String begriff) {
        platz.suchfeld().setText(begriff);
        platz.suchtaste().fire();
    }

    private void layout() {
        szene.getRoot().applyCss();
        szene.getRoot().layout();
    }

    // ------------------------------------------------------------------ Hintergrundsuche, Abbruch, Folgeanfragen

    @Test
    void volltextsucheLaeuftImHintergrundMitLaderingUndIstAbbrechbar() throws Throwable {
        dienst.sperre = new CountDownLatch(1);
        dienst.block = new SeitenOCRRepository.Trefferblock(List.of(treffer(1, "s001.jpg", "Original-OCR")), 0, 1, false);
        aufFx(() -> {
            suche("Postamt");
            assertTrue(platz.laeuftProperty().get());
            assertTrue(platz.ladering().isVisible(), "animierter Ladering bei unbestimmtem Fortschritt");
            assertFalse(platz.abbruchtaste().isDisabled());
            assertTrue(platz.ocrtreffer().getPlaceholder().lookup(".progress-indicator") != null);
        });
        warteBis(() -> dienst.abbrueche.size() == 1);
        aufFx(() -> {
            platz.abbruchtaste().fire();
            assertFalse(platz.laeuftProperty().get());
            assertFalse(platz.ladering().isVisible());
            assertEquals("Suche abgebrochen.", platz.status().getText());
        });
        assertTrue(abgebrochen(dienst.abbrueche.getFirst()), "Abbruchsignal erreicht die laufende SQL-Anweisung");
        dienst.sperre.countDown();
        Thread.sleep(100);
        aufFx(() -> assertTrue(platz.ocrtreffer().getItems().isEmpty(), "überholtes Ergebnis wird verworfen"));

        dienst.sperre = null;
        aufFx(() -> suche("Postamt"));
        warteBis(() -> platz.ocrtreffer().getItems().size() == 1);
        aufFx(() -> assertTrue(platz.status().getText().startsWith("Treffer 1-1 für: Postamt")));
    }

    @Test
    void neueSucheErsetztDieLaufendeUndNurDasNeuesteErgebnisGilt() throws Throwable {
        dienst.sperre = new CountDownLatch(1);
        aufFx(() -> suche("alt"));
        warteBis(() -> dienst.anfragen.size() == 1);
        dienst.block = new SeitenOCRRepository.Trefferblock(List.of(treffer(2, "s002.jpg", "Original-OCR")), 0, 1, false);
        var erste = dienst.sperre;
        dienst.sperre = null;
        aufFx(() -> suche("neu"));
        warteBis(() -> platz.ocrtreffer().getItems().size() == 1);
        erste.countDown();
        Thread.sleep(100);
        aufFx(() -> {
            assertEquals(2, platz.ocrtreffer().getItems().getFirst().getSeitenOCRID());
            assertTrue(platz.status().getText().contains("neu"));
        });
        assertTrue(abgebrochen(dienst.abbrueche.getFirst()), "die überholte Suche wurde abgebrochen");
    }

    @Test
    void titelsucheLaeuftImHintergrundUndBehaeltReihenfolgeUndBereich() throws Throwable {
        dienst.sperre = new CountDownLatch(1);
        dienst.titel = List.of(eintrag(3, "1839", "2", 5, "Postamt Lahr"), eintrag(1, "1838", "4", 9, "Postamt Baden"),
                eintrag(2, "1838", "1", 3, "Neues Postamt"));
        aufFx(() -> {
            platz.waehleRegister(Recherchearbeitsplatz.Register.TITEL);
            suche("Postamt");
            assertTrue(platz.laeuftProperty().get(), "Oberfläche bleibt während der Titelsuche bedienbar");
        });
        warteBis(() -> dienst.titelaufrufe.size() == 1);
        assertEquals("Postamt|gewähltes Gebiet|Baden|7", dienst.titelaufrufe.getFirst());
        dienst.sperre.countDown();
        warteBis(() -> platz.titeltreffer().getItems().size() == 3);
        aufFx(() -> {
            assertEquals(List.of(2, 1, 3), platz.titeltreffer().getItems().stream()
                    .map(HeftEintrag::getHeftEintragID).toList(), "Band, Heft, Seite wie bisher");
            platz.titelbereich().setValue(Recherchearbeitsplatz.Titelbereich.ALLE);
        });
        aufFx(() -> suche("Lahr"));
        warteBis(() -> dienst.titelaufrufe.size() == 2);
        assertEquals("Lahr|alle Gebiete|Baden|7", dienst.titelaufrufe.get(1));
    }

    @Test
    void jahrbereichWirdUeberAlleGebieteWeitergegebenUndBeimBandAbgeschaltet() throws Throwable {
        aufFx(() -> {
            platz.ocrbereich().setValue(OcrSuche.ALLE_GEBIETE);
            platz.jahrVon().setText("1853");
            platz.jahrBis().setText("1855");
            assertFalse(platz.jahrVon().isDisabled());
            suche("Post");
        });
        warteBis(() -> dienst.anfragen.size() == 1);
        assertEquals(1853, dienst.anfragen.getFirst().jahrVon());
        assertEquals(1855, dienst.anfragen.getFirst().jahrBis());
        warteBis(() -> !platz.laeuftProperty().get());
        aufFx(() -> {
            assertTrue(platz.status().getText().contains("Jahre: 1853–1855"), platz.status().getText());
            platz.ocrbereich().setValue(OcrSuche.BAND);
            assertTrue(platz.jahrVon().isDisabled(), "beim Band sichtbar abgeschaltet statt stillschweigend ignoriert");
            suche("Post");
        });
        warteBis(() -> dienst.anfragen.size() == 2);
        assertNull(dienst.anfragen.get(1).jahrVon());
    }

    // ------------------------------------------------------------------ Lade-, Leer- und Fehlerzustand (ORD-085)

    @Test
    void ladenLeerUndFehlerSindUnterscheidbar() throws Throwable {
        aufFx(() -> suche("nichts"));
        warteBis(() -> !platz.laeuftProperty().get());
        aufFx(() -> {
            Node leer = platz.ocrtreffer().getPlaceholder();
            assertFalse(leer.getStyleClass().contains("ord-listenzustand-fehler"));
            assertTrue(platz.status().getText().startsWith("Keine Treffer für: nichts"));
            assertTrue(platz.status().getStyleClass().contains("ord-meldung-neutral"));
        });
        dienst.fehler = new SQLException("Verbindung unterbrochen");
        aufFx(() -> suche("kaputt"));
        warteBis(() -> !platz.laeuftProperty().get());
        aufFx(() -> {
            Node fehler = platz.ocrtreffer().getPlaceholder();
            assertTrue(fehler.getStyleClass().contains("ord-listenzustand-fehler"), "Fehler ist kein leeres Ergebnis");
            assertTrue(platz.ocrtreffer().getItems().isEmpty());
            assertTrue(platz.status().getText().startsWith("Suche fehlgeschlagen"));
            assertTrue(platz.status().getStyleClass().contains("ord-meldung-fehler"));
            assertNotNull(fehler.lookup(".button"), "Erneut laden");
        });
        dienst.fehler = new SQLException("Zeitüberschreitung");
        aufFx(() -> {
            platz.waehleRegister(Recherchearbeitsplatz.Register.TITEL);
            suche("kaputt");
        });
        warteBis(() -> !platz.laeuftProperty().get());
        aufFx(() -> {
            assertTrue(platz.titeltreffer().getPlaceholder().getStyleClass().contains("ord-listenzustand-fehler"));
            assertTrue(platz.status().getText().startsWith("Titelsuche fehlgeschlagen"));
        });
    }

    // ------------------------------------------------------------------ Einfach- und Doppelklick, Seitenidentität

    @Test
    void einfachklickZeigtKontextUndOriginalseiteDoppelklickSpringtGenauEinmal() throws Throwable {
        dienst.block = new SeitenOCRRepository.Trefferblock(List.of(
                treffer(1, "s001.jpg", "Original-OCR"), treffer(3, "s003.jpg", "Original-OCR"),
                treffer(4, "k004.jpg", "Korrigierte Fassung")), 0, 3, false);
        aufFx(() -> suche("Postamt"));
        warteBis(() -> platz.ocrtreffer().getItems().size() == 3);
        aufFx(() -> {
            layout();
            klicke(zeile(platz.ocrtreffer(), 1), 1);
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
            klicke(zeile(platz.ocrtreffer(), 1), 2);
            assertEquals(1, haupt.geoeffnet.size(), "Doppelklick: genau ein Sprung");
            assertSame(platz.ocrtreffer().getItems().get(1), haupt.geoeffnet.getFirst());
            platz.ocrtreffer().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                    false, false, false, false));
            assertEquals(2, haupt.geoeffnet.size(), "Eingabetaste öffnet ebenfalls");
            klicke(zeile(platz.ocrtreffer(), 2), 1);
        });
        warteBis(() -> platz.trefferkontext().angezeigterText().startsWith("Korrigiert"));
        aufFx(() -> {
            layout();
            assertEquals(3, platz.trefferkontext().anzahlMarkierungen(), "Kontext aus der Fassung des Treffers");
            assertEquals(3, platz.vorschau().index());
            abbild("recherche_1280");
            platz.wurzel().resize(900, 560);
            layout();
            abbild("recherche_900");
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
        var treffer = treffer(3, "s003.jpg", "Original-OCR");
        dienst.block = new SeitenOCRRepository.Trefferblock(List.of(treffer), 0, 1, false);
        var stage = new java.util.concurrent.atomic.AtomicReference<Hauptstage>();
        try {
            aufFx(() -> {
                platz.close();
                stage.set(new Hauptstage());
                stage.get().setScene(new Scene(new javafx.scene.layout.Pane(), 400, 300));
                stage.get().show();
                platz = new Recherchearbeitsplatz(stage.get(), haupt, dienst,
                        new Seitenvorschau(datei -> new WritableImage(40, 60)));
                platz.zeige(Recherchearbeitsplatz.Register.VOLLTEXT);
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
                assertEquals(List.of(treffer), haupt.geoeffnet);
                assertFalse(stage.get().isIconified());
                klicke(zeile(platz.ocrtreffer(), 0), 2);
                platz.ocrtreffer().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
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
    void originalSuchfundstelleWirdImOriginalUndAnDerGewaehltenPositionMarkiert() throws Throwable {
        aufFx(() -> {
            var app = new PostverordnungenApp();
            var text = new javafx.scene.control.TextArea("Korrigierte Fassung ohne Treffer");
            var seite = new SeitenOCR();
            seite.setOcrText("Postamt und Postamt");
            seite.setOcrTextKorrigiert(text.getText());
            try {
                var textFeld = PostverordnungenApp.class.getDeclaredField("txtOcrText");
                textFeld.setAccessible(true);
                textFeld.set(app, text);
                var seitenFeld = PostverordnungenApp.class.getDeclaredField("aktuelleSeitenOCR");
                seitenFeld.setAccessible(true);
                seitenFeld.set(app, seite);
                var anzeigen = PostverordnungenApp.class.getDeclaredMethod(
                        "zeigeOcrSuchfundstelle", SeitenOCRSuchtreffer.class, int.class);
                anzeigen.setAccessible(true);
                anzeigen.invoke(app, treffer(3, "s003.jpg", "Original-OCR"), 1);
            } catch (ReflectiveOperationException fehler) {
                throw new AssertionError(fehler);
            }
            assertEquals("Postamt und Postamt", text.getText());
            assertEquals(new javafx.scene.control.IndexRange(12, 19), text.getSelection());
        });
    }

    @Test
    void titeltrefferZeigtEintragsseiteUndUnbekannteDateiIstFehlerStattFalscherSeite() throws Throwable {
        dienst.titel = List.of(eintrag(5, "1838", "2", 2, "Das Postamt zu Lahr"));
        aufFx(() -> {
            platz.waehleRegister(Recherchearbeitsplatz.Register.TITEL);
            suche("postamt");
        });
        warteBis(() -> platz.vorschau().index() == 1);
        aufFx(() -> {
            layout();
            assertEquals("s002.jpg", platz.vorschau().datei().getName(), "Seite 2 = zweites Bild, wie im Hauptfenster");
            assertTrue(platz.trefferkontext().pfad().contains("Heft 2"));
            assertEquals(1, platz.trefferkontext().anzahlMarkierungen());
        });
        dienst.block = new SeitenOCRRepository.Trefferblock(List.of(treffer(9, "fehlt.jpg", "Original-OCR")), 0, 1, false);
        aufFx(() -> {
            platz.waehleRegister(Recherchearbeitsplatz.Register.VOLLTEXT);
            suche("Postamt");
        });
        warteBis(() -> platz.vorschau().inhalt() != null
                && platz.vorschau().inhalt().getStyleClass().contains("ord-listenzustand-fehler"));
        aufFx(() -> assertNull(platz.vorschau().angezeigtesBild(), "keine falsche Originalseite"));
    }

    @Test
    void schnellerTrefferwechselZeigtNurDenZuletztGewaehltenKontext() throws Throwable {
        dienst.block = new SeitenOCRRepository.Trefferblock(List.of(
                treffer(1, "s001.jpg", "Original-OCR"), treffer(2, "s002.jpg", "Original-OCR")), 0, 2, false);
        aufFx(() -> suche("Postamt"));
        warteBis(() -> platz.trefferkontext().angezeigterText().contains("s001.jpg"));
        dienst.ocrSperre = new CountDownLatch(1);
        aufFx(() -> {
            platz.ocrtreffer().getSelectionModel().select(1);
            platz.ocrtreffer().getSelectionModel().select(0);
        });
        dienst.ocrSperre.countDown();
        Thread.sleep(150);
        aufFx(() -> {
            assertTrue(platz.trefferkontext().angezeigterText().contains("s001.jpg"));
            assertEquals(0, platz.vorschau().index());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {OcrSuche.BAND, OcrSuche.GEBIET})
    void ocrBlaetternBehaeltUrspruenglichenBereichUndTrefferzaehlung(String bereich) throws Throwable {
        int groesse = OcrSuche.TREFFER_PRO_SEITE;
        var ersteTreffer = java.util.stream.IntStream.rangeClosed(1, groesse)
                .mapToObj(id -> treffer(id, "s001.jpg", "Original-OCR")).toList();
        var ersterBlock = new SeitenOCRRepository.Trefferblock(ersteTreffer, 0, 1300, true);
        var letzterTreffer = treffer(groesse + 1, "s002.jpg", "Original-OCR");
        dienst.block = ersterBlock;
        dienst.sperre = new CountDownLatch(1);
        aufFx(() -> {
            platz.ocrbereich().setValue(bereich);
            suche("Postamt");
        });
        warteBis(() -> dienst.anfragen.size() == 1);
        aufFx(() -> {
            haupt.gebiet = "Bayern";
            haupt.bandId = 9;
        });
        dienst.sperre.countDown();
        warteBis(() -> !platz.weitereTreffer().isDisabled());

        dienst.block = new SeitenOCRRepository.Trefferblock(List.of(letzterTreffer), 1300, 1301, false);
        aufFx(() -> platz.weitereTreffer().fire());
        warteBis(() -> !platz.vorherigeTreffer().isDisabled());
        aufFx(() -> {
            assertEquals(List.of(letzterTreffer), platz.ocrtreffer().getItems());
            assertTrue(platz.status().getText().startsWith("Treffer 1001-1001"));
            assertTrue(platz.weitereTreffer().isDisabled());
        });

        dienst.block = ersterBlock;
        aufFx(() -> platz.vorherigeTreffer().fire());
        warteBis(() -> !platz.weitereTreffer().isDisabled());
        aufFx(() -> {
            assertEquals(ersteTreffer, platz.ocrtreffer().getItems());
            assertTrue(platz.status().getText().startsWith("Treffer 1-1000"));
        });
        assertEquals(List.of(0, 1300, 0), dienst.anfragen.stream().map(OcrSuche.Anfrage::position).toList());
        assertEquals(List.of("Baden|7|Baden – 1838", "Baden|7|Baden – 1838", "Baden|7|Baden – 1838"),
                dienst.volltextbereiche);

        dienst.block = new SeitenOCRRepository.Trefferblock(List.of(), 0, 0, false);
        aufFx(() -> suche("Postamt"));
        warteBis(() -> dienst.anfragen.size() == 4 && !platz.laeuftProperty().get());
        assertEquals("Bayern|9|Bayern – 1838", dienst.volltextbereiche.getLast());
        assertEquals(0, dienst.anfragen.getLast().position());
        assertEquals(0, dienst.anfragen.getLast().offset());
    }

    // ------------------------------------------------------------------ Fenster, Einklappen, Breiten

    @Test
    void einzelinstanzUndGespeicherteFensterlage() throws Throwable {
        Rectangle2D flaeche = Screen.getPrimary().getVisualBounds();
        Rectangle2D gespeichert = new Rectangle2D(flaeche.getMinX() + 30, flaeche.getMinY() + 20, 1000, 600);
        aufFx(() -> {
            szene.setRoot(new javafx.scene.layout.Pane());
            platz.ladeLage(gespeichert, false);
            platz.zeige(Recherchearbeitsplatz.Register.TITEL);
            var erstes = platz.fenster();
            platz.zeige(Recherchearbeitsplatz.Register.VOLLTEXT);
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
            platz.zeige(Recherchearbeitsplatz.Register.TITEL);
            assertEquals(gespeichert.getMinX() + 40, platz.fenster().getX(), 0.5, "Lage bleibt erhalten");
        });
    }

    @Test
    void schliessenMerktMaximierungAuchBeiAusgeblendetemFenster() throws Throwable {
        aufFx(() -> {
            szene.setRoot(new javafx.scene.layout.Pane());
            platz.zeige(Recherchearbeitsplatz.Register.VOLLTEXT);
            platz.fenster().setMaximized(true);
        });
        warteBis(() -> platz.fenster().isMaximized());
        aufFx(() -> {
            platz.fenster().close();
            platz.merkeLage();
            assertTrue(platz.maximiert());
            platz.zeige(Recherchearbeitsplatz.Register.VOLLTEXT);
            assertTrue(platz.fenster().isMaximized());
            platz.fenster().setMaximized(false);
        });
        warteBis(() -> !platz.fenster().isMaximized());
        aufFx(() -> {
            platz.fenster().close();
            assertFalse(platz.maximiert());
            platz.zeige(Recherchearbeitsplatz.Register.VOLLTEXT);
            assertFalse(platz.fenster().isMaximized());
        });
    }

    @Test
    void schliessenUndWiederoeffnenLaedtGewaehltenTextUndBildErneut() throws Throwable {
        var treffer = treffer(2, "s002.jpg", "Original-OCR");
        dienst.block = new SeitenOCRRepository.Trefferblock(List.of(treffer), 0, 1, false);
        dienst.ocrSperre = new CountDownLatch(1);
        dienst.bildSperre = new CountDownLatch(1);
        aufFx(() -> {
            szene.setRoot(new javafx.scene.layout.Pane());
            platz.zeige(Recherchearbeitsplatz.Register.VOLLTEXT);
            suche("Postamt");
        });
        assertTrue(dienst.ocrGestartet.await(10, TimeUnit.SECONDS));
        assertTrue(dienst.bildGestartet.await(10, TimeUnit.SECONDS));
        aufFx(() -> {
            platz.fenster().close();
            assertSame(treffer, platz.ocrtreffer().getSelectionModel().getSelectedItem());
            assertTrue(platz.trefferkontext().angezeigterText().isEmpty());
            assertEquals(-1, platz.vorschau().index());
            platz.zeige(Recherchearbeitsplatz.Register.VOLLTEXT);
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
        assertTrue(Recherchearbeitsplatz.suchhilfetext().contains("höchstens 50 Suchteile"));
        assertTrue(Recherchearbeitsplatz.suchhilfetext().contains("Beim ersten Öffnen sind beide Felder leer."));
        assertFalse(Recherchearbeitsplatz.suchhilfetext().contains("derzeit bei der Suche im"),
                "Suchhilfe nennt die korrigierte Jahrbereichsregel");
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

    @Test
    void mehrwortgrenzeInAllenBereichen() throws Throwable {
        int n = 0;
        for (String bereich : OcrSuche.BEREICHE) {
            var zuLang = OcrSuche.Anfrage.erste("a ".repeat(51), "enthält alle Wörter", bereich, null, null);
            assertThrows(IllegalArgumentException.class, () -> OcrSuche.suche(null, zuLang, 7, "Baden", "", null));
            for (int anzahl : List.of(49, 50, 51)) {
                aufFx(() -> {
                    platz.ocrbereich().setValue(bereich);
                    platz.suchart().setValue("enthält alle Wörter");
                    suche("  Wort   ".repeat(anzahl));
                    if (anzahl == 51) assertTrue(platz.status().getText().contains("höchstens 50"));
                });
                if (anzahl <= 50) {
                    int erwartet = ++n;
                    warteBis(() -> dienst.anfragen.size() == erwartet && !platz.laeuftProperty().get());
                }
                assertEquals(n, dienst.anfragen.size());
            }
        }
        aufFx(() -> {
            platz.suchart().setValue("enthält");
            suche("Wort ".repeat(51));
        });
        warteBis(() -> dienst.anfragen.size() == 7);
    }

    @Test
    void bandjahrWirdNieFilterUndBewussteOffeneGrenzenBleiben() throws Throwable {
        aufFx(() -> {
            assertTrue(platz.jahrVon().isDisabled());
            platz.ocrbereich().setValue(OcrSuche.GEBIET);
            assertEquals("", platz.jahrVon().getText());
            assertEquals("", platz.jahrBis().getText());
            platz.jahrVon().setText("1838"); // bewusst gleich dem Bandjahr
            platz.ocrbereich().setValue(OcrSuche.BAND);
            assertEquals("", platz.jahrVon().getText());
            platz.ocrbereich().setValue(OcrSuche.ALLE_GEBIETE);
            assertEquals("1838", platz.jahrVon().getText());
            assertEquals("", platz.jahrBis().getText());
            suche("Post");
        });
        warteBis(() -> dienst.anfragen.size() == 1 && !platz.laeuftProperty().get());
        assertEquals(1838, dienst.anfragen.getFirst().jahrVon());
        assertNull(dienst.anfragen.getFirst().jahrBis());
        aufFx(() -> {
            assertTrue(platz.status().getText().contains("1838–…"));
            platz.jahrVon().clear();
            platz.jahrBis().setText("1850");
            platz.neueSuche();
            assertEquals("1850", platz.jahrBis().getText());
            platz.ocrbereich().setValue(OcrSuche.GEBIET);
            suche("Post");
        });
        warteBis(() -> dienst.anfragen.size() == 2);
        assertNull(dienst.anfragen.getLast().jahrVon());
        assertEquals(1850, dienst.anfragen.getLast().jahrBis());
    }

    @Test
    void mehrjahresbandMitOffenenGrenzen() {
        assertTrue(SeitenOCRRepository.imJahrbereich(1838, 1838, 1842, 1842, null));
        assertTrue(SeitenOCRRepository.imJahrbereich(1838, 1838, 1842, null, 1838));
        assertFalse(SeitenOCRRepository.imJahrbereich(1838, 1838, 1842, 1843, null));
        assertFalse(SeitenOCRRepository.imJahrbereich(1838, 1838, 1842, null, 1837));
    }

    @Test
    void lokaleSuchhilfeUnterscheidetBereicheUndErklaertTreffer() {
        String hilfe = Recherchearbeitsplatz.suchhilfetext().replaceAll("\\s+", " ");
        for (String text : List.of("gewähltes Gebiet", "aktuelles Gebiet", "innerhalb eines längeren Wortes",
                "Pfeilen im Trefferkontext", "Pfeile im OCR-Bereich des Hauptfensters",
                "Im Hauptfenster öffnen", "Abbrechen")) {
            assertTrue(hilfe.contains(text), text);
        }
    }
}
