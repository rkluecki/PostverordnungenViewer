package de.kluecki.db.print;

import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Meldungsdialoge;
import de.kluecki.db.UI.gestaltung.Symbole;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;
import java.util.Optional;
import javafx.print.PrinterJob;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.stage.FileChooser;

import java.awt.*;
import java.io.File;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import javafx.embed.swing.SwingFXUtils;

import java.awt.image.BufferedImage;
import java.io.IOException;
import javafx.scene.control.Alert;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Label;
import javafx.application.Platform;

public class PrintPdfService {

    private static final long PDF_CACHE_BYTES = 16L * 1024 * 1024;

    private final Window owner;
    private final PageImageProvider pageImageProvider;
    /** ORD-REST-02: Seitendateien des angezeigten Bandes (zentrale Bildordnerauflösung) für den Bereichsdruck. */
    private final java.util.List<java.nio.file.Path> seitenDateien;

    public PrintPdfService(String rootPath, PageImageProvider pageImageProvider) {
        this(rootPath, pageImageProvider, null);
    }

    public PrintPdfService(String rootPath, PageImageProvider pageImageProvider,
                           java.util.List<java.nio.file.Path> seitenDateien) {
        this(rootPath, pageImageProvider, seitenDateien, null);
    }

    public PrintPdfService(String rootPath, PageImageProvider pageImageProvider,
                           java.util.List<java.nio.file.Path> seitenDateien, Window owner) {
        this.owner = owner;
        this.pageImageProvider = pageImageProvider;
        this.seitenDateien = seitenDateien == null ? null : java.util.List.copyOf(seitenDateien);
    }

    public PrintPdfService(Window owner) {
        this(null, (gebiet, band, seite) -> null, null, owner);
    }

    /** Druckt das bereits angezeigte Einzelbild (Dokumentbetrachter). */
    public void printSinglePage(Image image, boolean sparmodus) {
        starteDruck("Seite", 1,
                () -> image == null || image.isError() || image.getWidth() <= 0
                        ? java.util.List.of("Das Seitenbild ist nicht geladen oder nicht lesbar.")
                        : java.util.List.of(),
                i -> image, sparmodus);
    }

    public void exportSinglePageToPdf(Image image, String titel) {
        if (exportBereitsAktiv()) {
            return;
        }
        var qualitaet = waehleExportqualitaet();
        if (qualitaet.isEmpty()) {
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Seite als PDF speichern");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("PDF-Dateien", "*.pdf")
        );
        fileChooser.setInitialFileName(createSafeFileName(titel) + ".pdf");

        setzeExportStartordner(fileChooser);
        File file = fileChooser.showSaveDialog(owner);

        if (file == null || !istErlaubtesExportziel(file)) {
            return;
        }

        // ORD-SEC-01c: PDF-Erstellung im Hintergrund mit Fortschritt (keine Blockade der Oberflaeche)
        starteExport(file, 1, qualitaet.orElseThrow(), i -> image);
    }

    // ------------------------------------------------------------------------------------------
    // ORD-SEC-01c: PDF-Erstellung im Hintergrund
    // ------------------------------------------------------------------------------------------

    public static Optional<Boolean> waehleDruckmodus(Window owner, String frage) {
        var dialog = Meldungsdialoge.alert(Alert.AlertType.CONFIRMATION);
        dialog.initOwner(owner);
        dialog.setTitle("Druckmodus wählen");
        de.kluecki.db.UI.HilfeKontext.setze(dialog, de.kluecki.db.UI.Hilfeziel.H13_1); // ORD-R10.4.5b
        dialog.setHeaderText(frage);
        var original = new ButtonType("Original (Farbe)");
        var sparmodus = new ButtonType("Sparmodus");
        var abbrechen = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);
        var pane = dialog.getDialogPane();
        pane.getButtonTypes().setAll(original, sparmodus, abbrechen);
        Dialogbausteine.aktion((Button) pane.lookupButton(original), Symbole.Linie.PRINTER, false);
        Dialogbausteine.aktion((Button) pane.lookupButton(sparmodus), Symbole.Linie.PRINTER, false);
        Dialogbausteine.aktion((Button) pane.lookupButton(abbrechen), Symbole.Linie.X, false);
        return dialog.showAndWait().filter(auswahl -> auswahl != abbrechen)
                .map(auswahl -> auswahl == sparmodus);
    }

    private Optional<PdfExportQualitaet> waehleExportqualitaet() {
        var dialog = new ChoiceDialog<>(PdfExportQualitaet.RECHERCHE, PdfExportQualitaet.values());
        dialog.setTitle("PDF-Export");
        de.kluecki.db.UI.HilfeKontext.setze(dialog, de.kluecki.db.UI.Hilfeziel.H13_2); // ORD-R10.4.5b
        dialog.setHeaderText("Exportqualität wählen");
        dialog.initOwner(owner);
        dialog.setContentText("Qualität:");
        Meldungsdialoge.kopfsymbol(dialog, Symbole.Linie.FILE_TEXT);
        var pane = dialog.getDialogPane();
        var speichern = (Button) pane.lookupButton(ButtonType.OK);
        speichern.setText("Weiter");
        Dialogbausteine.aktion(speichern, Symbole.Linie.FILE_TEXT, true);
        var abbrechen = (Button) pane.lookupButton(ButtonType.CANCEL);
        abbrechen.setText("Abbrechen");
        Dialogbausteine.aktion(abbrechen, Symbole.Linie.X, false);
        return dialog.showAndWait();
    }

    /** Es laeuft hoechstens ein PDF-Export gleichzeitig. */
    private static final java.util.concurrent.atomic.AtomicBoolean EXPORT_LAEUFT =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /** Fortschrittsrueckmeldung je fertiggestellter Position (1-basiert). */
    public interface Fortschritt {
        void melde(int erledigt, int gesamt);
    }

    /** Füllt das Dokument im Exportthread und meldet die Anzahl fehlender Seitenbilder. */
    @FunctionalInterface
    public interface PdfInhalt {
        int zeichne(PDDocument dokument, Fortschritt fortschritt,
                    java.util.function.BooleanSupplier abgebrochen) throws IOException;
    }

    public void exportiereStruktur(String name, PdfInhalt inhalt, java.util.function.BooleanSupplier aktuell) {
        if (exportBereitsAktiv()) return;
        var dialog = new FileChooser();
        dialog.setTitle("Quellenstruktur als PDF speichern");
        dialog.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF-Dateien", "*.pdf"));
        dialog.setInitialFileName(createSafeFileName(name) + ".pdf");
        setzeExportStartordner(dialog);
        File ziel = dialog.showSaveDialog(owner);
        if (ziel == null || !istErlaubtesExportziel(ziel)) return;
        starteExport(ziel, inhalt, true, aktuell);
    }

    /** Ergebnis eines vollstaendig geschriebenen PDFs. */
    record ExportErgebnis(int seiten, int fehlendeBilder) {
    }

    /** Zeigt einen Hinweis, wenn bereits ein Export laeuft. */
    private boolean exportBereitsAktiv() {
        if (!EXPORT_LAEUFT.get()) {
            return false;
        }
        zeigeMeldung(Alert.AlertType.INFORMATION, "PDF-Export läuft bereits",
                "Bitte warten, bis der laufende PDF-Export beendet ist.");
        return true;
    }

    /**
     * Erstellt das PDF in einem Hintergrund-Task mit Fortschrittsdialog. Der Zielpfad ist bereits durch
     * den Pfadschutz geprueft. Erfolg oder Fehler werden angezeigt; bei Fehler oder Abbruch bleibt keine
     * (unvollstaendige) Zieldatei zurueck.
     */
    void starteExport(File ziel, int anzahl, PdfExportQualitaet qualitaet,
                                     java.util.function.IntFunction<Image> seitenbild) {
        starteExport(ziel, bilder(anzahl, qualitaet, i -> {
            Image bild = seitenbild.apply(i);
            return bild == null ? null : SwingFXUtils.fromFXImage(bild, null);
        }), false, () -> true);
    }

    private void starteExport(File ziel, PdfInhalt inhalt, boolean struktur, java.util.function.BooleanSupplier aktuell) {
        if (!EXPORT_LAEUFT.compareAndSet(false, true)) {
            exportBereitsAktiv();
            return;
        }
        ExportAbbruch abbruch = new ExportAbbruch();
        javafx.concurrent.Task<ExportErgebnis> task = new javafx.concurrent.Task<>() {
            @Override
            protected ExportErgebnis call() throws Exception {
                updateMessage("Seiten werden vorbereitet …");
                return schreibePdfAtomar(ziel.toPath(), inhalt,
                        (erledigt, gesamt) -> {
                            updateProgress(erledigt, gesamt);
                            updateMessage(struktur ? "Quellenstruktur wird erstellt … " + Math.round(100.0 * erledigt / gesamt) + " %"
                                    : "Seite " + erledigt + " von " + gesamt);
                        },
                        () -> {
                            updateMessage("PDF wird gespeichert …");
                            updateProgress(-1, -1);
                        }, abbruch, () -> abbruch.istAngefordert() || !aktuell.getAsBoolean());
            }
        };

        Label text = new Label();
        text.textProperty().bind(task.messageProperty());
        javafx.scene.control.Button abbrechen = new Button("Abbrechen");
        Runnable abbrechenAnfordern = () -> {
            if (abbruch.fordereAn()) {
                abbrechen.setDisable(true);
                abbrechen.setText("Abbruch läuft …");
            }
        };
        abbrechen.setOnAction(e -> abbrechenAnfordern.run());
        var dialog = Ausgabefortschritt.fenster(owner, "PDF wird erstellt", "Ziel: " + ziel.getName(),
                text, task.progressProperty(), abbrechen);
                de.kluecki.db.UI.HilfeKontext.setze(dialog, de.kluecki.db.UI.Hilfeziel.H13_2); // ORD-R10.4.5b
        dialog.setOnCloseRequest(e -> {
            abbrechenAnfordern.run();
            e.consume();
        });

        // Die Exportfreigabe erfolgt NICHT hier, sondern erst im Hintergrund-Thread nach vollstaendiger
        // Beendigung einschliesslich Dateibereinigung (siehe fuehreAusUndGibFrei).
        Runnable ende = () -> {
            dialog.setOnCloseRequest(null);
            dialog.close();
        };
        task.setOnSucceeded(e -> {
            ende.run();
            ExportErgebnis r = task.getValue();
            boolean bilderFehlen = r.fehlendeBilder() > 0;
            zeigeMeldung(bilderFehlen ? Alert.AlertType.WARNING : Alert.AlertType.INFORMATION,
                    bilderFehlen ? "PDF mit fehlenden Seitenbildern gespeichert" : "PDF gespeichert",
                    ziel.getAbsolutePath() + "\nGespeicherte Seiten: " + r.seiten()
                            + (bilderFehlen ? "\nAusgelassene Seitenbilder: " + r.fehlendeBilder() : ""));
        });
        task.setOnFailed(e -> {
            ende.run();
            Throwable t = task.getException();
            if (t instanceof java.util.concurrent.CancellationException && t.getSuppressed().length == 0) {
                zeigeMeldung(Alert.AlertType.INFORMATION, "PDF-Export abgebrochen",
                        "Es wurde keine PDF-Datei gespeichert.");
                return;
            }
            zeigeMeldung(Alert.AlertType.ERROR, "PDF-Export fehlgeschlagen",
                    (t == null || t.getMessage() == null ? "Unbekannter Fehler" : t.getMessage())
                            + "\nEs wurde keine PDF-Datei gespeichert.");
        });

        Thread thread = new Thread(() -> fuehreAusUndGibFrei(task), "PDF-Export");
        thread.setDaemon(true);
        try {
            dialog.show();
            thread.start();
        } catch (RuntimeException e) {
            ende.run();
            EXPORT_LAEUFT.set(false);
            throw e;
        }
    }

    /**
     * Fuehrt die Exportarbeit aus und gibt den Export erst danach frei. {@code Task.run()} kehrt erst
     * zurueck, wenn {@code call()} einschliesslich Dateibereinigung beendet ist - auch nach einem
     * Abbruch und auch, wenn der Task schon vor dem Start abgebrochen wurde. Damit ueberschneiden sich
     * zwei Exporte zeitlich nicht.
     */
    static void fuehreAusUndGibFrei(Runnable arbeit) {
        try {
            arbeit.run();
        } finally {
            EXPORT_LAEUFT.set(false);
        }
    }

    /** Zustand der Exportsperre (Tests; ORD-SEC-02b: geordnetes Programmende). */
    public static boolean exportLaeuft() {
        return EXPORT_LAEUFT.get();
    }

    /** Fuer Tests: Exportsperre setzen wie beim Start eines Exports. */
    static boolean belegeExportFuerTest() {
        return EXPORT_LAEUFT.compareAndSet(false, true);
    }

    private void zeigeMeldung(Alert.AlertType typ, String kopf, String text) {
        Meldungsdialoge.zeige(owner, typ, "PDF-Export", kopf, text);
    }

    /**
     * Schreibt das PDF zuerst in eine temporaere Datei im Zielordner und ersetzt die Zieldatei erst nach
     * vollstaendigem Speichern. Fehler oder Abbruch entfernen die temporaere Datei; eine bestehende
     * Zieldatei bleibt dann unveraendert. Fehlende Seitenbilder werden ausgelassen und gezaehlt; ohne
     * ein einziges Seitenbild wird nichts geschrieben.
     */
    static ExportErgebnis schreibePdfAtomar(java.nio.file.Path ziel, int anzahl,
                                            java.util.function.IntFunction<BufferedImage> seitenbild,
                                            Fortschritt fortschritt,
                                            java.util.function.BooleanSupplier abgebrochen) throws IOException {
        return schreibePdfAtomar(ziel, anzahl, PdfExportQualitaet.ORIGINAL, seitenbild, fortschritt, abgebrochen);
    }

    static ExportErgebnis schreibePdfAtomar(java.nio.file.Path ziel, int anzahl, PdfExportQualitaet qualitaet,
                                            java.util.function.IntFunction<BufferedImage> seitenbild,
                                            Fortschritt fortschritt,
                                            java.util.function.BooleanSupplier abgebrochen) throws IOException {
        return schreibePdfAtomar(ziel, bilder(anzahl, qualitaet, seitenbild), fortschritt,
                () -> {}, new ExportAbbruch(), abgebrochen);
    }

    private static PdfInhalt bilder(int anzahl, PdfExportQualitaet qualitaet,
                                    java.util.function.IntFunction<BufferedImage> seitenbild) {
        return (document, fortschritt, abgebrochen) -> {
            int fehlend = 0;
            for (int i = 0; i < anzahl; i++) {
                pruefeAbbruch(abgebrochen);
                BufferedImage bild = seitenbild.apply(i);
                pruefeAbbruch(abgebrochen);
                if (bild == null) fehlend++;
                else fuegeSeiteHinzu(document, bild, qualitaet);
                fortschritt.melde(i + 1, anzahl);
            }
            if (document.getNumberOfPages() == 0) {
                throw new IOException("Keine Seitenbilder gefunden - es wurde kein PDF erstellt.");
            }
            return fehlend;
        };
    }

    private static ExportErgebnis schreibePdfAtomar(java.nio.file.Path ziel, PdfInhalt inhalt,
                                                    Fortschritt fortschritt, Runnable speicherungBeginnt,
                                                    ExportAbbruch abbruch,
                                                    java.util.function.BooleanSupplier abgebrochen) throws IOException {
        // Eindeutige Teildatei je Export: Die Bereinigung eines abgebrochenen Exports kann die Teildatei
        // eines unmittelbar danach gestarteten Exports mit gleichem Ziel nicht treffen.
        java.nio.file.Path temp = java.nio.file.Files.createTempFile(ziel.toAbsolutePath().getParent(),
                ziel.getFileName() + ".", ".teil");
        boolean fertig = false;
        try {
            int fehlend;
            int seiten;
            var cache = MemoryUsageSetting.setupMixed(PDF_CACHE_BYTES).setTempDir(temp.getParent().toFile());
            try (PDDocument document = new PDDocument(cache.streamCache)) {
                pruefeAbbruch(abgebrochen);
                fehlend = inhalt.zeichne(document, fortschritt, abgebrochen);
                seiten = document.getNumberOfPages();
                if (seiten == 0) throw new IOException("Keine PDF-Seiten erstellt.");
                pruefeAbbruch(abgebrochen);
                speicherungBeginnt.run();
                document.save(temp.toFile());
            }
            abbruch.veroeffentliche(temp, ziel, abgebrochen);
            fertig = true;
            return new ExportErgebnis(seiten, fehlend);
        } finally {
            if (!fertig) {
                java.nio.file.Files.deleteIfExists(temp);
            }
        }
    }

    private static void pruefeAbbruch(java.util.function.BooleanSupplier abgebrochen) {
        if (abgebrochen.getAsBoolean()) {
            throw new java.util.concurrent.CancellationException("abgebrochen");
        }
    }

    /** Abbruch und atomarer Zielwechsel haben einen gemeinsamen Entscheidungspunkt. */
    private static final class ExportAbbruch {
        private volatile boolean angefordert;
        private boolean veroeffentlicht;

        synchronized boolean fordereAn() {
            if (veroeffentlicht) {
                return false;
            }
            angefordert = true;
            return true;
        }

        boolean istAngefordert() {
            return angefordert;
        }

        synchronized void veroeffentliche(java.nio.file.Path temp, java.nio.file.Path ziel,
                                          java.util.function.BooleanSupplier abgebrochen) throws IOException {
            pruefeAbbruch(abgebrochen);
            java.nio.file.Files.move(temp, ziel, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            veroeffentlicht = true;
        }
    }

    private static void fuegeSeiteHinzu(PDDocument document, BufferedImage bild,
                                       PdfExportQualitaet qualitaet) throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        document.addPage(page);
        PDImageXObject pdImage = qualitaet.kodiere(document, bild);
        float pageWidth = page.getMediaBox().getWidth();
        float pageHeight = page.getMediaBox().getHeight();
        float scale = Math.min(pageWidth / bild.getWidth(), pageHeight / bild.getHeight());
        float drawWidth = bild.getWidth() * scale;
        float drawHeight = bild.getHeight() * scale;
        try (var contentStream = new org.apache.pdfbox.pdmodel.PDPageContentStream(document, page)) {
            contentStream.drawImage(pdImage, (pageWidth - drawWidth) / 2, (pageHeight - drawHeight) / 2,
                    drawWidth, drawHeight);
        }
    }

    /** ORD-SEC-01: Dateiauswahl im konfigurierten Exportordner beginnen. */
    private static void setzeExportStartordner(FileChooser fileChooser) {
        File export = de.kluecki.ordinata.security.SicherheitsKontext.aktuell()
                .pfadWaechter().exportWurzel().toFile();
        if (export.isDirectory()) {
            fileChooser.setInitialDirectory(export);
        }
    }

    /**
     * ORD-SEC-01: PDF-Ausgaben nur in den Exportordner, nie in Bild- oder OCR-Bestände
     * oder über Verknüpfungen nach außerhalb. Bei Verstoß Hinweis und Abbruch.
     */
    private boolean istErlaubtesExportziel(File datei) {
        try {
            de.kluecki.ordinata.security.SicherheitsKontext.aktuell()
                    .pfadWaechter().pruefeSchreibziel(datei.toPath());
            return true;
        } catch (de.kluecki.ordinata.security.SicherheitsAusnahme e) {
            Meldungsdialoge.zeige(owner, Alert.AlertType.WARNING, "PDF-Export",
                    "Speicherort nicht zulässig", e.getMessage());
            return false;
        }
    }

    /**
     * Vorschlag fuer den PDF-Dateinamen aus den vorhandenen Angaben (Gebiet, Band/Jahr, Seitenangabe,
     * Titel). Fehlende Angaben entfallen; doppelte werden nur einmal aufgenommen. Der Benutzer kann den
     * Namen im Speicherdialog aendern.
     */
    public static String vorschlagsname(String gebiet, String bandJahr, String seitenangabe, String titel) {
        java.util.List<String> teile = new java.util.ArrayList<>();
        for (String t : new String[]{gebiet, bandJahr, seitenangabe, titel}) {
            if (t != null && !t.isBlank() && !teile.contains(t.trim())) {
                teile.add(t.trim());
            }
        }
        return createSafeFileName(String.join(" - ", teile));
    }

    /**
     * Seitenangabe aus historischen (logischen) Seiten laut Seitenmapping, nie aus Bildpositionen.
     * Fehlt eine der beiden Angaben, entfaellt die Seitenangabe ganz (kein halber Bereich).
     */
    public static String seitenangabe(String logischVon, String logischBis) {
        if (logischVon == null || logischVon.isBlank() || logischBis == null || logischBis.isBlank()) {
            return null;
        }
        String von = logischVon.trim();
        String bis = logischBis.trim();
        return von.equals(bis) ? "S. " + von : "S. " + von + "-" + bis;
    }

    static String createSafeFileName(String text) {

        if (text == null || text.isBlank()) {
            return "dokument";
        }

        String safe = text.replaceAll("\\p{Cntrl}", " ");

        safe = safe.replace("/", "-");
        safe = safe.replace("\\", "-");
        safe = safe.replace(":", "-");
        safe = safe.replace("*", "");
        safe = safe.replace("?", "");
        safe = safe.replace("\"", "");
        safe = safe.replace("<", "");
        safe = safe.replace(">", "");
        safe = safe.replace("|", "-");

        safe = safe.replaceAll("\\s+", " ").trim();
        if (safe.length() > 150) {
            safe = safe.substring(0, 150).trim();
        }
        // Windows: keine Punkte oder Leerzeichen am Namensende
        safe = safe.replaceAll("[. ]+$", "");

        return safe.isEmpty() ? "dokument" : safe;
    }

    public void exportRangeToPdf(String gebiet, String bandJahr, int seiteVon, int seiteBis, String titel) {
        exportRangeToPdf(gebiet, bandJahr, seiteVon, seiteBis, titel, null);
    }

    /**
     * @param seiteVon     erste Bildposition (1-basiert) im Band
     * @param seiteBis     letzte Bildposition (1-basiert) im Band
     * @param seitenangabe historische Seitenangabe fuer den Dateinamen (siehe {@link #seitenangabe}); null = keine
     */
    public void exportRangeToPdf(String gebiet, String bandJahr, int seiteVon, int seiteBis, String titel,
                                 String seitenangabe) {
        if (exportBereitsAktiv()) {
            return;
        }
        if (gebiet == null || gebiet.isBlank() || bandJahr == null || bandJahr.isBlank()) {
            System.out.println("Gebiet oder BandJahr fehlt");
            return;
        }

        var qualitaet = waehleExportqualitaet();
        if (qualitaet.isEmpty()) {
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Inhalt als PDF speichern");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("PDF-Dateien", "*.pdf")
        );
        fileChooser.setInitialFileName(vorschlagsname(gebiet, bandJahr, seitenangabe, titel) + ".pdf");

        setzeExportStartordner(fileChooser);
        File file = fileChooser.showSaveDialog(owner);

        if (file == null || !istErlaubtesExportziel(file)) {
            return;
        }

        // ORD-SEC-01c: PDF-Erstellung im Hintergrund mit Fortschritt (keine Blockade der Oberflaeche)
        int anzahl = Math.max(0, seiteBis - seiteVon + 1);
        starteExport(file, anzahl, qualitaet.orElseThrow(),
                i -> pageImageProvider.loadPageImage(gebiet, bandJahr, seiteVon + i));
    }

    public void printRange(String gebiet,
                           String bandJahr,
                           int seiteVon,
                           int seiteBis,
                           String titel,
                           boolean sparmodus) {

        // ORD-REST-02: Seiten aus der Bildliste des angezeigten Bandes (zentrale Bildordnerauflösung,
        // gleiche Reihenfolge wie Anzeige und PDF); Bildpositionen 1-basiert wie SeiteVon/SeiteBis.
        java.util.List<java.nio.file.Path> seiten = seitenDateien;
        int gesamt = seiteBis - seiteVon + 1;
        String auftrag = titel == null || titel.isBlank() ? "Inhalt" : titel;
        starteDruck(auftrag, gesamt,
                () -> Druckablauf.pruefeVerfuegbarkeit(seiten, seiteVon, seiteBis),
                i -> ladeDruckbild(seiten.get(seiteVon - 1 + i)), sparmodus);
    }

    // ------------------------------------------------------------------------------------------
    // ORD-REST-02 (ORD-120): zuverlässiger Druckbetrieb
    // ------------------------------------------------------------------------------------------

    /** Lädt ein Seitenbild vollständig (synchron, im Druck-Thread) und weist nicht lesbare Bilder ab. */
    private static Image ladeDruckbild(java.nio.file.Path datei) throws IOException {
        Image bild = new Image(datei.toUri().toString(), false);
        if (bild.isError() || bild.getWidth() <= 0 || bild.getHeight() <= 0) {
            Throwable ursache = bild.getException();
            throw new IOException("Bild nicht lesbar: " + datei.getFileName()
                    + (ursache == null || ursache.getMessage() == null ? "" : " (" + ursache.getMessage() + ")"),
                    ursache);
        }
        return bild;
    }

    /**
     * Ablauf: Sperre belegen → Vorprüfung im Hintergrund → (FX-Thread) Drucker und Druckdialog →
     * Seitendruck im Hintergrund mit Fortschritt und Abbruch → Ergebnis. Die Sperre wird auf jedem
     * Weg genau einmal freigegeben, beim Druck erst nach Abschluss bzw. Abbruch des Auftrags.
     */
    private void starteDruck(String auftrag, int gesamt,
                             java.util.function.Supplier<java.util.List<String>> vorpruefung,
                             Druckablauf.Seitenquelle<Image> bilder, boolean sparmodus) {
        if (!Druckablauf.belege()) {
            zeigeDruckmeldung(Alert.AlertType.INFORMATION, "Druck läuft bereits",
                    "Bitte warten, bis der laufende Druck beendet ist.");
            return;
        }
        Label text = new Label("Seiten werden geprüft …");
        var pruefdialog = Ausgabefortschritt.fenster(owner, "Druck wird vorbereitet", auftrag, text,
                new SimpleDoubleProperty(-1), null);
                de.kluecki.db.UI.HilfeKontext.setze(pruefdialog, de.kluecki.db.UI.Hilfeziel.H13_1); // ORD-R10.4.5b
        pruefdialog.setOnCloseRequest(javafx.event.Event::consume);
        Thread pruefung = new Thread(() -> {
            java.util.List<String> befunde;
            try {
                befunde = vorpruefung.get();
            } catch (RuntimeException e) {
                befunde = java.util.List.of("Vorprüfung fehlgeschlagen: " + e.getMessage());
            }
            java.util.List<String> ergebnis = befunde;
            Platform.runLater(() -> {
                pruefdialog.close();
                try {
                    if (!ergebnis.isEmpty()) {
                        Druckablauf.gibFrei();
                        zeigeDruckmeldung(Alert.AlertType.ERROR, "Druck nicht möglich",
                                "Nicht alle Seiten sind verfügbar. Es wurde kein Druckauftrag erstellt.\n\n"
                                        + String.join("\n", ergebnis));
                        return;
                    }
                    oeffneDruckauftrag(auftrag, gesamt, bilder, sparmodus);
                } catch (RuntimeException e) {
                    Druckablauf.gibFrei();
                    zeigeDruckmeldung(Alert.AlertType.ERROR, "Druck fehlgeschlagen", e.getMessage());
                }
            });
        }, "Druck-Vorpruefung");
        pruefung.setDaemon(true);
        try {
            pruefdialog.show();
            pruefung.start();
        } catch (RuntimeException e) {
            pruefdialog.close();
            Druckablauf.gibFrei();
            throw e;
        }
    }

    /** FX-Thread, Sperre belegt: übergibt die Sperre an den Druck-Thread oder gibt sie selbst frei. */
    private void oeffneDruckauftrag(String auftrag, int gesamt, Druckablauf.Seitenquelle<Image> bilder,
                                    boolean sparmodus) {
        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            Druckablauf.gibFrei();
            zeigeDruckmeldung(Alert.AlertType.ERROR, "Kein Drucker gefunden",
                    "Es ist kein Drucker verfügbar. Es wurde kein Druckauftrag erstellt.");
            return;
        }
        job.getJobSettings().setJobName(auftrag);
        if (!job.showPrintDialog(owner)) {
            job.cancelJob();
            Druckablauf.gibFrei();
            return;
        }

        java.util.concurrent.atomic.AtomicBoolean abbruch = new java.util.concurrent.atomic.AtomicBoolean();
        Label text = new Label("Seite 0 von " + gesamt);
        javafx.scene.control.Button abbrechen = new Button("Abbrechen");
        abbrechen.setOnAction(e -> {
            abbruch.set(true);
            abbrechen.setDisable(true);
            abbrechen.setText("Abbruch nach der aktuellen Seite …");
        });
        var fortschritt = new SimpleDoubleProperty(0);
        var dialog = Ausgabefortschritt.fenster(owner, "Druck läuft", auftrag, text, fortschritt, abbrechen);
        de.kluecki.db.UI.HilfeKontext.setze(dialog, de.kluecki.db.UI.Hilfeziel.H13_1); // ORD-R10.4.5b
        dialog.setOnCloseRequest(e -> {
            abbrechen.fire();
            e.consume();
        });

        double breite = job.getJobSettings().getPageLayout().getPrintableWidth();
        double hoehe = job.getJobSettings().getPageLayout().getPrintableHeight();
        Druckablauf.Seitenquelle<javafx.scene.Node> seiten = i -> {
            Image bild = bilder.lade(i);
            if (bild == null) {
                return null;
            }
            // Knoten ausserhalb einer Szene duerfen im Druck-Thread erzeugt werden.
            ImageView ansicht = new ImageView(sparmodus ? convertToGrayLight(bild) : bild);
            ansicht.setPreserveRatio(true);
            ansicht.setFitWidth(breite);
            ansicht.setFitHeight(hoehe);
            StackPane seite = new StackPane(ansicht);
            seite.setPrefSize(breite, hoehe);
            return seite;
        };
        Druckablauf.Druckziel<javafx.scene.Node> ziel = new Druckablauf.Druckziel<>() {
            @Override
            public boolean druckeSeite(javafx.scene.Node seite) {
                return job.printPage(seite);
            }

            @Override
            public boolean beende() {
                return job.endJob();
            }

            @Override
            public void breche() {
                job.cancelJob();
            }
        };

        Thread druck = new Thread(() -> {
            Druckablauf.Ergebnis ergebnis;
            try {
                ergebnis = Druckablauf.fuehreAus(gesamt, seiten, ziel, abbruch::get,
                        (erledigt, alle) -> Platform.runLater(() -> {
                            fortschritt.set((double) erledigt / alle);
                            text.setText("Seite " + erledigt + " von " + alle);
                        }));
            } catch (RuntimeException | Error e) {
                ergebnis = new Druckablauf.Ergebnis(Druckablauf.Status.FEHLER, gesamt, -1,
                        "Unerwarteter Fehler: " + e);
            } finally {
                Druckablauf.gibFrei();
            }
            Druckablauf.Ergebnis r = ergebnis;
            Platform.runLater(() -> {
                dialog.setOnCloseRequest(null);
                dialog.close();
                zeigeDruckergebnis(auftrag, r);
            });
        }, "Druck");
        druck.setDaemon(true);
        try {
            dialog.show();
            druck.start();
        } catch (RuntimeException e) {
            dialog.close();
            job.cancelJob();
            Druckablauf.gibFrei();
            throw e;
        }
    }

    private void zeigeDruckergebnis(String auftrag, Druckablauf.Ergebnis r) {
        switch (r.status()) {
            case ERFOLG -> zeigeDruckmeldung(Alert.AlertType.INFORMATION, "Druckauftrag übergeben",
                    auftrag + ": " + r.gesamt() + " Seite(n) vollständig an das Drucksystem übergeben.");
            case ABGEBROCHEN -> zeigeDruckmeldung(Alert.AlertType.INFORMATION, "Druck abgebrochen",
                    Druckablauf.fehlertext(r));
            case FEHLER -> zeigeDruckmeldung(Alert.AlertType.ERROR, "Druck fehlgeschlagen",
                    r.uebergeben() < 0
                            ? r.meldung() + "\n\nDer Druckauftrag ist in einem unklaren Zustand."
                            : Druckablauf.fehlertext(r));
        }
    }

    private void zeigeDruckmeldung(Alert.AlertType typ, String kopf, String text) {
        Meldungsdialoge.zeige(owner, typ, "Drucken", kopf, text);
    }

    private Image convertToGrayLight(Image image) {

        BufferedImage source = SwingFXUtils.fromFXImage(image, null);

        BufferedImage result = new BufferedImage(
                source.getWidth(),
                source.getHeight(),
                BufferedImage.TYPE_INT_RGB
        );

        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {

                int rgb = source.getRGB(x, y);

                int r = (rgb >> 16) & 0xff;
                int g = (rgb >> 8) & 0xff;
                int b = rgb & 0xff;

                int gray = (r + g + b) / 3;

                int lifted = gray + 35;
                if (lifted > 255) {
                    lifted = 255;
                }

                int newRgb = (lifted << 16) | (lifted << 8) | lifted;
                result.setRGB(x, y, newRgb);
            }
        }

        return SwingFXUtils.toFXImage(result, null);
    }


}
