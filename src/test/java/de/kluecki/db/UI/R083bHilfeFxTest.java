package de.kluecki.db.UI;

import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.db.model.HilfeHinweis;
import de.kluecki.db.model.HilfeSchritt;
import de.kluecki.db.model.HilfeThema;
import de.kluecki.db.repository.HilfeRepository;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class R083bHilfeFxTest {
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
        fx(() -> {
            Gestaltung.installiere();
            return null;
        });
    }

    @AfterEach
    void schliessen() throws Exception {
        fx(() -> {
            hilfefenster().forEach(Stage::close);
            return null;
        });
    }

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
                return new HilfeStart(List.of(thema(1)), inhalt("Erster Schritt"));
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
                assertInstanceOf(ProgressIndicator.class, inhaltsbereich().getCenter().lookup(".progress-indicator"));
                assertEquals(1, abrufe.get());
                return null;
            });
        } finally {
            antwort.countDown();
        }
        bis(() -> inhaltsbereich().getCenter() instanceof ListView<?> liste
                && liste.getItems().equals(List.of("1. Erster Schritt", "      >>> INFO: Hinweistext")));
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
                return new HilfeStart(List.of(thema(1), thema(2)), inhalt("Start"));
            }

            @Override
            public List<HilfeInhalt> ladeKurzhilfeThema(int id, Runnable pruefe) {
                assertEquals(2, id);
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
            bis(() -> inhaltsbereich().getCenter().lookup(".button") instanceof Button);
            fx(() -> {
                ((Button) inhaltsbereich().getCenter().lookup(".button")).fire();
                return null;
            });
            bis(() -> inhaltsbereich().getCenter() instanceof ListView<?>);
            fx(() -> {
                ((ListView<?>) splitPane().getItems().getFirst()).getSelectionModel().select(1);
                return null;
            });
            assertTrue(themaLaedt.await(5, TimeUnit.SECONDS));
            fx(() -> {
                hilfefenster().getFirst().close();
                assertTrue(hilfefenster().isEmpty());
                return null;
            });
        } finally {
            antwort.countDown();
        }
        assertTrue(verworfen.await(5, TimeUnit.SECONDS));
    }

    private static HilfeThema thema(int id) {
        var thema = new HilfeThema();
        thema.setHilfeThemaID(id);
        thema.setTitel("Thema " + id);
        return thema;
    }

    private static List<HilfeRepository.HilfeInhalt> inhalt(String text) {
        var schritt = new HilfeSchritt();
        schritt.setReihenfolge(1);
        schritt.setText(text);
        var hinweis = new HilfeHinweis();
        hinweis.setTyp("Info");
        hinweis.setText("Hinweistext");
        return List.of(new HilfeRepository.HilfeInhalt(schritt, List.of(hinweis)));
    }

    private static List<Stage> hilfefenster() {
        return Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                .filter(fenster -> "Hilfe".equals(fenster.getTitle())).toList();
    }

    private static SplitPane splitPane() {
        return (SplitPane) ((BorderPane) hilfefenster().getFirst().getScene().getRoot()).getCenter();
    }

    private static BorderPane inhaltsbereich() {
        return (BorderPane) splitPane().getItems().getLast();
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
