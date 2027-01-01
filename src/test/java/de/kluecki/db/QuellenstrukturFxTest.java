package de.kluecki.db;

import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.control.*;
import javafx.scene.layout.BorderPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import de.kluecki.db.UI.gestaltung.Fensterregeln;
import javafx.scene.input.*;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.File;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

class QuellenstrukturFxTest {
    @org.junit.jupiter.api.BeforeAll static void startFx() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try {
            Platform.startup(start::countDown);
        } catch (IllegalStateException aktiv) {
            Platform.runLater(start::countDown);
        }
        assertTrue(start.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    @Test void heftDiagramm() throws Exception {
        Heft heft = new Heft();
        heft.setBandID(7);
        heft.setHeftID(5);
        heft.setHeftNummer("12");
        heft.setTitel("Postverordnungsblatt");
        heft.setAusgabeDatum(LocalDate.of(1852, 3, 15));
        heft.setSeiteVon(45);
        heft.setSeiteBis(52);
        String titel = "Verordnung über die Beförderung von Briefsendungen auf den neu eingerichteten Postkursen";
        Explorersteuerung.Quellen quelle = new Explorersteuerung.Quellen() {
            public List<HeftEintrag> hefteintraege(int id) {
                HeftEintrag e = new HeftEintrag();
                e.setHeftEintragID(11);
                e.setTitel(titel);
                e.setNro("23");
                e.setSeiteVon(45);
                e.setSeiteBis(48);
                return List.of(e);
            }
            public List<InhaltTabellenEintrag> inhalte(int id) {
                return List.of(zeile(1, "Annahme und Weiterleitung", 45), zeile(2, "Gebühren", 48));
            }
            public List<InhaltTabellenEintrag> abschnitte(int id) {
                return id == 1 ? List.of(zeile(1, "Annahmeschluss", 45), zeile(2, "Abgangszeiten", 46)) : List.of();
            }
        };
        var bereit = new CompletableFuture<BorderPane>();
        var hauptfenster = new CompletableFuture<Stage>();
        var ziel = new java.util.concurrent.atomic.AtomicReference<Explorersteuerung.Strukturziel>();
        var struktur = new Quellenstruktur();
        Platform.runLater(() -> {
            try {
                Stage haupt = new Stage();
                haupt.setScene(new javafx.scene.Scene(new BorderPane(), 320, 200));
                haupt.show();
                hauptfenster.complete(haupt);
                var stage = struktur.oeffnen(haupt, "Testquelle", "Testband", 7, List.of(heft), () -> heft, quelle, (pfad, fehlt) -> {
                    ziel.set(pfad);
                    Fensterregeln.aktiviereHauptfenster(haupt);
                });
                BorderPane root = (BorderPane) stage.getScene().getRoot();
                root.getTop().lookup(".progress-bar").visibleProperty().addListener((o, alt, neu) -> {
                    if (!neu) bereit.complete(root);
                });
            } catch (Throwable ex) {
                bereit.completeExceptionally(ex);
            }
        });
        var root = bereit.get(10, TimeUnit.SECONDS);
        var haupt = hauptfenster.get(10, TimeUnit.SECONDS);
        FutureTask<Void> pruefung = new FutureTask<>(() -> {
            var stage = (javafx.stage.Stage) root.getScene().getWindow();
            try {
                assertEquals(Modality.NONE, stage.getModality());
                assertEquals(de.kluecki.db.UI.Hilfeziel.H03_1, de.kluecki.db.UI.HilfeKontext.ermittle(stage).orElseThrow());
                if ("150%".equals(System.getProperty("glass.win.uiScale"))) {
                    assertEquals(1.5, stage.getOutputScaleX());
                    assertEquals(1.5, stage.getOutputScaleY());
                }
                assertTrue(stage.isResizable());
                var scroll = assertInstanceOf(ScrollPane.class, root.getCenter());
                root.applyCss();
                root.layout();
                var baum = scroll.getContent();
                assertEquals(6, baum.lookupAll(".struktur-karte").size());
                var hinweise = baum.lookupAll(".struktur-karte").stream()
                        .flatMap(karte -> karte.getProperties().values().stream())
                        .filter(Tooltip.class::isInstance).map(Tooltip.class::cast)
                        .map(Tooltip::getText).sorted().toList();
                assertEquals(List.of(45, 45, 45, 45, 46, 48).stream()
                        .map(s -> "Doppelklick: Seite " + s + " im Hauptfenster öffnen").toList(), hinweise);
                assertEquals(3, baum.lookupAll(".struktur-linien").size());
                assertEquals(6, baum.lookupAll(".struktur-meta").size());
                var lang = baum.lookupAll(".struktur-titel").stream().map(Label.class::cast)
                        .filter(l -> titel.equals(l.getText())).findFirst().orElseThrow();
                assertTrue(lang.getHeight() >= lang.prefHeight(lang.getWidth()) - 1);
                assertTrue(ImageIO.write(SwingFXUtils.fromFXImage(root.snapshot(null, null), null),
                        "png", new File("target/Quellenstruktur.png")));
                var taste = (Button) baum.lookup(".button");
                assertEquals("Zweig zuklappen", taste.getTooltip().getText());
                double breite = baum.getLayoutBounds().getWidth();
                taste.fire();
                assertEquals("Zweig aufklappen", taste.getTooltip().getText());
                root.layout();
                assertTrue(baum.getLayoutBounds().getWidth() < breite);
                taste.fire();
                assertEquals("Zweig zuklappen", taste.getTooltip().getText());
                root.layout();
                assertEquals(breite, baum.getLayoutBounds().getWidth());
                assertTrue(scroll.isPannable());
                var leiste = (ToolBar) root.getTop().lookup(".tool-bar");
                var pdf = leiste.getItems().stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(b -> "PDF exportieren".equals(b.getText())).findFirst().orElseThrow();
                assertNotNull(pdf.getGraphic());
                assertNotNull(pdf.getTooltip());
                var auswahl = new CompletableFuture<List<?>>();
                Platform.runLater(() -> {
                    var dialog = javafx.stage.Window.getWindows().stream().filter(Stage.class::isInstance)
                            .map(Stage.class::cast).filter(s -> "PDF exportieren".equals(s.getTitle())).findFirst().orElseThrow();
                    try {
                        var liste = (ComboBox<?>) dialog.getScene().getRoot().lookup(".combo-box");
                        auswahl.complete(List.copyOf(liste.getItems()));
                    } catch (Throwable ex) {
                        auswahl.completeExceptionally(ex);
                    } finally {
                        dialog.close();
                    }
                });
                pdf.fire();
                assertEquals(List.of("Aktuell sichtbare Struktur", "Vollständig aufgeklappte Struktur"), auswahl.join());
                var zoom = (Label) leiste.getItems().get(1);
                ((Button) leiste.getItems().get(2)).fire();
                assertEquals("120 %", zoom.getText());
                baum.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, 100, 150, 100, 150,
                        false, true, false, false, false, false, 0, 40, 0, 40,
                        ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                        ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
                assertEquals("144 %", zoom.getText());
                ((Button) leiste.getItems().get(0)).fire();
                assertEquals("120 %", zoom.getText());
                ((Button) leiste.getItems().get(4)).fire();
                assertEquals("100 %", zoom.getText());
                root.resize(720, 440);
                root.layout();
                scroll.setHvalue(0);
                scroll.setVvalue(0);
                for (var typ : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_RELEASED)) {
                    int p = typ == MouseEvent.MOUSE_PRESSED ? 250 : 180;
                    baum.fireEvent(new MouseEvent(typ, p, p, p, p, MouseButton.PRIMARY, 1,
                            false, false, false, false, typ != MouseEvent.MOUSE_RELEASED, false, false,
                            false, false, false, new PickResult(baum, p, p)));
                }
                assertTrue(scroll.getHvalue() > 0 && scroll.getVvalue() > 0);
                ((Button) leiste.getItems().get(5)).fire();
                root.layout();
                assertTrue(baum.getLayoutBounds().getWidth() <= scroll.getViewportBounds().getWidth());
                assertTrue(baum.getLayoutBounds().getHeight() <= scroll.getViewportBounds().getHeight());
                haupt.setIconified(true);
                lang.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 1, 1, 1, 1, MouseButton.PRIMARY,
                        2, false, false, false, false, false, false, false, false, false, true,
                        new PickResult(lang, 1, 1)));
                assertEquals(new Explorersteuerung.Strukturziel(7, 5, 11, null, null), ziel.get());
                assertTrue(haupt.isShowing());
                assertFalse(haupt.isIconified());
                assertFalse(haupt.isAlwaysOnTop());
                assertNull(stage.getOwner());
                var abschnitt = baum.lookupAll(".struktur-titel").stream().map(Label.class::cast)
                        .filter(l -> "Abgangszeiten".equals(l.getText())).findFirst().orElseThrow();
                abschnitt.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 1, 1, 1, 1, MouseButton.PRIMARY,
                        2, false, false, false, false, false, false, false, false, false, true,
                        new PickResult(abschnitt, 1, 1)));
                assertEquals(new Explorersteuerung.Strukturziel(7, 5, 11, 1, 2), ziel.get());
                assertTrue(stage.isShowing());
                assertFalse(stage.isIconified());
                assertFalse(stage.isAlwaysOnTop());
                stage.setIconified(true);
                assertSame(stage, struktur.oeffnen(haupt, null, null, null, List.of(), () -> null, quelle, (pfad, fehlt) -> fail()));
                assertFalse(stage.isIconified());
                assertSame(scroll, root.getCenter());
                haupt.close();
                assertFalse(stage.isShowing());
            } finally {
                haupt.close();
                stage.close();
            }
            assertTrue(struktur.geschlossen().get());
            return null;
        });
        Platform.runLater(pruefung);
        pruefung.get(10, TimeUnit.SECONDS);
    }

    private static <T> T fx(Callable<T> arbeit) throws Exception {
        var task = new FutureTask<>(arbeit);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }

    private static void lade(ProgressBar fortschritt, Runnable aktion) throws Exception {
        var ende = new CountDownLatch(1);
        fx(() -> {
            fortschritt.visibleProperty().addListener((o, alt, neu) -> {
                if (!neu) ende.countDown();
            });
            aktion.run();
            assertTrue(fortschritt.isVisible());
            return null;
        });
        assertTrue(ende.await(60, TimeUnit.SECONDS));
    }

    @Test void aenderungWaehrendLadenUndBandwechselImSelbenFenster() throws Exception {
        var begonnen = new CountDownLatch(1);
        var weiter = new CountDownLatch(1);
        var stand = new java.util.concurrent.atomic.AtomicInteger(1);
        class Bestand implements Explorersteuerung.Quellen {
            public List<Heft> hefte(int band) {
                if (stand.get() == 4) throw new IllegalStateException("Testfehler");
                return java.util.stream.IntStream.rangeClosed(1, stand.get()).mapToObj(n -> {
                    var h = new Heft();
                    h.setBandID(band);
                    h.setHeftID(band * 10 + n);
                    h.setHeftNummer("" + n);
                    h.setTitel("Band " + band + " Heft " + n);
                    return h;
                }).toList();
            }
            public List<HeftEintrag> hefteintraege(int id) throws Exception {
                int version = stand.get();
                if (version == 2) {
                    begonnen.countDown();
                    // Simuliert eine Datenquelle, die den Abbruch nicht sofort beachtet.
                    try { weiter.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignoriert) {}
                }
                return java.util.stream.IntStream.rangeClosed(1, version).mapToObj(i -> {
                    var e = new HeftEintrag();
                    e.setHeftEintragID(i);
                    e.setTitel("Stand " + version + " Eintrag " + i);
                    return e;
                }).toList();
            }
            public List<InhaltTabellenEintrag> inhalte(int id) { return List.of(); }
            public List<InhaltTabellenEintrag> abschnitte(int id) { return List.of(); }
        }
        var db = new Bestand();
        var struktur = new Quellenstruktur();
        Stage stage = fx(() -> struktur.oeffnen(null, "Quelle", "1843", 7, db.hefte(7), () -> null, db, (z,f) -> {}));
        try {
            var root = fx(() -> (BorderPane) stage.getScene().getRoot());
            var tools = fx(() -> (ToolBar) root.getTop().lookup(".tool-bar"));
            var balken = fx(() -> (ProgressBar) tools.getItems().get(10));
            var pdf = fx(() -> (Button) tools.getItems().get(11));
            lade(balken, () -> ((Button) tools.getItems().get(8)).fire());
            fx(() -> {
                ((Button) tools.getItems().get(2)).fire();
                stand.set(2);
                struktur.geaendert();
                assertTrue(pdf.isDisabled());
                return null;
            });
            assertTrue(begonnen.await(5, TimeUnit.SECONDS));
            stand.set(3);
            fx(() -> { struktur.geaendert(); return null; });
            weiter.countDown();
            for (int i = 0; i < 100 && fx(balken::isVisible); i++) Thread.sleep(25);
            fx(() -> {
                assertFalse(pdf.isDisabled());
                assertEquals("120 %", ((Label) tools.getItems().get(1)).getText());
                var titel = root.lookupAll(".struktur-titel").stream().map(Label.class::cast).map(Label::getText).toList();
                assertTrue(titel.contains("Stand 3 Eintrag 3") && titel.contains("Band 7 Heft 3"), titel.toString());
                assertFalse(titel.contains("Stand 2 Eintrag 1"));
                return null;
            });
            stand.set(4);
            lade(balken, struktur::geaendert);
            fx(() -> {
                assertTrue(pdf.isDisabled());
                assertTrue(root.lookupAll(".struktur-karte").isEmpty());
                stand.set(1);
                assertSame(stage, struktur.oeffnen(null, "Quelle", "1844", 8, db.hefte(8), () -> null, db, (z,f) -> {}));
                root.applyCss();
                root.layout();
                assertTrue(root.lookupAll(".struktur-titel").stream().map(Label.class::cast)
                        .anyMatch(l -> "Band 8 Heft 1".equals(l.getText())));
                assertSame(stage, struktur.oeffnen(null, "Quelle", "1845", 9, List.of(), () -> null, db, (z,f) -> {}));
                root.applyCss();
                root.layout();
                assertTrue(root.lookupAll(".struktur-karte").isEmpty());
                assertTrue(root.lookupAll(".label").stream().map(Label.class::cast)
                        .anyMatch(l -> "Band 1845 enthält keine Hefte.".equals(l.getText())));
                return null;
            });
        } finally {
            weiter.countDown();
            fx(() -> { stage.close(); return null; });
        }
    }

    @Test void grosserBandLaedtNurGeoeffneteEbenen() throws Exception {
        int anzahl = 100;
        var hefte = java.util.stream.IntStream.rangeClosed(1, anzahl).mapToObj(i -> {
            Heft h = new Heft();
            h.setBandID(7);
            h.setHeftID(i);
            h.setHeftNummer(String.valueOf(anzahl + 1 - i));
            h.setSortierung(i);
            h.setSeiteVon(i);
            return h;
        }).toList();
        var aufrufe = new java.util.concurrent.atomic.AtomicInteger();
        var freigabe = new CountDownLatch(1);
        var begonnen = new CountDownLatch(1);
        Explorersteuerung.Quellen quelle = new Explorersteuerung.Quellen() {
            public List<HeftEintrag> hefteintraege(int id) throws Exception {
                assertFalse(Platform.isFxApplicationThread());
                if (id == 2 && freigabe.getCount() > 0) {
                    begonnen.countDown();
                    freigabe.await(10, TimeUnit.SECONDS);
                }
                aufrufe.incrementAndGet();
                return java.util.stream.IntStream.of(1, 2).mapToObj(n -> {
                    HeftEintrag e = new HeftEintrag();
                    e.setHeftEintragID(id * 10 + n);
                    e.setTitel("Bekanntmachung zur Beförderung von Postsendungen");
                    e.setSeiteVon(id);
                    return e;
                }).toList();
            }
            public List<InhaltTabellenEintrag> inhalte(int id) {
                aufrufe.incrementAndGet();
                return List.of(zeile(1, "Annahme", 1), zeile(2, "Versand", 2));
            }
            public List<InhaltTabellenEintrag> abschnitte(int id) {
                aufrufe.incrementAndGet();
                return List.of(zeile(1, "Zeiten", 1), zeile(2, "Bezirke", 2));
            }
        };
        var wahl = new java.util.concurrent.atomic.AtomicReference<Heft>();
        var ziel = new java.util.concurrent.atomic.AtomicReference<Explorersteuerung.Strukturziel>();
        long start = System.nanoTime();
        Stage stage = fx(() -> new Quellenstruktur().oeffnen(null, "Testquelle", "Testband", 7, hefte, wahl::get, quelle,
                (pfad, fehlt) -> ziel.set(pfad)));
        try {
            BorderPane root = fx(() -> (BorderPane) stage.getScene().getRoot());
            ToolBar tools = fx(() -> (ToolBar) root.getTop().lookup(".tool-bar"));
            var modus = fx(() -> (ComboBox<?>) tools.getItems().get(7));
            var auf = fx(() -> (Button) tools.getItems().get(8));
            var zu = fx(() -> (Button) tools.getItems().get(9));
            var balken = fx(() -> (ProgressBar) tools.getItems().get(10));
            Button erstes = fx(() -> {
                root.applyCss();
                root.layout();
                assertEquals("Gesamter Band", modus.getValue());
                var karten = root.lookupAll(".struktur-karte").stream().toList();
                assertEquals(anzahl + 1, karten.size());
                assertEquals("Band", ((Label) karten.getFirst().lookup(".struktur-art")).getText());
                assertEquals("Heft 100", ((Label) karten.get(1).lookup(".struktur-art")).getText());
                assertEquals("Heft 1", ((Label) karten.getLast().lookup(".struktur-art")).getText());
                assertEquals(0, aufrufe.get());
                return (Button) karten.get(1).lookup(".button");
            });
            long uebersicht = System.nanoTime() - start;
            lade(balken, erstes::fire);
            assertEquals(1, aufrufe.get());
            for (int i = 2; i <= 3; i++) {
                int position = i;
                lade(balken, () -> {
                    var karte = root.lookupAll(".struktur-karte").stream().toList().get(position);
                    ((Button) karte.lookup(".button")).fire();
                });
                assertEquals(i, aufrufe.get());
            }
            fx(() -> {
                var abschnitt = root.lookupAll(".struktur-karte").stream().toList().get(4);
                abschnitt.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 1, 1, 1, 1, MouseButton.PRIMARY,
                        2, false, false, false, false, false, false, false, false, false, true,
                        new PickResult(abschnitt, 1, 1)));
                assertEquals(new Explorersteuerung.Strukturziel(7, 1, 11, 1, 1), ziel.get());
                ((Button) tools.getItems().getFirst()).fire();
                assertTrue(ImageIO.write(SwingFXUtils.fromFXImage(root.snapshot(null, null), null),
                        "png", new File("target/Quellenstruktur-Band.png")));
                return null;
            });
            fx(() -> { auf.fire(); return null; });
            assertTrue(begonnen.await(10, TimeUnit.SECONDS));
            fx(() -> {
                assertTrue(balken.isVisible());
                assertTrue(balken.getProgress() > 0);
                zu.fire();
                assertFalse(balken.isVisible());
                assertEquals("Zweig aufklappen", erstes.getTooltip().getText());
                return null;
            });
            freigabe.countDown();
            var pulse = new javafx.animation.AnimationTimer() {
                long letzter, maximum, anzahlPulse;
                public void handle(long jetzt) {
                    if (letzter != 0) maximum = Math.max(maximum, jetzt - letzter);
                    letzter = jetzt;
                    anzahlPulse++;
                }
            };
            long beginn = System.nanoTime();
            lade(balken, () -> { pulse.start(); auf.fire(); });
            fx(() -> {
                pulse.stop();
                root.applyCss();
                root.layout();
                assertEquals(1 + 15 * anzahl, root.lookupAll(".struktur-karte").size());
                assertTrue(pulse.anzahlPulse > 1);
                System.out.printf("Bandtest: Übersicht %d ms, komplett %d ms, %d Pulse, längster Abstand %d ms%n",
                        uebersicht / 1000000, (System.nanoTime() - beginn) / 1000000,
                        pulse.anzahlPulse, pulse.maximum / 1000000);
                long schliessen = System.nanoTime();
                zu.fire();
                root.applyCss();
                root.layout();
                assertEquals("Zweig aufklappen", erstes.getTooltip().getText());
                System.out.printf("Bandtest: Zuklappen %d ms%n", (System.nanoTime() - schliessen) / 1000000);
                return null;
            });
            int vorher = aufrufe.get();
            lade(balken, auf::fire);
            assertEquals(vorher, aufrufe.get());
            assertEquals("Zweig zuklappen", fx(() -> erstes.getTooltip().getText()));
            wahl.set(hefte.getLast());
            lade(balken, () -> modus.getSelectionModel().select(0));
            assertEquals(vorher, aufrufe.get());
            fx(() -> {
                assertEquals(15, root.lookupAll(".struktur-karte").size());
                assertEquals("Heft 1", ((Label) root.lookup(".struktur-art")).getText());
                modus.getSelectionModel().select(1);
                assertEquals(anzahl + 1, root.lookupAll(".struktur-karte").size());
                return null;
            });
        } finally {
            freigabe.countDown();
            fx(() -> { stage.close(); return null; });
        }
    }

    private static InhaltTabellenEintrag zeile(int nr, String titel, int seite) {
        var wert = new InhaltTabellenEintrag(String.valueOf(nr), titel, null);
        wert.setInhaltseinheitId(nr);
        wert.setSeiteVon(seite);
        return wert;
    }
}
