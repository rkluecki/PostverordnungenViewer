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
        Platform.setImplicitExit(false);
    }

    @Test
    void importHatVorrangVorOcrAnzeige() throws Throwable {
        aufFx(() -> {
            var button = PostverordnungenApp.ocrImportSchaltflaeche();
            var pane = new VBox(button);
            de.kluecki.db.UI.HilfeKontext.setze(pane, de.kluecki.db.UI.Hilfeziel.H05);
            var stage = new javafx.stage.Stage();
            stage.setScene(new Scene(pane));
            try {
                stage.show();
                button.requestFocus();
                assertSame(button, stage.getScene().getFocusOwner());
                assertEquals(de.kluecki.db.UI.Hilfeziel.H08_1,
                        de.kluecki.db.UI.HilfeKontext.ermittle(stage).orElseThrow());
            } finally {
                stage.close();
            }
        });
    }

    @Test
    void explorerBeginntGeschlossenUndAnsichtenVerteilenDenPlatzNeu() throws Throwable {
        aufFx(() -> {
            Region dokument = new Region();
            Region ocr = new Region();
            Dokumentansichten ansicht = new Dokumentansichten(dokument, ocr);

            var explorer = new Quellenexplorer(new TableView<Heft>(), new TableView<HeftEintrag>(),
                    new TableView<InhaltTabellenEintrag>(), new TableView<InhaltTabellenEintrag>(), new ComboBox<>(),
                    new Button("Bearbeiten"), new Button("Bearbeiten"),
                    () -> {});
            try (var steuerung = new ExplorerFenster(new javafx.stage.Stage(), ansicht, explorer)) {
                var mitte = steuerung.dock();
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
                steuerung.wechsle(ExplorerFenster.Modus.ANGEDOCKT);
                wurzel.applyCss();
                wurzel.layout();
                assertEquals(List.of(ansicht, explorer), mitte.getItems());
                assertTrue(dokument.getHeight() < volleHoehe, "Der Explorer erhält einen Teil der Höhe");
                assertNull(explorer.lookup(".ord-geplant"), "ORD-040.2: die Spalte Abschnitte ist aktiv");
                assertEquals(4, explorer.lookupAll(".table-view").size());
                mitte.setDividerPositions(0.55);
                wurzel.layout();
                double position = mitte.getDividerPositions()[0];
                steuerung.wechsle(ExplorerFenster.Modus.AUSGEBLENDET);
                assertEquals(List.of(ansicht), mitte.getItems());
                steuerung.wechsle(ExplorerFenster.Modus.ANGEDOCKT);
                assertEquals(position, mitte.getDividerPositions()[0], 0.02);
            }
        });
    }

    @Test
    void explorerfensterIstNativUndSchliesstOhneZweiteInstanz() throws Throwable {
        aufFx(() -> {
            Region explorer = new Region();
            var haupt = new javafx.stage.Stage();
            String titel = "Ordinata R04b Test " + ProcessHandle.current().pid();
            haupt.setTitle(titel);
            try (var steuerung = new ExplorerFenster(haupt, new Region(), explorer)) {
                var label = new javafx.scene.control.Label("Status");
                var leiste = new javafx.scene.layout.HBox(label);
                leiste.getStyleClass().add("ord-statusleiste");
                var root = new BorderPane(steuerung.dock(), null, null, leiste, null);
                Scene szene = new Scene(root, 520, 200);
                szene.getStylesheets().add(getClass().getResource("/css/ordinata.css").toExternalForm());
                haupt.setScene(szene);
                WindowsTitelleiste.installiere();
                haupt.show();

                steuerung.wechsle(ExplorerFenster.Modus.FENSTER);
                var fenster = (javafx.stage.Stage) explorer.getScene().getWindow();
                assertEquals(javafx.stage.StageStyle.DECORATED, fenster.getStyle());
                assertNull(fenster.getOwner());
                steuerung.wechsle(ExplorerFenster.Modus.FENSTER);
                assertSame(fenster, explorer.getScene().getWindow());
                // ORD-R04b.4 (N5): minimiertes Fenster wird wiederhergestellt, keine zweite Instanz
                fenster.setIconified(true);
                steuerung.wechsle(ExplorerFenster.Modus.FENSTER);
                assertFalse(fenster.isIconified());
                assertTrue(fenster.isShowing());
                assertSame(fenster, explorer.getScene().getWindow());
                assertEquals(1, javafx.stage.Window.getWindows().stream()
                        .filter(w -> w instanceof javafx.stage.Stage s && "Ordinata – Quellenexplorer".equals(s.getTitle()))
                        .count());
                fenster.fireEvent(new javafx.stage.WindowEvent(fenster, javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST));
                assertEquals(ExplorerFenster.Modus.AUSGEBLENDET, steuerung.modus());
                assertFalse(fenster.isShowing());
                steuerung.wechsle(ExplorerFenster.Modus.ANGEDOCKT);
                assertSame(haupt, explorer.getScene().getWindow());
                assertEquals(titel, haupt.getTitle());
                assertEquals(javafx.stage.StageStyle.DECORATED, haupt.getStyle());
                assertEquals(javafx.scene.paint.Color.web("#104B34"),
                        leiste.getBackground().getFills().getLast().getFill());
            } finally {
                haupt.close();
            }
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

    @Test
    void zoomReagiertNurAufStrgMausradUeberDemDokument() throws Throwable {
        aufFx(() -> {
            var dokument = new javafx.scene.control.ScrollPane(new Region());
            var andereFlaeche = new javafx.scene.control.TextArea();
            var faktoren = new java.util.ArrayList<Double>();
            DokumentEingabe.installiereZoom(dokument, faktor -> faktoren.add(faktor));
            var root = new javafx.scene.layout.HBox(dokument, andereFlaeche);
            new Scene(root);
            dokument.fireEvent(mausrad(false, 40));
            andereFlaeche.fireEvent(mausrad(true, 40));
            dokument.fireEvent(mausrad(true, 0));
            dokument.fireEvent(mausrad(true, 40));
            dokument.fireEvent(mausrad(true, -40));
            assertEquals(List.of(1.25, 0.8), faktoren);
        });
    }

    private static javafx.scene.input.ScrollEvent mausrad(boolean strg, double delta) {
        return new javafx.scene.input.ScrollEvent(javafx.scene.input.ScrollEvent.SCROLL,
                10, 10, 10, 10, false, strg, false, false, false, false,
                0, delta, 0, delta, javafx.scene.input.ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                javafx.scene.input.ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null);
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