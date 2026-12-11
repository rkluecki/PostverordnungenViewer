package de.kluecki.db;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Gestaltung;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class WindowsFenstergestaltungFxTest {
    @BeforeAll static void starteJavaFx() throws Exception {
        assumeTrue(!GraphicsEnvironment.isHeadless() && com.sun.jna.Platform.isWindows());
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
        assumeTrue(WindowsTitelleiste.verfuegbar(), "DWM-Farbattribute benötigen Windows 11.");
        var kontrast = Native.load("user32", WindowsTitelleiste.KontrastApi.class);
        var einstellung = new WindowsTitelleiste.HighContrast();
        einstellung.cbSize = einstellung.size();
        assumeTrue(kontrast.SystemParametersInfoW(0x0042, einstellung.cbSize, einstellung, 0)
                && (einstellung.dwFlags & 1) == 0, "Das Kontrastdesign behält Systemfarben.");
    }

    @Test void gleichnamigeFensterBleibenBeimWiederoeffnenEindeutig() throws Exception {
        fx(() -> {
            var a = fenster(StageStyle.DECORATED, "Quellenarbeitsplatz", "Erstes Fenster", 35, 40);
            var b = fenster(StageStyle.DECORATED, "Quellenarbeitsplatz", "Zweites Fenster", 410, 65);
            var splash = fenster(StageStyle.UNDECORATED, "Rahmenlos", "Startbild", 35, 340);
            try {
                a.show();
                b.show();
                splash.show();
                var griffA = farbig(a);
                assertNotEquals(griffA, farbig(b));
                assertNull(WindowsTitelleiste.zugeordnetesFenster(splash));
                b.hide();
                assertNull(WindowsTitelleiste.zugeordnetesFenster(b));
                b.show();
                var griffB = farbig(b);
                assertNotEquals(griffA, griffB);
                b.setTitle("Quellenarbeitsplatz – geändert");
                var text = new char[128];
                User32.INSTANCE.GetWindowText(griffB, text, text.length);
                assertEquals(b.getTitle(), Native.toString(text));
                assertEquals(griffA, farbig(a));
                nachweis(b, "R07.2-Stage");
            } finally {
                splash.close();
                b.close();
                a.close();
            }
        });
    }

    @Test void fachdialogUndUtilityRahmenMitErreichbarenAktionen() throws Exception {
        fx(() -> {
            var besitzer = fenster(StageStyle.DECORATED, "Fachdialoge", "Ordinata", 30, 30);
            var utility = fenster(StageStyle.UTILITY, "PDF-Fortschritt", "PDF wird erstellt …", 50, 60);
            var dialog = new Dialog<ButtonType>();
            try {
                besitzer.show();
                utility.initOwner(besitzer);
                utility.show();
                farbig(utility);
                nachweis(utility, "R07.2-Utility");
                utility.close();
                dialog.initOwner(besitzer);
                dialog.setTitle("Fachdialog – Formular und Aktionen");
                dialog.setHeaderText("Darstellung mit synthetischen Formulardaten");
                dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
                var formular = new GridPane();
                formular.setVgap(8);
                formular.setHgap(12);
                for (int i = 0; i < 32; i++) {
                    var eingabe = new TextField();
                    eingabe.setPromptText("Beispielwert");
                    formular.addRow(i, new Label("Feld " + (i + 1)), eingabe);
                }
                Dialogbausteine.formular(dialog, formular, 540, 430, ButtonType.OK, ButtonType.CANCEL);
                dialog.show();
                var pane = dialog.getDialogPane();
                var stage = (Stage) pane.getScene().getWindow();
                farbig(stage);
                pane.applyCss();
                pane.layout();
                var primaer = (Button) pane.lookupButton(ButtonType.OK);
                var abbrechen = (Button) pane.lookupButton(ButtonType.CANCEL);
                assertTrue(primaer.localToScene(primaer.getBoundsInLocal()).getMinX()
                        > abbrechen.localToScene(abbrechen.getBoundsInLocal()).getMinX());
                assertTrue(primaer.localToScene(primaer.getBoundsInLocal()).getMaxY() <= pane.getHeight());
                assertNotNull(primaer.getAccessibleText());
                assertNotNull(abbrechen.getGraphic());
                assertInstanceOf(ScrollPane.class, pane.getContent());
                var arbeitsflaeche = Screen.getPrimary().getVisualBounds();
                assertTrue(stage.getY() >= arbeitsflaeche.getMinY());
                assertTrue(stage.getY() + stage.getHeight() <= arbeitsflaeche.getMaxY() + 1);
                nachweis(stage, "R07.2-Fachdialog");
            } finally {
                dialog.close();
                utility.close();
                besitzer.close();
            }
        });
    }

    private static HWND farbig(Stage window) {
        var griff = WindowsTitelleiste.zugeordnetesFenster(window);
        assertNotNull(griff, window.getTitle());
        assertTrue(WindowsTitelleiste.farbenGesetzt(window), window.getTitle());
        return griff;
    }

    private static Stage fenster(StageStyle stil, String titel, String text, double x, double y) {
        var fenster = new Stage(stil);
        fenster.setTitle(titel);
        fenster.setScene(new Scene(new StackPane(new Label(text)), 340, 220));
        var bildschirm = Screen.getPrimary().getVisualBounds();
        fenster.setX(bildschirm.getMinX() + x);
        fenster.setY(bildschirm.getMinY() + y);
        return fenster;
    }

    private static void nachweis(Stage stage, String name) throws Exception {
        var ziel = System.getProperty("ordinata.r072.nachweis");
        if (ziel == null) return;
        var ordner = Files.createDirectories(Path.of(ziel));
        stage.toFront();
        var pulsschluessel = new Object();
        var warteAufDarstellung = new javafx.animation.PauseTransition(javafx.util.Duration.millis(250));
        warteAufDarstellung.setOnFinished(e -> Platform.exitNestedEventLoop(pulsschluessel, null));
        warteAufDarstellung.play();
        Platform.enterNestedEventLoop(pulsschluessel);
        var bild = new Robot().getScreenCapture(null, stage.getX(), stage.getY(),
                stage.getWidth(), stage.getHeight(), false);
        assertTrue(ImageIO.write(SwingFXUtils.fromFXImage(bild, null), "png", ordner.resolve(name + ".png").toFile()));
        System.out.println(name + ": JavaFX-Ausgabeskalierung " + stage.getOutputScaleX());
    }

    private static void fx(FxAuftrag auftrag) throws Exception {
        var ergebnis = new FutureTask<Void>(() -> {
            auftrag.run();
            return null;
        });
        Platform.runLater(ergebnis);
        ergebnis.get(12, TimeUnit.SECONDS);
    }

    @FunctionalInterface
    private interface FxAuftrag {
        void run() throws Exception;
    }
}
