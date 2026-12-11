package de.kluecki.db;

import de.kluecki.db.UI.OrdinataOcrKontrolleBearbeitenDialog;
import de.kluecki.db.UI.OrdinataOcrKontrolleDialog;
import de.kluecki.db.model.OrdinataOcrKontrolle;
import de.kluecki.db.UI.gestaltung.Datensatznavigation;
import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.ocr.OcrDownloadDialog;
import de.kluecki.ocr.OcrPruefentscheidungDialog;
import de.kluecki.ocr.OcrPruefungDialog;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class R073DialogFxTest {
    @BeforeAll static void toolkit() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        var bereit = new CountDownLatch(1);
        try {
            Platform.startup(bereit::countDown);
        } catch (IllegalStateException bereitsAktiv) {
            Platform.runLater(bereit::countDown);
        }
        assertTrue(bereit.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
        fx(() -> {
            Gestaltung.installiere();
            WindowsTitelleiste.installiere();
        });
    }

    @Test void navigationVerwendetFilterSortierungUndGrenzen() throws Exception {
        fx(() -> {
            var roh = FXCollections.observableArrayList("A", "B", "C", "D");
            var sicht = new SortedList<>(new FilteredList<>(roh, s -> !s.equals("B")),
                    Comparator.reverseOrder());
            var aktuell = new AtomicReference<>("D");
            var erlauben = new AtomicBoolean(false);
            var nav = new Datensatznavigation<>(() -> sicht, aktuell::get, aktuell::set, erlauben::get);
            assertTrue(taste(nav, "Erster Datensatz").isDisabled());
            assertTrue(taste(nav, "Vorheriger Datensatz").isDisabled());
            taste(nav, "Nächster Datensatz").fire();
            assertEquals("D", aktuell.get());
            erlauben.set(true);
            taste(nav, "Nächster Datensatz").fire();
            assertEquals("C", aktuell.get());
            taste(nav, "Letzter Datensatz").fire();
            assertEquals("A", aktuell.get());
            assertTrue(taste(nav, "Nächster Datensatz").isDisabled());
            assertTrue(taste(nav, "Letzter Datensatz").isDisabled());
            taste(nav, "Vorheriger Datensatz").fire();
            taste(nav, "Erster Datensatz").fire();
            assertEquals("D", aktuell.get());
            assertTrue(nav.leiste().getChildren().stream()
                    .anyMatch(n -> n instanceof Label l && l.getText().equals("1 von 3")));
        });
    }

    @Test void modalerWechselVerwirftNurNachBestaetigungUndSpeichertNie() throws Exception {
        fx(() -> {
            var aufrufe = new ArrayList<String>();
            var gespeichert = new AtomicInteger();
            Datensatznavigation.Dialogwechsel.oeffne("A", () -> List.of("A", "B"), aufrufe::add,
                    (wert, wechsel) -> {
                        var dialog = new Dialog<ButtonType>();
                        dialog.setTitle("Datensatz " + wert);
                        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
                        var feld = new TextField(wert);
                        var raster = new GridPane();
                        raster.addRow(0, new Label("Titel"), feld);
                        Dialogbausteine.formular(dialog, raster, 420, 120, ButtonType.OK, ButtonType.CANCEL);
                        ((Button) dialog.getDialogPane().lookupButton(ButtonType.OK))
                                .setOnAction(e -> gespeichert.incrementAndGet());
                        wechsel.binde(dialog, raster);
                        Platform.runLater(() -> {
                            if ("B".equals(wert)) {
                                dialog.close();
                                return;
                            }
                            feld.setText("Entwurf");
                            var naechster = taste(dialog.getDialogPane().getContent(), "Nächster Datensatz");
                            Platform.runLater(() -> ohneSpeichernAntworten("Abbrechen"));
                            naechster.fire();
                            assertTrue(dialog.isShowing());
                            assertEquals("Entwurf", feld.getText());
                            Platform.runLater(() -> ohneSpeichernAntworten("Änderungen verwerfen"));
                            naechster.fire();
                        });
                        dialog.showAndWait();
                    });
            assertEquals(List.of("A", "B"), aufrufe);
            assertEquals(0, gespeichert.get());
        });
    }

    @Test void neuerHauptbandWirdOhneErneutesOeffnenAngeboten() throws Exception {
        fx(() -> {
            var auswahl = new ComboBox<String>();
            PostverordnungenApp.aktualisiereHauptbandauswahl(auswahl, List.of("1842"));
            auswahl.setValue("1842");
            PostverordnungenApp.aktualisiereHauptbandauswahl(auswahl, List.of("1842", "1843"));
            assertEquals(List.of("1842", "1843"), auswahl.getItems());
            assertEquals("1842", auswahl.getValue());
            PostverordnungenApp.aktualisiereHauptbandauswahl(auswahl, List.of());
            assertNull(auswahl.getValue());
        });
    }

    @Test void sichtnachweiseOhneDatenbank() throws Exception {
        var ziel = System.getProperty("ordinata.r073.nachweis");
        if (ziel == null) return;
        var ordner = Files.createDirectories(Path.of(ziel));
        var owner = new AtomicReference<Stage>();
        fx(() -> {
            var stage = new Stage();
            stage.setTitle("Ordinata – synthetischer R07.3-Nachweis");
            stage.setScene(new Scene(new StackPane(new Label("Ordinata")), 420, 240));
            stage.show();
            owner.set(stage);
        });
        try {
            erfasse(ordner, "OCR-Importpruefung", "OCR-Import prüfen",
                    () -> OcrPruefungDialog.show(owner.get(), 1, "Baden · 1842 (Beispiel)", e -> {}, () -> false));
            erfasse(ordner, "OCR-Pruefentscheidung", "OCR-Prüfentscheidung",
                    () -> OcrPruefentscheidungDialog.showAndWait(owner.get(), "Seite-001.jpg", "OCR leer",
                            null, null, null, null, (dialog, raster) -> {}));
            erfasse(ordner, "OCR-Download", "OCR herunterladen",
                    () -> OcrDownloadDialog.show(owner.get(), 1, "Baden · 1842 (Beispiel)", () -> false, x -> false));
            erfasse(ordner, "OCR-Bestandsliste", "OCR-Bestandsliste",
                    () -> OrdinataOcrKontrolleDialog.show(owner.get(), e -> {}, () -> List.of(
                            bestand(1, "Baden", 1842), bestand(2, "Bayern", 1846))));
            erfasse(ordner, "OCR-Bestandsbearbeitung", "OCR-Bestandsliste anlegen",
                    () -> OrdinataOcrKontrolleBearbeitenDialog.zeigeZumAnlegen(owner.get()));
            erfasse(ordner, "Fachformular-mit-Navigation", "Fachformular",
                    () -> fachformular(owner.get()));
            erfasse(ordner, "Fachtabelle-mit-Vorschau", "Fachtabelle",
                    () -> fachtabelle(owner.get()));
        } finally {
            fx(owner.get()::close);
        }
    }

    private static OrdinataOcrKontrolle bestand(int id, String gebiet, int jahr) {
        var eintrag = new OrdinataOcrKontrolle();
        eintrag.setOrdinataOcrKontrolleID(id);
        eintrag.setGebietBezeichnung(gebiet);
        eintrag.setJahrVon(jahr);
        eintrag.setBandJahrAnzeige(Integer.toString(jahr));
        eintrag.setBemerkung("Synthetischer Beispielbestand");
        return eintrag;
    }

    private static void fachformular(Stage owner) {
        Datensatznavigation.Dialogwechsel.oeffne("12", () -> List.of("10", "12", "17"), x -> {},
                (wert, wechsel) -> {
                    var dialog = new Dialog<ButtonType>();
                    dialog.initOwner(owner);
                    dialog.setTitle("Fachformular · synthetische Heftbearbeitung");
                    dialog.setHeaderText("Vorhandenes Heft bearbeiten");
                    var speichern = new ButtonType("Speichern", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
                    dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL, speichern);
                    var raster = new GridPane();
                    raster.setHgap(12);
                    raster.setVgap(8);
                    raster.addRow(0, new Label("Heftnummer"), new TextField(wert));
                    raster.addRow(1, new Label("Ausgabedatum"), new TextField("12.03.1842"));
                    raster.addRow(2, new Label("Ort"), new TextField("Karlsruhe"));
                    raster.addRow(3, new Label("Seite von"), new TextField("41"));
                    raster.addRow(4, new Label("Seite bis"), new TextField("56"));
                    Dialogbausteine.formular(dialog, raster, 530, 250, speichern, ButtonType.CANCEL);
                    wechsel.binde(dialog, raster);
                    dialog.showAndWait();
                });
    }

    private static void fachtabelle(Stage owner) {
        var stage = new Stage();
        stage.initOwner(owner);
        stage.setTitle("Fachtabelle · synthetisches Seitenmapping");
        var tabelle = new TableView<>(FXCollections.observableArrayList("Seite-001.jpg", "Seite-002.jpg", "Seite-003.jpg"));
        var spalte = new TableColumn<String, String>("Dateiname");
        spalte.setCellValueFactory(e -> new SimpleStringProperty(e.getValue()));
        tabelle.getColumns().add(spalte);
        Dialogbausteine.tabelle(tabelle);
        tabelle.getSelectionModel().select(1);
        var nav = new Datensatznavigation<>(tabelle::getItems, tabelle.getSelectionModel()::getSelectedItem,
                tabelle.getSelectionModel()::select, () -> true);
        var schliessen = new Button("Schließen");
        Dialogbausteine.aktion(schliessen, de.kluecki.db.UI.gestaltung.Symbole.Linie.X, false);
        schliessen.setOnAction(e -> stage.close());
        stage.setScene(new Scene(new VBox(10, new Label("Seitenmapping · Beispielband"), tabelle,
                nav.leiste(), Dialogbausteine.aktionsleiste(schliessen)), 650, 400));
        stage.show();
    }

    private static void erfasse(Path ordner, String name, String titel, Runnable zeige) throws Exception {
        var ergebnis = new java.util.concurrent.CompletableFuture<Void>();
        Platform.runLater(() -> {
            var pause = new PauseTransition(Duration.millis(350));
            pause.setOnFinished(e -> {
                Stage fenster = null;
                try {
                    fenster = Window.getWindows().stream().filter(Stage.class::isInstance)
                            .map(Stage.class::cast).filter(s -> s.getTitle() != null && s.getTitle().contains(titel))
                            .findFirst().orElseThrow(() -> new AssertionError(titel));
                    var inhalt = fenster.getScene().getRoot();
                    inhalt.applyCss();
                    inhalt.layout();
                    var bild = inhalt.snapshot(null, null);
                    assertTrue(ImageIO.write(SwingFXUtils.fromFXImage(bild, null), "png", ordner.resolve(name + ".png").toFile()));
                    ergebnis.complete(null);
                } catch (Throwable ex) {
                    ergebnis.completeExceptionally(ex);
                } finally {
                    if (fenster != null) fenster.close();
                }
            });
            pause.play();
            try {
                zeige.run();
            } catch (Throwable ex) {
                pause.stop();
                ergebnis.completeExceptionally(ex);
            }
        });
        ergebnis.get(12, TimeUnit.SECONDS);
    }

    private static Button taste(Datensatznavigation<?> nav, String text) {
        return taste(nav.leiste(), text);
    }

    private static Button taste(javafx.scene.Node knoten, String text) {
        return knoten.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> text.equals(b.getAccessibleText()) || text.equals(b.getText())).findFirst().orElseThrow();
    }

    private static void ohneSpeichernAntworten(String text) {
        var fenster = Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(s -> "Datensatz wechseln".equals(s.getTitle())).findFirst().orElseThrow();
        taste(fenster.getScene().getRoot(), text).fire();
    }

    private static void fx(Runnable arbeit) throws Exception {
        var auftrag = new FutureTask<Void>(arbeit, null);
        Platform.runLater(auftrag);
        auftrag.get(12, TimeUnit.SECONDS);
    }
}
