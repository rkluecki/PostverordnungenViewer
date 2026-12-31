package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.model.BandNavigationEintrag;
import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.GraphicsEnvironment;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static de.kluecki.db.Quellenexplorer.Spaltenrolle.FLEXIBEL;
import static de.kluecki.db.Quellenexplorer.Spaltenrolle.KOMPAKT;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class FeinschliffFxTest {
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
    }

    @Test
    void navigationshinweiseKuerzenLangtextUndBehaltenDenVolltext() throws Throwable {
        aufFx(() -> {
            var pruefung = pruefszene(1280);
            var navigation = pruefung.navigation();
            var hinweise = navigation.getItems().stream().filter(Label.class::isInstance)
                    .map(Label.class::cast).toList();
            var notiz = hinweise.getFirst();
            String kurz = "Notiz: prüfen";
            notiz.setText(kurz);
            pruefung.wurzel().layout();
            assertEquals(kurz, ((javafx.scene.text.Text) notiz.lookup(".text")).getText());
            assertEquals(kurz, notiz.getTooltip().getText());
            assertEquals(kurz, notiz.getAccessibleText());
            assertTrue(notiz.prefWidth(-1) < 240);

            String lang = "Notiz: " + "Jahresbericht und Amtsblatt vergleichen. ".repeat(12);
            notiz.setText(lang);
            pruefung.wurzel().layout();
            assertEquals(240, notiz.prefWidth(-1));
            assertTrue(notiz.minWidth(-1) < notiz.prefWidth(-1));
            assertTrue(navigation.lookupAll(".label").contains(notiz), "Langtext bleibt bei Platz in der Leiste");
            assertTrue(((javafx.scene.text.Text) notiz.lookup(".text")).getText().endsWith("..."));
            assertEquals(lang, notiz.getTooltip().getText());
            assertTrue(notiz.getTooltip().isWrapText());
            assertEquals(lang, notiz.getAccessibleText());

            pruefung.wurzel().resize(410, 460);
            pruefung.wurzel().layout();
            assertTrue(navigation.lookup(".tool-bar-overflow-button").isVisible());
            assertFalse(navigation.lookupAll(".label").contains(notiz), "Bei enger Leiste greift der Überlauf");
            assertEquals(lang, notiz.getAccessibleText());

            notiz.setText("");
            assertFalse(notiz.isVisible());
            assertFalse(notiz.isManaged());
        });
    }

    @Test
    void spaltenbreiteFolgtDerRolleAuchBeiAnderemSpaltentitel() throws Throwable {
        aufFx(() -> {
            var kompakt = Quellenexplorer.spalte("Blattbereich", 75, KOMPAKT, Heft::getHeftNummer);
            var flexibel = Quellenexplorer.spalte("Seiten", 145, FLEXIBEL, Heft::getHeftNummer);
            var tabelle = Quellenexplorer.tabelle(kompakt, flexibel);
            kompakt.setText("Umbenannt");

            assertEquals(75, tabelle.getColumns().getFirst().getWidth());
            assertEquals(75, kompakt.getMinWidth());
            assertEquals(75, kompakt.getMaxWidth());
            assertFalse(kompakt.isResizable());
            assertEquals(45, flexibel.getMinWidth());
            assertTrue(flexibel.isResizable());
        });
    }

    @Test
    void explorerkopfUndTabellenBleibenBeiVerschiedenenBreitenBedienbar() throws Throwable {
        aufFx(() -> {
            for (int breite : new int[]{760, 1280, 1920}) {
                var pruefung = pruefszene(breite);
                var sync = pruefung.sync();
                assertEquals(Color.WHITE, sync.getTextFill());
                assertEquals("Mit Dokumentansicht synchronisieren", sync.getAccessibleText());
                var normal = ((Region) sync.lookup(".box")).getBackground();
                sync.pseudoClassStateChanged(PseudoClass.getPseudoClass("focused"), true);
                pruefung.wurzel().applyCss();
                assertNotEquals(normal, ((Region) sync.lookup(".box")).getBackground());
                assertNull(pruefung.wurzel().lookup(".ord-geplant"), "ORD-040.2: die Spalte Abschnitte ist aktiv");
                assertTrue(pruefung.tabelle().getColumns().get(1).getWidth() >= 45);
                assertEquals(breite == 1920, pruefung.tabelle().getColumns().get(3).isVisible());
                assertEquals(breite == 1920, pruefung.tabelle().getColumns().get(4).isVisible());
                assertEquals(1, pruefung.tabelle().getItems().size());
                assertFalse(pruefung.tabelle().lookupAll(".scroll-bar").stream()
                        .filter(n -> n instanceof ScrollBar b && b.getOrientation() == javafx.geometry.Orientation.HORIZONTAL)
                        .anyMatch(javafx.scene.Node::isVisible));
                assertTrue(pruefung.wurzel().lookupAll(".ord-bereich-titel").stream()
                        .filter(n -> n instanceof Label l && l.getText().equals("Quellenexplorer"))
                        .map(n -> (Label) n).allMatch(l -> l.getWidth() >= l.prefWidth(-1) - 1));
                abbild(pruefung.wurzel(), "explorer_" + breite);
            }
            var sehrSchmal = pruefszene(410);
            var ueberlauf = sehrSchmal.wurzel().lookup(".ord-kopfaktionen .tool-bar-overflow-button");
            assertNotNull(ueberlauf);
            assertTrue(ueberlauf.isVisible());
        });
    }

    @Test
    void seitennavigationUndLucideErhaltenStileUndScharfeVektoren() throws Throwable {
        aufFx(() -> {
            var pruefung = pruefszene(1280);
            try (var explorer = new ExplorerFenster(new javafx.stage.Stage(), new Region(), new Region())) {
                var menu = explorer.menue();
                new Scene(new StackPane(menu), 200, 80).getStylesheets().add(Gestaltung.stylesheetUrl());
                menu.applyCss();
                assertTrue(menu.getStyleClass().contains("ord-primaer"));
                assertEquals(Color.WHITE, ((SVGPath) menu.lookup(".ord-lucide-strich")).getStroke());
            }
            Button weiter = (Button) pruefung.navigation().getItems().get(6);
            assertEquals("Nächste Seite", weiter.getAccessibleText());
            assertEquals(Color.WHITE, ((SVGPath) weiter.lookup(".ord-lucide-strich")).getStroke());
            var normal = weiter.getBackground();
            weiter.pseudoClassStateChanged(PseudoClass.getPseudoClass("hover"), true);
            pruefung.wurzel().applyCss();
            assertNotEquals(normal, weiter.getBackground());
            weiter.arm();
            pruefung.wurzel().applyCss();
            assertNotEquals(normal, weiter.getBackground());
            weiter.disarm();
            weiter.pseudoClassStateChanged(PseudoClass.getPseudoClass("focused"), true);
            pruefung.wurzel().applyCss();
            assertTrue(weiter.getBackground().getFills().size() > normal.getFills().size());
            weiter.setDisable(true);
            pruefung.wurzel().applyCss();
            assertTrue(weiter.getOpacity() < 1);

            TilePane sammlung = new TilePane(8, 8);
            sammlung.setPrefColumns(5);
            for (var linie : Symbole.Linie.values()) {
                var symbol = Symbole.linie(linie);
                var kachel = new VBox(4, symbol, new Label(linie.bezeichnung()));
                kachel.setAlignment(Pos.CENTER);
                kachel.setPrefSize(138, 50);
                sammlung.getChildren().add(kachel);
            }
            new Scene(sammlung, 760, 384).getStylesheets().add(Gestaltung.stylesheetUrl());
            sammlung.applyCss();
            sammlung.layout();
            assertEquals(Symbole.Linie.values().length, sammlung.getChildren().size());
            for (var knoten : sammlung.lookupAll(".ord-lucide-strich")) {
                var strich = (SVGPath) knoten;
                var grenzen = strich.getBoundsInLocal();
                assertTrue(grenzen.getWidth() > 0);
                assertTrue(grenzen.getMinX() >= 0 && grenzen.getMaxX() <= 24
                        && grenzen.getMinY() >= 0 && grenzen.getMaxY() <= 24, strich.getContent());
                assertEquals(Color.web("#104B34"), strich.getStroke());
                assertEquals(2, strich.getStrokeWidth());
                assertEquals(javafx.scene.shape.StrokeLineCap.ROUND, strich.getStrokeLineCap());
                assertEquals(javafx.scene.shape.StrokeLineJoin.ROUND, strich.getStrokeLineJoin());
            }
            abbild(sammlung, "lucide_150", 1.5);
        });
    }

    @Test
    void comboBoxPopupsHabenLesbareNormaleUndMarkierteZellen() throws Throwable {
        var bandzelle = PostverordnungenApp.class.getDeclaredMethod("neueBandzelle", boolean.class);
        bandzelle.setAccessible(true);
        aufFx(() -> {
            Platform.setImplicitExit(false);
            var gebiet = new ComboBox<String>();
            gebiet.getItems().addAll("Baden", "Bayern");
            var filter = new ComboBox<String>();
            filter.getItems().addAll("Alle", "Verordnung");
            var band = new ComboBox<BandNavigationEintrag>();
            band.getItems().addAll(new BandNavigationEintrag(1, null, 1842, null, null, null, null),
                    new BandNavigationEintrag(2, 1, 1842, "Unterband", null, null, null));
            band.setCellFactory(liste -> {
                try {
                    @SuppressWarnings("unchecked")
                    var zelle = (ListCell<BandNavigationEintrag>) bandzelle.invoke(null, true);
                    return zelle;
                } catch (ReflectiveOperationException fehler) {
                    throw new AssertionError(fehler);
                }
            });
            var wurzel = new HBox(8, gebiet, band, filter);
            var szene = new Scene(wurzel, 500, 140);
            szene.getStylesheets().add(Gestaltung.stylesheetUrl());
            var fenster = new javafx.stage.Stage();
            try {
                fenster.setScene(szene);
                fenster.show();
                pruefeComboBoxOhneAuswahl(gebiet);
                for (var auswahl : java.util.List.of(gebiet, band, filter)) {
                    pruefeComboBoxPopup(auswahl);
                }
            } finally {
                fenster.close();
            }
        });
    }

    private static void pruefeComboBoxOhneAuswahl(ComboBox<?> auswahl) {
        assertNull(auswahl.getValue());
        auswahl.show();
        try {
            var skin = (javafx.scene.control.skin.ComboBoxListViewSkin<?>) auswahl.getSkin();
            var liste = (ListView<?>) skin.getPopupContent();
            liste.applyCss();
            liste.layout();
            var zelle = (ListCell<?>) liste.lookup(".list-cell:filled");
            assertNotNull(zelle);
            assertFalse(zelle.isSelected());
            assertEquals(Color.web("#24352D"), zelle.getTextFill());
            assertEquals(Color.web("#FFFDF7"), zelle.getBackground().getFills().getLast().getFill());

            var hover = PseudoClass.getPseudoClass("hover");
            zelle.pseudoClassStateChanged(hover, true);
            liste.applyCss();
            assertEquals(Color.web("#D4E5C8"), zelle.getBackground().getFills().getLast().getFill());
            assertEquals(Color.web("#24352D"), zelle.getTextFill(), "Mausüberfahrt ohne ausgewähltes Gebiet");

            var fokus = PseudoClass.getPseudoClass("focused");
            liste.pseudoClassStateChanged(fokus, true);
            zelle.pseudoClassStateChanged(fokus, true);
            liste.applyCss();
            assertEquals(Color.web("#D4E5C8"), zelle.getBackground().getFills().getLast().getFill());
            assertEquals(Color.web("#24352D"), zelle.getTextFill());
            zelle.pseudoClassStateChanged(hover, false);
            liste.applyCss();
            assertEquals(Color.web("#FFFDF7"), zelle.getBackground().getFills().getLast().getFill());
            assertEquals(Color.web("#24352D"), zelle.getTextFill());
            assertNull(auswahl.getValue());
        } finally {
            auswahl.hide();
        }
    }

    private static void pruefeComboBoxPopup(ComboBox<?> auswahl) {
        auswahl.getSelectionModel().selectFirst();
        auswahl.show();
        try {
            var skin = (javafx.scene.control.skin.ComboBoxListViewSkin<?>) auswahl.getSkin();
            var liste = (ListView<?>) skin.getPopupContent();
            liste.applyCss();
            liste.layout();
            var gewaehlt = (ListCell<?>) liste.lookup(".list-cell:filled:selected");
            assertNotNull(gewaehlt);
            var normal = liste.lookupAll(".list-cell:filled").stream().map(knoten -> (ListCell<?>) knoten)
                    .filter(zelle -> !zelle.isSelected()).findFirst().orElseThrow();
            assertEquals(Color.web("#24352D"), normal.getTextFill());
            assertEquals(Color.web("#FFFDF7"), normal.getBackground().getFills().getLast().getFill());
            pruefeKontrastDerAuswahl(gewaehlt);

            var fokus = PseudoClass.getPseudoClass("focused");
            liste.pseudoClassStateChanged(fokus, true);
            gewaehlt.pseudoClassStateChanged(fokus, true);
            liste.applyCss();
            pruefeKontrastDerAuswahl(gewaehlt);
            assertTrue(gewaehlt.getBackground().getFills().stream()
                    .anyMatch(fuellung -> Color.web("#8FB08A").equals(fuellung.getFill())));
            var hover = PseudoClass.getPseudoClass("hover");
            gewaehlt.pseudoClassStateChanged(hover, true);
            liste.applyCss();
            pruefeKontrastDerAuswahl(gewaehlt);
            gewaehlt.pseudoClassStateChanged(hover, false);

            normal.setDisable(true);
            gewaehlt.setDisable(true);
            liste.applyCss();
            assertEquals(Color.web("#24352D"), normal.getTextFill());
            pruefeKontrastDerAuswahl(gewaehlt);
            assertEquals(0.85, normal.getOpacity());
            assertEquals(0.85, gewaehlt.getOpacity());
        } finally {
            auswahl.hide();
        }
    }

    private static void pruefeKontrastDerAuswahl(ListCell<?> zelle) {
        assertEquals(Color.WHITE, zelle.getTextFill());
        assertEquals(Color.web("#104B34"), zelle.getBackground().getFills().getLast().getFill());
    }

    @Test
    void explorerPopupUndNeutraleMenuesHabenLesbareEintraege() throws Throwable {
        aufFx(() -> {
            Platform.setImplicitExit(false);
            var stage = new javafx.stage.Stage();
            try (var explorer = new ExplorerFenster(stage, new Region(), new Region())) {
                var neutral = new MenuButton("Werkzeuge", null, new MenuItem("Bearbeiten"));
                var wurzel = new HBox(8, explorer.menue(), neutral);
                var szene = new Scene(wurzel, 440, 130);
                szene.getStylesheets().add(Gestaltung.stylesheetUrl());
                stage.setScene(szene);
                stage.show();
                wurzel.applyCss();
                assertEquals(Color.WHITE, ((Label) explorer.menue().lookup(".label")).getTextFill());

                pruefePopup(explorer.menue(), 3, true);
                pruefePopup(neutral, 1, false);
            } finally {
                stage.close();
            }
        });
    }

    private static void pruefePopup(MenuButton knopf, int anzahl, boolean mitAuswahl) {
        knopf.show();
        try {
            var popup = javafx.stage.Window.getWindows().stream()
                    .filter(fenster -> fenster instanceof ContextMenu && fenster.isShowing())
                    .map(fenster -> (ContextMenu) fenster).findFirst().orElseThrow();
            var inhalt = popup.getScene().getRoot();
            inhalt.applyCss();
            var eintraege = inhalt.lookupAll(".menu-item");
            assertEquals(anzahl, eintraege.size());
            if (mitAuswahl) {
                var radio = (Region) inhalt.lookup(".radio-menu-item:checked .radio");
                assertNotNull(radio);
                assertEquals(Color.web("#104B34"), radio.getBackground().getFills().getLast().getFill());
            }
            for (var knoten : eintraege) {
                var eintrag = (Region) knoten;
                var text = (Label) eintrag.lookup(".label");
                assertTrue(text.isVisible() && !text.getText().isBlank());
                assertEquals(Color.web("#24352D"), text.getTextFill());
                for (String zustand : new String[]{"hover", "focused"}) {
                    var pseudoklasse = PseudoClass.getPseudoClass(zustand);
                    eintrag.pseudoClassStateChanged(pseudoklasse, true);
                    inhalt.applyCss();
                    assertEquals(Color.web("#24352D"), text.getTextFill());
                    assertEquals(Color.web("#D4E5C8"), eintrag.getBackground().getFills().getLast().getFill());
                    eintrag.pseudoClassStateChanged(pseudoklasse, false);
                }
            }
        } finally {
            knopf.hide();
        }
    }

    private record Probe(VBox wurzel, CheckBox sync, TableView<HeftEintrag> tabelle, ToolBar navigation) {}

    private static Probe pruefszene(int breite) {
        try {
            var app = new PostverordnungenApp();
            var tabellenbau = PostverordnungenApp.class.getDeclaredMethod("createHeftEintraegeTable");
            tabellenbau.setAccessible(true);
            @SuppressWarnings("unchecked")
            var eintraege = (TableView<HeftEintrag>) tabellenbau.invoke(app);
            var heft = new Heft();
            heft.setHeftNummer("3");
            var hefte = Quellenexplorer.tabelle(Quellenexplorer.spalte("Heft", 145, FLEXIBEL, Heft::getHeftNummer));
            hefte.getItems().add(heft);
            var inhalte = Quellenexplorer.tabelle(
                    Quellenexplorer.spalte("Titel", 180, FLEXIBEL, InhaltTabellenEintrag::getTitel));
            var abschnitte = Quellenexplorer.tabelle(
                    Quellenexplorer.spalte("Titel", 180, FLEXIBEL, InhaltTabellenEintrag::getTitel));
            var eintrag = new HeftEintrag();
            eintrag.setNro("12");
            eintrag.setTitel("Dienstvorschriften für die Postämter");
            eintrag.setTypBezeichnung("Verordnung");
            eintrag.setDatum(java.time.LocalDate.of(1838, 6, 12));
            eintrag.setSeiteVon(18);
            eintrag.setSeiteBis(23);
            eintraege.getItems().add(eintrag);
            eintraege.getSelectionModel().selectFirst();
            var filter = new ComboBox<String>();
            filter.getItems().add("Alle");
            filter.getSelectionModel().selectFirst();
            var sync = PostverordnungenApp.synchronisierungSchalter();
            sync.setSelected(true);
            var ziel = new Button("Zur Dokumentansicht");
            ziel.setMinWidth(Region.USE_PREF_SIZE);
            Symbole.beschrifte(ziel, Symbole.Linie.BOOK_OPEN, ziel.getText());
            var explorer = new Quellenexplorer(hefte, eintraege, inhalte, abschnitte, filter,
                    new Button("Bearbeiten"), new Button("Bearbeiten"),
                    () -> {}, sync, ziel);

            label(app, "lblForschungsnotiz", PostverordnungenApp.navigationshinweis(
                    "Notiz: Jahresbericht und Amtsblatt vergleichen", Symbole.Linie.NOTEBOOK_PEN));
            var navbau = PostverordnungenApp.class.getDeclaredMethod("createImageNavigationBar");
            navbau.setAccessible(true);
            ToolBar navigation = (ToolBar) navbau.invoke(app);
            ((Button) navigation.getItems().get(4)).setText("18 / 122 | logisch: 18 | 6998019.jpg");

            var ocr = PostverordnungenApp.gestalteOcrPane(new Label("OCR-Text zur Seite"),
                    new Label("Original-OCR | 6998019.jpg"), new Label("Treffer 2 von 4"),
                    new TextArea("Verordnungs-Blatt des Großherzoglichen Ober-Postamts."),
                    Symbole.taste(Symbole.Linie.CHEVRON_LEFT, "Vorheriger Treffer"),
                    Symbole.taste(Symbole.Linie.CHEVRON_RIGHT, "Nächster Treffer"),
                    new Button("OCR kopieren", Symbole.linie(Symbole.Linie.COPY)));
            ocr.setPrefHeight(180);
            var wurzel = new VBox(8, ocr, navigation, explorer);
            VBox.setVgrow(explorer, Priority.ALWAYS);
            new Scene(wurzel, breite, 460).getStylesheets().add(Gestaltung.stylesheetUrl());
            wurzel.applyCss();
            wurzel.layout();
            return new Probe(wurzel, sync, eintraege, navigation);
        } catch (ReflectiveOperationException fehler) {
            throw new AssertionError(fehler);
        }
    }

    @Test
    void seitenmarkierungPerTastaturUndMenue() throws Throwable {
        aufFx(() -> {
            try {
                var app = new PostverordnungenApp();
                var bau = PostverordnungenApp.class.getDeclaredMethod("createImageToolbar");
                bau.setAccessible(true);
                VBox box = (VBox) bau.invoke(app);
                var szene = new Scene(box, 410, 60);
                box.applyCss();
                box.layout();
                var zeile = (javafx.scene.layout.HBox) box.getChildren().get(0);
                var start = (Label) zeile.getChildren().get(1);
                var ende = (Label) zeile.getChildren().get(2);
                var index = PostverordnungenApp.class.getDeclaredField("aktuellerBildIndex");
                index.setAccessible(true);
                index.setInt(app, 8);
                szene.getAccelerators().get(javafx.scene.input.KeyCombination.valueOf("Ctrl+Shift+S")).run();
                assertEquals("Startseite 9", start.getText());
                assertTrue(ende.getStyleClass().contains("ord-ungesetzt"));
                index.setInt(app, 2);
                szene.getAccelerators().get(javafx.scene.input.KeyCombination.valueOf("Ctrl+Shift+E")).run();
                assertEquals("Startseite 3", start.getText());
                assertEquals("Endseite 9", ende.getText());
                assertTrue(ende.getBoundsInParent().getMaxX() <= 410);
                var reset = PostverordnungenApp.class.getDeclaredMethod("resetSeitenmarkierung");
                reset.setAccessible(true);
                reset.invoke(app);
                assertEquals("Startseite –", start.getText());
                assertEquals("Endseite –", ende.getText());
                assertTrue(start.getStyleClass().contains("ord-ungesetzt"));
                assertTrue(ende.getStyleClass().contains("ord-ungesetzt"));
            } catch (ReflectiveOperationException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    private static void label(PostverordnungenApp app, String feld, Label label) throws ReflectiveOperationException {
        var variable = PostverordnungenApp.class.getDeclaredField(feld);
        variable.setAccessible(true);
        variable.set(app, label);
    }

    private static void abbild(Region wurzel, String name) {
        abbild(wurzel, name, 1);
    }

    private static void abbild(Region wurzel, String name, double skalierung) {
        String ablage = System.getProperty("ordinata.r04c.nachweis");
        if (ablage == null) return;
        try {
            var parameter = new javafx.scene.SnapshotParameters();
            parameter.setTransform(new javafx.scene.transform.Scale(skalierung, skalierung));
            var bild = wurzel.snapshot(parameter, null);
            javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(bild, null), "png",
                    java.nio.file.Path.of(ablage, name + ".png").toFile());
        } catch (java.io.IOException fehler) {
            throw new AssertionError(fehler);
        }
    }

    private static void aufFx(Runnable pruefung) throws Throwable {
        var auftrag = new FutureTask<Void>(pruefung, null);
        Platform.runLater(auftrag);
        try {
            auftrag.get(10, TimeUnit.SECONDS);
        } catch (ExecutionException fehler) {
            throw fehler.getCause();
        }
    }
}
