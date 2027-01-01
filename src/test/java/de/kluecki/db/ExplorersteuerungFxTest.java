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
    private TableView<InhaltTabellenEintrag> abschnitte;
    /** ORD-040.2: Abschnitte je Inhaltseinheit; fehlt der Schlüssel, ist der Bestand leer, null = Lesefehler. */
    private final Map<Integer, List<InhaltTabellenEintrag>> abschnittsbestand = new java.util.HashMap<>();
    private ComboBox<String> typfilter;
    private Explorersteuerung steuerung;
    private int seite;
    private int seitenspruenge;
    private int aktivierungen;
    private Runnable aktiviereHauptfenster = () -> {};
    private javafx.scene.layout.HBox explorerInhalt;
    private Map<Integer, List<InhaltTabellenEintrag>> inhaltsbestand;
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

    private Suchgrundleiste suchgrund;

    @BeforeEach
    void aufbau() throws Throwable {
        aufFx(() -> {
            suchgrund = new Suchgrundleiste();
            hefte = Quellenexplorer.tabelle(Quellenexplorer.spalte("Heft", 80, FLEXIBEL, Heft::getHeftNummer));
            eintraege = Quellenexplorer.tabelle(Quellenexplorer.spalte("Titel", 120, FLEXIBEL, HeftEintrag::getTitel));
            inhalte = Quellenexplorer.tabelle(
                    Quellenexplorer.spalte("Titel", 120, FLEXIBEL, InhaltTabellenEintrag::getTitel));
            abschnitte = Quellenexplorer.tabelle(Quellenexplorer.spalte("Nr.", 58, FLEXIBEL,
                    a -> a.getNrAnzeige(inhalte.getSelectionModel().getSelectedItem())));
            typfilter = new ComboBox<>();
            typfilter.getItems().add("Alle");
            typfilter.getSelectionModel().selectFirst();
            eintragsbestand = List.of(
                    eintrag(11, "Verordnung A", "Verordnung", 2, 5),
                    eintrag(12, "Verordnung B", "Verordnung", 5, 8),
                    eintrag(13, "Bekanntmachung", "Bekanntmachung", 9, 10));
            inhaltsbestand = Map.of(
                    11, List.of(inhalt(101, "I1", 2, 3), inhalt(102, "I2", 3, 5)),
                    12, List.of(inhalt(103, "I3", 5, 8)),
                    13, List.of());
            steuerung = new Explorersteuerung(auswahl, synchron, hefte, eintraege, inhalte, abschnitte, typfilter,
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

                        @Override
                        public List<InhaltTabellenEintrag> abschnitte(int inhaltseinheitId) {
                            var liste = abschnittsbestand.getOrDefault(inhaltseinheitId, List.of());
                            if (liste == null) throw new IllegalStateException("Testlesefehler");
                            return liste;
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
                            if (steuerung != null) suchgrund.aktualisiere(auswahl, steuerung.suchtTreffer());
                        }

                        @Override
                        public void aktiviereAnsicht() {
                            aktivierungen++;
                            aktiviereHauptfenster.run();
                        }
                    });
            // wie im Hauptfenster: Controls in einer Szene mit Skins
            var wurzel = explorerInhalt = new javafx.scene.layout.HBox(hefte, eintraege, inhalte, abschnitte, typfilter);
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
            assertFalse(steuerung.begrenzung().aktiv(), "ORD-NAV-04 (O1, E7): eine Auswahl setzt keine Begrenzung");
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
        assertFalse(steuerung.begrenzung().aktiv(), "ORD-NAV-04 (O1, E7): eine Auswahl setzt keine Begrenzung");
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
            assertFalse(steuerung.begrenzung().aktiv(), "ORD-NAV-04 (O1, E7): eine Auswahl setzt keine Begrenzung");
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
            assertFalse(steuerung.begrenzung().aktiv(), "ORD-NAV-04 (O1, E7): eine Auswahl setzt keine Begrenzung");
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
            assertFalse(steuerung.begrenzung().aktiv(), "ORD-NAV-04 (O1, E7): eine Auswahl setzt keine Begrenzung");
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
            assertFalse(steuerung.begrenzung().aktiv(), "ORD-NAV-04 (O1, E7): eine Auswahl setzt keine Begrenzung");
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
            assertFalse(steuerung.begrenzung().aktiv(), "ORD-NAV-04 (O1, E7): eine Auswahl setzt keine Begrenzung");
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
            assertFalse(steuerung.begrenzung().aktiv(), "ORD-NAV-04 (O1, E7): eine Auswahl setzt keine Begrenzung");
            assertEquals(List.of(zieleintrag), eintraege.getItems());
            assertNull(auswahl.heftEintrag());
            assertNull(eintraege.getSelectionModel().getSelectedItem());
            assertTrue(inhalte.getItems().isEmpty());
        });
    }

    private void bayern1844() throws Throwable {
        aufFx(() -> {
            eintragsbestand = List.of(eintrag(11, "460", "Verordnung", 15, 19));
            inhaltsbestand = Map.of(11, List.of(inhalt(101, "Ludwig", 15, 15),
                    inhalt(102, "$. I", 15, 15), inhalt(103, "$. II", 15, 15), inhalt(104, "$. III", 15, 15)));
            hefte.getSelectionModel().selectFirst();
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> waehle(eintraege, 11));
        warteBis(() -> !steuerung.laedt());
    }

    @Test
    void gleicheStartseiteWechseltNurAuswahlUndSpringtNachBlaetternZurueck() throws Throwable {
        bayern1844();
        aufFx(() -> {
            assertEquals(15, seite);
            int vorher = seitenspruenge;
            var zeile = zeileFuer(inhalte, inhalte.getItems().get(2));
            klicke(zeile, 1);
            klicke(zeile, 2);
            assertEquals(103, auswahl.inhalt());
            assertEquals(1, aktivierungen);
            assertEquals(vorher, seitenspruenge);
            assertEquals(15, seite);
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(15, seite);
            blaettern(17);
            assertEquals(17, seite);
            var zeile = zeileFuer(inhalte, inhalte.getItems().get(2));
            klicke(zeile, 1);
            klicke(zeile, 2);
            assertEquals(2, aktivierungen);
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> assertEquals(15, seite));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "ord.maustest", matches = "true")
    void echterDoppelklickImExplorer() throws Throwable {
        bayern1844();
        var fenster = new javafx.stage.Stage[1];
        try {
            aufFx(() -> {
                fenster[0] = new javafx.stage.Stage();
                fenster[0].setScene(explorerInhalt.getScene());
                fenster[0].setAlwaysOnTop(true);
                fenster[0].show();
            });
            warteBis(() -> fenster[0].isFocused());
            for (int start : List.of(15, 17)) {
                Thread.sleep(800); // Fensterposition stabilisieren und vorherige Klickfolge beenden.
                aufFx(() -> {
                    blaettern(start);
                    var cell = zeileFuer(inhalte, inhalte.getItems().get(2)).lookup(".table-cell");
                    var maus = new javafx.scene.robot.Robot();
                    maus.mouseMove(cell.localToScreen(30, 10));
                    maus.mouseMove(cell.localToScreen(10, 10));
                });
                warteBis(() -> zeileFuer(inhalte, inhalte.getItems().get(2)).isHover());
                for (int i = 0; i < 2; i++) {
                    aufFx(() -> {
                        assertTrue(fenster[0].isFocused() && zeileFuer(inhalte, inhalte.getItems().get(2)).isHover());
                        new javafx.scene.robot.Robot().mouseClick(javafx.scene.input.MouseButton.PRIMARY);
                    });
                    Thread.sleep(100);
                }
                warteBis(() -> !steuerung.laedt());
                aufFx(() -> {
                    assertEquals(103, auswahl.inhalt());
                    assertEquals(15, seite);
                    assertEquals(start == 15 ? 1 : 2, aktivierungen);
                });
            }
        } finally {
            aufFx(() -> fenster[0].close());
        }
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
        assertFalse(steuerung.begrenzung().aktiv(), "ORD-NAV-04 (O1, E7): eine Auswahl setzt keine Begrenzung");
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

    // ------------------------------------------------------------ ORD-NAV-04: Navigationsbegrenzung

    private final List<Navigationsbegrenzung.Aenderung> begrenzungsmeldungen = new java.util.ArrayList<>();

    private void beobachteBegrenzung() throws Throwable {
        aufFx(() -> steuerung.begrenzung().beobachte(begrenzungsmeldungen::add));
    }

    // AK13, AK20, R2, T1: Auswahl allein begrenzt nie; Setzen ausdrücklich, tiefste Ebene, Auswahl ändert sie nicht
    @Test
    void begrenzungWirdNurAusdruecklichGesetztUndFolgtNichtDerAuswahl() throws Throwable {
        beobachteBegrenzung();
        aufFx(() -> assertFalse(steuerung.kannBegrenzen(), "ohne Auswahl keine Begrenzung (AK6)"));
        waehleHeftUndWarte();
        aufFx(() -> {
            assertFalse(steuerung.begrenzung().aktiv(), "R1: Heftwahl allein begrenzt nicht");
            assertTrue(steuerung.kannBegrenzen());
            assertTrue(steuerung.begrenzeAufAuswahl());
            assertEquals("Heft 1 · Seiten 1–20", steuerung.begrenzung().bezug().text());
            waehle(eintraege, 13);
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(9, seite);
            assertTrue(steuerung.begrenzung().betrifft(HEFT, 1), "T1: Wahl eines Hefteintrags ändert die Begrenzung nicht");
            assertTrue(steuerung.schalteBegrenzung(), "Strg+B hebt eine aktive Begrenzung auf (R3)");
            assertFalse(steuerung.begrenzung().aktiv());
            assertEquals(9, seite, "Aufheben springt nicht (R3)");
            assertEquals(13, auswahl.heftEintrag(), "Aufheben ändert die Auswahl nicht (R3)");
            assertTrue(steuerung.schalteBegrenzung(), "Strg+B ohne Begrenzung: tiefste gewählte Ebene (R2)");
            assertEquals("Hefteintrag „Bekanntmachung“ · Seiten 9–10", steuerung.begrenzung().bezug().text());
            assertTrue(begrenzungsmeldungen.stream().allMatch(m -> m.statusmeldung() == null),
                    "selbst ausgelöste Änderungen ohne Statushinweis (T5)");
        });
    }

    // R2: Setzen bei Seite außerhalb führt zur Anfangsseite; das Kontextmenü bietet Setzen und Aufheben
    @Test
    void begrenzenAusserhalbFuehrtZurAnfangsseiteUndKontextmenueBietetBeides() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> {
            blaettern(15);
            steuerung.begrenzeAuf(HEFTEINTRAG, eintragsbestand.get(2));   // Bekanntmachung 9–10
            assertEquals(9, seite);
            assertEquals(1, auswahl.heft(), "Auswahl bleibt");
            assertNull(auswahl.heftEintrag(), "Begrenzen wählt nichts aus (T3)");
            var menue = eintraege.getContextMenu();
            assertNotNull(menue);
            assertEquals(List.of("Auf diesen Hefteintrag begrenzen", "Begrenzung aufheben"),
                    menue.getItems().stream().map(javafx.scene.control.MenuItem::getText).toList());
            menue.getItems().get(1).fire();
            assertFalse(steuerung.begrenzung().aktiv());
            assertEquals("Auf dieses Heft begrenzen", hefte.getContextMenu().getItems().getFirst().getText());
            assertEquals("Auf diese Inhaltseinheit begrenzen", inhalte.getContextMenu().getItems().getFirst().getText());
        });
    }

    // R6, AK21, AK23: ausdrücklicher Sprung nach außen hebt mit Statushinweis auf; Blättern innerhalb bleibt
    @Test
    void explorersprungNachAussenHebtDieBegrenzungMitHinweisAuf() throws Throwable {
        beobachteBegrenzung();
        waehleHeftUndWarte();
        aufFx(() -> waehle(eintraege, 11));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertTrue(steuerung.begrenzeAufAuswahl());   // Verordnung A 2–5
            waehle(eintraege, 13);                           // Sprung auf S. 9
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(9, seite);
            assertFalse(steuerung.begrenzung().aktiv());
            assertEquals("Begrenzung auf Hefteintrag „Verordnung A“ aufgehoben – Ziel S. 9 lag außerhalb.",
                    begrenzungsmeldungen.getLast().statusmeldung());
        });
    }

    // K6 (ersetzt die Bandebene): Sprung von außen behält die Auswahl bis zur passenden Ebene
    @Test
    void sprungVonAussenBehaeltDieAuswahlBisZurPassendenEbene() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> waehle(eintraege, 11));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            waehle(inhalte, 101);
            steuerung.behalteAuswahlFuer(3);
            assertEquals(101, auswahl.inhalt(), "Seite 3 liegt in I1");
            steuerung.behalteAuswahlFuer(5);
            assertNull(auswahl.inhalt(), "Seite 5 liegt nicht in I1");
            assertEquals(11, auswahl.heftEintrag(), "aber in Verordnung A");
            steuerung.behalteAuswahlFuer(12);
            assertNull(auswahl.heftEintrag());
            assertNull(eintraege.getSelectionModel().getSelectedItem());
            assertEquals(1, auswahl.heft(), "Heft 1 enthält Seite 12 (K6)");
            assertEquals(1, hefte.getSelectionModel().getSelectedItem().getHeftID());
        });
    }

    // K2: dauerhafter Hinweis, wenn die Seite außerhalb der gewählten Einheit liegt
    @Test
    void ausserhalbHinweisNenntEinheitUndBereich() throws Throwable {
        synchron.set(false);   // Blättern ohne Rückmarkierung: die Auswahl bleibt auf Verordnung A
        waehleHeftUndWarte();
        aufFx(() -> waehle(eintraege, 11));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            seite = 3;
            assertNull(steuerung.ausserhalbHinweis());
            seite = 9;
            assertEquals("Seite 9 liegt außerhalb von Hefteintrag „Verordnung A“ (S. 2–5)", steuerung.ausserhalbHinweis());
        });
    }

    // R9, R10, AK59, AK60 (U3/U4): Neuladen der Heftliste ohne Sprung; Begrenzung folgt oder entfällt
    @Test
    void neuladenDerHeftlisteFolgtDerBegrenzungOderHebtSieAuf() throws Throwable {
        beobachteBegrenzung();
        waehleHeftUndWarte();
        aufFx(() -> {
            assertTrue(steuerung.begrenzeAufAuswahl());
            blaettern(4);
            int spruenge = seitenspruenge;
            Heft geaendert = new Heft();
            geaendert.setHeftID(1);
            geaendert.setHeftNummer("1");
            geaendert.setSeiteVon(1);
            geaendert.setSeiteBis(15);
            steuerung.ladeHefteNeu(List.of(geaendert), true);
            assertEquals(1, auswahl.heft(), "Heft ändern: Heft bleibt gewählt (AK59)");
            assertSame(geaendert, hefte.getSelectionModel().getSelectedItem());
            assertEquals(new QuellenAuswahl.Bereich(1, 15), steuerung.begrenzung().bereich(20), "R9");
            assertEquals("Begrenzung an geänderten Bereich angepasst (S. 1–15).",
                    begrenzungsmeldungen.getLast().statusmeldung());
            assertEquals(spruenge, seitenspruenge, "kein Seitensprung");
            assertEquals(4, seite);
            steuerung.ladeHefteNeu(List.of(), true);
            assertFalse(steuerung.begrenzung().aktiv(), "R10: Heft gelöscht");
            assertEquals(Navigationsbegrenzung.Grund.BEZUG_ENTFALLEN, begrenzungsmeldungen.getLast().grund());
            assertNull(auswahl.heft());
            assertEquals(4, seite);
        });
    }

    // F1, AK58: nach „Heft erfassen“ ist kein Heft gewählt; eine fremde Begrenzung bleibt unverändert (R11)
    @Test
    void neuladenNachHeftErfassenWaehltAbUndLaesstBegrenzungStehen() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> {
            assertTrue(steuerung.begrenzeAufAuswahl());
            Heft neu = new Heft();
            neu.setHeftID(2);
            neu.setHeftNummer("2");
            neu.setSeiteVon(21);
            neu.setSeiteBis(30);
            steuerung.ladeHefteNeu(List.of(hefte.getItems().getFirst(), neu), false);
            assertNull(auswahl.heft());
            assertNull(hefte.getSelectionModel().getSelectedItem());
            assertTrue(eintraege.getItems().isEmpty());
            assertTrue(steuerung.begrenzung().betrifft(HEFT, 1));
        });
    }

    // AK17, AK18, AK19 (F4, F5, F3): Hefteintrag ändern; die Begrenzung folgt nur ihrem eigenen Bezug
    @org.junit.jupiter.params.ParameterizedTest(name = "Synchronisierung {0}")
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void geaenderterHefteintragPasstNurDieEigeneBegrenzungAn(boolean sync) throws Throwable {
        {
            beobachteBegrenzung();
            synchron.set(sync);
            waehleHeftUndWarte();
            aufFx(() -> {
                waehle(eintraege, 12);   // Verordnung B 5–8
                ladeNachSpeicherung(1, 11);
                assertFalse(steuerung.begrenzung().aktiv(), "F3: ohne Begrenzung entsteht keine (AK19)");
                steuerung.begrenzeAuf(HEFTEINTRAG, eintragsbestand.get(1));
                eintragsbestand = List.of(eintragsbestand.get(0),
                        eintrag(12, "Verordnung B", "Verordnung", 5, 9), eintragsbestand.get(2));
                ladeNachSpeicherung(1, 11);   // F5: anderer Eintrag gespeichert
                assertEquals(new QuellenAuswahl.Bereich(5, 8), steuerung.begrenzung().bereich(20), "AK18");
                ladeNachSpeicherung(1, 12);   // F4
                assertEquals(new QuellenAuswahl.Bereich(5, 9), steuerung.begrenzung().bereich(20), "AK17, sync=" + sync);
                assertEquals("Begrenzung an geänderten Bereich angepasst (S. 5–9).",
                        begrenzungsmeldungen.getLast().statusmeldung());
            });
        }
    }

    // AK22 (T2), AK23 (T1, K2): Synchronisierung umschalten und Wahl außerhalb lassen die Begrenzung stehen
    @Test
    void synchronisierungUndWahlBeiAusgeschalteterSynchronisierungLassenDieBegrenzungStehen() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> waehle(eintraege, 11));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertTrue(steuerung.begrenzeAufAuswahl());   // Verordnung A 2–5, Seite 2
            synchron.set(false);
            synchron.set(true);
            synchron.set(false);
            assertTrue(steuerung.begrenzung().betrifft(HEFTEINTRAG, 11), "AK22");
            waehle(eintraege, 13);
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(2, seite, "ohne Synchronisierung kein Sprung");
            assertTrue(steuerung.begrenzung().betrifft(HEFTEINTRAG, 11), "AK23: Begrenzung bleibt");
            assertEquals(List.of("Heft 1", "Bekanntmachung"), steuerung.kontextteile());
            assertEquals("Seite 2 liegt außerhalb von Hefteintrag „Bekanntmachung“ (S. 9–10)",
                    steuerung.ausserhalbHinweis(), "K2");
        });
    }

    // R4: Schlosssymbol in der Bezugszeile, ohne Zeilenhintergrund; verschwindet beim Aufheben
    @Test
    void schlosssymbolKennzeichnetDieBezugszeile() throws Throwable {
        waehleHeftUndWarte();
        aufFx(() -> {
            steuerung.begrenzeAufAuswahl();
            explorerInhalt.applyCss();
            explorerInhalt.layout();
            assertEquals(1, schloesser(hefte));
            steuerung.hebeBegrenzungAuf();
            explorerInhalt.layout();
            assertEquals(0, schloesser(hefte));
        });
    }

    private void ladeNachSpeicherung(int heftId, int eintragId) {
        try {
            steuerung.ladeNachSpeicherung(heftId, eintragId);
        } catch (Exception fehler) {
            throw new AssertionError(fehler);
        }
    }

    private static long schloesser(TableView<?> tabelle) {
        return tabelle.lookupAll(".table-cell").stream()
                .filter(z -> z instanceof javafx.scene.control.TableCell<?, ?> zelle && zelle.getGraphic() != null
                        && zelle.getGraphic().getStyleClass().contains(Explorersteuerung.SCHLOSS))
                .count();
    }

    // R3 (Tastatur): Esc im Dokument hebt auf, ohne Wirkung wird es nicht verbraucht
    @Test
    void escImDokumentHebtDieBegrenzungAuf() throws Throwable {
        aufFx(() -> {
            var dokument = new javafx.scene.control.ScrollPane();
            var fenster = new javafx.stage.Stage();
            fenster.setScene(new javafx.scene.Scene(new javafx.scene.layout.StackPane(dokument), 200, 100));
            fenster.show();
            int[] aufrufe = {0};
            boolean[] wirkung = {true};
            DokumentEingabe.installiereTasten(dokument, () -> {}, () -> {}, () -> {
                aufrufe[0]++;
                return wirkung[0];
            });
            dokument.requestFocus();
            var esc = new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "",
                    javafx.scene.input.KeyCode.ESCAPE, false, false, false, false);
            dokument.fireEvent(esc.copyFor(dokument, dokument));
            assertTrue(dokument.isFocused());
            assertEquals(1, aufrufe[0]);
            var strgEsc = new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "",
                    javafx.scene.input.KeyCode.ESCAPE, false, true, false, false);
            dokument.fireEvent(strgEsc.copyFor(dokument, dokument));
            assertEquals(1, aufrufe[0], "Esc mit Zusatztaste bleibt wirkungslos");
            var feld = new javafx.scene.control.TextField();
            ((javafx.scene.layout.StackPane) fenster.getScene().getRoot()).getChildren().add(feld);
            feld.requestFocus();
            dokument.fireEvent(esc.copyFor(dokument, dokument));
            assertEquals(1, aufrufe[0], "Fokus im Textfeld: Esc gehört dem Feld");
            fenster.hide();
        });
    }

    // ------------------------------------------------------------ ORD-040.2: Abschnittsebene

    private static InhaltTabellenEintrag abschnitt(int id, String nr, String titel, int von, Integer bis) {
        var a = new InhaltTabellenEintrag(nr, titel, bis == null ? "" + von : von + "-" + bis, null, null, null, null, von, bis);
        a.setInhaltseinheitId(id);
        a.setElternId(102);
        return a;
    }

    /** I2 (3–5) mit A1 (3), A2 (4–5); I1 ohne Abschnitte. Danach ist I2 gewählt. */
    private void waehleI2MitAbschnitten() throws Throwable {
        abschnittsbestand.put(102, List.of(abschnitt(201, "1", "A1", 3, null), abschnitt(202, "2", "A2", 4, 5)));
        waehleHeftUndWarte();
        aufFx(() -> waehle(eintraege, 11));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> waehle(inhalte, 102));
        warteBis(() -> !steuerung.laedt());
    }

    // ORD-SUCHE.02 (P7): Sprung zu allen Ebenen über IDs, genau ein Seitenwechsel, nie eine Begrenzung
    @Test
    void suchtrefferSpringtZuInhaltseinheitUndAbschnittOhneBegrenzung() throws Throwable {
        abschnittsbestand.put(102, List.of(abschnitt(201, "1", "A1", 3, null), abschnitt(202, "2", "A2", 4, 5)));
        var fehlt = new AtomicInteger();
        for (boolean sync : new boolean[] {true, false}) {
            aufFx(() -> {
                synchron.set(sync);
                seitenspruenge = 0;
                steuerung.waehleSuchtreffer(1, 11, 102, 202, fehlt::incrementAndGet);
            });
            warteBis(() -> !steuerung.laedt());
            aufFx(() -> {
                assertEquals(11, auswahl.heftEintrag());
                assertEquals(102, auswahl.inhalt());
                assertEquals(202, auswahl.abschnitt());
                assertEquals("A2", abschnitte.getSelectionModel().getSelectedItem().getTitel());
                assertEquals(4, seite);
                assertEquals(1, seitenspruenge, "nur der Sprung zum Ziel");
                assertFalse(steuerung.begrenzung().aktiv());
                seitenspruenge = 0;
                steuerung.waehleSuchtreffer(1, 11, 102, null, fehlt::incrementAndGet);
                assertEquals(102, auswahl.inhalt());
                assertNull(auswahl.abschnitt(), "Ziel ist die Inhaltseinheit");
                assertEquals(3, seite);
                steuerung.waehleSuchtreffer(1, 12, 103, null, fehlt::incrementAndGet);
            });
            warteBis(() -> !steuerung.laedt());
            aufFx(() -> {
                assertEquals(103, auswahl.inhalt());
                assertEquals(5, seite);
                assertFalse(steuerung.begrenzung().aktiv());
                blaettern(1);
            });
        }
        assertEquals(0, fehlt.get());
    }

    @Test
    void suchtrefferAufOffenenHefteintragHebtTiefereAuswahlAuf() throws Throwable {
        waehleI2MitAbschnitten();
        aufFx(() -> {
            assertEquals(102, auswahl.inhalt());
            steuerung.waehleSuchtreffer(1, 11);
            assertEquals(11, auswahl.heftEintrag());
            assertNull(auswahl.inhalt());
            assertNull(auswahl.abschnitt());
            assertNull(inhalte.getSelectionModel().getSelectedItem());
            assertFalse(steuerung.begrenzung().aktiv());
        });
    }

    @Test
    void suchtrefferInnerhalbDerBegrenzungLaesstSieStehenUndFehlendesZielWirdGemeldet() throws Throwable {
        waehleI2MitAbschnitten();
        var fehlt = new AtomicInteger();
        aufFx(() -> {
            assertTrue(steuerung.begrenzeAufAuswahl());   // I2, Seiten 3–5
            steuerung.waehleSuchtreffer(1, 11, 102, 202, fehlt::incrementAndGet);
            assertEquals(4, seite);
            assertTrue(steuerung.begrenzung().aktiv(), "kein Zwischensprung aus der Begrenzung hinaus");
            steuerung.waehleSuchtreffer(1, 11, 102, 999, fehlt::incrementAndGet);
            assertEquals(1, fehlt.get());
            assertEquals(3, seite, "nächsthöhere Ebene");
            steuerung.waehleSuchtreffer(1, 99, 102, null, fehlt::incrementAndGet);
            assertEquals(2, fehlt.get());
            steuerung.waehleSuchtreffer(77, 11, null, null, fehlt::incrementAndGet);
            assertEquals(3, fehlt.get());
        });
    }

    // ORD-SUCHE.03b: dauerhafter Suchgrund für erfasste Einträge

    private static de.kluecki.recherche.Treffer treffer(int eintrag, Integer inhalt, Integer abschnitt, String grund) {
        var herkunft = abschnitt != null ? de.kluecki.recherche.Treffer.Herkunft.ABSCHNITT
                : inhalt != null ? de.kluecki.recherche.Treffer.Herkunft.INHALTSEINHEIT
                : de.kluecki.recherche.Treffer.Herkunft.HEFTEINTRAG;
        var band = new de.kluecki.recherche.Bestand.Band(7, "Baden", 1865, null, null, null);
        return new de.kluecki.recherche.Treffer(herkunft, band, new de.kluecki.recherche.Bestand.Eintrag(
                de.kluecki.recherche.Bestand.Stufe.HEFTEINTRAG, band, 1, "1", eintrag, inhalt, abschnitt, null, null,
                "Titel", null, null, null, 2, null), null, de.kluecki.recherche.Klasse.NAEHERUNG, 1, grund,
                "Post nach Prinsbach");
    }

    private void springe(de.kluecki.recherche.Treffer t) throws Throwable {
        aufFx(() -> {
            suchgrund.erwarte(t);
            var z = t.eintrag();
            steuerung.waehleSuchtreffer(z.heftId(), z.heftEintragId(), z.inhaltId(), z.abschnittId(), () -> { });
        });
        warteBis(() -> !steuerung.laedt());
    }

    private void pruefeSuchgrund(String grund) throws Throwable {
        aufFx(() -> {
            assertEquals(grund != null, suchgrund.isVisible() && suchgrund.isManaged());
            assertEquals(grund == null ? "" : "Suchgrund: " + grund + " · Fundstelle: Post nach Prinsbach",
                    suchgrund.text());
        });
    }

    @Test
    void suchgrundBleibtAufAllenEbenenStehenUndVerschwindetBeimWechsel() throws Throwable {
        abschnittsbestand.put(102, List.of(abschnitt(201, "1", "A1", 3, null), abschnitt(202, "2", "A2", 4, 5)));
        springe(treffer(11, null, null, "G-Eintrag"));       // lädt Heft und Einträge erst nach
        pruefeSuchgrund("G-Eintrag");
        springe(treffer(11, 102, null, "G-Inhalt"));
        pruefeSuchgrund("G-Inhalt");
        springe(treffer(11, 102, 202, "G-Abschnitt"));
        pruefeSuchgrund("G-Abschnitt");
        aufFx(() -> blaettern(5));                            // dieselbe Auswahl
        pruefeSuchgrund("G-Abschnitt");
        springe(treffer(11, 102, 202, "G-neu"));             // zweiter Treffer auf dasselbe Ziel
        pruefeSuchgrund("G-neu");

        aufFx(() -> waehle(abschnitte, 201));
        pruefeSuchgrund(null);
        aufFx(() -> waehle(abschnitte, 202));
        pruefeSuchgrund(null);                                // Rückkehr von Hand belebt ihn nicht wieder

        springe(treffer(11, 102, null, "G-Inhalt"));
        aufFx(() -> waehle(eintraege, 12));
        warteBis(() -> !steuerung.laedt());
        pruefeSuchgrund(null);

        springe(treffer(12, null, null, "G-Eintrag"));
        pruefeSuchgrund("G-Eintrag");
        aufFx(() -> steuerung.leere());                       // Band- oder Gebietswechsel
        pruefeSuchgrund(null);
    }

    @Test
    void suchgrundErscheintNichtAnEinemErsatzziel() throws Throwable {
        waehleI2MitAbschnitten();
        springe(treffer(11, 102, 999, "G"));
        pruefeSuchgrund(null);
        springe(treffer(99, null, null, "G"));
        pruefeSuchgrund(null);
        springe(treffer(11, 102, 202, "G"));
        pruefeSuchgrund("G");
        aufFx(() -> ((javafx.scene.control.Button) suchgrund.getChildren().getLast()).fire());
        pruefeSuchgrund(null);
    }

    /** Darstellung mit langem Suchgrund; Bild nur mit -Dordinata.suche03b.nachweis=&lt;Ordner&gt;. */
    @Test
    void langerSuchgrundBrichtUmUndBleibtBegrenzt() throws Throwable {
        springe(treffer(11, 102, null, "belegte Variante: „Brunspach“ zu Prinzbach (Baden, Ort 12), belegt 1840–1870, "
                + "Kanzlei, Quelle: Testquelle B, S. 7 · ausgeschlossenes Wort möglicherweise vorhanden "
                + "(Variante zeitlich nicht gesichert oder unsicher getrennt)"));
        aufFx(() -> {
            var flaeche = new javafx.scene.layout.VBox(suchgrund);
            var szene = new javafx.scene.Scene(flaeche, 760, 90);
            de.kluecki.db.UI.gestaltung.Gestaltung.anwenden(szene);
            flaeche.applyCss();
            flaeche.layout();
            assertTrue(suchgrund.getHeight() > 30 && suchgrund.getHeight() <= 70, "Höhe " + suchgrund.getHeight());
            assertTrue(suchgrund.getWidth() <= 760);
            String ablage = System.getProperty("ordinata.suche03b.nachweis");
            if (ablage == null) return;
            try {
                javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(flaeche.snapshot(null, null), null),
                        "png", java.nio.file.Path.of(ablage, "09_suchgrund_im_hauptfenster.png").toFile());
            } catch (java.io.IOException fehler) {
                throw new AssertionError(fehler);
            }
        });
    }

    private static String platzhalter(TableView<?> tabelle) {
        return ((javafx.scene.layout.VBox) tabelle.getPlaceholder()).getChildren().stream()
                .filter(javafx.scene.control.Label.class::isInstance)
                .map(k -> ((javafx.scene.control.Label) k).getText()).findFirst().orElseThrow();
    }

    @Test
    void abschnitteFolgenDerInhaltseinheitUndZustaendeBleibenUnterscheidbar() throws Throwable {
        aufFx(() -> assertEquals("Bitte eine Inhaltseinheit wählen.", platzhalter(abschnitte)));
        waehleI2MitAbschnitten();
        aufFx(() -> {
            assertEquals(List.of("1.1", "1.2"), abschnitte.getItems().stream()
                    .map(a -> abschnitte.getColumns().getFirst().getCellData(a)).toList());
            assertNull(auswahl.abschnitt(), "Laden wählt nichts aus");
            waehle(inhalte, 101);
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertTrue(abschnitte.getItems().isEmpty());
            assertEquals("Keine Abschnitte vorhanden.", platzhalter(abschnitte));
            abschnittsbestand.put(102, null);
            steuerung.ladeAbschnitteNeu(102);          // nicht gewählt: nur der Zwischenspeicher entfällt
            waehle(inhalte, 102);
            assertEquals("Abschnitte werden geladen …", platzhalter(abschnitte));
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals("Abschnitte konnten nicht geladen werden.", platzhalter(abschnitte));
            abschnittsbestand.put(102, List.of(abschnitt(201, "1", "A1", 3, null)));
            ((javafx.scene.layout.VBox) abschnitte.getPlaceholder()).getChildren().stream()
                    .filter(javafx.scene.control.Button.class::isInstance)
                    .forEach(k -> ((javafx.scene.control.Button) k).fire());
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(1, abschnitte.getItems().size(), "Erneut laden");
            waehle(eintraege, 12);
            assertTrue(abschnitte.getItems().isEmpty());
            assertEquals("Bitte eine Inhaltseinheit wählen.", platzhalter(abschnitte));
        });
    }

    @Test
    void abschnittswahlSpringtMarkiertUndErscheintImKontext() throws Throwable {
        waehleI2MitAbschnitten();
        aufFx(() -> {
            waehle(abschnitte, 202);
            assertEquals(4, seite);
            assertEquals(List.of("Heft 1", "Verordnung A", "I2", "A2"), steuerung.kontextteile());
            assertFalse(steuerung.begrenzung().aktiv(), "eine Auswahl setzt keine Begrenzung");
            blaettern(5);
            assertEquals(202, auswahl.abschnitt());
            blaettern(3);
            assertEquals(201, auswahl.abschnitt(), "Rückmarkierung folgt der Seite");
            assertEquals(102, auswahl.inhalt());
            assertFalse(auswahl.geschuetzt(ABSCHNITT));
            pruefeDoppelklick(abschnitte, 3, 3, 0);
            synchron.set(false);
            waehle(abschnitte, 202);
            assertEquals(3, seite, "ohne Synchronisierung kein Sprung durch Auswahl");
            assertEquals("Seite 3 liegt außerhalb von Abschnitt „A2“ (S. 4–5)", steuerung.ausserhalbHinweis());
            pruefeDoppelklick(abschnitte, 18, 4, 1);
            pruefeDoppelklick(inhalte, 18, 3, 1);
            assertNull(auswahl.abschnitt(), "Doppelklick auf die Inhaltseinheit führt zu ihrer Ebene zurück");
            assertEquals(2, abschnitte.getItems().size());
        });
    }

    private void pruefeDoppelklick(TableView<?> tabelle, int start, int ziel, int wechsel) {
        blaettern(start);
        int vorher = seitenspruenge;
        klicke(zeileFuerAuswahl(tabelle), 2);
        assertEquals(ziel, seite);
        assertEquals(wechsel, seitenspruenge - vorher);
        assertFalse(steuerung.begrenzung().aktiv());
    }

    @Test
    void lesefehlerBeiZielpruefungUndWiederholungImGleichenHeft() throws Throwable {
        Runnable fehler = () -> { throw new IllegalStateException("Testlesefehler"); };
        var meldungen = new java.util.concurrent.atomic.AtomicInteger();
        var ziel = new Explorersteuerung.Strukturziel(7, 1, 11, null, null);
        vorRueckgabe.set(fehler);
        aufFx(() -> hefte.getSelectionModel().selectFirst());
        warteBis(() -> !steuerung.laedt());
        vorRueckgabe.set(fehler);
        aufFx(() -> steuerung.zurStrukturseite(ziel, meldungen::incrementAndGet));
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(1, meldungen.get());
            assertEquals(1, auswahl.heft());
            assertNull(auswahl.heftEintrag());
            steuerung.zurStrukturseite(ziel, meldungen::incrementAndGet);
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(1, meldungen.get());
            assertEquals(11, auswahl.heftEintrag());
            assertEquals(2, seite);
        });
    }

    @Test
    void falscheStrukturzieleErhaltenAuswahlUndBegrenzung() throws Throwable {
        waehleI2MitAbschnitten();
        aufFx(() -> {
            waehle(abschnitte, 202);
            assertTrue(steuerung.schalteBegrenzung());
            int vorher = seite;
            int fokus = aktivierungen;
            var fehler = new java.util.concurrent.atomic.AtomicInteger();
            eintragsbestand.get(1).setSeiteVon(21);
            var heft = new Explorersteuerung.Strukturziel(7, 1, null, null, null);
            steuerung.zurStrukturseite(heft.kind(12), fehler::incrementAndGet);
            steuerung.zurStrukturseite(heft.kind(11).kind(102).kind(999), fehler::incrementAndGet);
            steuerung.zurStrukturseite(heft.kind(555), fehler::incrementAndGet);
            assertEquals(3, fehler.get());
            assertEquals(vorher, seite);
            assertEquals(fokus, aktivierungen);
            assertEquals(1, auswahl.heft());
            assertEquals(11, auswahl.heftEintrag());
            assertEquals(102, auswahl.inhalt());
            assertEquals(202, auswahl.abschnitt());
            assertTrue(steuerung.begrenzung().betrifft(ABSCHNITT, 202));
        });
    }

    // ORD-VIS-01g.1 (N1): neue Seitenbereiche nach einer Änderung des Seitenmappings
    @Test
    void seitenmappingErneuertBereicheAllerEbenen() throws Throwable {
        waehleI2MitAbschnitten();
        int vorher = seitenspruenge;
        aufFx(() -> {
            waehle(abschnitte, 202);
            assertTrue(steuerung.schalteBegrenzung());
        });
        int nachWahl = seitenspruenge;
        assertTrue(nachWahl >= vorher);
        eintragsbestand = List.of(eintrag(11, "Verordnung A", "Verordnung", 7, 10));
        inhaltsbestand = Map.of(11, List.of(inhalt(102, "I2", 8, 10)));
        abschnittsbestand.put(102, List.of(abschnitt(202, "2", "A2", 9, 10)));
        aufFx(() -> {
            Heft heft = new Heft();
            heft.setHeftID(1);
            heft.setHeftNummer("1");
            heft.setSeiteVon(6);
            heft.setSeiteBis(20);
            steuerung.seitenbereicheGeaendert(List.of(heft));
            assertFalse(steuerung.begrenzung().aktiv(), "Begrenzung mit altem Abschnittsbereich entfällt");
            assertNull(auswahl.heft());
            assertEquals(nachWahl, seitenspruenge, "kein Seitensprung");
            steuerung.zurStrukturseite(new Explorersteuerung.Strukturziel(7, 1, 11, 102, 202), () -> fail());
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(202, auswahl.abschnitt());
            assertEquals(9, seite, "Sprung nutzt den neuen Bereich");
        });
    }

    @Test
    void seitenmappingAktualisiertNurBeiMoeglicherBereichsaenderung() {
        var anzahl = new java.util.concurrent.atomic.AtomicInteger();
        assertEquals(3, PostverordnungenApp.mitAktualisierung(true, () -> 3, anzahl::incrementAndGet));
        assertEquals(1, anzahl.get(), "gespeichert");
        PostverordnungenApp.mitAktualisierung(false, () -> 3, anzahl::incrementAndGet);
        assertEquals(1, anzahl.get(), "ohne betroffene Bereiche");
        assertThrows(de.kluecki.ordinata.security.SicherheitsAusnahme.class, () -> PostverordnungenApp.mitAktualisierung(
                true, () -> { throw new de.kluecki.ordinata.security.SicherheitsAusnahme(
                        de.kluecki.ordinata.security.SicherheitsAusnahme.Art.values()[0], "gesperrt"); }, anzahl::incrementAndGet));
        assertEquals(1, anzahl.get(), "nachweislich nicht gespeichert");
        assertThrows(IllegalStateException.class, () -> PostverordnungenApp.mitAktualisierung(
                true, () -> { throw new IllegalStateException("ungeklärt"); }, anzahl::incrementAndGet));
        assertEquals(2, anzahl.get(), "ungeklärter Ausgang");
    }

    @Test
    void strukturSprungPrueftBandSeiteUndAbschnittsgrenze() throws Throwable {
        waehleI2MitAbschnitten();
        aufFx(() -> {
            waehle(abschnitte, 202);
            assertTrue(steuerung.schalteBegrenzung());
            int vorher = aktivierungen;
            var fehler = new java.util.concurrent.atomic.AtomicInteger();
            steuerung.zurStrukturseite(new Explorersteuerung.Strukturziel(8, 1, 11, 102, 202), fehler::incrementAndGet);
            steuerung.zurStrukturseite(new Explorersteuerung.Strukturziel(7, 1, 11, 102, 999), fehler::incrementAndGet);
            assertEquals(2, fehler.get());
            assertEquals(vorher, aktivierungen);
            var inhalt = new Explorersteuerung.Strukturziel(7, 1, 11, 102, null);
            steuerung.zurStrukturseite(inhalt.kind(202), () -> fail());
            assertEquals(4, seite);
            assertTrue(steuerung.begrenzung().betrifft(ABSCHNITT, 202));
            steuerung.zurStrukturseite(inhalt, () -> fail());
            assertNull(auswahl.abschnitt());
            assertEquals(3, seite);
            assertFalse(steuerung.begrenzung().aktiv());
            assertEquals(vorher + 2, aktivierungen);
        });
    }

    @Test
    void strukturWaehltExaktenAbschnittAuchBeiGleicherStartseite() throws Throwable {
        abschnittsbestand.put(102, List.of(abschnitt(201, "1", "A1", 3, null), abschnitt(202, "2", "A2", 3, 5)));
        var heft = new Explorersteuerung.Strukturziel(7, 1, null, null, null);
        var eintrag = heft.kind(11);
        var inhalt = eintrag.kind(102);
        aufFx(() -> {
            synchron.set(false);
            steuerung.zurStrukturseite(inhalt.kind(202), () -> fail());
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(1, auswahl.heft());
            assertEquals(11, auswahl.heftEintrag());
            assertEquals(102, auswahl.inhalt());
            assertEquals(202, auswahl.abschnitt());
            assertEquals(202, abschnitte.getSelectionModel().getSelectedItem().getInhaltseinheitId());
            assertEquals(3, seite);
            synchron.set(true);
            steuerung.zurStrukturseite(inhalt.kind(201), () -> fail());
            assertEquals(201, auswahl.abschnitt());
            assertEquals(201, abschnitte.getSelectionModel().getSelectedItem().getInhaltseinheitId());
            steuerung.zurStrukturseite(eintrag, () -> fail());
            assertEquals(11, auswahl.heftEintrag());
            assertNull(auswahl.inhalt());
            assertNull(auswahl.abschnitt());
            steuerung.zurStrukturseite(heft, () -> fail());
            assertEquals(1, auswahl.heft());
            assertNull(auswahl.heftEintrag());
            assertEquals(1, seite);
        });
    }

    @Test
    void doppelklickBehaeltAbschnittsgrenzeNurBeiPassendemSprungziel() throws Throwable {
        waehleI2MitAbschnitten();
        aufFx(() -> {
            waehle(abschnitte, 202);
            assertTrue(steuerung.schalteBegrenzung());
            synchron.set(false);
            blaettern(5);
            klicke(zeileFuerAuswahl(abschnitte), 2);
            assertEquals(4, seite);
            assertTrue(steuerung.begrenzung().betrifft(ABSCHNITT, 202));
            klicke(zeileFuerAuswahl(inhalte), 2);
            assertEquals(3, seite);
            assertFalse(steuerung.begrenzung().aktiv());
        });
    }

    @Test
    void begrenzungAufAbschnittIstAusdruecklichUndFolgtDemGespeichertenStand() throws Throwable {
        beobachteBegrenzung();
        waehleI2MitAbschnitten();
        aufFx(() -> {
            waehle(abschnitte, 202);
            assertFalse(steuerung.begrenzung().aktiv());
            assertTrue(steuerung.schalteBegrenzung(), "Strg+B: tiefste gewählte Ebene");
            assertEquals("Abschnitt „A2“ · Seiten 4–5", steuerung.begrenzung().bezug().text());
            assertTrue(steuerung.begrenzung().betrifft(ABSCHNITT, 202));
            abschnitte.applyCss();
            abschnitte.layout();
            assertEquals(1, schloesser(abschnitte));
            assertEquals("Auf diesen Abschnitt begrenzen", abschnitte.getContextMenu().getItems().getFirst().getText());

            abschnittsbestand.put(102, List.of(abschnitt(202, "1", "A2 neu", 5, null), abschnitt(201, "2", "A1", 3, null)));
            steuerung.ladeAbschnitteNeu(102);
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals("Abschnitt „A2 neu“ · Seite 5", steuerung.begrenzung().bezug().text());
            assertEquals("Begrenzung an geänderten Bereich angepasst (S. 5).",
                    begrenzungsmeldungen.getLast().statusmeldung());
            assertEquals(202, auswahl.abschnitt(), "Auswahl bleibt über die ID");
            assertEquals("A2 neu", abschnitte.getSelectionModel().getSelectedItem().getTitel());
            assertEquals(4, seite, "Neuladen springt nicht");
            assertTrue(auswahl.geschuetzt(ABSCHNITT));

            abschnittsbestand.put(102, List.of(abschnitt(201, "2", "A1", 3, null)));
            steuerung.ladeAbschnitteNeu(102);
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertFalse(steuerung.begrenzung().aktiv(), "R10: Bezug entfallen");
            assertNotNull(begrenzungsmeldungen.getLast().statusmeldung());
            assertNull(auswahl.abschnitt());
        });
    }

    @Test
    void sprungNachAussenHebtDieAbschnittsbegrenzungAufUndKuerztDieAuswahl() throws Throwable {
        waehleI2MitAbschnitten();
        aufFx(() -> {
            waehle(abschnitte, 202);
            assertTrue(steuerung.begrenzeAufAuswahl());
            steuerung.behalteAuswahlFuer(3);
            assertNull(auswahl.abschnitt(), "K6: A2 enthält Seite 3 nicht");
            assertEquals(102, auswahl.inhalt());
            assertEquals(2, abschnitte.getItems().size(), "die Liste der Inhaltseinheit bleibt");
            assertTrue(steuerung.begrenzung().aktiv(), "die Auswahl entscheidet nicht über die Begrenzung");
            waehle(abschnitte, 201);
            assertFalse(steuerung.begrenzung().aktiv(), "R6: Ziel außerhalb");
            steuerung.leere();
            assertTrue(abschnitte.getItems().isEmpty());
            assertNull(steuerung.begrenzung().bezug());
        });
    }

    @Test
    void neuladenDerInhaltseinheitenErhaeltInhaltUndAbschnittOhneSprung() throws Throwable {
        waehleI2MitAbschnitten();
        aufFx(() -> {
            waehle(abschnitte, 202);
            int vorher = seitenspruenge;
            steuerung.ladeInhalteNeu(eintraege.getSelectionModel().getSelectedItem());
            assertEquals(vorher, seitenspruenge);
        });
        warteBis(() -> !steuerung.laedt());
        aufFx(() -> {
            assertEquals(102, auswahl.inhalt());
            assertEquals(102, inhalte.getSelectionModel().getSelectedItem().getInhaltseinheitId());
            assertEquals(202, auswahl.abschnitt());
            assertEquals(202, abschnitte.getSelectionModel().getSelectedItem().getInhaltseinheitId());
            assertTrue(auswahl.geschuetzt(ABSCHNITT));
            assertEquals(4, seite);
        });
    }

    /** Bildnachweis: nur mit -Dordinata.040.nachweis=&lt;Ordner&gt;. */
    @Test
    void bildnachweisDerAbschnittsspalte() throws Throwable {
        String ablage = System.getProperty("ordinata.040.nachweis");
        org.junit.jupiter.api.Assumptions.assumeTrue(ablage != null);
        waehleI2MitAbschnitten();
        aufFx(() -> {
            for (var t : List.of(inhalte, abschnitte)) {
                boolean stufe2 = t == abschnitte;
                t.getColumns().get(0).setText(stufe2 ? "Nr." : "Titel");
                if (stufe2) t.getColumns().add(Quellenexplorer.spalte("Titel", 180, FLEXIBEL, InhaltTabellenEintrag::getTitel));
                t.getColumns().add(Quellenexplorer.spalte("Seiten", 70, Quellenexplorer.Spaltenrolle.KOMPAKT,
                        InhaltTabellenEintrag::getSeite));
            }
            waehle(abschnitte, 202);
            assertTrue(steuerung.schalteBegrenzung());
            explorerInhalt.getChildren().clear();
            var bearbeiten = new javafx.scene.control.Button("Bearbeiten");
            var abschnitteBearbeiten = new javafx.scene.control.Button("Bearbeiten");
            for (var b : List.of(bearbeiten, abschnitteBearbeiten)) {
                de.kluecki.db.UI.gestaltung.Symbole.beschrifte(b, de.kluecki.db.UI.gestaltung.Symbole.Linie.PENCIL, "Bearbeiten");
            }
            var explorer = new Quellenexplorer(hefte, eintraege, inhalte, abschnitte, typfilter, bearbeiten,
                    abschnitteBearbeiten, () -> {});
            var buehne = new javafx.stage.Stage();
            var szene = new javafx.scene.Scene(explorer, 1280, 330);
            de.kluecki.db.UI.gestaltung.Gestaltung.anwenden(szene);
            buehne.setScene(szene);
            buehne.show();
            explorer.applyCss();
            explorer.layout();
            try {
                javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(explorer.snapshot(null, null), null),
                        "png", java.nio.file.Path.of(ablage, "04_Explorer_Abschnitte_begrenzt.png").toFile());
            } catch (java.io.IOException fehler) {
                throw new AssertionError(fehler);
            }
            buehne.hide();
        });
    }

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
