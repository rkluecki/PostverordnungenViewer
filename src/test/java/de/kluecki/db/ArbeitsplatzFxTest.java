package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class ArbeitsplatzFxTest {
    @BeforeAll
    static void toolkit() throws InterruptedException {
        assumeFalse(GraphicsEnvironment.isHeadless(), "JavaFX benötigt eine Desktop-Umgebung");
        CountDownLatch gestartet = new CountDownLatch(1);
        try {
            Platform.startup(gestartet::countDown);
        } catch (IllegalStateException bereitsGestartet) {
            Platform.runLater(gestartet::countDown);
        }
        assertTrue(gestartet.await(10, TimeUnit.SECONDS));
    }

    @Test
    void explorerBeginntGeschlossenUndAnsichtenVerteilenDenPlatzNeu() throws Throwable {
        aufFx(() -> {
            Region dokument = new Region();
            Region ocr = new Region();
            Dokumentansichten ansicht = new Dokumentansichten(dokument, ocr);
            ToggleButton andocken = new ToggleButton("Quellenexplorer");
            var explorer = new Quellenexplorer(new TableView<Heft>(), new TableView<HeftEintrag>(),
                    new TableView<InhaltTabellenEintrag>(), new ComboBox<>(), new Button("Bearbeiten"),
                    () -> andocken.setSelected(false));
            var mitte = Quellenexplorer.angedockt(ansicht, explorer, andocken);
            var wurzel = new BorderPane(mitte, ansicht.schalter(), null, null, null);
            Scene szene = new Scene(wurzel, 1280, 680);
            szene.getStylesheets().add(getClass().getResource("/css/ordinata.css").toExternalForm());
            wurzel.applyCss();
            wurzel.layout();

            assertEquals(List.of(ansicht), mitte.getItems());
            assertEquals(List.of(dokument, ocr), ansicht.getItems());
            assertTrue(dokument.getWidth() > 0);
            double breite = dokument.getWidth();

            ansicht.setDividerPositions(0.61);
            ((ToggleButton) ansicht.schalter().getChildren().get(0)).fire();
            wurzel.layout();
            assertEquals(List.of(dokument), ansicht.getItems());
            assertTrue(dokument.getWidth() > breite);

            ((ToggleButton) ansicht.schalter().getChildren().get(2)).fire();
            assertEquals(List.of(ocr), ansicht.getItems());
            ((ToggleButton) ansicht.schalter().getChildren().get(2)).fire();
            assertEquals(List.of(ocr), ansicht.getItems(), "Mindestens eine Ansicht bleibt aktiv");

            ((ToggleButton) ansicht.schalter().getChildren().get(1)).fire();
            assertEquals(List.of(dokument, ocr), ansicht.getItems());
            assertEquals(0.61, ansicht.getDividerPositions()[0], 0.02);
            assertTrue(dokument.getHeight() > 0);
            double volleHoehe = dokument.getHeight();
            andocken.fire();
            wurzel.applyCss();
            wurzel.layout();
            assertEquals(List.of(ansicht, explorer), mitte.getItems());
            assertTrue(dokument.getHeight() < volleHoehe, "Der Explorer erhält einen Teil der Höhe");
            assertTrue(explorer.lookup(".ord-geplant").isDisabled());
            andocken.fire();
            assertEquals(List.of(ansicht), mitte.getItems());
        });
    }

    @Test
    void fehlerLeerUndWartenHabenEigenePlatzhalter() throws Throwable {
        aufFx(() -> {
            var liste = new TableView<>();
            var erneut = new AtomicBoolean();
            var keineAuswahl = Listenzustand.keineAuswahl("Bitte ein Heft wählen.");
            var leer = Listenzustand.leer("Keine Hefteinträge vorhanden.");
            var laedt = Listenzustand.laedt("Wird geladen.");
            var fehler = Listenzustand.fehler("Laden fehlgeschlagen.", () -> erneut.set(true));
            for (var zustand : List.of(keineAuswahl, leer, laedt, fehler)) {
                Listenzustand.setze(liste, zustand);
                assertSame(zustand, liste.getPlaceholder());
            }
            assertInstanceOf(ProgressIndicator.class, ((VBox) laedt).getChildren().getFirst());
            assertTrue(fehler.getStyleClass().contains("ord-listenzustand-fehler"));
            ((Button) ((VBox) fehler).getChildren().getLast()).fire();
            assertTrue(erneut.get());
        });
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
}