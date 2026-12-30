package de.kluecki.db;

import de.kluecki.ordinata.security.D4aTestzugang;
import de.kluecki.ordinata.security.KonfigurationLader;
import de.kluecki.recherche.Treffer;
import de.kluecki.recherche.Treffer.Herkunft;
import de.kluecki.db.model.BandNavigationEintrag;
import de.kluecki.db.model.HeftEintrag;
import javafx.application.Platform;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * ORD-SUCHE.02a (P7): echte Anwendung über {@code start()}, echte Testdatenbank, Suche und Originalsprung für alle
 * Trefferarten. Nur gegen {@code QuellenDB_TMP_R06} mit {@code ORD-SUCHE.02a_Testdaten.sql} und synthetischen Bildern;
 * LOCALAPPDATA muss umgelenkt sein, damit der Fensterzustand des Benutzerprofils unberührt bleibt.
 */
@Tag("tempTest")
class RechercheHauptfensterSqlServerTest {

    private PostverordnungenApp app;

    @Test
    void sucheUndOriginalsprungAusAllenTrefferarten() throws Throwable {
        String datei = System.getProperty("ordinata.testkonfiguration");
        Assumptions.assumeTrue(datei != null && !datei.isBlank(), "Keine Testkonfiguration");
        var k = D4aTestzugang.lade(Path.of(datei));
        assertEquals("QuellenDB_TMP_R06", k.datenbankName());
        assertNotEquals("EDD25FC7-A58A-4D81-9B3F-33049090C499", k.datenbankGuid().toUpperCase());
        assertNotEquals(Path.of(System.getProperty("user.home"), "AppData", "Local"), Path.of(System.getenv("LOCALAPPDATA")));
        System.setProperty(KonfigurationLader.SYSTEM_EIGENSCHAFT, datei);

        CountDownLatch bereit = new CountDownLatch(1);
        Platform.startup(bereit::countDown);
        assertTrue(bereit.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
        aufFx(() -> {
            app = new PostverordnungenApp();
            app.start(new Stage());
        });
        warteBis(() -> feld("recherche") != null && feld("ocrArbeitsplatz") != null);
        Recherchearbeitsplatz platz = feld("recherche");
        aufFx(() -> {
            platz.zeige(Recherchearbeitsplatz.Einstieg.VOLLTEXT);
            for (var q : Treffer.Quelle.values()) platz.quelle(q).setSelected(true);
            platz.suchbereich().setValue(Recherchearbeitsplatz.Suchbereich.ALLE);
            platz.suchfeld().setText("Prinzbach");
            platz.suchtaste().fire();
        });
        warteBis(() -> !platz.laeuftProperty().get());
        aufFx(() -> {
            assertEquals("8 Treffer · 7 Seiten durchsucht, 151 ohne OCR-Text · alle Gebiete", platz.status().getText());
            assertEquals(8, platz.tabelle().getItems().size());
        });

        int spruenge = 0;
        // zweimal, das zweite Mal rückwärts: jeder Sprung aus wechselnden Ausgangslagen
        List<Treffer> treffer = List.copyOf(platz.tabelle().getItems());
        for (Treffer t : java.util.stream.Stream.concat(treffer.stream(), treffer.reversed().stream()).toList()) {
            springeUndPruefe(platz, t);
            spruenge++;
        }
        assertEquals(16, spruenge);
        aufFx(() -> {
            platz.fenster().close();
            app.stop();
            ((Stage) ((TextArea) feld("txtOcrText")).getScene().getWindow()).close();
        });
        D4aTestzugang.beende();
    }

    private void springeUndPruefe(Recherchearbeitsplatz platz, Treffer t) throws Throwable {
        String datei = switch (t.herkunft()) {
            case HEFTEINTRAG -> "such-03.jpg";
            case INHALTSEINHEIT -> "such-04.jpg";
            case ABSCHNITT -> "such-06.jpg";
            default -> t.seite().dateiname();
        };
        aufFx(() -> platz.tabelle().getSelectionModel().select(t));
        warteBis(() -> platz.trefferkontext().anzahlMarkierungen() > 0 && platz.vorschau().datei() != null
                && platz.vorschau().datei().getName().equals(datei) && platz.vorschau().angezeigtesBild() != null);
        aufFx(() -> platz.imHauptfensterTaste().fire());
        Explorersteuerung steuerung = feld("explorerSteuerung");
        warteBis(() -> !steuerung.laedt() && datei.equals(angezeigteDatei()));
        aufFx(() -> {
            BandNavigationEintrag band = feld("aktuellerBandNavigationEintrag");
            assertEquals(t.band().id(), band.getQuelleId());
            assertEquals(t.band().gebiet(), feld("aktuellesGebiet"));
            assertFalse(steuerung.begrenzung().aktiv(), "nie automatisch begrenzt: " + t.herkunft());
            TableView<HeftEintrag> eintraege = feld("tblHeftEintraege");
            TableView<InhaltTabellenEintrag> inhalte = feld("lstInhalteDetail");
            TableView<InhaltTabellenEintrag> abschnitte = feld("tblAbschnitte");
            if (t.eintrag() != null) {
                assertEquals(t.eintrag().heftEintragId(), eintraege.getSelectionModel().getSelectedItem().getHeftEintragID());
                if (t.herkunft() == Herkunft.HEFTEINTRAG) {
                    assertNull(inhalte.getSelectionModel().getSelectedItem());
                } else {
                    assertEquals(t.eintrag().inhaltId(), inhalte.getSelectionModel().getSelectedItem().getInhaltseinheitId());
                }
                var abschnitt = abschnitte.getSelectionModel().getSelectedItem();
                assertEquals(t.eintrag().abschnittId(), abschnitt == null ? null : abschnitt.getInhaltseinheitId());
            } else {
                String markiert = ((TextArea) feld("txtOcrText")).getSelectedText();
                assertEquals("Prinzbach", markiert.replaceAll("[-\\s]", ""), t.seite().dateiname());
            }
        });
        System.out.println("SPRUNG " + t.herkunft() + " " + t.band().jahr() + " -> " + datei + " ok");
        abbild(t.herkunft() + "_" + datei.replace(".jpg", ""));
    }

    private String angezeigteDatei() {
        List<Path> bilder = feld("aktuelleBildliste");
        int index = this.<Integer>feld("aktuellerBildIndex");
        return index < 0 || index >= bilder.size() ? null : bilder.get(index).getFileName().toString();
    }

    @SuppressWarnings("unchecked")
    private <T> T feld(String name) {
        try {
            var f = PostverordnungenApp.class.getDeclaredField(name);
            f.setAccessible(true);
            return (T) f.get(app);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private void abbild(String name) throws Throwable {
        String ordner = System.getProperty("ordinata.suche.nachweis");
        if (ordner == null) return;
        Path ziel = Path.of(ordner, "hauptfenster_" + name + ".png");
        if (Files.exists(ziel)) return;
        aufFx(() -> {
            var bild = ((TextArea) feld("txtOcrText")).getScene().snapshot(null);
            var puffer = new java.awt.image.BufferedImage((int) bild.getWidth(), (int) bild.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < puffer.getHeight(); y++) {
                for (int x = 0; x < puffer.getWidth(); x++) puffer.setRGB(x, y, bild.getPixelReader().getArgb(x, y));
            }
            try {
                javax.imageio.ImageIO.write(puffer, "png", ziel.toFile());
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void aufFx(Runnable aktion) throws Throwable {
        FutureTask<Void> auftrag = new FutureTask<>(aktion, null);
        Platform.runLater(auftrag);
        try {
            auftrag.get(20, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw e.getCause();
        }
    }

    private static void warteBis(Callable<Boolean> bedingung) throws Throwable {
        long ende = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < ende) {
            FutureTask<Boolean> pruefung = new FutureTask<>(bedingung);
            Platform.runLater(pruefung);
            if (pruefung.get(20, TimeUnit.SECONDS)) return;
            Thread.sleep(20);
        }
        fail("Bedingung nicht erreicht");
    }
}
