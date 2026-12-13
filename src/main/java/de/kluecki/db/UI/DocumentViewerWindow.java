package de.kluecki.db.UI;

import de.kluecki.db.UI.gestaltung.Fensterregeln;
import de.kluecki.db.UI.gestaltung.Meldungsdialoge;
import de.kluecki.db.UI.gestaltung.Symbole;

import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import de.kluecki.db.print.PrintPdfService;

public class DocumentViewerWindow {

    public static void open(Image image, String titel, String quelle, String jahr, String typ) {
        open(image, titel, quelle, jahr, typ, null);
    }

    /** @param pdfVorschlag vorgeschlagener PDF-Dateiname (ohne Endung); null = aus dem Titel */
    public static void open(Image image, String titel, String quelle, String jahr, String typ, String pdfVorschlag) {

        Stage stage = new Stage();
        de.kluecki.db.UI.HilfeKontext.setze(stage, de.kluecki.db.UI.Hilfeziel.H04); // ORD-R10.4.5b
        stage.setTitle("Dokumentansicht");

        ImageView imageView = new ImageView(image);
        imageView.setPreserveRatio(true);
        imageView.setSmooth(true);

        Group imageGroup = new Group(imageView);

        StackPane imageContainer = new StackPane(imageGroup);
        imageContainer.setAlignment(Pos.CENTER);

        ScrollPane scrollPane = new ScrollPane(imageContainer);
        scrollPane.setPannable(true);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(true);

        final double[] zoomFactor = {1.0};
        final boolean[] fitToWindow = {true};
        final double[] rotationAngle = {0};

        Button btnZoomIn = Symbole.taste(Symbole.Linie.ZOOM_IN, "Vergrößern");
        Button btnZoomOut = Symbole.taste(Symbole.Linie.ZOOM_OUT, "Verkleinern");
        Button btnFit = new Button("Anpassen");
        Button btnOriginal = new Button("100 %");
        Button btnRotateLeft = Symbole.taste(Symbole.Linie.ROTATE_CCW, "Nach links drehen");
        Button btnRotateRight = Symbole.taste(Symbole.Linie.ROTATE_CW, "Nach rechts drehen");
        Button btnReset = Symbole.taste(Symbole.Linie.REFRESH_CW, "Drehung zurücksetzen und Bild einpassen");
        Label lblZoom = new Label("100 %");
        StackPane zoomBox = new StackPane(lblZoom);
        zoomBox.setAlignment(Pos.CENTER);
        zoomBox.setPrefWidth(90);

        Symbole.beschrifte(btnFit, Symbole.Linie.MAXIMIZE, "Bild ins Fenster einpassen");
        btnOriginal.setTooltip(new Tooltip("Originalgröße anzeigen (100 %)"));
        Button btnPrint = new Button("Drucken");
        Symbole.beschrifte(btnPrint, Symbole.Linie.PRINTER, "Seite drucken");
        Button btnPdf = new Button("PDF");
        Symbole.beschrifte(btnPdf, Symbole.Linie.FILE_TEXT, "Seite als PDF speichern");

        FlowPane toolbar = new FlowPane(8, 6, btnZoomIn, btnZoomOut, btnFit, btnOriginal,
                btnRotateLeft, btnRotateRight, btnReset, zoomBox, btnPrint, btnPdf);
        toolbar.getStyleClass().add("ord-dokument-werkzeuge");

        VBox infoPanel = new VBox(10);
        infoPanel.setPrefWidth(260);
        infoPanel.setMinWidth(220);
        infoPanel.getStyleClass().add("ord-dokument-info");

        Label lblTitel = new Label("Titel: " + titel);
        Label lblQuelle = new Label("Quelle: " + quelle);
        Label lblJahr = new Label("Jahr: " + jahr);
        Label lblTyp = new Label("Typ: " + typ);
        infoPanel.getChildren().addAll(lblTitel, lblQuelle, lblJahr, lblTyp);
        for (var label : new Label[]{lblTitel, lblQuelle, lblJahr, lblTyp}) {
            label.setWrapText(true);
        }

        Runnable updateImageView = () -> {
            if (image == null || image.isError()) {
                return;
            }
            double imageWidth = image.getWidth();
            double imageHeight = image.getHeight();

            boolean rotated = Math.abs(rotationAngle[0] % 180) == 90;

            double layoutWidth = rotated ? imageHeight : imageWidth;
            double layoutHeight = rotated ? imageWidth : imageHeight;

            if (fitToWindow[0]) {
                double viewportWidth = scrollPane.getViewportBounds().getWidth();
                double viewportHeight = scrollPane.getViewportBounds().getHeight();

                if (viewportWidth <= 0 || viewportHeight <= 0) {
                    return;
                }

                double scaleX = viewportWidth / layoutWidth;
                double scaleY = viewportHeight / layoutHeight;
                double scale = Math.min(scaleX, scaleY);

                imageView.setFitWidth(imageWidth * scale);
                imageView.setFitHeight(imageHeight * scale);

                imageGroup.setRotate(rotationAngle[0]);

                imageContainer.setPrefWidth(layoutWidth * scale);
                imageContainer.setPrefHeight(layoutHeight * scale);
                imageContainer.setMinWidth(layoutWidth * scale);
                imageContainer.setMinHeight(layoutHeight * scale);
                lblZoom.setText((int)(scale * 100) + " %");
            } else {
                imageView.setFitWidth(imageWidth * zoomFactor[0]);
                imageView.setFitHeight(imageHeight * zoomFactor[0]);

                imageGroup.setRotate(rotationAngle[0]);

                double scaledImageWidth = imageWidth * zoomFactor[0];
                double scaledImageHeight = imageHeight * zoomFactor[0];

                double containerWidth = rotated ? scaledImageHeight : scaledImageWidth;
                double containerHeight = rotated ? scaledImageWidth : scaledImageHeight;

                imageContainer.setPrefWidth(containerWidth);
                imageContainer.setPrefHeight(containerHeight);
                imageContainer.setMinWidth(containerWidth);
                imageContainer.setMinHeight(containerHeight);
                lblZoom.setText((int)(zoomFactor[0] * 100) + " %");
            }
        };

        Runnable applyFitZoomAsBase = () -> {
            double viewportWidth = scrollPane.getViewportBounds().getWidth();
            double viewportHeight = scrollPane.getViewportBounds().getHeight();

            if (viewportWidth <= 0 || viewportHeight <= 0) {
                zoomFactor[0] = 1.0;
                return;
            }

            if (image == null || image.isError()) {
                return;
            }
            double imageWidth = image.getWidth();
            double imageHeight = image.getHeight();

            boolean rotated = Math.abs(rotationAngle[0] % 180) == 90;

            double layoutWidth = rotated ? imageHeight : imageWidth;
            double layoutHeight = rotated ? imageWidth : imageHeight;

            double scaleX = viewportWidth / layoutWidth;
            double scaleY = viewportHeight / layoutHeight;
            zoomFactor[0] = Math.min(scaleX, scaleY);
        };

        imageGroup.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                fitToWindow[0] = true;
                updateImageView.run();
            }
        });

        btnZoomIn.setOnAction(e -> {
            if (fitToWindow[0]) {
                applyFitZoomAsBase.run();
                fitToWindow[0] = false;
            }

            zoomFactor[0] *= 1.25;
            updateImageView.run();
        });

        btnZoomOut.setOnAction(e -> {
            if (fitToWindow[0]) {
                applyFitZoomAsBase.run();
                fitToWindow[0] = false;
            }

            zoomFactor[0] /= 1.25;
            updateImageView.run();
        });

        btnFit.setOnAction(e -> {
            fitToWindow[0] = true;
            updateImageView.run();
        });

        btnOriginal.setOnAction(e -> {
            fitToWindow[0] = false;
            zoomFactor[0] = 1.0;
            updateImageView.run();
        });

        btnRotateLeft.setOnAction(e -> {
            rotationAngle[0] -= 90;
            updateImageView.run();
        });

        btnRotateRight.setOnAction(e -> {
            rotationAngle[0] += 90;
            updateImageView.run();
        });

        btnReset.setOnAction(e -> {
            rotationAngle[0] = 0;
            fitToWindow[0] = true;
            updateImageView.run();
        });

        var ausgabe = new PrintPdfService(stage);
        btnPrint.setOnAction(e -> {
            if (image == null) {
                Meldungsdialoge.zeige(stage, Alert.AlertType.WARNING, "Drucken", "Seitenbild fehlt",
                        "Kein Bild zum Drucken vorhanden.");
                return;
            }
            PrintPdfService.waehleDruckmodus(stage, "Wie soll die Seite gedruckt werden?")
                    .ifPresent(sparmodus -> ausgabe.printSinglePage(image, sparmodus));
        });
        btnPdf.setOnAction(e -> ausgabe.exportSinglePageToPdf(image, pdfVorschlag != null ? pdfVorschlag : titel));

        scrollPane.viewportBoundsProperty().addListener((obs, oldBounds, newBounds) -> {
            if (fitToWindow[0]) {
                updateImageView.run();
            }
        });

        scrollPane.addEventFilter(javafx.scene.input.ScrollEvent.SCROLL, event -> {
            if (!event.isControlDown()) {
                return;
            }

            if (fitToWindow[0]) {
                applyFitZoomAsBase.run();
                fitToWindow[0] = false;
            }

            if (event.getDeltaY() > 0) {
                zoomFactor[0] *= 1.15;
            } else if (event.getDeltaY() < 0) {
                zoomFactor[0] /= 1.15;
            }

            updateImageView.run();
            event.consume();
        });

        BorderPane contentPane = new BorderPane();
        var metadaten = new ScrollPane(infoPanel);
        metadaten.setFitToWidth(true);
        metadaten.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        contentPane.setLeft(metadaten);
        contentPane.setCenter(scrollPane);

        BorderPane root = new BorderPane();
        root.setTop(toolbar);
        root.setCenter(contentPane);

        Scene scene = new Scene(root, 1400, 950);
        stage.setScene(scene);
        Fensterregeln.platziereStartfenster(stage, 1400, 950, 640, 420);

        stage.show();
        updateImageView.run();
    }
}