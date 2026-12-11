package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Gestaltung;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class R083aStartbildHilfeFxTest {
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
    void startbildBehaeltSeitenverhaeltnisUndGleichmaessigenRahmen() throws Exception {
        fx(() -> {
            var bild = new WritableImage(1200, 900);
            var wurzel = PostverordnungenApp.startbild(bild, new Rectangle2D(0, 0, 850, 500));
            Gestaltung.anwenden(new Scene(wurzel));
            wurzel.applyCss();
            wurzel.resize(wurzel.prefWidth(-1), wurzel.prefHeight(-1));
            wurzel.layout();

            assertEquals(1, wurzel.getChildren().size());
            var ansicht = (ImageView) wurzel.getChildren().getFirst();
            assertSame(bild, ansicht.getImage());
            assertEquals(Color.web("#104B34"), wurzel.getBackground().getFills().getFirst().getFill());
            var grenzen = ansicht.getBoundsInParent();
            assertEquals(4.0 / 3, grenzen.getWidth() / grenzen.getHeight(), 0.003);
            assertEquals(9, grenzen.getMinX(), 1);
            assertEquals(9, grenzen.getMinY(), 1);
            assertEquals(9, wurzel.getWidth() - grenzen.getMaxX(), 1);
            assertEquals(9, wurzel.getHeight() - grenzen.getMaxY(), 1);
            assertTrue(wurzel.getHeight() <= 500);
        });
    }

    @Test
    void f1LoestDieselbeAktionWieDerMenueeintragAus() throws Exception {
        fx(() -> {
            var aufrufe = new AtomicInteger();
            var eintrag = PostverordnungenApp.kurzhilfeMenue(aufrufe::incrementAndGet);
            var eingabe = new TextField();
            var root = new BorderPane(eingabe);
            root.setTop(new MenuBar(new Menu("Hilfe", null, eintrag)));
            var fenster = new Stage();
            fenster.setScene(new Scene(root, 360, 200));
            try {
                fenster.show();
                root.applyCss();
                root.layout();
                eingabe.requestFocus();
                Event.fireEvent(eingabe, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F1,
                        false, false, false, false));
                assertEquals(1, aufrufe.get());
                eintrag.fire();
                assertEquals(2, aufrufe.get());
            } finally {
                fenster.close();
            }
        });
    }

    private static void fx(Runnable arbeit) throws Exception {
        var task = new FutureTask<Void>(arbeit, null);
        Platform.runLater(task);
        task.get(12, TimeUnit.SECONDS);
    }
}
