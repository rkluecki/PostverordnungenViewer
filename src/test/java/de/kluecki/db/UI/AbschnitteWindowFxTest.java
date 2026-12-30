package de.kluecki.db.UI;

import de.kluecki.db.InhaltTabellenEintrag;
import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.db.model.HeftEintrag;
import de.kluecki.db.model.Inhaltstyp;
import de.kluecki.db.repository.Seitenbereich;
import de.kluecki.ordinata.security.Schreibeinstieg;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static de.kluecki.ordinata.security.Schreibeinstieg.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** ORD-040.2: Erfassungsfenster „Abschnitte bearbeiten“ mit echten Fenstern und Testbestand ohne Datenbank. */
class AbschnitteWindowFxTest {

    private static final Inhaltstyp ABSCHNITT = new Inhaltstyp(1, "Abschnitt");
    private static final Inhaltstyp TABELLE = new Inhaltstyp(5, "Tabelle");
    private final List<Stage> offen = new ArrayList<>();
    private final Testdienst dienst = new Testdienst();
    private final List<Integer> aenderungen = new ArrayList<>();
    private final List<Integer> seiten = new ArrayList<>();

    /** Bestand im Speicher mit der Nummernvergabe des Repositorys. */
    private static final class Testdienst implements AbschnitteWindow.Dienst {
        private final List<InhaltTabellenEintrag> bestand = new ArrayList<>();
        private Set<Schreibeinstieg> erlaubt = EnumSet.of(INHALT_ANLEGEN, INHALT_AENDERN);
        private RuntimeException lesefehler;
        private RuntimeException schreibfehler;
        private int naechsteId = 200;

        void vorhanden(String titel, int von, Integer bis) {
            anlegen(3, 11, titel, 1, new Seitenbereich(von, bis), "");
        }

        @Override
        public List<InhaltTabellenEintrag> lade(int inhaltseinheitId) {
            assertEquals(3, inhaltseinheitId);
            if (lesefehler != null) throw lesefehler;
            return bestand.stream().map(a -> eintrag(a.getInhaltseinheitId(), a.getNr(), a.getTitel(), a.getTyp(),
                    a.getSeiteVon(), a.getSeiteBis(), a.getBeschreibung(), 3))
                    .sorted(InhaltseinheitenWindow.REIHENFOLGE).toList();
        }

        @Override
        public List<Inhaltstyp> typen() {
            return List.of(new Inhaltstyp(4, "Verordnung"), ABSCHNITT, TABELLE);
        }

        @Override
        public boolean istErlaubt(Schreibeinstieg einstieg) {
            return erlaubt.contains(einstieg);
        }

        private void schreibe() {
            if (schreibfehler != null) throw schreibfehler;
        }

        @Override
        public int anlegen(int elternId, int heftEintragId, String titel, int typId, Seitenbereich s, String text) {
            schreibe();
            assertEquals(3, elternId);
            assertEquals(11, heftEintragId);
            int nr = bestand.stream().mapToInt(InhaltTabellenEintrag::getLfdNrWert).max().orElse(0) + 1;
            bestand.add(eintrag(++naechsteId, "" + nr, titel, typId == 1 ? ABSCHNITT : TABELLE, s.von(), s.bis(), text, 3));
            return nr;
        }

        private InhaltTabellenEintrag zeile(InhaltTabellenEintrag a) {
            var zeile = bestand.stream().filter(b -> b.getInhaltseinheitId().equals(a.getInhaltseinheitId()))
                    .findFirst().orElseThrow();
            assertEquals(zeile.getLfdNrWert(), a.getLfdNrWert());
            return zeile;
        }

        @Override
        public void aendern(InhaltTabellenEintrag a, int elternId, int heftEintragId, String titel, int typId,
                            Seitenbereich s, String text) {
            schreibe();
            var zeile = zeile(a);
            zeile.setTitel(titel);
            zeile.setTyp(typId == 1 ? ABSCHNITT : TABELLE);
            zeile.setSeiteVon(s.von());
            zeile.setSeiteBis(s.bis());
            zeile.setBeschreibung(text);
        }

        @Override
        public void verschieben(InhaltTabellenEintrag a, int elternId, int heftEintragId, boolean nachOben) {
            schreibe();
            var zeile = zeile(a);
            var sortiert = bestand.stream().sorted(InhaltseinheitenWindow.REIHENFOLGE).toList();
            var nachbar = sortiert.get(sortiert.indexOf(zeile) + (nachOben ? -1 : 1));
            String nr = zeile.getNr();
            zeile.setNr(nachbar.getNr());
            nachbar.setNr(nr);
        }

        @Override
        public void loeschen(InhaltTabellenEintrag a, int elternId, int heftEintragId) {
            schreibe();
            bestand.remove(zeile(a));
        }
    }

    private static InhaltTabellenEintrag eintrag(int id, String nr, String titel, Inhaltstyp typ, Integer von,
                                                 Integer bis, String text, Integer eltern) {
        String seite = bis == null || bis.equals(von) ? "" + von : von + "-" + bis;
        var e = new InhaltTabellenEintrag(nr, titel, seite, typ, text, "Baden", "1838", von, bis);
        e.setInhaltseinheitId(id);
        e.setHeftEintragId(11);
        e.setElternId(eltern);
        return e;
    }

    private static HeftEintrag hefteintrag() {
        var h = new HeftEintrag();
        h.setHeftEintragID(11);
        h.setTitel("Dienstvorschriften für die Postämter");
        h.setSeiteVon(10);
        h.setSeiteBis(30);
        return h;
    }

    @BeforeAll
    static void toolkit() throws Throwable {
        assumeFalse(GraphicsEnvironment.isHeadless(), "JavaFX benötigt eine Desktop-Umgebung");
        CountDownLatch bereit = new CountDownLatch(1);
        try {
            Platform.startup(bereit::countDown);
        } catch (IllegalStateException bereitsAktiv) {
            Platform.runLater(bereit::countDown);
        }
        assertTrue(bereit.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
        aufFx(Gestaltung::installiere);
    }

    @AfterEach
    void schliessen() throws Throwable {
        aufFx(() -> offen.forEach(Stage::hide));
    }

    private Stage oeffne() {
        var eltern = eintrag(3, "3", "Beförderung der Briefpost", new Inhaltstyp(4, "Verordnung"), 12, 20, "", null);
        var stage = new AbschnitteWindow(null, hefteintrag(), eltern, dienst, aenderungen::add, seiten::add).fenster();
        zeige(stage);
        return stage;
    }

    private void zeige(Stage stage) {
        offen.add(stage);
        stage.show();
        stage.getScene().getRoot().applyCss();
        stage.getScene().getRoot().layout();
    }

    // ---------------------------------------------------------------- Tests

    @Test
    void neuerAbschnittMitVorbelegtemTypUndBerechneterNummer() throws Throwable {
        aufFx(() -> {
            var s = oeffne();
            assertTrue(texte(s).contains("Inhaltseinheit 3 – Beförderung der Briefpost"), "Elternteil eindeutig");
            assertTrue(texte(s).contains("Hefteintrag: Dienstvorschriften für die Postämter"));
            assertTrue(texte(s).contains("Seiten: 12-20"));
            assertTrue(texte(s).contains("Keine Abschnitte vorhanden."), "Leerbestand");
            assertEquals("3.1", feld(s, 0).getText());
            assertFalse(feld(s, 0).isEditable());
            assertEquals("Abschnitt", typ(s).getValue().getBezeichnung());

            fuelle(s, "Allgemeine Bestimmungen", "12", "14");
            taste(s, "Speichern").fire();
            assertEquals(List.of("3.1 Allgemeine Bestimmungen 12-14"), zeilen(s));
            assertEquals(List.of(3), aenderungen, "Explorer wird mit der ID der Inhaltseinheit benachrichtigt");
            assertEquals("3.2", feld(s, 0).getText(), "nächster Abschnitt");
            assertEquals("", feld(s, 1).getText());

            fuelle(s, "Tarif", "14", "");
            typ(s).setValue(typ(s).getItems().get(2));
            taste(s, "Speichern").fire();
            assertEquals(List.of("3.1 Allgemeine Bestimmungen 12-14", "3.2 Tarif 14"), zeilen(s));
            assertEquals("Tabelle", dienst.bestand.get(1).getTyp().getBezeichnung());
            assertNull(dienst.bestand.get(1).getSeiteBis(), "fehlende Endseite bleibt leer");
        });
    }

    @Test
    void bearbeitenHaeltAuswahlUndMeldetDieSeite() throws Throwable {
        dienst.vorhanden("Eins", 12, 13);
        dienst.vorhanden("Zwei", 14, null);
        aufFx(() -> {
            var s = oeffne();
            tabelle(s).getSelectionModel().select(1);
            assertEquals(List.of(14), seiten, "Auswahl zeigt die Anfangsseite im Dokument");
            assertEquals("3.2", feld(s, 0).getText());
            fuelle(s, "Zwei geändert", "14", "15");
            beschreibung(s).setText("Mit Anlage");
            taste(s, "Speichern").fire();
            assertEquals(List.of("3.1 Eins 12-13", "3.2 Zwei geändert 14-15"), zeilen(s));
            assertEquals("Zwei geändert", tabelle(s).getSelectionModel().getSelectedItem().getTitel());
            assertEquals("Mit Anlage", beschreibung(s).getText());
            assertEquals(List.of(14), seiten, "Speichern löst keinen Seitensprung aus");
        });
    }

    @Test
    void reihenfolgeAendernTauschtNummernUndBehaeltDieAuswahl() throws Throwable {
        dienst.vorhanden("Eins", 12, null);
        dienst.vorhanden("Zwei", 13, null);
        dienst.vorhanden("Drei", 14, null);
        aufFx(() -> {
            var s = oeffne();
            assertTrue(taste(s, "Nach oben").isDisabled(), "ohne Auswahl");
            tabelle(s).getSelectionModel().select(2);
            assertTrue(taste(s, "Nach unten").isDisabled(), "letzter");
            taste(s, "Nach oben").fire();
            taste(s, "Nach oben").fire();
            assertEquals(List.of("3.1 Drei 14", "3.2 Eins 12", "3.3 Zwei 13"), zeilen(s));
            assertEquals("Drei", tabelle(s).getSelectionModel().getSelectedItem().getTitel());
            assertEquals("3.1", feld(s, 0).getText());
            assertTrue(taste(s, "Nach oben").isDisabled(), "erster");
            taste(s, "Nach unten").fire();
            assertEquals(List.of("3.1 Eins 12", "3.2 Drei 14", "3.3 Zwei 13"), zeilen(s));
            assertEquals(List.of(3, 3, 3), aenderungen);
        });
    }

    @Test
    void ungespeicherteEingabenSindBeiWechselNeuVerschiebenUndSchliessenGeschuetzt() throws Throwable {
        dienst.vorhanden("Eins", 12, null);
        dienst.vorhanden("Zwei", 13, null);
        var fenster = new Stage[1];
        aufFx(() -> {
            fenster[0] = oeffne();
            tabelle(fenster[0]).getSelectionModel().select(0);
            feld(fenster[0], 1).setText("Entwurf");
        });
        var s = fenster[0];
        List<Runnable> ausloeser = List.of(
                () -> tabelle(s).getSelectionModel().select(1),
                () -> tabelle(s).getSelectionModel().clearSelection(),
                () -> taste(s, "Neu").fire(),
                () -> taste(s, "Nach unten").fire(),
                () -> s.fireEvent(new WindowEvent(s, WindowEvent.WINDOW_CLOSE_REQUEST)));
        for (var aktion : ausloeser) {
            aufFx(() -> mitAntwort("Datensatz wechseln", "Abbrechen", aktion));
            aufFx(() -> {
                assertTrue(s.isShowing());
                assertEquals("Entwurf", feld(s, 1).getText());
                assertEquals("Eins", tabelle(s).getSelectionModel().getSelectedItem().getTitel());
            });
        }
        aufFx(() -> {
            assertEquals(List.of("3.1 Eins 12", "3.2 Zwei 13"), zeilen(s));
            mitAntwort("Datensatz wechseln", "Änderungen verwerfen", ausloeser.get(3));
            assertEquals(List.of("3.1 Zwei 13", "3.2 Eins 12"), zeilen(s));
            assertEquals("Eins", feld(s, 1).getText(), "verworfen, nicht mitgespeichert");
            feld(s, 1).setText("Entwurf");
            mitAntwort("Datensatz wechseln", "Änderungen verwerfen", ausloeser.get(4));
            assertFalse(s.isShowing());
        });
    }

    @Test
    void eingabepruefungNenntDenGrundUndSpeichertNicht() throws Throwable {
        dienst.vorhanden("Eins", 12, 14);
        aufFx(() -> {
            var s = oeffne();
            pruefe(s, "", "15", "", "Bitte einen Titel eingeben.");
            pruefe(s, "X", "", "", "Bitte in „Seite von“ eine positive ganze Zahl eingeben.");
            pruefe(s, "X", "19", "21", "Die Seiten müssen innerhalb der Inhaltseinheit liegen (12 bis 20).");
            pruefe(s, "X", "16", "15", "Seite bis darf nicht kleiner als Seite von sein.");
            pruefe(s, "X", "13", "16", "Der Seitenbereich überschneidet sich mit Abschnitt 3.1 (Seiten 12-14).");
            typ(s).setValue(null);
            pruefe(s, "X", "14", "16", "Bitte einen Typ auswählen.");
            assertEquals(1, dienst.bestand.size());
            assertEquals("X", feld(s, 1).getText(), "Eingaben bleiben erhalten");
        });
    }

    private void pruefe(Stage s, String titel, String von, String bis, String meldung) {
        fuelle(s, titel, von, bis);
        assertEquals(meldung, mitAntwort("Eingabe prüfen", "OK", () -> taste(s, "Speichern").fire()));
    }

    @Test
    void berechtigungenSperrenNurDieBetroffenenAktionen() throws Throwable {
        dienst.vorhanden("Eins", 12, null);
        dienst.vorhanden("Zwei", 13, null);
        aufFx(() -> {
            var s = oeffne();
            tabelle(s).getSelectionModel().select(0);
            assertTrue(taste(s, "Löschen").isDisabled(), "R3 im Regelbetrieb gesperrt");
            assertFalse(taste(s, "Speichern").isDisabled());
            s.hide();

            dienst.erlaubt = EnumSet.noneOf(Schreibeinstieg.class);
            var lesend = oeffne();
            tabelle(lesend).getSelectionModel().select(0);
            for (String t : List.of("Speichern", "Löschen", "Nach oben", "Nach unten")) {
                assertTrue(taste(lesend, t).isDisabled(), t);
            }
            assertEquals("Eins", feld(lesend, 1).getText(), "Lesen bleibt möglich");
            lesend.hide();

            dienst.erlaubt = EnumSet.of(INHALT_AENDERN, INHALT_LOESCHEN);
            var pflege = oeffne();
            assertTrue(taste(pflege, "Speichern").isDisabled(), "Anlegen nicht erlaubt");
            tabelle(pflege).getSelectionModel().select(0);
            assertFalse(taste(pflege, "Speichern").isDisabled());
            mitAntwort("Abschnitt löschen", "Abbrechen", () -> taste(pflege, "Löschen").fire());
            assertEquals(2, dienst.bestand.size());
            assertEquals("Abschnitt 3.1 „Eins“ wirklich löschen?",
                    mitAntwort("Abschnitt löschen", "Löschen", () -> taste(pflege, "Löschen").fire()));
            assertEquals(List.of("3.2 Zwei 13"), zeilen(pflege), "übrige Nummern bleiben");
        });
    }

    @Test
    void lesefehlerSperrtFormularUndErneutesLadenSchuetztEntwurf() throws Throwable {
        dienst.lesefehler = new IllegalStateException("Testlesefehler");
        aufFx(() -> {
            var s = oeffne();
            var titel = feld(s, 1);
            var eingaben = List.<Node>of(titel, typ(s), feld(s, 2), feld(s, 3), beschreibung(s));
            eingaben.forEach(f -> assertTrue(f.isDisabled()));

            // Ein vorhandener Entwurf lässt sich auch bei gesperrtem Feld programmatisch simulieren.
            titel.setText("Ungespeicherter Entwurf");
            dienst.lesefehler = null;
            Runnable erneut = () -> taste(s, "Erneut laden").fire();
            mitAntwort("Datensatz wechseln", "Abbrechen", erneut);
            assertEquals("Ungespeicherter Entwurf", titel.getText());
            eingaben.forEach(f -> assertTrue(f.isDisabled()));

            mitAntwort("Datensatz wechseln", "Änderungen verwerfen", erneut);
            eingaben.forEach(f -> assertFalse(f.isDisabled()));
            assertTrue(titel.getText().isEmpty());
            assertFalse(taste(s, "Neu").isDisabled());
            assertFalse(taste(s, "Speichern").isDisabled());
            fuelle(s, "Wieder bereit", "13", "");
            taste(s, "Speichern").fire();
            assertEquals(List.of("3.1 Wieder bereit 13"), zeilen(s));
        });
    }

    @Test
    void schreibfehlerBehaeltEingabenLesefehlerSperrtBisZumErneutenLaden() throws Throwable {
        dienst.vorhanden("Eins", 12, null);
        aufFx(() -> {
            var s = oeffne();
            fuelle(s, "Zwei", "13", "");
            dienst.schreibfehler = new IllegalStateException("Verbindung unterbrochen");
            assertTrue(mitAntwort("Abschnitt speichern", "OK", () -> taste(s, "Speichern").fire())
                    .contains("Verbindung unterbrochen"));
            assertEquals("Zwei", feld(s, 1).getText());
            assertTrue(aenderungen.isEmpty(), "nicht Gespeichertes wird nicht gemeldet");
            dienst.schreibfehler = null;
            dienst.lesefehler = new IllegalStateException("Testlesefehler");
            taste(s, "Speichern").fire();
            s.getScene().getRoot().applyCss();
            s.getScene().getRoot().layout();
            assertEquals(2, dienst.bestand.size());
            assertTrue(zeilen(s).isEmpty(), "keine veralteten Zeilen");
            assertTrue(texte(s).stream().anyMatch(t -> t.startsWith("Die Abschnitte konnten nicht geladen werden.")));
            assertTrue(taste(s, "Speichern").isDisabled());
            assertTrue(taste(s, "Neu").isDisabled());
            dienst.lesefehler = null;
            taste(s, "Erneut laden").fire();
            assertEquals(List.of("3.1 Eins 12", "3.2 Zwei 13"), zeilen(s));
            assertFalse(taste(s, "Speichern").isDisabled());
        });
    }

    @Test
    void gleichzeitigeFensterBeeinflussenEinanderNicht() throws Throwable {
        dienst.vorhanden("Eins", 12, null);
        aufFx(() -> {
            var a = oeffne();
            var b = oeffne();
            fuelle(a, "Entwurf A", "13", "");
            tabelle(b).getSelectionModel().select(0);
            assertEquals("Entwurf A", feld(a, 1).getText());
            assertNull(tabelle(a).getSelectionModel().getSelectedItem());
            assertEquals("Eins", feld(b, 1).getText());

            var i1 = inhaltseinheiten("I-A");
            var i2 = inhaltseinheiten("I-B");
            feld(i1, 1).setText("Entwurf I-A");
            tabelle(i2).getSelectionModel().select(0);
            assertEquals("Entwurf I-A", feld(i1, 1).getText(), "früher teilten sich die Fenster statische Felder");
            assertEquals("I-B", feld(i2, 1).getText());
            assertEquals("Entwurf A", feld(a, 1).getText());
        });
        for (var klasse : List.of(InhaltseinheitenWindow.class, AbschnitteWindow.class)) {
            for (var f : klasse.getDeclaredFields()) {
                int m = f.getModifiers();
                assertFalse(java.lang.reflect.Modifier.isStatic(m) && !java.lang.reflect.Modifier.isFinal(m)
                        || java.lang.reflect.Modifier.isStatic(m) && Node.class.isAssignableFrom(f.getType()), f.toString());
            }
        }
    }

    private Stage inhaltseinheiten(String titel) {
        var stage = new InhaltseinheitenWindow().baue(hefteintrag(), dienst.typen(),
                () -> List.of(eintrag(3, "3", titel, TABELLE, 12, 20, "", null)), null, null, seiten::add);
        zeige(stage);
        return stage;
    }

    @Test
    void inhaltseinheitenBietenAbschnitteNurFuerGespeicherteAuswahl() throws Throwable {
        aufFx(() -> {
            var s = inhaltseinheiten("Beförderung der Briefpost");
            assertTrue(taste(s, "Abschnitte bearbeiten").isDisabled());
            tabelle(s).getSelectionModel().select(0);
            assertFalse(taste(s, "Abschnitte bearbeiten").isDisabled());
            assertEquals(List.of(12), seiten);
            assertEquals("Tabelle", typ(s).getValue().getBezeichnung());
            taste(s, "Neu").fire();
            assertTrue(taste(s, "Abschnitte bearbeiten").isDisabled());
            assertEquals("4", feld(s, 0).getText());
        });
    }

    @Test
    void inhaltseinheitenFragenBeimWechselGenauEinmalUndBehaltenDenEntwurf() throws Throwable {
        var fenster = new Stage[1];
        aufFx(() -> {
            fenster[0] = new InhaltseinheitenWindow().baue(hefteintrag(), dienst.typen(),
                    () -> List.of(eintrag(3, "1", "A", TABELLE, 12, 13, "", null),
                            eintrag(4, "2", "B", TABELLE, 14, 15, "", null)), null, null, null);
            zeige(fenster[0]);
            tabelle(fenster[0]).getSelectionModel().select(0);
            feld(fenster[0], 1).setText("Entwurf");
            mitAntwort("Datensatz wechseln", "Abbrechen", () -> tabelle(fenster[0]).getSelectionModel().select(1));
        });
        aufFx(() -> {
            assertEquals("A", tabelle(fenster[0]).getSelectionModel().getSelectedItem().getTitel());
            assertEquals("Entwurf", feld(fenster[0], 1).getText());
        });
    }

    /** Bildnachweis: nur mit -Dordinata.040.nachweis=&lt;Ordner&gt;. */
    @Test
    void bildnachweis() throws Throwable {
        String ablage = System.getProperty("ordinata.040.nachweis");
        org.junit.jupiter.api.Assumptions.assumeTrue(ablage != null);
        dienst.vorhanden("Allgemeine Bestimmungen", 12, 14);
        dienst.vorhanden("Aufgabe und Annahme der Sendungen", 14, 17);
        dienst.vorhanden("Tarif für Briefe im inneren Verkehr", 18, null);
        dienst.vorhanden("Tarif für Drucksachen", 18, null);
        var fenster = new Stage[3];
        aufFx(() -> {
            fenster[0] = oeffne();
            tabelle(fenster[0]).getSelectionModel().select(1);
            beschreibung(fenster[0]).setText("Regelt Annahmezeiten und Einlieferungsschein.");
            fenster[1] = oeffne();
            fenster[2] = inhaltseinheiten("Beförderung der Briefpost");
            tabelle(fenster[2]).getSelectionModel().select(0);
        });
        Thread.sleep(600);
        aufFx(() -> {
            bild(fenster[0], ablage, "01_Abschnitte_bearbeiten");
            bild(fenster[1], ablage, "02_Abschnitt_neu_Typ_vorbelegt");
            bild(fenster[2], ablage, "03_Inhaltseinheiten_mit_Zugang");
        });
    }

    private static void bild(Stage s, String ablage, String name) {
        try {
            javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(
                    s.getScene().getRoot().snapshot(null, null), null), "png",
                    java.nio.file.Path.of(ablage, name + ".png").toFile());
        } catch (java.io.IOException fehler) {
            throw new AssertionError(fehler);
        }
    }

    // ---------------------------------------------------------------- Hilfen

    private static <T extends Node> List<T> alle(Stage s, Class<T> art, String stil) {
        return s.getScene().getRoot().lookupAll(stil).stream().filter(art::isInstance).map(art::cast).toList();
    }

    @SuppressWarnings("unchecked")
    private static TableView<InhaltTabellenEintrag> tabelle(Stage s) {
        return (TableView<InhaltTabellenEintrag>) alle(s, TableView.class, ".table-view").getFirst();
    }

    /** Textfelder in Formularreihenfolge: 0 Nummer, 1 Titel, 2 Seite von, 3 Seite bis. */
    private static TextField feld(Stage s, int index) {
        return alle(s, TextField.class, ".text-field").stream()
                .sorted(java.util.Comparator.comparingDouble(f -> f.getBoundsInParent().getMinY())).toList().get(index);
    }

    private static TextArea beschreibung(Stage s) {
        return alle(s, TextArea.class, ".text-area").getFirst();
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<Inhaltstyp> typ(Stage s) {
        return (ComboBox<Inhaltstyp>) alle(s, ComboBox.class, ".combo-box").getFirst();
    }

    private static Button taste(Stage s, String text) {
        return alle(s, Button.class, ".button").stream()
                .filter(b -> text.equals(b.getText()) || text.equals(b.getAccessibleText())).findFirst().orElseThrow();
    }

    private static List<String> texte(Stage s) {
        return alle(s, Label.class, ".label").stream().map(Label::getText).toList();
    }

    private static List<String> zeilen(Stage s) {
        var t = tabelle(s);
        return t.getItems().stream().map(a -> t.getColumns().get(0).getCellData(a) + " " + t.getColumns().get(1).getCellData(a)
                + " " + t.getColumns().get(2).getCellData(a)).toList();
    }

    private static void fuelle(Stage s, String titel, String von, String bis) {
        feld(s, 1).setText(titel);
        feld(s, 2).setText(von);
        feld(s, 3).setText(bis);
    }

    /** Beantwortet den modalen Dialog, den die Aktion öffnet, und liefert seinen Text. */
    private static String mitAntwort(String dialogtitel, String antwort, Runnable aktion) {
        List<String> gelesen = Collections.synchronizedList(new ArrayList<>());
        Platform.runLater(() -> {
            var dialog = Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                    .filter(w -> w.isShowing() && w.getScene().getRoot() instanceof DialogPane).findFirst().orElse(null);
            if (dialog == null) return;
            var pane = (DialogPane) dialog.getScene().getRoot();
            gelesen.add(dialog.getTitle());
            gelesen.add(pane.getContent() instanceof Label l ? l.getText() : pane.getContentText());
            var knopf = pane.getButtonTypes().stream().map(t -> (Button) pane.lookupButton(t))
                    .filter(b -> antwort.equals(b.getText())).findFirst().orElse(null);
            if (knopf == null) dialog.close();
            else {
                gelesen.add(antwort);
                knopf.fire();
            }
        });
        aktion.run();
        assertEquals(3, gelesen.size(), "Dialog mit Antwort „" + antwort + "“ erwartet: " + gelesen);
        assertEquals(dialogtitel, gelesen.getFirst());
        return gelesen.get(1);
    }

    private static void aufFx(Runnable pruefung) throws Throwable {
        FutureTask<Void> auftrag = new FutureTask<>(pruefung, null);
        Platform.runLater(auftrag);
        try {
            auftrag.get(20, TimeUnit.SECONDS);
        } catch (ExecutionException fehler) {
            throw fehler.getCause();
        }
    }
}
