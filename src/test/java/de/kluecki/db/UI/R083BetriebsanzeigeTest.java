package de.kluecki.db.UI;

import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.ordinata.security.Betriebsmodus;
import de.kluecki.ordinata.security.SchreibFehler;
import de.kluecki.ordinata.security.Schreibjournal;
import de.kluecki.ordinata.security.SicherheitsKonfiguration;
import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.scene.control.ScrollPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class R083BetriebsanzeigeTest {
    @Test
    void dreiMeldungenNutzenJournalbefundUndAktivitaet(@TempDir Path ordner) throws Exception {
        var journal = new Schreibjournal(ordner, Clock.systemUTC());
        var id = journal.neueId();
        journal.beginne(id, "Synthetischer Vorgang");
        String live = journal.sperrgrund();
        assertEquals("Ein Schreibvorgang wird bereits ausgeführt.",
                SchreibfehlerAnzeige.sperrtext("Aktion ist gesperrt: " + live, live, journal.sperrendeVorgaenge(), 1));

        var wiederEingelesen = new Schreibjournal(ordner, Clock.systemUTC());
        String offen = wiederEingelesen.sperrgrund();
        assertEquals("Der Zustand eines vorherigen Schreibvorgangs muss geprüft werden.",
                SchreibfehlerAnzeige.sperrtext(offen, offen, wiederEingelesen.sperrendeVorgaenge(), 0));

        String unbestimmt = "Der Schreibvorgang kann derzeit nicht freigegeben werden. "
                + "Die Ursache konnte nicht eindeutig ermittelt werden.";
        assertEquals(unbestimmt, SchreibfehlerAnzeige.sperrtext(live, live, List.of(id), 0));
        assertEquals(unbestimmt, SchreibfehlerAnzeige.sperrtext("Andere Sperre", live, List.of(id), 1));
        assertEquals(unbestimmt, SchreibfehlerAnzeige.sperrtext("Journalausfall", "Journalausfall", List.of(id), 0));
        assertEquals("Der Zustand eines vorherigen Schreibvorgangs muss geprüft werden.",
                SchreibfehlerAnzeige.text(new SchreibFehler(SchreibFehler.Art.AUSGANG_UNKLAR, "Details", null)));
    }

    @BeforeAll
    static void toolkit() throws Exception {
        if (java.awt.GraphicsEnvironment.isHeadless()) return;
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
    void sichtbareUndKopierteFelderSindIdentischUndGeheimnisfrei() throws Exception {
        assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        var pruefung = new FutureTask<Void>(() -> {
            Gestaltung.installiere();
            var konfiguration = new SicherheitsKonfiguration(Path.of("test.properties"), "abc",
                    Betriebsmodus.REGELBETRIEB, "jdbc:sqlserver://host;password=geheim1", 1433,
                    "nicht-angezeigte-instanz", "QuellenDB_Test", "geheim2", "id", null,
                    true, false, "geheim3", "geheim4", Path.of("Bilder"), Path.of("token=geheim5"),
                    Path.of("Export"), null, false, "geheim6", "geheim7", Set.of(), null);
            var gruppen = Konfigurationsanzeige.informationen(konfiguration, false);
            var kopiert = new AtomicReference<String>();
            var fenster = Konfigurationsanzeige.fenster(null, gruppen, text -> {
                kopiert.set(text);
                return true;
            });
            try {
                fenster.show();
                var root = (BorderPane) fenster.getScene().getRoot();
                var rollen = (ScrollPane) root.getCenter();
                var ansicht = new ArrayList<String>();
                for (var gruppe : ((VBox) rollen.getContent()).getChildren()) {
                    if (!ansicht.isEmpty()) ansicht.add("");
                    for (var feld : ((VBox) gruppe).getChildren()) {
                        ansicht.add(((Label) feld).getText());
                    }
                }
                knopf(root, "Informationen kopieren").fire();
                assertEquals(String.join("\n", ansicht), kopiert.get());
                assertTrue(kopiert.get().contains("Datenbankname: QuellenDB_Test"));
                assertTrue(kopiert.get().contains("Konfigurierter SQL Server: Nicht verfügbar"));
                assertTrue(kopiert.get().contains("OCR-Dateien: Nicht verfügbar"));
                assertTrue(kopiert.get().contains("Letzter bekannter Verbindungsstatus: Nicht verfügbar"));
                assertFalse(kopiert.get().matches("(?is).*(geheim[1-7]|jdbc:|REGELBETRIEB|nicht-angezeigte-instanz).*"));
                knopf(root, "Schließen").fire();
                assertFalse(fenster.isShowing());
                assertFalse(javafx.stage.Window.getWindows().contains(fenster));
            } finally {
                fenster.close();
            }
            return null;
        });
        Platform.runLater(pruefung);
        pruefung.get(12, TimeUnit.SECONDS);
    }

    @Test
    void hilfeHinweisDialogVerwirftAbbruchUndGibtFensterFrei() throws Exception {
        assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        var pruefung = new FutureTask<Void>(() -> {
            var owner = new Stage();
            owner.setScene(new javafx.scene.Scene(new VBox(), 440, 320));
            owner.show();
            try {
                var dialog = HilfeHinweisTextDialog.dialog(owner, "Hinweis bearbeiten", "Hinweis ändern",
                        "Synthetischer Hinweis");
                try {
                    dialog.show();
                    var pane = dialog.getDialogPane();
                    var fenster = pane.getScene().getWindow();
                    assertTrue(Window.getWindows().contains(fenster));
                    ((Button) pane.lookupButton(javafx.scene.control.ButtonType.CANCEL)).fire();
                    assertFalse(dialog.isShowing());
                    assertNull(dialog.getResult());
                    assertFalse(Window.getWindows().contains(fenster));
                } finally {
                    dialog.close();
                }
            } finally {
                owner.close();
            }
            return null;
        });
        Platform.runLater(pruefung);
        pruefung.get(12, TimeUnit.SECONDS);
    }

    private static Button knopf(BorderPane root, String text) {
        return root.lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(taste -> taste.getText().equals(text))
                .findFirst().orElseThrow();
    }
}
