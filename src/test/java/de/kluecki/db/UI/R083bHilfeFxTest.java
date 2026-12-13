package de.kluecki.db.UI;

import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.db.model.HilfeHinweis;
import de.kluecki.db.model.HilfeSchritt;
import de.kluecki.db.model.HilfeThema;
import de.kluecki.db.repository.HilfeRepository;
import de.kluecki.ordinata.security.LeseAbfrage;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** ORD-R08.3b, fortgeschrieben in ORD-R10.4.5b/c: Kurzhilfe, Kontext-F1, Hinweisdarstellung, Fensterlage. */
class R083bHilfeFxTest {
    private final List<Stage> eigene = new ArrayList<>();

    @BeforeAll
    static void toolkit() throws Exception {
        assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        var bereit = new CountDownLatch(1);
        try {
            Platform.startup(bereit::countDown);
        } catch (IllegalStateException aktiv) {
            Platform.runLater(bereit::countDown);
        }
        assertTrue(bereit.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
        HilfeDialog.lageSpeicher = new HilfeFensterlage();   // Sitzungsstand der Tests getrennt
        fx(() -> {
            Gestaltung.installiere();
            return null;
        });
    }

    @AfterEach
    void schliessen() throws Exception {
        fx(() -> {
            hilfefenster().forEach(Stage::close);
            eigene.forEach(Stage::close);
            return null;
        });
    }

    // ------------------------------------------------------------------ Laden

    @Test
    void wartetImHintergrundMitLaderingUndNurEinemFenster() throws Exception {
        var abrufe = new AtomicInteger();
        var begonnen = new CountDownLatch(1);
        var antwort = new CountDownLatch(1);
        var repo = new HilfeRepository() {
            @Override
            public HilfeStart ladeKurzhilfe(Runnable pruefe) {
                assertFalse(Platform.isFxApplicationThread());
                abrufe.incrementAndGet();
                begonnen.countDown();
                warte(antwort);
                pruefe.run();
                return new HilfeStart(List.of(thema(10, "Start")), inhalt("Erster Schritt", "Info", "Hinweistext"));
            }
        };
        try {
            fx(() -> {
                HilfeDialog.show(null, repo);
                HilfeDialog.show(null, repo);
                return null;
            });
            assertTrue(begonnen.await(5, TimeUnit.SECONDS));
            fx(() -> {
                assertEquals(1, hilfefenster().size());
                assertInstanceOf(ProgressIndicator.class, dialog().inhaltsbereich().getCenter().lookup(".progress-indicator"));
                assertEquals(1, abrufe.get());
                return null;
            });
        } finally {
            antwort.countDown();
        }
        bis(() -> dialog().inhaltsbereich().getCenter() instanceof ScrollPane);
        fx(() -> {
            var rollen = (ScrollPane) dialog().inhaltsbereich().getCenter();
            assertEquals(ScrollPane.ScrollBarPolicy.NEVER, rollen.getHbarPolicy());
            assertTrue(rollen.isFitToWidth());
            var texte = texte(rollen.getContent());
            assertTrue(texte.contains("1"), texte.toString());
            assertTrue(texte.contains("Erster Schritt"));
            assertTrue(texte.contains("Info"));
            assertTrue(texte.contains("Hinweistext"));
            assertTrue(texte.stream().noneMatch(t -> t.contains(">>>")), texte.toString());
            assertEquals("Start", dialog().titel().getText());
            assertEquals("Allgemeiner Aufruf über das Hilfemenü", dialog().kontext().getText());
            return null;
        });
    }

    @Test
    void fehlerKannWiederholtUndEinLaufendesThemaVerworfenWerden() throws Exception {
        var versuche = new AtomicInteger();
        var themaLaedt = new CountDownLatch(1);
        var antwort = new CountDownLatch(1);
        var verworfen = new CountDownLatch(1);
        var repo = new HilfeRepository() {
            @Override
            public HilfeStart ladeKurzhilfe(Runnable pruefe) {
                if (versuche.incrementAndGet() == 1) throw new IllegalStateException("Testfehler");
                return new HilfeStart(List.of(thema(10, "A"), thema(11, "B")), inhalt("Start", "Info", "x"));
            }

            @Override
            public List<HilfeInhalt> ladeKurzhilfeThema(int id, Runnable pruefe) {
                assertEquals(11, id);
                themaLaedt.countDown();
                warte(antwort);
                try {
                    pruefe.run();
                    fail("Geschlossener Dialog darf das Ergebnis nicht übernehmen");
                } catch (CancellationException erwartet) {
                    verworfen.countDown();
                    throw erwartet;
                }
                return List.of();
            }
        };
        try {
            fx(() -> {
                HilfeDialog.show(null, repo);
                return null;
            });
            bis(() -> dialog().inhaltsbereich().getCenter().lookup(".button") instanceof Button);
            fx(() -> {
                ((Button) dialog().inhaltsbereich().getCenter().lookup(".button")).fire();
                return null;
            });
            bis(() -> dialog().inhaltsbereich().getCenter() instanceof ScrollPane);
            fx(() -> {
                var b = dialog().navigation().getRoot().getChildren().getFirst().getChildren().get(1);
                dialog().navigation().getSelectionModel().select(b);
                return null;
            });
            assertTrue(themaLaedt.await(5, TimeUnit.SECONDS));
            fx(() -> {
                assertInstanceOf(ProgressIndicator.class, dialog().inhaltsbereich().getCenter().lookup(".progress-indicator"));
                hilfefenster().getFirst().close();
                assertTrue(hilfefenster().isEmpty());
                return null;
            });
        } finally {
            antwort.countDown();
        }
        assertTrue(verworfen.await(5, TimeUnit.SECONDS));
    }

    @Test
    void schnellerThemenwechselZeigtNurDasLetzteThema() throws Exception {
        var ersteAntwort = new CountDownLatch(1);
        var repo = new HilfeRepository() {
            @Override
            public HilfeStart ladeKurzhilfe(Runnable pruefe) {
                return new HilfeStart(List.of(thema(10, "A"), thema(11, "B"), thema(12, "C")), inhalt("A-Schritt", "Info", "a"));
            }

            @Override
            public List<HilfeInhalt> ladeKurzhilfeThema(int id, Runnable pruefe) {
                if (id == 11) {
                    warte(ersteAntwort);
                    pruefe.run();
                }
                return inhalt(id == 11 ? "B-Schritt" : "C-Schritt", "Info", "x");
            }
        };
        fx(() -> {
            HilfeDialog.show(null, repo);
            return null;
        });
        bis(() -> dialog().gewaehlt() != null && dialog().gewaehlt() == 10 && dialog().inhaltsbereich().getCenter() instanceof ScrollPane);
        fx(() -> {
            var gruppe = dialog().navigation().getRoot().getChildren().getFirst();
            dialog().navigation().getSelectionModel().select(gruppe.getChildren().get(1));
            dialog().navigation().getSelectionModel().select(gruppe.getChildren().get(2));
            return null;
        });
        ersteAntwort.countDown();   // seriell: der überholte Auftrag B endet erst jetzt und wird verworfen
        bis(() -> texte(dialog().inhaltsbereich().getCenter()).contains("C-Schritt"));
        Thread.sleep(200);
        fx(() -> {
            var texte = texte(dialog().inhaltsbereich().getCenter());
            assertTrue(texte.contains("C-Schritt"));
            assertFalse(texte.contains("B-Schritt"));
            return null;
        });
    }

    @Test
    void leeresThemaUndLeereThemenlisteHabenEigeneMeldungen() throws Exception {
        var repo = new HilfeRepository() {
            @Override
            public HilfeStart ladeKurzhilfe(Runnable pruefe) {
                return new HilfeStart(List.of(thema(10, "Leer")), List.of());
            }
        };
        fx(() -> {
            HilfeDialog.show(null, repo);
            return null;
        });
        bis(() -> texte(dialog().inhaltsbereich().getCenter()).contains("Für dieses Thema sind keine Schritte hinterlegt."));
        fx(() -> {
            hilfefenster().forEach(Stage::close);
            HilfeDialog.show(null, new HilfeRepository() {
                @Override
                public HilfeStart ladeKurzhilfe(Runnable pruefe) {
                    return new HilfeStart(List.of(), List.of());
                }
            });
            return null;
        });
        bis(() -> texte(dialog().inhaltsbereich().getCenter()).contains("Keine Hilfethemen vorhanden."));
    }

    // ------------------------------------------------------------------ Kontext-F1

    @Test
    void kontextaufrufWaehltZielSetztFilterZurueckUndMenueBehaeltAuswahl() throws Exception {
        var owner = fenster("Recherche");
        var repo = standardRepo();
        fx(() -> {
            HilfeDialog.show(owner, repo);
            return null;
        });
        bis(() -> dialog().gewaehlt() != null);
        fx(() -> {
            dialog().filter().setText("grundlagen-thema");   // verdeckt das Ziel
            HilfeDialog.zeige(owner, Optional.of(Hilfeziel.H09), repo);
            return null;
        });
        bis(() -> Integer.valueOf(19).equals(dialog().gewaehlt()) && "OCR-Arbeitsplatz".equals(dialog().titel().getText()));
        fx(() -> {
            assertEquals("", dialog().filter().getText());
            assertTrue(dialog().kontext().getText().contains("Passend zu „Recherche“"), dialog().kontext().getText());
            var auswahl = dialog().navigation().getSelectionModel().getSelectedItem();
            assertEquals(19, ((HilfeThema) auswahl.getValue()).getHilfeThemaID());
            assertEquals(Hilfeziel.Gruppe.OCR, auswahl.getParent().getValue());
            assertTrue(auswahl.getParent().isExpanded());
            HilfeDialog.show(owner, repo);                  // Menü: allgemein, Auswahl bleibt
            assertEquals(19, dialog().gewaehlt());
            assertEquals("Allgemeiner Aufruf über das Hilfemenü", dialog().kontext().getText());
            assertEquals(1, hilfefenster().size());
            return null;
        });
    }

    @Test
    void inaktivesOderUnbekanntesZielFaelltAufErstesAktivesThemaZurueck() throws Exception {
        var owner = fenster("Konfiguration");
        fx(() -> {
            HilfeDialog.zeige(owner, Optional.of(Hilfeziel.H14_2), standardRepo());   // H14.2 ist inaktiv
            return null;
        });
        bis(() -> Integer.valueOf(10).equals(dialog().gewaehlt()));
        fx(() -> {
            assertTrue(dialog().kontext().getText().contains("kein eigenes Thema"), dialog().kontext().getText());
            HilfeDialog.zeige(owner, Optional.empty(), standardRepo());
            assertEquals(10, dialog().gewaehlt());
            return null;
        });
        var themen = List.of(thema(10, "A"), thema(28, "Editor"));
        assertEquals(10, HilfeDialog.zielId(themen, new HilfeDialog.Aufruf(true, Hilfeziel.H14_2, "x"), 10));
        assertEquals(28, HilfeDialog.zielId(themen, new HilfeDialog.Aufruf(true, Hilfeziel.H14_3, "x"), 10));
    }

    @Test
    void besitzerwechselErzeugtFensterNeuUndModalitaetFolgtBesitzer() throws Exception {
        var a = fenster("A");
        var b = fx(() -> {
            var s = new Stage();
            s.initModality(Modality.APPLICATION_MODAL);
            s.setScene(new Scene(new StackPane(), 200, 100));
            s.setTitle("B");
            eigene.add(s);
            s.show();
            return s;
        });
        var repo = standardRepo();
        var erstes = fx(() -> {
            HilfeDialog.zeige(a, Optional.of(Hilfeziel.H02), repo);
            return HilfeDialog.aktuell();
        });
        fx(() -> {
            assertSame(a, erstes.stage().getOwner());
            assertEquals(Modality.NONE, erstes.stage().getModality());
            assertTrue(HilfeKontext.ausgenommen(erstes.stage()));
            HilfeDialog.zeige(b, Optional.of(Hilfeziel.H10), repo);
            var zweites = HilfeDialog.aktuell();
            assertNotSame(erstes, zweites);
            assertFalse(erstes.stage().isShowing());
            assertSame(b, zweites.stage().getOwner());
            assertEquals(Modality.APPLICATION_MODAL, zweites.stage().getModality());
            assertEquals(1, hilfefenster().size());
            return null;
        });
    }

    @Test
    void schliessenStelltFokusUndEingabenDesAusloesersWiederHer() throws Exception {
        var feld = new TextField("ungesichert");
        var owner = fx(() -> {
            var s = new Stage();
            s.setScene(new Scene(new VBox(new TextField(), feld), 300, 120));
            eigene.add(s);
            s.show();
            feld.requestFocus();
            return s;
        });
        fx(() -> {
            HilfeDialog.zeige(owner, Optional.of(Hilfeziel.H11_1), standardRepo());
            return null;
        });
        bis(() -> dialog().gewaehlt() != null);
        fx(() -> {
            dialog().stage().close();
            return null;
        });
        bis(() -> owner.getScene().getFocusOwner() == feld);
        assertEquals("ungesichert", fx(feld::getText));
    }

    @Test
    void filterZeigtPassendeThemenUndLeermeldung() throws Exception {
        fx(() -> {
            HilfeDialog.show(null, standardRepo());
            return null;
        });
        bis(() -> dialog().gewaehlt() != null);
        fx(() -> {
            dialog().filter().setText("ocr");
            var gruppen = dialog().navigation().getRoot().getChildren();
            assertEquals(1, gruppen.size());
            assertEquals(Hilfeziel.Gruppe.OCR, gruppen.getFirst().getValue());
            assertFalse(dialog().filterLeerSichtbar());
            dialog().filter().setText("gibt es nicht");
            assertTrue(dialog().navigation().getRoot().getChildren().isEmpty());
            assertTrue(dialog().filterLeerSichtbar());
            dialog().filter().clear();
            assertEquals(4, dialog().navigation().getRoot().getChildren().size());
            return null;
        });
    }

    @Test
    void langeThemenUndGruppenWerdenUmbrochenOhneHorizontaleScrollleiste() throws Exception {
        String lang = "Seitenmapping-Editor: Seitenbereiche prüfen, verschieben, neu aufbauen und bestätigen (ausführlich)";
        var repo = new HilfeRepository() {
            @Override
            public HilfeStart ladeKurzhilfe(Runnable pruefe) {
                return new HilfeStart(List.of(thema(10, "Start"), thema(4, lang)), inhalt("x", "Info", "y"));
            }
        };
        fx(() -> {
            HilfeDialog.show(null, repo);
            return null;
        });
        bis(() -> dialog().gewaehlt() != null);
        Thread.sleep(150);
        fx(() -> {
            var baum = dialog().navigation();
            baum.applyCss();
            baum.layout();
            assertTrue(baum.lookupAll(".scroll-bar").stream().map(ScrollBar.class::cast)
                    .noneMatch(b -> b.getOrientation() == javafx.geometry.Orientation.HORIZONTAL && b.isVisible()),
                    "keine horizontale Scrollleiste");
            var zelle = baum.lookupAll(".tree-cell").stream().map(javafx.scene.control.TreeCell.class::cast)
                    .filter(c -> lang.equals(c.getText())).findFirst().orElseThrow();
            assertTrue(zelle.isWrapText());
            assertTrue(zelle.getHeight() > 30, "Titel umbrochen: " + zelle.getHeight());
            assertTrue(zelle.getWidth() <= baum.getWidth(), "Zelle nicht breiter als die Navigation");
            assertEquals(HilfeDialog.NAVIGATION_STANDARD, dialog().navigationsbreite(), 3);
            return null;
        });
    }

    @Test
    void suchhilfeIstStrukturiertUndInhaltlichVollstaendig() throws Exception {
        String original;
        try (var ein = R083bHilfeFxTest.class.getResourceAsStream("/hilfe/suchhilfe.txt")) {
            original = new String(ein.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        var inhalt = fx(() -> SuchhilfeDarstellung.inhalt(original));
        fx(() -> {
            var texte = new ArrayList<String>();
            sammleOhneMarken(inhalt, texte);
            String ist = String.join(" ", texte).replaceAll("\\s+", " ").strip();
            String soll = original.replaceAll("(?m)^\\s*[=-]{10,}\\s*$", "").replace("•", "")
                    .replaceAll("(?m)^Hinweis:\\s*$", "").replaceAll("(?m)^(\\d+)\\) ", "$1 ")
                    .replaceAll("\\s+", " ").strip();
            assertEquals(soll, ist, "alle Inhalte in unveränderter Reihenfolge");
            assertFalse(ist.contains("====") || ist.contains("----"));
            assertEquals(8, inhalt.lookupAll(".ord-suchhilfe-abschnitt").size());
            assertEquals(9, inhalt.lookupAll(".ord-suchhilfe-karte").size(), "3 Suchbereiche, 6 Sucharten");
            assertEquals(7, inhalt.lookupAll(".ord-hilfe-hinweis-wichtig").size());
            assertEquals(1, inhalt.lookupAll(".ord-hilfe-hinweis-info").size());
            assertTrue(inhalt.lookupAll(".ord-suchhilfe-beispiel").size() >= 10, "Beispiele " + inhalt.lookupAll(".ord-suchhilfe-beispiel").size());
            assertTrue(inhalt.lookupAll(".ord-suchhilfe-punkt").size() >= 6, "Punkte " + inhalt.lookupAll(".ord-suchhilfe-punkt").size());
            assertTrue(inhalt.lookupAll(".label").stream().map(Label.class::cast)
                    .filter(l -> !l.getStyleClass().contains("ord-hilfe-schrittnummer")
                            && !l.getStyleClass().contains("ord-suchhilfe-marke")
                            && !l.getStyleClass().contains("ord-hilfe-hinweis-typ")).allMatch(Label::isWrapText), "Umbruch");
            return null;
        });
    }

    private static void sammleOhneMarken(Node knoten, List<String> ergebnis) {
        if (knoten instanceof Label l) {
            if (!l.getStyleClass().contains("ord-hilfe-hinweis-typ") && !l.getStyleClass().contains("ord-suchhilfe-marke")) {
                ergebnis.add(l.getText());
            }
            return;
        }
        if (knoten instanceof javafx.scene.Parent p) p.getChildrenUnmodifiable().forEach(k -> sammleOhneMarken(k, ergebnis));
    }

    @Test
    void editorlistenHabenAusreichendenKontrastMitUndOhneFokus() throws Exception {
        var schritte = new javafx.scene.control.ListView<HilfeSchritt>();
        var hinweise = new javafx.scene.control.ListView<HilfeHinweis>();
        var anderes = new TextField();
        fx(() -> {
            HilfeEditorDialog.gestalteSchrittliste(schritte);
            HilfeEditorDialog.gestalteHinweisliste(hinweise);
            var a = new HilfeSchritt();
            a.setReihenfolge(1);
            a.setText("Erster Schritt");
            var b = new HilfeSchritt();
            b.setReihenfolge(2);
            b.setText("Zweiter Schritt");
            schritte.getItems().setAll(a, b);
            var h = new HilfeHinweis();
            h.setTyp("WICHTIG");
            h.setText("Wichtiger Hinweis");
            hinweise.getItems().setAll(h);
            var stage = new Stage();
            stage.setScene(new Scene(new VBox(anderes, schritte, hinweise), 500, 500));
            eigene.add(stage);
            stage.show();
            schritte.getSelectionModel().select(0);
            hinweise.getSelectionModel().select(0);
            return null;
        });
        for (boolean fokus : List.of(true, false)) {
            fx(() -> {
                if (fokus) schritte.requestFocus(); else anderes.requestFocus();
                return null;
            });
            Thread.sleep(100);
            fx(() -> {
                var gewaehlt = zelle(schritte, 0);
                var frei = zelle(schritte, 1);
                var grund = hintergrund(gewaehlt);
                assertEquals(javafx.scene.paint.Color.web("#104B34"), grund, "Auswahl dunkelgrün, Fokus " + fokus);
                assertTrue(kontrast(text(gewaehlt, ".ord-hilfe-schritttext"), grund) >= 4.5, "Schritttext, Fokus " + fokus);
                var nummer = (Label) gewaehlt.lookup(".ord-hilfe-schrittnummer");
                var kreis = hintergrund(nummer);
                assertTrue(kontrast((javafx.scene.paint.Color) nummer.getTextFill(), kreis) >= 4.5, "Ziffer im Kreis");
                assertTrue(kontrast(kreis, grund) >= 3, "Kreis vor der Auswahl erkennbar");
                var cremeGrund = hintergrund(frei);
                assertEquals(javafx.scene.paint.Color.web("#F6F2E7"), cremeGrund, "nicht gewählt: creme");
                assertTrue(kontrast(text(frei, ".ord-hilfe-schritttext"), cremeGrund) >= 4.5, "dunkle Schrift auf Creme");
                var karte = (javafx.scene.layout.Region) zelle(hinweise, 0).lookup(".ord-hilfe-hinweis");
                var kartengrund = hintergrund(karte);
                assertTrue(kontrast(text(karte, ".ord-hilfe-hinweis-text"), kartengrund) >= 4.5, "Hinweistext in gewählter Karte");
                assertTrue(kontrast(text(karte, ".ord-hilfe-hinweis-typ"), kartengrund) >= 3, "Typ in gewählter Karte");
                return null;
            });
        }
    }

    private static javafx.scene.control.ListCell<?> zelle(javafx.scene.control.ListView<?> liste, int index) {
        return liste.lookupAll(".list-cell").stream().map(c -> (javafx.scene.control.ListCell<?>) c)
                .filter(c -> c.getIndex() == index && !c.isEmpty()).findFirst().orElseThrow();
    }

    private static javafx.scene.paint.Color hintergrund(javafx.scene.layout.Region region) {
        return (javafx.scene.paint.Color) region.getBackground().getFills().getLast().getFill();
    }

    private static javafx.scene.paint.Color text(Node wurzel, String selektor) {
        return (javafx.scene.paint.Color) ((Label) wurzel.lookup(selektor)).getTextFill();
    }

    private static double kontrast(javafx.scene.paint.Color a, javafx.scene.paint.Color b) {
        double la = leuchtdichte(a), lb = leuchtdichte(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double leuchtdichte(javafx.scene.paint.Color c) {
        java.util.function.DoubleUnaryOperator k = v -> v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        return 0.2126 * k.applyAsDouble(c.getRed()) + 0.7152 * k.applyAsDouble(c.getGreen()) + 0.0722 * k.applyAsDouble(c.getBlue());
    }

    @Test
    void kontextaufloesungFolgtFokusFensterUndBesitzerkette() throws Exception {
        fx(() -> {
            var ocr = new TextField();
            var dokument = new VBox(ocr);
            var root = new VBox(new TextField(), dokument);
            HilfeKontext.setze(root, Hilfeziel.H02);
            HilfeKontext.setze(dokument, Hilfeziel.H05);
            var haupt = new Stage();
            haupt.setScene(new Scene(root, 200, 100));
            eigene.add(haupt);
            haupt.show();
            ocr.requestFocus();
            assertEquals(Optional.of(Hilfeziel.H05), HilfeKontext.ermittle(haupt));
            ((TextField) root.getChildren().getFirst()).requestFocus();
            assertEquals(Optional.of(Hilfeziel.H02), HilfeKontext.ermittle(haupt));

            var register = new AtomicReference<>(Hilfeziel.H06);
            var recherche = new Stage();
            recherche.setScene(new Scene(new StackPane(new TextField()), 100, 80));
            HilfeKontext.setze(recherche, register::get);
            assertEquals(Optional.of(Hilfeziel.H06), HilfeKontext.ermittle(recherche));
            register.set(Hilfeziel.H07);
            assertEquals(Optional.of(Hilfeziel.H07), HilfeKontext.ermittle(recherche));

            var kind = new Stage();                       // ungetaggter Alert erbt vom Besitzer
            kind.initOwner(recherche);
            kind.setScene(new Scene(new StackPane(), 50, 50));
            assertEquals(Optional.of(Hilfeziel.H07), HilfeKontext.ermittle(kind));

            var alert = new Alert(Alert.AlertType.CONFIRMATION, "Löschen?");
            HilfeKontext.setze(alert, Hilfeziel.H12_1);
            var alertFenster = alert.getDialogPane().getScene().getWindow();
            assertEquals(Optional.of(Hilfeziel.H12_1), HilfeKontext.ermittle(alertFenster));

            var los = new Stage();
            los.setScene(new Scene(new StackPane(), 50, 50));
            assertEquals(Optional.empty(), HilfeKontext.ermittle(los));
            return null;
        });
    }

    @Test
    void f1WirdAbgefangenUndAusgenommeneFensterOeffnenKeineHilfe() throws Exception {
        var aufrufe = new ArrayList<Optional<Hilfeziel>>();
        var normal = fenster("Normal");
        var suchhilfe = fenster("Hilfe zur Suche");
        fx(() -> {
            HilfeKontext.setze(normal, Hilfeziel.H14_1);
            HilfeKontext.ausnehmen(suchhilfe);
            HilfeKontext.installiere((fenster, ziel) -> aufrufe.add(ziel));
            var f1 = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F1, false, false, false, false);
            Event.fireEvent(normal.getScene().getRoot(), f1.copyFor(normal.getScene().getRoot(), normal.getScene().getRoot()));
            Event.fireEvent(suchhilfe.getScene().getRoot(), f1.copyFor(suchhilfe.getScene().getRoot(), suchhilfe.getScene().getRoot()));
            var strgF1 = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F1, false, true, false, false);
            Event.fireEvent(normal.getScene().getRoot(), strgF1);
            assertEquals(List.of(Optional.of(Hilfeziel.H14_1)), aufrufe);
            HilfeKontext.installiere(null);   // andere Tests prüfen das Menü-Tastenkürzel F1
            return null;
        });
    }

    // ------------------------------------------------------------------ Darstellung, Lage, Schutz

    @Test
    void hinweistypenOhneRohmarkerMitGetrenntemTypUndUnveraendertemText() throws Exception {
        fx(() -> {
            pruefeHinweis("WICHTIG", "Achtung, langer Text.", "ord-hilfe-hinweis-wichtig", "Wichtig");
            pruefeHinweis("tipp", "Kleiner Tipp.", "ord-hilfe-hinweis-tipp", "Tipp");
            pruefeHinweis("INFO", "Neutral.", "ord-hilfe-hinweis-info", "Info");
            pruefeHinweis("INFO", "Weiterführend: Handbuch, Kapitel 4.", "ord-hilfe-hinweis-handbuch", "Handbuch");
            var schritt = HilfeDarstellung.schritt(3, "Schritt drei", List.of());
            assertTrue(schritt.getStyleClass().contains("ord-hilfe-schritt"));
            assertEquals(List.of("3", "Schritt drei"), texte(schritt));
            return null;
        });
    }

    @Test
    void editorUebergibtAuchSichtbareSchritteAnDieArchivpruefung() throws Exception {
        var geloescht = new AtomicInteger();
        var meldung = new AtomicReference<String>();
        var repo = new HilfeRepository() {
            @Override public List<HilfeThema> findAlleThemen() { return List.of(thema(9, "Alt")); }
            @Override public List<HilfeSchritt> findSchritteZuThema(int id) {
                var schritt = new HilfeSchritt();
                schritt.setText("Aktiv");
                return List.of(schritt);
            }
            @Override public void deleteThemaById(int id) {
                geloescht.set(id);
                throw new Loeschsperre(Loeschsperre.THEMA_ARCHIVIERT);
            }
        };
        fx(() -> {
            Platform.runLater(() -> {
                var editor = (Stage) Window.getWindows().stream()
                        .filter(w -> w.getScene().getRoot().getStyleClass().contains("ord-hilfe-editor"))
                        .findFirst().orElseThrow();
                try {
                    var root = editor.getScene().getRoot();
                    var liste = (javafx.scene.control.ListView<?>) root.lookup(".ord-hilfe-editorliste");
                    liste.getSelectionModel().selectFirst();
                    var button = root.lookupAll(".button").stream().filter(Button.class::isInstance)
                            .map(Button.class::cast).filter(b -> b.getText().equals("Thema l\u00f6schen"))
                            .findFirst().orElseThrow();
                    Platform.runLater(() -> {
                        var pane = aktuellerDialog();
                        if (pane.getButtonTypes().contains(javafx.scene.control.ButtonType.CANCEL)) {
                            Platform.runLater(() -> {
                                var warnung = aktuellerDialog();
                                meldung.set(warnung.getContentText());
                                warnung.getScene().getWindow().hide();
                            });
                        }
                        ((Button) pane.lookupButton(javafx.scene.control.ButtonType.OK)).fire();
                    });
                    button.fire();
                } finally {
                    editor.close();
                }
            });
            HilfeEditorDialog.show(null, repo);
            return null;
        });
        assertEquals(9, geloescht.get());
        assertEquals(HilfeRepository.Loeschsperre.THEMA_ARCHIVIERT, meldung.get());
    }

    private static javafx.scene.control.DialogPane aktuellerDialog() {
        return Window.getWindows().stream().map(w -> w.getScene().getRoot().lookup(".dialog-pane"))
                .filter(javafx.scene.control.DialogPane.class::isInstance)
                .map(javafx.scene.control.DialogPane.class::cast).findFirst().orElseThrow();
    }

    @Test
    void maximierungUndOffeneHilfeBewahrenDieLetzteNormallage() throws Exception {
        var vorher = HilfeDialog.lageSpeicher;
        var speicher = new HilfeFensterlage();
        HilfeDialog.lageSpeicher = speicher;
        try {
            fx(() -> {
                HilfeDialog.show(null, standardRepo());
                var stage = dialog().stage();
                stage.setMaximized(true);
                stage.close();
                assertTrue(speicher.lade().orElseThrow().maximiert());
                HilfeDialog.show(null, standardRepo());
                stage = dialog().stage();
                assertTrue(stage.isMaximized());
                stage.setMaximized(false);
                return null;
            });
            bis(() -> !dialog().stage().isMaximized());
            fx(() -> {
                var stage = dialog().stage();
                stage.setWidth(880);
                stage.setHeight(600);
                stage.setX(72);
                dialog().teiler().setDividerPosition(0, 310 / dialog().teiler().getWidth());
                stage.setMaximized(true);
                HilfeDialog.merkeLage();
                assertTrue(stage.isShowing());
                var lage = speicher.lade().orElseThrow();
                assertTrue(lage.maximiert());
                assertEquals(880, lage.rechteck().getWidth(), 1);
                assertEquals(72, lage.rechteck().getMinX(), 1);
                assertEquals(310, lage.navigationsbreite(), 4);
                stage.close();
                return null;
            });
        } finally {
            HilfeDialog.lageSpeicher = vorher;
        }
    }

    @Test
    void fensterlageWirdBeimSchliessenUebernommenUndBeimOeffnenAngewendet() throws Exception {
        var speicher = new HilfeFensterlage();
        speicher.speichere(new HilfeFensterlage.Lage(new Rectangle2D(0, 0, 0, 0), false, 0));
        assertTrue(speicher.lade().isEmpty(), "leere Lage wird verworfen");
        var vorher = HilfeDialog.lageSpeicher;
        HilfeDialog.lageSpeicher = speicher;
        try {
            var lage = new HilfeFensterlage.Lage(new Rectangle2D(120, 80, 900, 640), false, 400);
            speicher.speichere(lage);
            fx(() -> {
                HilfeDialog.show(null, standardRepo());
                var stage = dialog().stage();
                assertEquals(900, stage.getWidth(), 1);
                assertEquals("Thema suchen …", dialog().filter().getPromptText());
                return null;
            });
            bis(() -> dialog().gewaehlt() != null
                    && Math.abs(dialog().teiler().getItems().getFirst().getLayoutBounds().getWidth() - 400) < 8);   // abzüglich Teilerbreite
            fx(() -> {
                var stage = dialog().stage();
                dialog().teiler().setDividerPosition(0, 300 / dialog().teiler().getWidth());
                return null;
            });
            fx(() -> {
                dialog().stage().close();
                return null;
            });
            assertEquals(900, speicher.lade().orElseThrow().rechteck().getWidth(), 1);   // X-Lage bestimmt das Fenstersystem
            assertFalse(speicher.lade().orElseThrow().maximiert());
            assertEquals(300, speicher.lade().orElseThrow().navigationsbreite(), 4, "verschobener Teiler wird gespeichert");
        } finally {
            HilfeDialog.lageSpeicher = vorher;
        }
    }

    @Test
    void veroeffentlichungsschutzKurzhilfeLiestNurAktiveDatensaetze() {
        for (var abfrage : List.of(LeseAbfrage.HILFE_THEMEN_AKTIV, LeseAbfrage.HILFE_SCHRITTE_ZU_THEMA,
                LeseAbfrage.HILFE_HINWEISE_ZU_SCHRITT)) {
            assertTrue(abfrage.sql().contains("IstAktiv = 1"), abfrage.kennung());
        }
        assertEquals(27, Hilfeziel.H14_2.themaId());
        assertEquals("H14.2", Hilfeziel.H14_2.kennung());
        assertEquals(Hilfeziel.Gruppe.AUSGABE, Hilfeziel.gruppeVon(27));
        assertEquals(Hilfeziel.Gruppe.WEITERE, Hilfeziel.gruppeVon(9999));
    }

    @Test
    void loeschfehlerWegenArchivierterKinderWirdErkannt() {
        var fk = new java.sql.SQLException("The DELETE statement conflicted with the REFERENCE constraint", "23000", 547);
        assertTrue(HilfeEditorDialog.archivierteKinder(new IllegalStateException("Hilfe HILFE_LOESCHEN", fk)));
        assertFalse(HilfeEditorDialog.archivierteKinder(new IllegalStateException("anderer Fehler",
                new java.sql.SQLException("Timeout", "HYT00", 0))));
    }

    // ------------------------------------------------------------------ Hilfen

    private static void pruefeHinweis(String typ, String text, String klasse, String bezeichnung) {
        var karte = HilfeDarstellung.hinweis(typ, text);
        assertTrue(karte.getStyleClass().contains("ord-hilfe-hinweis"));
        assertTrue(karte.getStyleClass().contains(klasse), karte.getStyleClass().toString());
        assertEquals(List.of(bezeichnung, text), texte(karte));
        assertNotNull(karte.lookup(".ord-lucide-strich"), "Symbol fehlt: " + typ);
    }

    private HilfeRepository standardRepo() {
        var themen = List.of(thema(10, "Erste Schritte"), thema(11, "Hauptfenster"), thema(19, "OCR-Arbeitsplatz"),
                thema(16, "OCR-Import"), thema(1, "Heft erfassen"), thema(26, "Konfiguration"), thema(28, "Hilfe-Editor"));
        return new HilfeRepository() {
            @Override
            public HilfeStart ladeKurzhilfe(Runnable pruefe) {
                return new HilfeStart(themen, inhalt("Start", "Info", "x"));
            }

            @Override
            public List<HilfeInhalt> ladeKurzhilfeThema(int id, Runnable pruefe) {
                return inhalt("Thema " + id, "Tipp", "y");
            }
        };
    }

    private Stage fenster(String titel) throws Exception {
        return fx(() -> {
            var s = new Stage();
            s.setTitle(titel);
            s.setScene(new Scene(new StackPane(new TextField()), 200, 100));
            eigene.add(s);
            s.show();
            return s;
        });
    }

    private static HilfeThema thema(int id, String titel) {
        var thema = new HilfeThema();
        thema.setHilfeThemaID(id);
        thema.setTitel(titel);
        return thema;
    }

    private static List<HilfeRepository.HilfeInhalt> inhalt(String text, String typ, String hinweistext) {
        var schritt = new HilfeSchritt();
        schritt.setReihenfolge(1);
        schritt.setText(text);
        var hinweis = new HilfeHinweis();
        hinweis.setTyp(typ);
        hinweis.setText(hinweistext);
        return List.of(new HilfeRepository.HilfeInhalt(schritt, List.of(hinweis)));
    }

    private static List<String> texte(Node knoten) {
        var ergebnis = new ArrayList<String>();
        sammle(knoten, ergebnis);
        return ergebnis;
    }

    private static void sammle(Node knoten, List<String> ergebnis) {
        if (knoten instanceof Label l && l.getText() != null && !l.getText().isEmpty()) ergebnis.add(l.getText());
        if (knoten instanceof ScrollPane s && s.getContent() != null) sammle(s.getContent(), ergebnis);
        if (knoten instanceof ScrollBar) return;
        if (knoten instanceof javafx.scene.Parent p) p.getChildrenUnmodifiable().forEach(k -> sammle(k, ergebnis));
    }

    private static HilfeDialog dialog() {
        return HilfeDialog.aktuell();
    }

    private static List<Stage> hilfefenster() {
        return Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(fenster -> "Hilfe".equals(fenster.getTitle())).toList();
    }

    private static void warte(CountDownLatch signal) {
        try {
            if (!signal.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Testantwort fehlt");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void bis(Callable<Boolean> bedingung) throws Exception {
        long ende = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            if (fx(bedingung)) return;
            Thread.sleep(25);
        } while (System.nanoTime() < ende);
        fail("UI-Zustand wurde nicht erreicht");
    }

    private static <T> T fx(Callable<T> arbeit) throws Exception {
        var task = new FutureTask<>(arbeit);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
