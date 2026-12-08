package de.kluecki.db.print;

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
import javafx.stage.Modality;
import javafx.stage.StageStyle;
import javafx.application.Platform;

public class PrintPdfService {

    private static final long PDF_CACHE_BYTES = 16L * 1024 * 1024;

    private final String rootPath;
    private final PageImageProvider pageImageProvider;

    public PrintPdfService(String rootPath, PageImageProvider pageImageProvider) {
        this.rootPath = rootPath;
        this.pageImageProvider = pageImageProvider;
    }

    public void printSinglePage(Image image, boolean sparmodus) {
        PrinterJob job = PrinterJob.createPrinterJob();

        if (job == null) {
            System.out.println("Kein Drucker gefunden");
            return;
        }

        boolean proceed = job.showPrintDialog(null);
        if (!proceed) {
            return;
        }

        Image printImage = image;

        if (sparmodus) {
            printImage = convertToGrayLight(image);
        }

        ImageView imageView = new ImageView(printImage);
        imageView.setPreserveRatio(true);

        double printableWidth = job.getJobSettings().getPageLayout().getPrintableWidth();
        double printableHeight = job.getJobSettings().getPageLayout().getPrintableHeight();

        imageView.setFitWidth(printableWidth);
        imageView.setFitHeight(printableHeight);

        StackPane pane = new StackPane(imageView);
        pane.setPrefSize(printableWidth, printableHeight);

        boolean success = job.printPage(pane);

        if (success) {
            job.endJob();
        }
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
        File file = fileChooser.showSaveDialog(null);

        if (file == null || !istErlaubtesExportziel(file)) {
            return;
        }

        // ORD-SEC-01c: PDF-Erstellung im Hintergrund mit Fortschritt (keine Blockade der Oberflaeche)
        starteExport(file, 1, qualitaet.orElseThrow(), i -> image);
    }

    // ------------------------------------------------------------------------------------------
    // ORD-SEC-01c: PDF-Erstellung im Hintergrund
    // ------------------------------------------------------------------------------------------

    private static java.util.Optional<PdfExportQualitaet> waehleExportqualitaet() {
        var dialog = new ChoiceDialog<>(PdfExportQualitaet.RECHERCHE, PdfExportQualitaet.values());
        dialog.setTitle("PDF-Export");
        dialog.setHeaderText("Exportqualität wählen");
        dialog.setContentText("Qualität:");
        return dialog.showAndWait();
    }

    /** Es laeuft hoechstens ein PDF-Export gleichzeitig. */
    private static final java.util.concurrent.atomic.AtomicBoolean EXPORT_LAEUFT =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /** Fortschrittsrueckmeldung je fertiggestellter Position (1-basiert). */
    interface Fortschritt {
        void melde(int erledigt, int gesamt);
    }

    /** Ergebnis eines vollstaendig geschriebenen PDFs. */
    record ExportErgebnis(int seiten, int fehlendeBilder) {
    }

    /** Zeigt einen Hinweis, wenn bereits ein Export laeuft. */
    private static boolean exportBereitsAktiv() {
        if (!EXPORT_LAEUFT.get()) {
            return false;
        }
        zeigeMeldung(Alert.AlertType.INFORMATION, "PDF-Export laeuft bereits",
                "Bitte warten, bis der laufende PDF-Export beendet ist.");
        return true;
    }

    /**
     * Erstellt das PDF in einem Hintergrund-Task mit Fortschrittsdialog. Der Zielpfad ist bereits durch
     * den Pfadschutz geprueft. Erfolg oder Fehler werden angezeigt; bei Fehler oder Abbruch bleibt keine
     * (unvollstaendige) Zieldatei zurueck.
     */
    private static void starteExport(File ziel, int anzahl, PdfExportQualitaet qualitaet,
                                     java.util.function.IntFunction<Image> seitenbild) {
        if (!EXPORT_LAEUFT.compareAndSet(false, true)) {
            exportBereitsAktiv();
            return;
        }
        ExportAbbruch abbruch = new ExportAbbruch();
        javafx.concurrent.Task<ExportErgebnis> task = new javafx.concurrent.Task<>() {
            @Override
            protected ExportErgebnis call() throws Exception {
                updateMessage("Vorbereitung ...");
                return schreibePdfAtomar(ziel.toPath(), anzahl, qualitaet,
                        i -> {
                            Image bild = seitenbild.apply(i);
                            return bild == null ? null : SwingFXUtils.fromFXImage(bild, null);
                        },
                        (erledigt, gesamt) -> {
                            updateProgress(erledigt, gesamt);
                            updateMessage("Seite " + erledigt + " von " + gesamt);
                        },
                        abbruch, abbruch::istAngefordert);
            }
        };

        javafx.scene.control.ProgressBar balken = new javafx.scene.control.ProgressBar();
        balken.setPrefWidth(320);
        balken.progressProperty().bind(task.progressProperty());
        Label text = new Label();
        text.textProperty().bind(task.messageProperty());
        javafx.scene.control.Button abbrechen = new javafx.scene.control.Button("Abbrechen");
        Runnable abbrechenAnfordern = () -> {
            if (abbruch.fordereAn()) {
                abbrechen.setDisable(true);
                abbrechen.setText("Abbruch läuft …");
            }
        };
        abbrechen.setOnAction(e -> abbrechenAnfordern.run());
        javafx.scene.layout.VBox inhalt = new javafx.scene.layout.VBox(10,
                new Label("Ziel: " + ziel.getName()), balken, text, abbrechen);
        inhalt.setPadding(new javafx.geometry.Insets(15));
        javafx.stage.Stage dialog = new javafx.stage.Stage(StageStyle.UTILITY);
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle("PDF wird erstellt");
        dialog.setScene(new javafx.scene.Scene(inhalt));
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
            zeigeMeldung(Alert.AlertType.INFORMATION, "PDF gespeichert",
                    ziel.getAbsolutePath() + "\n" + r.seiten() + " Seite(n)"
                            + (r.fehlendeBilder() > 0 ? ", " + r.fehlendeBilder()
                            + " Seitenbild(er) nicht gefunden und ausgelassen" : ""));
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

    private static void zeigeMeldung(Alert.AlertType typ, String kopf, String text) {
        Alert alert = new Alert(typ);
        alert.setTitle("PDF-Export");
        alert.setHeaderText(kopf);
        alert.setContentText(text);
        alert.showAndWait();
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
        return schreibePdfAtomar(ziel, anzahl, qualitaet, seitenbild, fortschritt, new ExportAbbruch(), abgebrochen);
    }

    private static ExportErgebnis schreibePdfAtomar(java.nio.file.Path ziel, int anzahl, PdfExportQualitaet qualitaet,
                                                    java.util.function.IntFunction<BufferedImage> seitenbild,
                                                    Fortschritt fortschritt, ExportAbbruch abbruch,
                                                    java.util.function.BooleanSupplier abgebrochen) throws IOException {
        // Eindeutige Teildatei je Export: Die Bereinigung eines abgebrochenen Exports kann die Teildatei
        // eines unmittelbar danach gestarteten Exports mit gleichem Ziel nicht treffen.
        java.nio.file.Path temp = java.nio.file.Files.createTempFile(ziel.toAbsolutePath().getParent(),
                ziel.getFileName() + ".", ".teil");
        boolean fertig = false;
        try {
            int fehlend = 0;
            int seiten;
            var cache = MemoryUsageSetting.setupMixed(PDF_CACHE_BYTES).setTempDir(temp.getParent().toFile());
            try (PDDocument document = new PDDocument(cache.streamCache)) {
                for (int i = 0; i < anzahl; i++) {
                    pruefeAbbruch(abgebrochen);
                    BufferedImage bild = seitenbild.apply(i);
                    pruefeAbbruch(abgebrochen);
                    if (bild == null) {
                        fehlend++;
                    } else {
                        fuegeSeiteHinzu(document, bild, qualitaet);
                    }
                    fortschritt.melde(i + 1, anzahl);
                }
                seiten = document.getNumberOfPages();
                if (seiten == 0) {
                    throw new IOException("Keine Seitenbilder gefunden - es wurde kein PDF erstellt.");
                }
                pruefeAbbruch(abgebrochen);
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
    private static boolean istErlaubtesExportziel(File datei) {
        try {
            de.kluecki.ordinata.security.SicherheitsKontext.aktuell()
                    .pfadWaechter().pruefeSchreibziel(datei.toPath());
            return true;
        } catch (de.kluecki.ordinata.security.SicherheitsAusnahme e) {
            Alert alert = new Alert(Alert.AlertType.WARNING);
            alert.setTitle("PDF-Export");
            alert.setHeaderText("Speicherort nicht zulässig");
            alert.setContentText(e.getMessage());
            alert.showAndWait();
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
        File file = fileChooser.showSaveDialog(null);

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

        if (gebiet == null || gebiet.isBlank() || bandJahr == null || bandJahr.isBlank()) {
            System.out.println("Gebiet oder BandJahr fehlt");
            return;
        }

        PrinterJob job = PrinterJob.createPrinterJob();

        if (job == null) {
            System.out.println("Kein Drucker gefunden");
            return;
        }

        String jobName = titel;

        if (jobName == null || jobName.isBlank()) {
            jobName = "Inhalt";
        }

        job.getJobSettings().setJobName(jobName);

        boolean proceed = job.showPrintDialog(null);

        if (!proceed) {
            return;
        }

        Alert progressAlert = new Alert(Alert.AlertType.INFORMATION);
        progressAlert.initStyle(StageStyle.UTILITY);
        progressAlert.initModality(Modality.NONE);
        progressAlert.setTitle("Druck läuft");
        progressAlert.setHeaderText("Inhalt wird gedruckt");
        progressAlert.setContentText("Bereite Druck vor...");

        Label progressLabel = new Label("Bereite Druck vor...");
        progressAlert.getDialogPane().setContent(progressLabel);

        progressAlert.show();

        boolean success = true;

        for (int seite = seiteVon; seite <= seiteBis; seite++) {
            int gesamtSeiten = seiteBis - seiteVon + 1;
            int aktuellePosition = seite - seiteVon + 1;

            progressLabel.setText("Drucke Seite " + aktuellePosition + " von " + gesamtSeiten + " ...");

            Image image = pageImageProvider.loadPageImage(gebiet, bandJahr, seite);

            if (image == null) {
                System.out.println("Kein Bild für Seite " + seite);
                continue;
            }

            Image printImage = image;

            if (sparmodus) {
                printImage = convertToGrayLight(image);
            }

            ImageView imageView = new ImageView(printImage);
            imageView.setPreserveRatio(true);

            double printableWidth = job.getJobSettings().getPageLayout().getPrintableWidth();
            double printableHeight = job.getJobSettings().getPageLayout().getPrintableHeight();

            imageView.setFitWidth(printableWidth);
            imageView.setFitHeight(printableHeight);

            StackPane pane = new StackPane(imageView);
            pane.setPrefSize(printableWidth, printableHeight);

            boolean pageSuccess = job.printPage(pane);

            if (!pageSuccess) {
                int fehlerSeite = seite;

                Platform.runLater(() -> {
                    Alert alert = new Alert(Alert.AlertType.ERROR);
                    alert.setTitle("Druckfehler");
                    alert.setHeaderText("Druck konnte nicht abgeschlossen werden");
                    alert.setContentText("Fehler beim Drucken von Seite " + fehlerSeite);
                    alert.showAndWait();
                });

                success = false;
                break;
            }

            System.out.println("Seite gedruckt: " + seite);
        }

        if (success) {
            job.endJob();
        }

        progressAlert.close();

        if (success) {
            Platform.runLater(() -> {
                Alert alert = new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("Druck fertig");
                alert.setHeaderText(null);
                alert.setContentText("Inhalt wurde erfolgreich gedruckt.");
                alert.show();
            });
        }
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