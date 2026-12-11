package de.kluecki.db;

import de.kluecki.db.model.*;
import de.kluecki.db.model.OcrSeitenstand.*;
import de.kluecki.ocr.OcrBereich;
import de.kluecki.ocr.OcrStatus;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.*;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class OcrArbeitsplatzFxTest {
    private static final OcrArbeitsplatz.Ziel ZIEL = new OcrArbeitsplatz.Ziel("Baden", 7, "1.jpg");
    private static final OcrBereich.Seite EINS = seite(11, 1, 21, OcrStatus.OFFEN);
    private static final OcrBereich.Seite ZWEI = seite(4, 2, 22, OcrStatus.OFFEN);
    private static final OcrBereich.Seite DREI = seite(6, 3, null, OcrStatus.OHNE_OCR);
    private final AtomicReference<OcrArbeitsplatz.Wechsel> antwort = new AtomicReference<>(OcrArbeitsplatz.Wechsel.ABBRECHEN);
    private final List<Integer> aktualisiert = new ArrayList<>();
    private final List<OcrArbeitsplatz.Ziel> spruenge = new ArrayList<>();
    private final Testdienst dienst = new Testdienst();
    @org.junit.jupiter.api.io.TempDir Path bilder;
    private OcrArbeitsplatz platz;

    @BeforeAll static void toolkit() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var bereit = new CountDownLatch(1);
        try { Platform.startup(bereit::countDown); }
        catch (IllegalStateException aktiv) { Platform.runLater(bereit::countDown); }
        assertTrue(bereit.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
    }

    @BeforeEach void start() throws Exception {
        fx(() -> platz = new OcrArbeitsplatz(null, dienst, spruenge::add, aktualisiert::add, antwort::get));
    }

    @AfterEach void schliesse() throws Exception {
        dienst.freigeben.countDown();
        dienst.schreibenFreigeben.countDown();
        fx(platz::close);
    }

    @Test void filterHeftNavigationUndHauptfensterBenutzenDieAktuelleMappingSeite() throws Exception {
        oeffne();
        fx(() -> {
            filtersegment("Ohne OCR (1)").fire();
            assertTrue(filtersegment("Ohne OCR (1)").isSelected());
            assertEquals(List.of(DREI), platz.liste.getItems());
            assertEquals("Alle (3)", filtersegment("Alle (3)").getText());
            platz.hauptOeffnen.fire();
            assertEquals(List.of(new OcrArbeitsplatz.Ziel("Baden", 7, "3.jpg")), spruenge);
            platz.filter.setValue(OcrStatus.Filter.ALLE);
            platz.heft.setValue(dienst.heft);
        });
        warte(() -> platz.liste.getItems().equals(List.of(ZWEI)));
        fx(() -> assertEquals(2, platz.liste.getSelectionModel().getSelectedItem().bildIndex()));
    }

    private javafx.scene.control.ToggleButton filtersegment(String text) {
        return platz.fenster().getScene().getRoot().lookupAll(".ord-segment").stream()
                .map(javafx.scene.control.ToggleButton.class::cast)
                .filter(taste -> taste.getText().equals(text))
                .findFirst().orElseThrow(() -> new AssertionError("Filtersegment fehlt: " + text));
    }

    @Test void UebernehmenOhneTextaenderungSpeichertNullUndWechseltErstNachErfolg() throws Exception {
        oeffne();
        fx(() -> {
            platz.filter.setValue(OcrStatus.Filter.OFFEN);
        });
        warte(() -> platz.text.isEditable());
        fx(() -> {
            dienst.fehler = true;
            platz.weiter.fire();
        });
        warte(() -> platz.meldung.getText().contains("inzwischen geändert"));
        fx(() -> {
            assertEquals(EINS, platz.liste.getSelectionModel().getSelectedItem());
            assertTrue(aktualisiert.isEmpty());
            dienst.fehler = false;
            platz.weiter.fire();
        });
        warte(() -> aktualisiert.equals(List.of(21)));
        fx(() -> {
            assertNull(dienst.gespeicherterText);
            assertTrue(findetText(platz.statistik, "1 von 3 abgeschlossen"));
            assertTrue(findetText(platz.statistik, "OCR-Prüffortschritt: 1 von 2"));
            assertTrue(filtersegment("Offen (1)").isSelected());
            filtersegment("Abgeschlossen (1)");
            assertEquals(List.of(21), aktualisiert);
            assertEquals(ZWEI, platz.liste.getSelectionModel().getSelectedItem());
        });
        warte(() -> platz.text.isEditable());
        fx(() -> {
            platz.leerfassung.fire();
            platz.speichern.fire();
        });
        warte(() -> aktualisiert.equals(List.of(21, 22)));
        fx(() -> assertEquals("", dienst.gespeicherterText));
    }

    @Test void abbruchVerwerfenUndSpeichernSchuetzenEntwurfBeiWechselnUndSchliessen() throws Exception {
        oeffne();
        fx(() -> {
            platz.text.appendText(" Entwurf");
            assertTrue(platz.fenster().getTitle().endsWith("*"));
            platz.naechste.fire();
            assertEquals(EINS, platz.liste.getSelectionModel().getSelectedItem());
            filtersegment("Ohne OCR (1)").fire();
            assertEquals(OcrStatus.Filter.ALLE, platz.filter.getValue());
            assertTrue(filtersegment("Alle (3)").isSelected());
            platz.fenster().fireEvent(new WindowEvent(platz.fenster(), WindowEvent.WINDOW_CLOSE_REQUEST));
            assertTrue(platz.fenster().isShowing());
            platz.rueck.fire();
            assertFalse(platz.ungespeichert());
            platz.text.appendText(" Entwurf");
            antwort.set(OcrArbeitsplatz.Wechsel.SPEICHERN);
            platz.naechste.fire();
        });
        warte(() -> platz.text.isEditable() && aktualisiert.equals(List.of(21)));
        fx(() -> assertEquals(ZWEI, platz.liste.getSelectionModel().getSelectedItem()));
        fx(() -> {
            platz.auffaelligkeit.setValue(Auffaelligkeit.SONSTIGES);
            platz.speichern.fire();
        });
        warte(() -> platz.meldung.getText().contains("Bemerkung"));
        fx(() -> {
            antwort.set(OcrArbeitsplatz.Wechsel.VERWERFEN);
            platz.vorige.fire();
            assertEquals(1, platz.liste.getSelectionModel().getSelectedItem().bildIndex());
        });
    }

    @Test void bewertungsrechtSpeichertAsynchronUndSperrtKonkurrierendeWechsel() throws Exception {
        dienst.rechte = java.util.EnumSet.of(OcrArbeitsplatz.Aktion.BEWERTEN);
        dienst.schreibenBlockieren = true;
        fx(() -> platz.zeige(ZIEL));
        warte(() -> !platz.qualitaet.isDisabled());
        fx(() -> {
            assertFalse(platz.text.isEditable());
            assertTrue(platz.weiter.isDisabled());
            platz.qualitaet.setValue(Qualitaet.GUT);
            platz.speichern.fire();
        });
        assertTrue(dienst.schreibenBegonnen.await(10, TimeUnit.SECONDS));
        fx(() -> {
            assertTrue(platz.speichern.isDisabled());
            platz.naechste.fire();
            platz.filter.setValue(OcrStatus.Filter.OHNE_OCR);
            platz.fenster().fireEvent(new WindowEvent(platz.fenster(), WindowEvent.WINDOW_CLOSE_REQUEST));
            assertTrue(platz.fenster().isShowing());
            assertEquals(OcrStatus.Filter.ALLE, platz.filter.getValue());
            assertEquals(EINS, platz.liste.getSelectionModel().getSelectedItem());
        });
        dienst.schreibenFreigeben.countDown();
        warte(() -> aktualisiert.equals(List.of(21)));
        fx(() -> {
            assertEquals(OcrArbeitsplatz.Aktion.BEWERTEN, dienst.gespeicherteAktion);
            assertNull(dienst.gespeicherterText);
            assertEquals(Qualitaet.GUT, platz.qualitaet.getValue());
            assertFalse(platz.ungespeichert());
        });
    }

    @Test void korrekturrechtAlleinErlaubtKeineBewertung() throws Exception {
        dienst.rechte = java.util.EnumSet.of(OcrArbeitsplatz.Aktion.SPEICHERN);
        oeffne();
        fx(() -> {
            assertTrue(platz.qualitaet.isDisabled());
            assertTrue(platz.auffaelligkeit.isDisabled());
            assertFalse(platz.bemerkung.isEditable());
            platz.text.appendText(" Korrektur");
            platz.speichern.fire();
        });
        warte(() -> aktualisiert.equals(List.of(21)));
        fx(() -> assertEquals(OcrArbeitsplatz.Aktion.SPEICHERN, dienst.gespeicherteAktion));
    }

    @Test void uhrzeitWirdAusUtcInDieSystemzoneUmgerechnet() {
        var utc = LocalDateTime.of(2026, 12, 11, 23, 30);
        var lokal = utc.atOffset(java.time.ZoneOffset.UTC).atZoneSameInstant(java.time.ZoneId.systemDefault());
        assertEquals(lokal.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")),
                OcrHistorienansicht.zeit(utc));
        assertEquals("11.12.2026 23:30:00 UTC", OcrHistorienansicht.utc(utc));
        assertEquals("–", OcrHistorienansicht.zeit(null));
        assertNull(OcrHistorienansicht.utc(null));
    }

    @Test void entwurfsvergleichAktualisiertSichNachEingabepause() throws Exception {
        oeffne();
        fx(() -> {
            var register = platz.fenster().getScene().getRoot().lookupAll(".tab-pane").stream()
                    .map(javafx.scene.control.TabPane.class::cast)
                    .filter(t -> t.getTabs().stream().anyMatch(tab -> tab.getContent() == platz.vergleich))
                    .findFirst().orElseThrow();
            register.getTabs().stream().filter(tab -> tab.getContent() == platz.vergleich)
                    .findFirst().ifPresent(register.getSelectionModel()::select);
            platz.text.setText("Original 21 Zusatz");
        });
        warte(() -> platz.vergleich.lookupAll(".ord-diff-ergaenzt").stream()
                .map(javafx.scene.text.Text.class::cast).anyMatch(t -> t.getText().contains("Zusatz")));
    }

    @Test void editorSucheUndoUndBildSindAuchBei900PixelnBedienbar() throws Exception {
        for (int i : List.of(1, 3)) {
            var bild = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB);
            assertTrue(javax.imageio.ImageIO.write(bild, "png", bilder.resolve(i + ".jpg").toFile()));
        }
        dienst.bilder = List.of(bilder.resolve("3.jpg").toFile(), bilder.resolve("1.jpg").toFile());
        oeffne();
        warte(() -> platz.vorschau().angezeigtesBild() != null);
        fx(() -> {
            platz.fenster().setWidth(900);
            assertEquals("1.jpg", platz.vorschau().datei().getName());
            platz.suche.setText("Original");
            platz.suche.fireEvent(new javafx.event.ActionEvent());
            assertEquals("Original", platz.text.getSelectedText());
            platz.text.appendText(" Neu");
            platz.text.undo();
            assertFalse(platz.ungespeichert());
            platz.text.redo();
            assertTrue(platz.ungespeichert());
            antwort.set(OcrArbeitsplatz.Wechsel.VERWERFEN);
            platz.filter.setValue(OcrStatus.Filter.OHNE_OCR);
        });
        warte(() -> platz.vorschau().angezeigtesBild() != null
                && platz.vorschau().angezeigtesBild().getUrl().endsWith("/3.jpg"));
    }

    @Test void fensterlageNutzt95ProzentUndErhaeltBrauchbareGespeicherteGroesse() {
        var flaeche = new Rectangle2D(-1600, 40, 1600, 1000);
        var standard = new Rectangle2D(-1560, 65, 1520, 950);
        assertEquals(standard, OcrArbeitsplatz.fensterlage(null, flaeche));
        assertEquals(standard, OcrArbeitsplatz.fensterlage(new Rectangle2D(-1500, 40, 800, 700), flaeche));
        var individuell = new Rectangle2D(-1490, 50, 1000, 650);
        assertEquals(individuell, OcrArbeitsplatz.fensterlage(individuell, flaeche));
        assertEquals(new Rectangle2D(20, 12, 760, 456),
                OcrArbeitsplatz.fensterlage(null, new Rectangle2D(0, 0, 800, 480)));
    }

    @Test void statistikringReagiertAufDieTrennleisten() throws Exception {
        oeffne();
        var ring = new AtomicReference<javafx.scene.layout.StackPane>();
        var unten = new AtomicReference<javafx.scene.control.SplitPane>();
        fx(() -> {
            var wurzel = platz.fenster().getScene().getRoot();
            wurzel.applyCss();
            wurzel.layout();
            ring.set((javafx.scene.layout.StackPane) platz.statistik.lookup(".ord-ocr-ring-flaeche"));
            unten.set(wurzel.lookupAll(".split-pane").stream().map(javafx.scene.control.SplitPane.class::cast)
                    .filter(t -> t.getItems().contains(platz.statistik)).findFirst().orElseThrow());
        });
        warte(() -> ring.get().getChildren().getFirst().getBoundsInParent().getWidth() > 0);
        var vorher = new AtomicReference<Double>();
        fx(() -> {
            vorher.set(ring.get().getChildren().getFirst().getBoundsInParent().getWidth());
            var wurzel = platz.fenster().getScene().getRoot();
            var arbeitsflaechen = (javafx.scene.control.SplitPane) wurzel.lookupAll(".split-pane").stream()
                    .filter(n -> ((javafx.scene.control.SplitPane) n).getItems().contains(unten.get()))
                    .findFirst().orElseThrow();
            arbeitsflaechen.setDividerPositions(0.25);
            unten.get().setDividerPositions(0.30);
        });
        warte(() -> ring.get().getChildren().getFirst().getBoundsInParent().getWidth() > vorher.get() + 10);
        fx(() -> {
            var flaeche = ring.get();
            var grenzen = flaeche.getChildren().getFirst().getBoundsInParent();
            assertEquals(grenzen.getWidth(), grenzen.getHeight(), 1);
            assertEquals(flaeche.getWidth() / 2, grenzen.getCenterX(), 1);
            assertEquals(flaeche.getHeight() / 2, grenzen.getCenterY(), 1);
        });
    }

    @Test void synthetischeOberflaechenansichten() throws Exception {
        String ziel = System.getProperty("ordinata.r064.nachweis");
        if (ziel == null || ziel.isBlank()) return;
        var ausgabe = Path.of(ziel);
        java.nio.file.Files.createDirectories(ausgabe);
        var seiten = new ArrayList<OcrBereich.Seite>();
        var dateien = new ArrayList<File>();
        for (int i = 1; i <= 12; i++) {
            var bild = new java.awt.image.BufferedImage(330, 470, java.awt.image.BufferedImage.TYPE_INT_RGB);
            var g = bild.createGraphics();
            try {
                g.setColor(new java.awt.Color(246, 232, 198));
                g.fillRect(0, 0, 330, 470);
                g.setColor(new java.awt.Color(63, 54, 41));
                g.setFont(new java.awt.Font("Serif", java.awt.Font.BOLD, 20));
                g.drawString("Synthetische Quelle", 55, 55);
                g.setFont(new java.awt.Font("Serif", java.awt.Font.PLAIN, 13));
                for (int zeile = 0; zeile < 19; zeile++) {
                    g.drawString("Übungstext · OCR-Kontrolle · Seite " + i, 50, 95 + zeile * 16);
                }
            } finally { g.dispose(); }
            Path datei = bilder.resolve(i + ".jpg");
            assertTrue(javax.imageio.ImageIO.write(bild, "png", datei.toFile()));
            dateien.add(datei.toFile());
            var s = OcrStatus.values()[(i + 1) % OcrStatus.values().length];
            Integer id = s == OcrStatus.OHNE_OCR ? null : i == 1 ? 21 : i + 40;
            seiten.add(new OcrBereich.Seite(i == 1 ? 11 : i + 30, i, i + ".jpg", id, s,
                    id == null ? null : Qualitaet.values()[i % Qualitaet.values().length],
                    i % 3 == 0 ? Auffaelligkeit.HANDSCHRIFT : Auffaelligkeit.KEINE,
                    i % 3 == 0 ? "Randnotiz in Handschrift" : null,
                    LocalDateTime.of(2026, 12, 11, 10, i), null));
        }
        dienst.seiten = seiten;
        dienst.bilder = dateien;
        dienst.originaltext = "Historishe Postverordnungen\n\nHinweise zur Beförderung von Brifen.\n"
                + "Diese Seite zeigt synthetische Beispieldaten.";
        dienst.ereignisse = List.of(new Ereignis(41, LocalDateTime.of(2026, 12, 11, 12, 0), "Testkonto",
                Aktion.KORREKTUR_GESPEICHERT, "Das OCR-Original.", "Die Korrekturfassung.", null));
        oeffne();
        fx(() -> {
            platz.text.setText("Historische Postverordnungen\n\nHinweise zur Beförderung von Briefen.\n"
                    + "Diese Seite zeigt synthetische Beispieldaten.");
            platz.fenster().setWidth(1280);
            platz.fenster().setHeight(800);
            platz.fenster().getScene().getRoot().applyCss();
            platz.fenster().getScene().getRoot().layout();
        });
        warte(() -> platz.vorschau().angezeigtesBild() != null
                && !platz.historie.wiederherstellenTaste().isDisabled()
                && platz.liste.lookupAll(".ord-ocr-miniatur").stream()
                .flatMap(n -> ((javafx.scene.Parent) n).getChildrenUnmodifiable().stream())
                .anyMatch(n -> n instanceof javafx.scene.image.ImageView bild && bild.getImage() != null));
        schnappschuss(ausgabe.resolve("OCR-Arbeitsplatz-1280.png"), 1280, 800);
        fx(() -> {
            platz.fenster().setWidth(900);
            platz.fenster().setHeight(600);
        });
        schnappschuss(ausgabe.resolve("OCR-Arbeitsplatz-900.png"), 900, 600);
        fx(() -> {
            var register = platz.fenster().getScene().getRoot().lookupAll(".tab-pane").stream()
                    .filter(n -> n instanceof javafx.scene.control.TabPane t
                            && t.getTabs().stream().anyMatch(tab -> tab.getContent() == platz.vergleich))
                    .map(javafx.scene.control.TabPane.class::cast).findFirst().orElseThrow();
            register.getTabs().stream().filter(tab -> tab.getContent() == platz.vergleich).findFirst()
                    .ifPresent(register.getSelectionModel()::select);
            platz.fenster().setWidth(1280);
            platz.fenster().setHeight(800);
        });
        warte(() -> platz.vergleich.lookup(".ord-diff-ergaenzt") != null);
        schnappschuss(ausgabe.resolve("OCR-Textvergleich.png"), 1280, 800);
    }

    private void schnappschuss(Path datei, int breite, int hoehe) throws Exception {
        var ergebnis = new AtomicReference<javafx.scene.image.WritableImage>();
        fx(() -> {
            var wurzel = platz.fenster().getScene().getRoot();
            wurzel.applyCss();
            wurzel.resize(breite, hoehe);
            wurzel.layout();
            ergebnis.set(wurzel.snapshot(null, null));
        });
        assertTrue(javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(ergebnis.get(), null),
                "png", datei.toFile()));
    }

    @Test void ansichtsfilterDarfEinenLadefehlerNichtAlsLeerenBereichDarstellen() throws Exception {
        dienst.bandfehler = true;
        fx(() -> platz.zeige(ZIEL));
        warte(() -> findetText(platz.statistik, "Statistik nicht verfügbar"));
        fx(() -> {
            platz.filter.setValue(OcrStatus.Filter.OHNE_OCR);
            assertTrue(findetText(platz.statistik, "Statistik nicht verfügbar"));
        });
    }

    @Test void kontrolllisteSpiegeltAuswahlFilterUndWiederherstellung() throws Exception {
        dienst.ereignisse = List.of(new Ereignis(41, LocalDateTime.of(2026, 12, 11, 12, 0), "Testkonto",
                Aktion.KORREKTUR_GESPEICHERT, "Ältere Fassung", "Neuere Fassung", null));
        oeffne();
        warte(() -> !platz.historie.wiederherstellenTaste().isDisabled());
        fx(() -> {
            platz.text.appendText(" Entwurf");
            platz.kontrollliste.getSelectionModel().select(ZWEI);
            assertEquals(EINS, platz.kontrollliste.getSelectionModel().getSelectedItem());
            assertEquals(EINS, platz.liste.getSelectionModel().getSelectedItem());
            platz.historie.wiederherstellenTaste().fire();
            assertTrue(dienst.wiederherstellungen.isEmpty());

            antwort.set(OcrArbeitsplatz.Wechsel.VERWERFEN);
            platz.historie.wiederherstellenTaste().fire();
        });
        warte(() -> aktualisiert.equals(List.of(21)));
        fx(() -> {
            assertEquals(List.of(41L), dienst.wiederherstellungen);
            assertEquals("Ältere Fassung", platz.text.getText());
            assertEquals(List.of(21), aktualisiert);
            assertEquals(OcrStatus.IN_BEARBEITUNG, platz.kontrollliste.getItems().getFirst().status());
            platz.filter.setValue(OcrStatus.Filter.OHNE_OCR);
            assertEquals(List.of(DREI), platz.kontrollliste.getItems());
            assertEquals(DREI, platz.liste.getSelectionModel().getSelectedItem());
            assertTrue(findetText(platz.statistik, "0 von 3 abgeschlossen"));
        });
    }

    @Test void vorschaubilderBegrenzenArbeitUndVerwerfenUeberholteAnfragen() throws Exception {
        var begonnen = new CountDownLatch(2);
        var frei = new CountDownLatch(1);
        var geliefert = new CountDownLatch(301);
        var parallel = new java.util.concurrent.atomic.AtomicInteger();
        var hoechstens = new java.util.concurrent.atomic.AtomicInteger();
        var unerwartet = new java.util.concurrent.atomic.AtomicBoolean();
        var bilder = new OcrVorschaubilder(datei -> {
            int aktiv = parallel.incrementAndGet();
            hoechstens.accumulateAndGet(aktiv, Math::max);
            begonnen.countDown();
            try {
                assertTrue(frei.await(10, TimeUnit.SECONDS));
                return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } finally { parallel.decrementAndGet(); }
        });
        try {
            fx(() -> {
                bilder.lade(new File("alt1"), x -> unerwartet.set(true));
                bilder.lade(new File("alt2"), x -> unerwartet.set(true));
                var abmelden = bilder.lade(new File("ueberholt"), x -> unerwartet.set(true));
                abmelden.run();
            });
            assertTrue(begonnen.await(10, TimeUnit.SECONDS));
            fx(() -> {
                bilder.verwerfe();
                for (int i = 0; i < 301; i++) bilder.lade(new File("Neu" + i), x -> geliefert.countDown());
            });
            frei.countDown();
            assertTrue(geliefert.await(10, TimeUnit.SECONDS));
            fx(() -> assertEquals(300, bilder.cacheGroesse()));
            assertFalse(unerwartet.get());
            assertEquals(2, hoechstens.get());
        } finally {
            frei.countDown();
            fx(bilder::close);
        }
    }

    private static boolean findetText(javafx.scene.Node knoten, String text) {
        if (knoten instanceof javafx.scene.control.Label label && label.getText().contains(text)) return true;
        if (knoten instanceof javafx.scene.control.ScrollPane rollen) return findetText(rollen.getContent(), text);
        if (knoten instanceof javafx.scene.control.TabPane register)
            return register.getTabs().stream().anyMatch(tab -> findetText(tab.getContent(), text));
        return knoten instanceof javafx.scene.Parent p && p.getChildrenUnmodifiable().stream().anyMatch(k -> findetText(k, text));
    }

    @Test void uebersprungenerTextUndWiedereroeffnungBehaltenDieNeuesteAuswahl() throws Exception {
        dienst.langsam = true;
        fx(() -> {
            var flaeche = Screen.getPrimary().getVisualBounds();
            platz.ladeLage(new Rectangle2D(flaeche.getMinX() + 10, flaeche.getMinY() + 10, 950, 560), false);
            platz.zeige(ZIEL);
        });
        assertTrue(dienst.gestartet.await(10, TimeUnit.SECONDS));
        fx(() -> {
            var stage = platz.fenster();
            platz.zeige(null);
            assertSame(stage, platz.fenster());
            platz.naechste.fire();
            assertEquals(ZWEI, platz.liste.getSelectionModel().getSelectedItem());
        });
        dienst.freigeben.countDown();
        warte(() -> platz.text.getText().equals("Original 22"));
        fx(() -> {
            var stage = platz.fenster();
            stage.setMaximized(true);
            stage.hide();
            assertTrue(platz.maximiert());
            platz.zeige(null);
            assertSame(stage, platz.fenster());
            assertTrue(stage.isMaximized());
        });
        warte(() -> platz.text.getText().equals("Original 22"));
    }

    private void oeffne() throws Exception {
        fx(() -> platz.zeige(ZIEL));
        warte(() -> platz.text.isEditable());
    }

    private static OcrBereich.Seite seite(int mapping, int bild, Integer id, OcrStatus s) {
        return new OcrBereich.Seite(mapping, bild, bild + ".jpg", id, s,
                id == null ? null : Qualitaet.NICHT_BEWERTET, Auffaelligkeit.NICHT_BEURTEILT);
    }

    private static final class Testdienst implements OcrArbeitsplatz.Dienst {
        final Heft heft = new Heft();
        final CountDownLatch gestartet = new CountDownLatch(1);
        final CountDownLatch freigeben = new CountDownLatch(1);
        final CountDownLatch schreibenBegonnen = new CountDownLatch(1);
        final CountDownLatch schreibenFreigeben = new CountDownLatch(1);
        boolean schreibenBlockieren;
        java.util.Set<OcrArbeitsplatz.Aktion> rechte = java.util.EnumSet.allOf(OcrArbeitsplatz.Aktion.class);
        OcrArbeitsplatz.Aktion gespeicherteAktion;
        boolean fehler;
        boolean bandfehler;
        boolean langsam;
        String gespeicherterText;
        List<Ereignis> ereignisse = List.of();
        List<OcrBereich.Seite> seiten = List.of(EINS, ZWEI, DREI);
        String originaltext;
        final List<Long> wiederherstellungen = new ArrayList<>();
        List<File> bilder = List.of();

        public List<String> gebiete() { return List.of("Baden"); }
        public List<BandNavigationEintrag> baende(String g) {
            return List.of(new BandNavigationEintrag(7, null, 1842, null, null, null, null));
        }
        public OcrArbeitsplatz.Bandinhalt band(int id) {
            if (bandfehler) throw new IllegalStateException("Fehler im Testbereich");
            return new OcrArbeitsplatz.Bandinhalt(List.of(heft), new OcrBereich(seiten));
        }
        public OcrBereich bereich(int b, Integer h) { return new OcrBereich(List.of(ZWEI)); }
        public OcrSeitenstand seite(int id) throws Exception {
            if (langsam && id == 21) {
                gestartet.countDown();
                assertTrue(freigeben.await(10, TimeUnit.SECONDS));
            }
            return stand(id, id == 21 ? 11 : 4, null, originaltext == null ? null : "in_bearbeitung",
                    null, Bewertung.LEER);
        }
        public List<File> bilder(String g, int b) { return bilder; }
        public boolean erlaubt(OcrArbeitsplatz.Aktion a) { return rechte.contains(a); }
        public List<Ereignis> historie(int id) { return ereignisse; }
        public boolean darfWiederherstellen() { return !ereignisse.isEmpty(); }
        public OcrSeitenstand wiederherstellen(OcrSeitenstand s, long id) {
            wiederherstellungen.add(id);
            return stand(s.id(), s.mappingId(), "Ältere Fassung", "in_bearbeitung", null, s.bewertung());
        }
        public OcrSeitenstand speichern(OcrArbeitsplatz.Aktion a, OcrSeitenstand s, String t, Bewertung b) {
            assertFalse(Platform.isFxApplicationThread());
            if (schreibenBlockieren) {
                schreibenBegonnen.countDown();
                try {
                    assertTrue(schreibenFreigeben.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }
            if (fehler) throw new IllegalStateException("Diese Seite wurde inzwischen geändert.");
            gespeicherterText = t;
            gespeicherteAktion = a;
            boolean abschluss = a == OcrArbeitsplatz.Aktion.ABSCHLIESSEN;
            if (a == OcrArbeitsplatz.Aktion.BEWERTEN) {
                return stand(s.id(), s.mappingId(), s.korrektur(), s.status(), s.geprueftAm(), b);
            }
            return stand(s.id(), s.mappingId(), t, abschluss ? "geprueft" : "in_bearbeitung",
                    abschluss ? LocalDateTime.now() : null, b);
        }

        private OcrSeitenstand stand(int id, int mapping, String text, String status, LocalDateTime geprueft, Bewertung b) {
            return new OcrSeitenstand(id, mapping, originaltext == null ? "Original " + id : originaltext,
                    text, "Test", "TXT", status,
                    geprueft, null, null, b, 0);
        }
    }

    private static void fx(Runnable r) throws Exception {
        var auftrag = new FutureTask<Void>(r, null);
        Platform.runLater(auftrag);
        try { auftrag.get(10, TimeUnit.SECONDS); }
        catch (ExecutionException e) {
            if (e.getCause() instanceof AssertionError a) throw a;
            throw e;
        }
    }

    private static void warte(Callable<Boolean> bedingung) throws Exception {
        long ende = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        do {
            var pruefung = new FutureTask<>(bedingung);
            Platform.runLater(pruefung);
            if (pruefung.get(10, TimeUnit.SECONDS)) return;
            Thread.sleep(10);
        } while (System.nanoTime() < ende);
        fail("Erwarteter JavaFX-Zustand wurde nicht erreicht.");
    }
}
