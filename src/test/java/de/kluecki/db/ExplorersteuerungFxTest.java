package de.kluecki.db;

import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static de.kluecki.db.Quellenexplorer.Spaltenrolle.FLEXIBEL;
import static de.kluecki.db.QuellenAuswahl.Ebene.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * ORD-R04b.6: durchgängiger Oberflächentest der Explorer-Auswahlverdrahtung, die das Hauptfenster verwendet
 * (echte TableViews, Typfilter, Leseaufträge, Rückwärtssynchronisierung). Testdaten ohne Datenbank.
 * Testbestand: Heft 1 (Seiten 1–20) mit
 * E1 „Verordnung A“ (2–5), E2 „Verordnung B“ (5–8), E3 „Bekanntmachung“ (9–10);
 * Inhalte von E1: I1 (2–3), I2 (3–5). Überlappungen: Seite 3 (I1/I2), Seite 5 (E1/E2).
 */
class ExplorersteuerungFxTest {

    private final QuellenAuswahl auswahl = new QuellenAuswahl();
    private final SimpleBooleanProperty synchron = new SimpleBooleanProperty(true);
    private final AtomicInteger inhaltsabrufe = new AtomicInteger();
    private TableView<Heft> hefte;
    private TableView<HeftEintrag> eintraege;
    private TableView<InhaltTabellenEintrag> inhalte;
    private ComboBox<String> typfilter;
    private Explorersteuerung steuerung;
    private int seite;
    private int seitenspruenge;
    private int aktivierungen;
    private Runnable aktiviereHauptfenster = () -> {};
    private javafx.scene.layout.HBox explorerInhalt;
    private List<HeftEintrag> eintragsbestand;
    private final java.util.concurrent.atomic.AtomicReference<Runnable> vorRueckgabe =
            new java.util.concurrent.atomic.AtomicReference<>();

    @BeforeAll
    static void toolkit() throws InterruptedException {
        assumeFalse(GraphicsEnvironment.isHeadless(), "JavaFX benötigt eine Desktop-Umgebung");
        Platform.setImplicitExit(false);
        CountDownLatch gestartet = new CountDownLatch(1);
        try {
            Platform.startup(gestartet::countDown);
        } catch (IllegalStateException bereitsGestartet) {
            Platform.runLater(gestartet::countDown);
        }
        assertTrue(gestartet.await(10, TimeUnit.SECONDS));
    }

    @BeforeEach
    void aufbau() throws Throwable {
        aufFx(() -> {
            hefte = Quellenexplorer.tabelle(Quellenexplorer.spalte("Heft", 80, FLEXIBEL, Heft::getHeftNummer));
            eintraege = Quellenexplorer.tabelle(Quellenexplorer.spalte("Titel", 120, FLEXIBEL, HeftEintrag::getTitel));
            inhalte = Quellenexplorer.tabelle(
                    Quellenexplorer.spalte("Titel", 120, FLEXIBEL, InhaltTabellenEintrag::getTitel));
            typfilter = new ComboBox<>();
            typfilter.getItems().add("Alle");
            typfilter.getSelectionModel().selectFirst();
            eintragsbestand = List.of(
                    eintrag(11, "Verordnung A", "Verordnung", 2, 5),
                    eintrag(12, "Verordnung B", "Verordnung", 5, 8),
                    eintrag(13, "Bekanntmachung", "Bekanntmachung", 9, 10));
            Map<Integer, List<InhaltTabellenEintrag>> inhaltsbestand = Map.of(
                    11, List.of(inhalt(101, "I1", 2, 3), inhalt(102, "I2", 3, 5)),
                    12, List.of(inhalt(103, "I3", 5, 8)),
                    13, List.of());
            steuerung = new Explorersteuerung(auswahl, synchron, hefte, eintraege, inhalte, typfilter,
                    new Explorersteuerung.Quellen() {
                        @Override
                        public List<HeftEintrag> hefteintraege(int heftId) {
                            List<HeftEintrag> stand = eintragsbestand;
                            Runnable sperre = vorRueckgabe.getAndSet(null);
                            if (sperre != null) sperre.run();
                            return stand;
                        }

                        @Override
                        public List<InhaltTabellenEintrag> inhalte(int heftEintragId) {
                            inhaltsabrufe.incrementAndGet();
                            return inhaltsbestand.get(heftEintragId);
                        }
                    }, new Explorersteuerung.Dokument() {
                        @Override
                        public int seitenzahl() {
                            return 20;
                        }

                        @Override
                        public int aktuelleSeite() {
                            return seite;
                        }

                        @Override
                        public void zeigeSeite(int ziel) {
                            seitenspruenge++;
                            blaettern(ziel);
                        }

                        @Override
                        public void auswahlGeaendert() {
                        }

                        @Override
                        public void aktiviereAnsicht() {
                            aktivierungen++;
                            aktiviereHauptfenster.run();
                        }
                    });
            // wie im Hauptfenster: Controls in einer Szene mit Skins
            var wurzel = explorerInhalt = new javafx.scene.layout.HBox(hefte, eintraege, inhalte, typfilter);
            new javafx.scene.Scene(wurzel, 900, 400);
            wurzel.applyCss();
            wurzel.layout();
            auswahl.waehle(GEBIET, "Baden", QuellenAuswahl.Ursprung.KOPF);
            auswahl.waehle(BAND, 7, QuellenAuswahl.Ursprung.KOPF);
            blaettern(1);
            Heft heft = new Heft();
            heft.setHeftID(1);
            heft.setHeftNummer("1");
            heft.setSeiteVon(1);
            heft.setSeiteBis(20);
            hefte.getItems().setAll(heft);
        });
    }

    /** Wie das Hauptfenster beim Blättern: Seite melden, bei Wechsel Rückmarkierung. */
    private void blaettern(int ziel) {
        seite = ziel;
        if (auswahl.waehle(SEITE, ziel, QuellenAuswahl.Ursprung.DOKUMENT)) steuerung.markiereDokumentseite();
    }

    @Test
    void typfilterwechselErhaeltAusdruecklicheAuswahlBeiUeberlappendenSeiten() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> waehle(eintraege, 11));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            waehle(inhalte, 102);
            assertEquals(3, seite, "Sprung an den Anfang von I2");
            assertEquals(new QuellenAuswahl.Bereich(3, 5), auswahl.navigationsbereich(20));
        });
        int abrufe = inhaltsabrufe.get();

        aufFx(() -> {
            typfilter.getSelectionModel().select("Verordnung");   // E1 bleibt sichtbar, E3 entfällt
            assertEquals(2, eintraege.getItems().size());
            pruefeAuswahlBleibt("nach Typfilterwechsel");
            blaettern(4);
            blaettern(3);                                          // I1/I2 überlappen
            pruefeAuswahlBleibt("auf Seite 3");
            blaettern(5);                                          // E1/E2 überlappen
            pruefeAuswahlBleibt("auf Seite 5");
        });
        assertEquals(abrufe, inhaltsabrufe.get(), "Typfilter lädt die Inhaltsliste nicht neu");
    }

    private void pruefeAuswahlBleibt(String fall) {
        assertEquals(11, auswahl.heftEintrag(), fall);
        assertEquals(102, auswahl.inhalt(), fall);
        assertEquals(11, eintraege.getSelectionModel().getSelectedItem().getHeftEintragID(), fall);
        assertEquals(102, inhalte.getSelectionModel().getSelectedItem().getInhaltseinheitId(), fall);
        assertTrue(auswahl.geschuetzt(HEFTEINTRAG), fall);
        assertTrue(auswahl.geschuetzt(INHALT), "Schutz bleibt auf der Inhaltsebene: " + fall);
        assertEquals(List.of("Heft 1", "Verordnung A", "I2"), steuerung.kontextteile(), fall);
        assertEquals(List.of("I1", "I2"), inhalte.getItems().stream().map(InhaltTabellenEintrag::getTitel).toList(), fall);
        assertEquals(new Explorersteuerung.Ausgaben(true, true, true), steuerung.ausgaben(), fall);
        assertEquals(new QuellenAuswahl.Bereich(3, 5), auswahl.navigationsbereich(20), fall);
    }

    @Test
    void tatsaechlichAusgefilterteAuswahlWirdAbgewaehlt() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> waehle(eintraege, 13));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(9, seite);
            typfilter.getSelectionModel().select("Verordnung");
            assertNull(auswahl.heftEintrag());
            assertNull(eintraege.getSelectionModel().getSelectedItem());
            assertFalse(auswahl.geschuetzt(HEFTEINTRAG));
            assertTrue(inhalte.getItems().isEmpty());
            assertEquals(List.of("Heft 1"), steuerung.kontextteile());
            assertEquals(new Explorersteuerung.Ausgaben(true, false, false), steuerung.ausgaben());
            assertEquals(new QuellenAuswahl.Bereich(9, 10), auswahl.navigationsbereich(20),
                    "Filter steuert keine Navigationsgrenze (bestehende Regel)");
            assertEquals(9, seite, "kein Seitensprung");
        });
    }

    @Test
    void ohneAusdruecklicheAuswahlBleibenMehrdeutigeSeitenUnmarkiert() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> blaettern(2));                                 // nur E1 → abgeleitet
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(11, auswahl.heftEintrag());
            assertEquals(101, auswahl.inhalt(), "Seite 2 gehört eindeutig zu I1");
            typfilter.getSelectionModel().select("Verordnung");
            assertEquals(11, auswahl.heftEintrag());
            assertFalse(auswahl.geschuetzt(HEFTEINTRAG), "programmgesteuerte Wiederwahl ist keine Nutzerauswahl");
            assertFalse(auswahl.geschuetzt(INHALT));
            blaettern(3);                                          // I1/I2 überlappen
            assertNull(auswahl.inhalt());
            assertNull(inhalte.getSelectionModel().getSelectedItem());
            assertEquals(11, auswahl.heftEintrag());
            blaettern(5);                                          // E1/E2 überlappen
            assertNull(auswahl.heftEintrag());
            assertNull(eintraege.getSelectionModel().getSelectedItem());
            assertEquals(List.of("Heft 1"), steuerung.kontextteile());
            assertEquals(new Explorersteuerung.Ausgaben(true, false, false), steuerung.ausgaben());
            assertEquals(new QuellenAuswahl.Bereich(1, 20), auswahl.navigationsbereich(20));
        });
    }

    @Test
    void ausgeschalteteSynchronisierungEntkoppeltUndWiedereinschaltenMarkiertNachSeite() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> waehle(eintraege, 11));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(2, seite);
            synchron.set(false);
            waehle(eintraege, 12);
            assertEquals(2, seite, "Explorerwahl springt nicht");
            assertEquals(new QuellenAuswahl.Bereich(2, 5), auswahl.navigationsbereich(20), "Dokumentbereich bleibt");
        });
        warteBis(() -> !steuerung.laedt());
        int abrufe = inhaltsabrufe.get();
        aufFx(() -> {
            typfilter.getSelectionModel().select("Verordnung");
            assertEquals(12, auswahl.heftEintrag(), "Auswahl bleibt beim Filterwechsel");
            assertTrue(auswahl.geschuetzt(HEFTEINTRAG));
            blaettern(3);
            assertEquals(12, auswahl.heftEintrag(), "keine Rückmarkierung bei ausgeschalteter Synchronisierung");
            assertEquals(List.of("Heft 1", "Verordnung B"), steuerung.kontextteile());
        });
        assertEquals(abrufe, inhaltsabrufe.get());
        aufFx(() -> {
            synchron.set(true);
            assertEquals(11, auswahl.heftEintrag(), "Seite 3 liegt nicht in E2: eindeutiger Treffer E1");
            assertFalse(auswahl.geschuetzt(HEFTEINTRAG), "abgeleitete Markierung");
            assertEquals(new QuellenAuswahl.Bereich(2, 5), auswahl.navigationsbereich(20));
        });
    }

    @org.junit.jupiter.api.AfterEach
    void schliessen() throws Throwable {
        if (steuerung != null) aufFx(steuerung::close);
    }

    @Test
    void gespeicherterEintragBleibtBeiTypaenderungOhneSeitensprungGewaehlt() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> waehle(eintraege, 11));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            typfilter.getSelectionModel().select("Verordnung");
            blaettern(4);
            var aktualisiert = eintrag(11, "Verordnung A korrigiert", "Bekanntmachung", 3, 6);
            eintragsbestand = List.of(aktualisiert, eintragsbestand.get(1), eintragsbestand.get(2));
            assertDoesNotThrow(() -> steuerung.ladeNachSpeicherung(1, 11));
            assertSame(aktualisiert, eintraege.getSelectionModel().getSelectedItem());
            assertEquals("Alle", typfilter.getValue());
            assertEquals(4, seite);
            assertEquals(102, auswahl.inhalt(), "Abgeleitete Inhaltsmarkierung bleibt sichtbar");
            assertFalse(auswahl.geschuetzt(INHALT));
            assertEquals(new QuellenAuswahl.Bereich(3, 6), auswahl.navigationsbereich(20));
            assertEquals(List.of("Heft 1", "Verordnung A korrigiert", "I2"), steuerung.kontextteile());
            assertEquals(new Explorersteuerung.Ausgaben(true, true, true), steuerung.ausgaben());
        });
    }

    @Test
    void alterLeseauftragKannGespeichertenStandNichtUeberschreiben() throws Throwable {
        var angefangen = new CountDownLatch(1);
        var weiter = new CountDownLatch(1);
        var fertigGelesen = new CountDownLatch(1);
        vorRueckgabe.set(() -> {
            angefangen.countDown();
            try {
                if (!weiter.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Test wartet zu lange");
            } catch (InterruptedException unterbrochen) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(unterbrochen);
            } finally {
                fertigGelesen.countDown();
            }
        });
        try {
            aufFx(() -> hefte.getSelectionModel().selectFirst());
            assertTrue(angefangen.await(5, TimeUnit.SECONDS));
            aufFx(() -> {
                eintragsbestand = List.of(eintrag(11, "Gespeicherter Stand", "Verordnung", 3, 6));
                assertDoesNotThrow(() -> steuerung.ladeNachSpeicherung(1, 11));
            });
        } finally {
            weiter.countDown();
        }
        assertTrue(fertigGelesen.await(5, TimeUnit.SECONDS));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(1, eintraege.getItems().size());
            assertEquals("Gespeicherter Stand", eintraege.getSelectionModel().getSelectedItem().getTitel());
        });
    }

    @Test
    void klickAufAbgeleiteteInhaltseinheitSchuetztSieAufDerUeberlappungsseite() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> blaettern(2));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(101, auswahl.inhalt());
            assertFalse(auswahl.geschuetzt(INHALT));
            inhalte.applyCss();
            inhalte.layout();
            var zeile = inhalte.lookupAll(".table-row-cell").stream()
                    .filter(knoten -> knoten instanceof javafx.scene.control.TableRow<?> r
                            && r.getItem() == inhalte.getSelectionModel().getSelectedItem())
                    .findFirst().orElseThrow();
            var zelle = zeile.lookup(".table-cell");
        assertNotNull(zelle);
        var position = zelle.localToScene(5, 5);
        var pick = new javafx.scene.input.PickResult(zelle, position.getX(), position.getY());
            zeile.fireEvent(new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_PRESSED,
                    5, 5, 5, 5, javafx.scene.input.MouseButton.PRIMARY, 1,
                    false, false, false, false, true, false, false, false, false, true, pick));
            assertTrue(auswahl.geschuetzt(INHALT));
            blaettern(3);
            assertEquals(101, auswahl.inhalt());
            assertEquals(List.of("Heft 1", "Verordnung A", "I1"), steuerung.kontextteile());
        });
    }

    @Test
    void doppelklickSpringtAufAllenEbenenAuchBeiBereitsGewaehlt() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> pruefeDoppelklick(hefte, 6, 1, new QuellenAuswahl.Bereich(1, 20)));
        aufFx(() -> waehle(eintraege, 11));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> pruefeDoppelklick(eintraege, 4, 2, new QuellenAuswahl.Bereich(2, 5)));
        aufFx(() -> {
            waehle(inhalte, 102);
            pruefeDoppelklick(inhalte, 4, 3, new QuellenAuswahl.Bereich(3, 5));
        });
    }

    @Test
    void eigenstaendigerExplorerSpringtExplizitAuchOhneSynchronisierung() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> {
            synchron.set(false);
            waehle(eintraege, 11);
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            var haupt = new javafx.stage.Stage();
            explorerInhalt.getScene().setRoot(new javafx.scene.layout.StackPane());
            try (var fenster = new ExplorerFenster(haupt, new javafx.scene.layout.Region(), explorerInhalt)) {
                fenster.wechsle(ExplorerFenster.Modus.FENSTER);
                int aktivVorher = aktivierungen;
                waehle(inhalte, 102);
                pruefeDoppelklick(inhalte, 18, 3, new QuellenAuswahl.Bereich(3, 5));
                pruefeDoppelklick(eintraege, 18, 2, new QuellenAuswahl.Bereich(2, 5));
                assertNull(auswahl.inhalt(), "Der Sprung zum Hefteintrag löst seine Unterauswahl");
                pruefeDoppelklick(hefte, 18, 1, new QuellenAuswahl.Bereich(1, 20));
                assertNull(auswahl.heftEintrag(), "Erneuter Heftklick kehrt zur Heftebene zurück");
                assertEquals(aktivVorher + 3, aktivierungen);
                assertFalse(synchron.get());
            } finally {
                haupt.close();
            }
        });
    }

    @Test
    void zurDokumentansichtAktiviertMinimiertesHauptfensterAuchAufDerBereitsAngezeigtenSeite() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> {
            synchron.set(false);
            var vordergrundAufrufe = new AtomicInteger();
            var haupt = new javafx.stage.Stage() {
                @Override public void toFront() {
                    vordergrundAufrufe.incrementAndGet();
                    super.toFront();
                }
            };
            var bild = new javafx.scene.control.ScrollPane();
            var ansichten = new Dokumentansichten(bild, new javafx.scene.layout.Region());
            haupt.setScene(new javafx.scene.Scene(ansichten, 400, 250));
            explorerInhalt.getScene().setRoot(new javafx.scene.layout.StackPane());
            try (var explorer = new ExplorerFenster(haupt, new javafx.scene.layout.Region(), explorerInhalt)) {
                haupt.show();
                ansichten.waehle(QuellenAuswahl.Ansicht.OCR);
                explorer.wechsle(ExplorerFenster.Modus.FENSTER);
                haupt.setIconified(true);
                int vorher = vordergrundAufrufe.get();
                int spruengeVorher = seitenspruenge;
                aktiviereHauptfenster = () -> PostverordnungenApp.aktiviereDokumentansicht(haupt, ansichten, bild);

                steuerung.zumDokument();

                assertFalse(haupt.isIconified());
                assertEquals(vorher + 1, vordergrundAufrufe.get());
                assertEquals(QuellenAuswahl.Ansicht.BEIDE, ansichten.ansicht());
                assertEquals(spruengeVorher, seitenspruenge);
                assertFalse(synchron.get());
            } finally {
                haupt.close();
            }
        });
    }

    @Test
    void ersterKlickAufNeueZeileUndDoppelklickLoesenZusammenNurEinenSprungAus() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> {
            typfilter.getSelectionModel().select("Verordnung");
            var eintrag = eintraege.getItems().get(1);
            var zeile = zeileFuer(eintraege, eintrag);
            int vorher = seitenspruenge;
            klicke(zeile, 1);
            assertEquals(5, seite);
            klicke(zeile, 2);
            assertEquals(1, seitenspruenge - vorher);
            assertEquals(12, auswahl.heftEintrag());
            assertEquals("Verordnung", typfilter.getValue());
        });
    }

    @Test
    void doppelklickAufUngewaehltesHeftSpringtAuchBeiVerzoegertemLadenGenauEinmal() throws Throwable {
        waehleHeftUndWarte();
        var zielheft = new Heft();
        zielheft.setHeftID(2);
        zielheft.setHeftNummer("2");
        zielheft.setSeiteVon(14);
        zielheft.setSeiteBis(20);
        var zieleintrag = eintrag(21, "Verordnung in Heft 2", "Verordnung", 15, 17);
        zieleintrag.setHeftID(2);
        var ladeBeginn = new CountDownLatch(1);
        var ladeFreigabe = new CountDownLatch(1);
        vorRueckgabe.set(() -> {
            ladeBeginn.countDown();
            try {
                assertTrue(ladeFreigabe.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException unterbrochen) {
                Thread.currentThread().interrupt();
                throw new AssertionError(unterbrochen);
            }
        });
        var vorher = new AtomicInteger();
        try {
            aufFx(() -> {
                blaettern(7);
                hefte.getItems().add(zielheft);
                eintragsbestand = List.of(zieleintrag);
                assertNotSame(zielheft, hefte.getSelectionModel().getSelectedItem());
                vorher.set(seitenspruenge);
                klicke(zeileFuer(hefte, zielheft), 1);
                assertTrue(steuerung.laedt());
            });
            assertTrue(ladeBeginn.await(5, TimeUnit.SECONDS));
            aufFx(() -> {
                assertTrue(steuerung.laedt());
                assertTrue(eintraege.getItems().isEmpty());
                klicke(zeileFuerAuswahl(hefte), 2);
                assertEquals(14, seite);
                assertEquals(vorher.get() + 1, seitenspruenge);
            });
        } finally {
            ladeFreigabe.countDown();
        }
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(14, seite);
            assertEquals(vorher.get() + 1, seitenspruenge);
            assertEquals(2, auswahl.heft());
            assertSame(zielheft, hefte.getSelectionModel().getSelectedItem());
            assertTrue(auswahl.geschuetzt(HEFT));
            assertEquals(new QuellenAuswahl.Bereich(14, 20), auswahl.navigationsbereich(20));
            assertEquals(List.of(zieleintrag), eintraege.getItems());
            assertNull(auswahl.heftEintrag());
            assertNull(eintraege.getSelectionModel().getSelectedItem());
            assertTrue(inhalte.getItems().isEmpty());
        });
    }

    private void pruefeDoppelklick(TableView<?> tabelle, int start, int ziel, QuellenAuswahl.Bereich grenze) {
        blaettern(start);
        var zeile = zeileFuerAuswahl(tabelle);
        int vorher = seitenspruenge;
        klicke(zeile, 1);
        assertEquals(start, seite, "Erneuter Einfachklick springt nicht");
        klicke(zeile, 2);
        assertEquals(ziel, seite);
        assertEquals(1, seitenspruenge - vorher, "Genau ein Dokumentwechsel");
        assertEquals(grenze, auswahl.navigationsbereich(20));
    }

    private static javafx.scene.Node zeileFuerAuswahl(TableView<?> tabelle) {
        return zeileFuer(tabelle, tabelle.getSelectionModel().getSelectedItem());
    }

    private static javafx.scene.Node zeileFuer(TableView<?> tabelle, Object eintrag) {
        tabelle.getScene().getRoot().applyCss();
        tabelle.getScene().getRoot().layout();
        return tabelle.lookupAll(".table-row-cell").stream()
                .filter(knoten -> knoten instanceof javafx.scene.control.TableRow<?> r
                        && !r.isEmpty() && r.getItem() == eintrag)
                .findFirst().orElseThrow();
    }

    private static void klicke(javafx.scene.Node zeile, int anzahl) {
        var zelle = zeile.lookup(".table-cell");
        assertNotNull(zelle);
        var position = zelle.localToScene(5, 5);
        var pick = new javafx.scene.input.PickResult(zelle, position.getX(), position.getY());
        for (var typ : List.of(javafx.scene.input.MouseEvent.MOUSE_PRESSED,
                javafx.scene.input.MouseEvent.MOUSE_RELEASED, javafx.scene.input.MouseEvent.MOUSE_CLICKED)) {
            zelle.fireEvent(new javafx.scene.input.MouseEvent(typ, position.getX(), position.getY(), 5, 5,
                    javafx.scene.input.MouseButton.PRIMARY, anzahl, false, false, false, false,
                    typ == javafx.scene.input.MouseEvent.MOUSE_PRESSED, false, false, false, false, true, pick));
        }
    }

    // ---------------------------------------------------------------- Hilfen

    private void waehleHeftUndWarte() throws Throwable {
        aufFx(() -> hefte.getSelectionModel().selectFirst());
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(1, auswahl.heft());
            assertTrue(auswahl.geschuetzt(HEFT));
            assertEquals(List.of("Alle", "Bekanntmachung", "Verordnung"), typfilter.getItems());
        });
    }

    /** Nutzerwahl über das Auswahlmodell, wie ein Klick in der Tabelle. */
    private static <T> void waehle(TableView<T> tabelle, int id) {
        for (T zeile : tabelle.getItems()) {
            int zeilenId = zeile instanceof HeftEintrag e ? e.getHeftEintragID()
                    : ((InhaltTabellenEintrag) zeile).getInhaltseinheitId();
            if (zeilenId == id) {
                tabelle.getSelectionModel().select(zeile);
                return;
            }
        }
        fail("Zeile " + id + " fehlt");
    }

    private static HeftEintrag eintrag(int id, String titel, String typ, int von, int bis) {
        HeftEintrag e = new HeftEintrag();
        e.setHeftEintragID(id);
        e.setHeftID(1);
        e.setTitel(titel);
        e.setTypBezeichnung(typ);
        e.setSeiteVon(von);
        e.setSeiteBis(bis);
        return e;
    }

    private static InhaltTabellenEintrag inhalt(int id, String titel, int von, int bis) {
        var i = new InhaltTabellenEintrag("1", titel, von + "–" + bis, null, null, null, null, von, bis);
        i.setInhaltseinheitId(id);
        return i;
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
}
