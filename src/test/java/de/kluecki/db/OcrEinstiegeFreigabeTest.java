package de.kluecki.db;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-DATA-01b.11: Alle Einstiege fuer OCR-Import, OCR-Download und OCR-Pruefung unterliegen der gemeinsamen
 * Freigabepruefung ({@code ocrEinstiegFreigegeben}, gebunden an die GrundmappingSteuerung). Struktureller Nachweis
 * ueber den Quelltext: vollstaendige Erfassung der Aufrufstellen und Pruefung vor der jeweiligen Aktion.
 */
class OcrEinstiegeFreigabeTest {

    private static final Path MAIN = Path.of("src/main/java");
    private static final String APP = "de/kluecki/db/PostverordnungenApp.java";
    private static final String DOWNLOAD_DIALOG = "de/kluecki/ocr/OcrDownloadDialog.java";
    private static final String PRUEF_DIALOG = "de/kluecki/ocr/OcrPruefungDialog.java";

    private static String lies(String datei) throws IOException {
        return Files.readString(MAIN.resolve(datei), StandardCharsets.UTF_8);
    }

    /** Fundstellen eines Musters je Datei in src/main/java. */
    private static Map<String, Integer> fundstellen(String regex) throws IOException {
        Pattern p = Pattern.compile(regex);
        Map<String, Integer> m = new TreeMap<>();
        try (var dateien = Files.walk(MAIN)) {
            for (Path d : dateien.filter(x -> x.toString().endsWith(".java")).toList()) {
                Matcher mm = p.matcher(Files.readString(d, StandardCharsets.UTF_8));
                int n = 0;
                while (mm.find()) {
                    n++;
                }
                if (n > 0) {
                    m.put(MAIN.relativize(d).toString().replace('\\', '/'), n);
                }
            }
        }
        return m;
    }

    /** Text ab {@code anfang} bis zum ersten Vorkommen von {@code aktion}. */
    private static String bis(String text, String anfang, String aktion) {
        int a = text.indexOf(anfang);
        assertTrue(a >= 0, "nicht gefunden: " + anfang);
        int z = text.indexOf(aktion, a);
        assertTrue(z > a, "Aktion " + aktion + " nach " + anfang + " nicht gefunden");
        return text.substring(a, z);
    }

    @Test
    void ocrAktionenWerdenNurAusDenErfasstenEinstiegenAufgerufen() throws IOException {
        // vollstaendige Inventur der Aufrufstellen (neue Einstiege muessen hier und in der Pruefung erscheinen)
        assertEquals(Map.of(APP, 1), fundstellen("OcrDownloadDialog\\.show\\("), "OCR-Download/-Import-Dialog");
        assertEquals(Map.of(APP, 1), fundstellen("OcrPruefungDialog\\.show\\("), "OCR-Pruefung");
        assertEquals(Map.of(APP, 1), fundstellen("\\.importiereTxt\\("), "TXT-Import");
        assertEquals(Map.of(APP, 1), fundstellen("\\.ersetzeOriginalOcr\\("), "Originalersetzung");
        assertEquals(Map.of(DOWNLOAD_DIALOG, 1), fundstellen("new OcrDownloadService\\("), "Download-Dienst");
        assertEquals(Map.of(PRUEF_DIALOG, 1), fundstellen("new OcrPruefungRepository\\("), "Pruefabfrage");
        assertEquals(Map.of(PRUEF_DIALOG, 1), fundstellen("OcrPruefentscheidungDialog\\.showAndWait\\("), "Pruefentscheidung");
        // die Dialog-Oeffner werden nur ueber die Menueeintraege aufgerufen (Pruefung steckt in den Methoden selbst)
        assertEquals(Map.of(APP, 2), fundstellen("oeffneOcrDownloadDialog\\(\\)"), "Definition + Menue OCR-Import");
        assertEquals(Map.of(APP, 2), fundstellen("oeffneOcrPruefungDialog\\(\\)"), "Definition + Menue OCR-Pruefung");
        // ORD-DATA-01b.13: Freigabe nach Unterbrechungen, je Ablauf genau eine Stelle
        assertEquals(Map.of(APP, 1, DOWNLOAD_DIALOG, 1, PRUEF_DIALOG, 1),
                fundstellen("OcrFreigabeAblauf\\.(<\\w+>)?freigegebenNach\\("), "Freigabe nach Unterbrechung");
        assertEquals(Map.of(APP, 2), fundstellen("bereiteOcrTxtImportVor\\("), "Definition + Aufruf TXT-Vorbereitung");
        // ORD-DATA-01b.14: OCR-Hintergrundimport nur ueber die gemeinsame Auftragsfreigabe
        assertEquals(Map.of(APP, 2), fundstellen("\\.?starteOcrImport\\("), "Definition + Uebergabe an den Dialog");
        assertEquals(Map.of(DOWNLOAD_DIALOG, 1), fundstellen("auftragsStart\\.test\\("), "Start im Download-Dialog");
        assertEquals(Map.of(), fundstellen("Schreibvorgang\\.starteHintergrund\\("), "kein Start an der Freigabe vorbei");
    }

    private static final List<String> UNTERBRECHUNGEN =
            List.of("showAndWait(", "showOpenDialog(", "showDialog(", "showAlert(", "new Alert(");

    private static void ohneUnterbrechung(String abschnitt, String name) {
        for (String u : UNTERBRECHUNGEN) {
            assertTrue(!abschnitt.contains(u), name + ": keine Unterbrechung (" + u + ") zwischen Freigabe und Aktion");
        }
    }

    @Test
    void freigabeErfolgtNachAllenUnterbrechungenUnmittelbarVorDerAktion() throws IOException {
        String app = lies(APP);
        String txtGate = "() -> ocrEinstiegFreigegeben(\"OCR importieren\")";
        ohneUnterbrechung(bis(app, txtGate, ".ersetzeOriginalOcr("), "Originalersetzung");
        ohneUnterbrechung(bis(app, txtGate, ".importiereTxt("), "TXT-Import");
        String vorbereitung = bis(app, "private Optional<OcrTxtImport> bereiteOcrTxtImportVor(",
                "private void oeffneOcrDownloadDialog()");
        assertTrue(vorbereitung.contains("fileChooser.showOpenDialog(") && vorbereitung.contains("bestaetigung.showAndWait()"),
                "Dateiauswahl und Ersetzungsrueckfrage liegen in der Vorbereitung");
        assertTrue(!vorbereitung.contains(".ersetzeOriginalOcr(") && !vorbereitung.contains(".importiereTxt("),
                "Vorbereitung schreibt nicht");

        String dl = lies(DOWNLOAD_DIALOG);
        assertTrue(bis(dl, "freigegebenNach(() -> {", "}, freigabe).isEmpty()) {").contains("warnung.showAndWait()"),
                "Jahreswarnung liegt in der Vorbereitung");
        ohneUnterbrechung(bis(dl, "}, freigabe).isEmpty()) {", "auftragsStart.test("), "Downloadstart");

        String pr = lies(PRUEF_DIALOG);
        assertTrue(bis(pr, "freigegebenNach(() ->", "), freigabe);").contains("OcrPruefentscheidungDialog.showAndWait("),
                "Entscheidungsdialog liegt in der Vorbereitung");
        ohneUnterbrechung(bis(pr, "), freigabe);", "speichernOderAktualisieren("), "Pruefentscheidung");
        // Pruefung laden: Freigabe direkt vor der Abfrage, ohne Unterbrechung
        ohneUnterbrechung(bis(pr, "Runnable pruefungLaden = () -> {", "new OcrPruefungRepository("), "Pruefung laden");
    }

    @Test
    void jederEinstiegPrueftDieGemeinsameFreigabeVorDerAktion() throws IOException {
        String app = lies(APP);
        String gate = "ocrEinstiegFreigegeben(";
        // Menue OCR-Import / OCR-Pruefung
        assertTrue(bis(app, "private void oeffneOcrDownloadDialog() {", "OcrDownloadDialog.show(").contains(gate));
        assertTrue(bis(app, "private void oeffneOcrPruefungDialog() {", "OcrPruefungDialog.show(").contains(gate));
        // Schaltflaeche "OCR importieren..." (TXT-Import und Originalersetzung im selben Handler)
        String btn = bis(app, "btnOcrImportieren.setOnAction(", "OcrFreigabeAblauf.freigegebenNach(");
        assertTrue(btn.contains(gate), "btnOcrImportieren prueft die Freigabe vor der Dateiauswahl");
        assertTrue(bis(app, "btnOcrImportieren.setOnAction(", ".ersetzeOriginalOcr(").contains(gate));
        assertTrue(bis(app, "btnOcrImportieren.setOnAction(", ".importiereTxt(").contains(gate));
        // Aktionen in den Dialogen erhalten die gemeinsame Pruefung
        assertTrue(bis(app, "OcrDownloadDialog.show(", ");").contains("() -> ocrEinstiegFreigegeben("));
        assertTrue(bis(app, "OcrPruefungDialog.show(", ");").contains("() -> ocrEinstiegFreigegeben("));
        String dl = lies(DOWNLOAD_DIALOG);
        assertTrue(bis(dl, "btnStart.setOnAction(", "new OcrDownloadService(").contains("freigabe.getAsBoolean()"),
                "Start im Download-Dialog");
        String pr = lies(PRUEF_DIALOG);
        assertTrue(bis(pr, "Runnable pruefungLaden = () -> {", "new OcrPruefungRepository(").contains("freigabe.getAsBoolean()"),
                "Pruefung laden (Oeffnen, Pruefen, Ansicht)");
        assertTrue(bis(pr, "btnEntscheidung.setOnAction(", "OcrPruefentscheidungDialog.showAndWait(")
                .contains("freigabe.getAsBoolean()"), "Pruefentscheidung");
        // Pruefen und Ansicht laufen nur ueber pruefungLaden
        for (String steuerelement : List.of("btnPruefen", "cmbAnsicht")) {
            assertTrue(Pattern.compile(steuerelement + "\\.setOnAction\\(e ->\\s+pruefungLaden\\.run\\(\\)\\s*\\);")
                    .matcher(pr).find(), steuerelement + " laeuft ueber pruefungLaden");
        }
    }

    @Test
    void freigabeBeruhtAufGenauEinerGemeinsamenPruefung() throws IOException {
        String app = lies(APP);
        // die Sperrbedingung steht nur in der gemeinsamen Pruefung (keine abweichenden Einzelkopien)
        List<Integer> stellen = new ArrayList<>();
        for (int i = app.indexOf("grundmappingSteuerung.laeuft()"); i >= 0; i = app.indexOf("grundmappingSteuerung.laeuft()", i + 1)) {
            stellen.add(i);
        }
        assertEquals(1, stellen.size(), "Sperrbedingung genau einmal");
        assertTrue(bis(app, "private boolean ocrEinstiegFreigegeben(String titel) {", "return true;")
                .contains("if (grundmappingSteuerung.laeuft()) {"));
        assertEquals(Map.of(APP, 7), fundstellen("ocrEinstiegFreigegeben\\("),
                "Definition, 2 Menue-Oeffner, 2 Dialog-Uebergaben, btnOcrImportieren (Einstieg + vor dem Schreiben)");
    }
}
