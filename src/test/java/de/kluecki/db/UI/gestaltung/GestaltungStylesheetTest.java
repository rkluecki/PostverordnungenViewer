package de.kluecki.db.UI.gestaltung;

import javafx.css.CssParser;
import javafx.css.Rule;
import javafx.css.Selector;
import javafx.css.Stylesheet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-R03: Das zentrale Stylesheet ist vorhanden, fehlerfrei parsbar, enthaelt die Token des
 * Designhandbuchs und alle Klassen, die der Java-Code vergibt. Ohne JavaFX-Toolkit.
 */
class GestaltungStylesheetTest {

    private static String css;
    private static Set<String> selektorKlassen;

    @BeforeAll
    static void laden() throws IOException {
        URL url = Gestaltung.class.getResource(Gestaltung.STYLESHEET);
        assertNotNull(url, "Stylesheet fehlt im Klassenpfad: " + Gestaltung.STYLESHEET);
        try (InputStream in = url.openStream()) {
            css = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        CssParser.errorsProperty().clear();
        Stylesheet stylesheet = new CssParser().parse(url);
        assertTrue(CssParser.errorsProperty().isEmpty(),
                "Parserfehler im Stylesheet: " + CssParser.errorsProperty());

        selektorKlassen = new HashSet<>();
        Pattern klasse = Pattern.compile("\\.([a-zA-Z][\\w-]*)");
        for (Rule rule : stylesheet.getRules()) {
            for (Selector selector : rule.getSelectors()) {
                Matcher m = klasse.matcher(selector.toString());
                while (m.find()) {
                    selektorKlassen.add(m.group(1));
                }
            }
        }
    }

    @Test
    void stylesheetUrlIstAufloesbar() {
        assertTrue(Gestaltung.stylesheetUrl().endsWith("css/ordinata.css"));
    }

    @Test
    void farbtokenDesDesignhandbuchsSindDefiniert() {
        for (String token : List.of(
                "-ord-dunkelgruen: #104B34", "-ord-archivgruen: #205C42", "-ord-auswahlgruen: #D4E5C8",
                "-ord-creme: #F6F2E7", "-ord-elfenbein: #FFFDF7", "-ord-dokumentgrau: #D0D0C8",
                "-ord-text: #24352D", "-ord-rahmen: #C5C6B9", "-ord-markierung: #F4DD76",
                "-ord-erfolg: #287D42", "-ord-warnung: #B8790B", "-ord-fehler: #B32626",
                "-ord-info: #286F91", "-ord-auswahl-inaktiv: #E4EDDD", "-ord-zeile-alt: #FAF7EE",
                "-ord-text-gedaempft: #5E6B63", "-ord-warnung-text: #8A5A00")) {
            assertTrue(css.contains(token), "Token fehlt: " + token);
        }
    }

    @Test
    void modenaWirdNichtErsetztSondernUeberFarbvariablenAngepasst() {
        assertTrue(!css.contains("@import"), "Kein Modena-Import (Modulpfad-Kapselung, ORD-R03)");
        assertTrue(css.contains("-fx-selection-bar: -ord-auswahlgruen"));
        assertTrue(css.contains("-fx-focus-color: -ord-archivgruen"));
    }

    @Test
    void alleImCodeVergebenenKlassenHabenEineRegel() throws Exception {
        Set<String> vergeben = new HashSet<>();
        for (var feld : Stilklassen.class.getFields()) {
            if (feld.getType() == String.class) {
                vergeben.add((String) feld.get(null));
            }
        }
        for (Symbole.Symbol s : Symbole.Symbol.values()) {
            vergeben.add(s.stilklasse());
        }
        for (Meldungsstil.Art a : Meldungsstil.Art.values()) {
            vergeben.add(a.stilklasse());
        }
        vergeben.addAll(List.of("ord-symbol", "ord-symbol-gross", "ord-meldung", "ord-bereich",
                "ord-bereich-kopf", "ord-bereich-kopf-rechts", "ord-bereich-titel", "ord-bereich-anzahl", "ord-bereich-inhalt",
                "ord-listenzustand", "ord-listenzustand-fehler"));

        for (String datei : List.of("PostverordnungenApp", "Dokumentansichten", "Quellenexplorer")) {
            String quelltext = Files.readString(Path.of("src/main/java/de/kluecki/db", datei + ".java"));
            Matcher m = Pattern.compile("\"(ord-[a-z0-9-]+)\"").matcher(quelltext);
            while (m.find()) {
                vergeben.add(m.group(1));
            }
        }

        for (String k : vergeben) {
            assertTrue(selektorKlassen.contains(k), "Keine CSS-Regel fuer Klasse: " + k);
        }
    }

    @Test
    void hauptklasseSetztNurNochDenSicherheitsrelevantenModusstilInline() throws IOException {
        String haupt = Files.readString(Path.of("src/main/java/de/kluecki/db/PostverordnungenApp.java"));
        Matcher m = Pattern.compile("\\.setStyle\\(([^;]*)\\);").matcher(haupt);
        int anzahl = 0;
        while (m.find()) {
            anzahl++;
            assertEquals("ModusHinweis.stil(modus)", m.group(1).trim(),
                    "Neuer Inline-Stil in der Hauptklasse: " + m.group());
        }
        assertEquals(1, anzahl);
    }
}
