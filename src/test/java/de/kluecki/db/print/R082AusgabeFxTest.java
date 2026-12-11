package de.kluecki.db.print;

import de.kluecki.db.UI.DocumentViewerWindow;
import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.db.UI.gestaltung.Meldungsdialoge;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class R082AusgabeFxTest {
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
    }

    @Test
    void einzelblattErreichtBeideAuswahldialogeBeiSchmalemFenster() throws Exception {
        fx(() -> {
            Gestaltung.installiere();
            DocumentViewerWindow.open(new WritableImage(32, 48), "Muster", "Quelle", "1840", "Seite");
            var viewer = fenster("Dokumentansicht");
            try {
                viewer.setWidth(640);
                viewer.setHeight(440);
                Parent root = viewer.getScene().getRoot();
                root.applyCss();
                root.layout();
                var pdf = taste(root, "PDF");
                var druck = taste(root, "Drucken");
                for (Button taste : List.of(pdf, druck)) {
                    var lage = taste.localToScene(taste.getBoundsInLocal());
                    assertTrue(lage.getMaxX() <= viewer.getScene().getWidth());
                    assertTrue(lage.getMaxY() <= viewer.getScene().getHeight());
                }
                pruefeUndSchliesse("Druckmodus wählen", druck, pane -> {
                    assertNotNull(taste(pane, "Original (Farbe)"));
                    assertNotNull(taste(pane, "Sparmodus"));
                });
                pruefeUndSchliesse("PDF-Export", pdf, pane -> {
                    var wahl = (ComboBox<?>) pane.lookup(".combo-box");
                    assertEquals(List.of(PdfExportQualitaet.values()), wahl.getItems());
                    assertEquals(PdfExportQualitaet.RECHERCHE, wahl.getValue());
                });
                assertFalse(Druckablauf.laeuft());
                assertFalse(PrintPdfService.exportLaeuft());
            } finally {
                viewer.close();
            }
        });
    }

    @Test
    void fortschrittWechseltZwischenLaderingUndBalken() throws Exception {
        fx(() -> {
            var wert = new SimpleDoubleProperty(-1);
            var dialog = Ausgabefortschritt.fenster(null, "Test", "Seite", new Label("Vorbereitung"), wert,
                    new Button("Abbrechen"));
            try {
                dialog.show();
                var root = dialog.getScene().getRoot();
                var ring = (ProgressIndicator) root.lookup(".progress-indicator");
                var balken = (ProgressBar) root.lookup(".progress-bar");
                assertTrue(ring.isVisible());
                assertFalse(balken.isVisible());
                wert.set(0.5);
                assertFalse(ring.isVisible());
                assertTrue(balken.isVisible());
                assertEquals(0.5, balken.getProgress());
            } finally {
                dialog.close();
            }
        });
    }

    @Test
    void alertTypenHabenUnterschiedlicheLucideGrafiken() throws Exception {
        fx(() -> {
            for (var typ : List.of(Alert.AlertType.INFORMATION, Alert.AlertType.WARNING,
                    Alert.AlertType.ERROR, Alert.AlertType.CONFIRMATION)) {
                var alert = Meldungsdialoge.alert(typ);
                assertEquals(typ, alert.getAlertType());
                assertTrue(alert.getGraphic().getStyleClass().contains("ord-alert-symbol"));
            }
            assertNull(Meldungsdialoge.alert(Alert.AlertType.NONE).getGraphic());
        });
    }

    @Test
    void pdfEinzelblattMeldetErfolgFehlerUndAbbruchUndRaeumtAuf(@TempDir Path ordner) throws Exception {
        var ziel = ordner.resolve("Seite.pdf");
        var bild = new AtomicReference<WritableImage>();
        fx(() -> bild.set(new WritableImage(32, 48)));
        var ausgabe = new PrintPdfService(null);

        pdfErgebnis("PDF gespeichert", () ->
                ausgabe.starteExport(ziel.toFile(), 1, PdfExportQualitaet.RECHERCHE, i -> bild.get()), false);
        byte[] gespeichert = Files.readAllBytes(ziel);
        assertTrue(gespeichert.length > 0);

        pdfErgebnis("PDF-Export fehlgeschlagen", () ->
                ausgabe.starteExport(ziel.toFile(), 1, PdfExportQualitaet.RECHERCHE, i -> null), false);

        var fortsetzen = new CountDownLatch(1);
        try {
            pdfErgebnis("PDF-Export abgebrochen", () ->
                    ausgabe.starteExport(ziel.toFile(), 1, PdfExportQualitaet.RECHERCHE, i -> {
                        try {
                            if (!fortsetzen.await(5, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("Abbruchsignal fehlt");
                            }
                            return bild.get();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(e);
                        }
                    }), true, fortsetzen);
        } finally {
            fortsetzen.countDown();
        }

        assertArrayEquals(gespeichert, Files.readAllBytes(ziel));
        try (var dateien = Files.list(ordner)) {
            assertEquals(List.of(ziel), dateien.toList());
        }
    }

    private static void pdfErgebnis(String kopf, Runnable start, boolean abbrechen) throws Exception {
        pdfErgebnis(kopf, start, abbrechen, new CountDownLatch(0));
    }

    private static void pdfErgebnis(String kopf, Runnable start, boolean abbrechen,
                                    CountDownLatch fortsetzen) throws Exception {
        fx(() -> {
            start.run();
            if (abbrechen) {
                var fortschritt = fenster("PDF wird erstellt");
                fortschritt.fireEvent(new javafx.stage.WindowEvent(fortschritt,
                        javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST));
                assertTrue(fortschritt.isShowing());
                fortsetzen.countDown();
            }
        });
        var gefunden = new AtomicReference<String>();
        long ende = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (gefunden.get() == null && System.nanoTime() < ende) {
            fx(() -> Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                    .filter(stage -> "PDF-Export".equals(stage.getTitle())).findFirst().ifPresent(stage -> {
                        var pane = (DialogPane) stage.getScene().getRoot();
                        gefunden.set(pane.getHeaderText());
                        taste(pane, "OK").fire();
                    }));
            if (gefunden.get() == null) {
                Thread.sleep(25);
            }
        }
        assertEquals(kopf, gefunden.get());
        assertFalse(PrintPdfService.exportLaeuft());
    }

    private static void pruefeUndSchliesse(String titel, Button ausloeser,
                                           java.util.function.Consumer<DialogPane> pruefung) {
        var fehler = new AtomicReference<Throwable>();
        var timer = new PauseTransition(Duration.millis(100));
        timer.setOnFinished(event -> {
            var fenster = fenster(titel);
            try {
                var pane = (DialogPane) fenster.getScene().getRoot();
                assertNotNull(pane.getGraphic());
                pruefung.accept(pane);
                taste(pane, "Abbrechen").fire();
            } catch (Throwable ex) {
                fehler.set(ex);
                fenster.close();
            }
        });
        timer.play();
        ausloeser.fire();
        assertNull(fehler.get(), () -> String.valueOf(fehler.get()));
    }

    private static Stage fenster(String titel) {
        return Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(stage -> titel.equals(stage.getTitle())).findFirst().orElseThrow();
    }

    private static Button taste(Parent root, String text) {
        return root.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    private static void fx(Runnable arbeit) throws Exception {
        var task = new FutureTask<Void>(arbeit, null);
        Platform.runLater(task);
        task.get(12, TimeUnit.SECONDS);
    }
}
