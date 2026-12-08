package de.kluecki.ocr;

import de.kluecki.db.Leseauftraege;
import de.kluecki.db.repository.OcrSuchabbruch;
import de.kluecki.ordinata.security.OcrGebietssuche;
import javafx.application.Platform;
import de.kluecki.db.model.SeitenOCRSuchtreffer;
import de.kluecki.db.repository.SeitenOCRRepository;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import javafx.stage.Stage;
import java.util.function.Consumer;

import java.util.List;

/**
 * Einfacher Suchdialog für OCR-Texte eines Bandes.
 *
 * Erster Ausbaustand:
 * - Suche nur innerhalb des aktuell ausgewählten Bandes
 * - Trefferliste mit Dateiname, logischer Seite und Textausschnitt
 * - Noch kein Springen zur Seite
 */
public class OcrSucheDialog {

    private static final int TREFFER_PRO_SEITE = 1000;

    public static void show(
            Stage owner,
            int bandId,
            String gebiet,
            String bandAnzeige,
            Integer aktuellesJahr,
            Consumer<SeitenOCRSuchtreffer> onTrefferAuswahl
    ) {

        Stage dialog = new Stage();
        dialog.setTitle("OCR-Text suchen");
        dialog.initModality(Modality.NONE);

        Label lblTitel = new Label("OCR-Text suchen");
        lblTitel.setStyle("""
                -fx-font-size: 15px;
                -fx-font-weight: bold;
                """);

        Label lblBand = new Label("Aktueller Band:");
        Label lblBandWert = new Label(
                bandAnzeige != null && !bandAnzeige.isBlank()
                        ? bandAnzeige
                        : "(kein Bandname verfügbar)"
        );

        Label lblGebiet = new Label("Aktuelles Gebiet:");
        Label lblGebietWert = new Label(
                gebiet != null && !gebiet.isBlank()
                        ? gebiet
                        : "(kein Gebiet verfügbar)"
        );

        TextField txtJahrVon = new TextField();
        txtJahrVon.setPromptText("Jahr von");
        txtJahrVon.setPrefWidth(90);

        txtJahrVon.setTextFormatter(new TextFormatter<>(change -> {
            String neuerText = change.getControlNewText();

            if (neuerText.matches("\\d{0,4}")) {
                return change;
            }

            return null;
        }));

        TextField txtJahrBis = new TextField();
        txtJahrBis.setPromptText("Jahr bis");
        txtJahrBis.setPrefWidth(90);

        txtJahrBis.setTextFormatter(new TextFormatter<>(change -> {
            String neuerText = change.getControlNewText();

            if (neuerText.matches("\\d{0,4}")) {
                return change;
            }

            return null;
        }));

        if (aktuellesJahr != null) {
            txtJahrVon.setText(String.valueOf(aktuellesJahr));
            txtJahrBis.setText(String.valueOf(aktuellesJahr));
        }

        TextField txtSuche = new TextField();
        txtSuche.setPromptText("Suchbegriff eingeben...");
        txtSuche.setPrefColumnCount(30);

        txtJahrVon.setOnAction(e -> txtJahrBis.requestFocus());
        txtJahrBis.setOnAction(e -> txtSuche.requestFocus());

        ComboBox<String> cmbSuchart = new ComboBox<>();

        cmbSuchart.getItems().addAll(
                "enthält",
                "enthält alle Wörter",
                "exakt",
                "beginnt mit",
                "endet mit",
                "Wildcard"
        );

        cmbSuchart.getSelectionModel().select("enthält");
        cmbSuchart.setPrefWidth(130);

        ComboBox<String> cmbSuchbereich = new ComboBox<>();
        cmbSuchbereich.getItems().addAll(
                "aktueller Band",
                "aktuelles Gebiet",
                "alle Gebiete"
        );
        cmbSuchbereich.getSelectionModel().select("aktueller Band");
        cmbSuchbereich.setPrefWidth(160);

        Button btnSuchen = new Button("Suchen");
        btnSuchen.setDisable(true);
        btnSuchen.setStyle("""
        -fx-background-color: #e7d7bd;
        -fx-border-color: #b99b6b;
        -fx-border-radius: 5;
        -fx-background-radius: 5;
        -fx-text-fill: #3f2f1f;
        -fx-font-weight: bold;
        -fx-padding: 5 14 5 14;
        """);

        Button btnSuchhilfe = new Button("Hilfe zur Suche");
        btnSuchhilfe.setTooltip(new Tooltip("Erklärung der Suchbereiche, Sucharten, Trefferblöcke und Wildcards"));
        btnSuchhilfe.setStyle("""
        -fx-background-color: #f3eadb;
        -fx-border-color: #c9b28e;
        -fx-border-radius: 5;
        -fx-background-radius: 5;
        -fx-text-fill: #4f3b26;
        -fx-padding: 5 12 5 12;
        """);

        Button btnZuruecksetzen = new Button("Zurücksetzen");
        btnZuruecksetzen.setDisable(true);
        btnZuruecksetzen.setTooltip(new Tooltip("Suchfeld, Trefferliste und Trefferblöcke zurücksetzen"));
        btnZuruecksetzen.setStyle("""
        -fx-background-color: #eeeeee;
        -fx-border-color: #c8c8c8;
        -fx-border-radius: 5;
        -fx-background-radius: 5;
        -fx-text-fill: #333333;
        -fx-padding: 5 12 5 12;
        """);

        var leseauftraege = new Leseauftraege(Platform::runLater, "OCR-Suche");
        var repository = new SeitenOCRRepository();
        OcrSuchabbruch[] laufendeSuche = {null};
        Suchanfrage[] angezeigteSuche = {null};
        Button btnAbbrechen = new Button("Suche abbrechen");
        btnAbbrechen.setDisable(true);

        Runnable verwerfeSuche = () -> {
            leseauftraege.verwerfe();
            if (laufendeSuche[0] != null) {
                laufendeSuche[0].abbrechen();
                laufendeSuche[0] = null;
            }
            btnAbbrechen.setDisable(true);
        };
        dialog.setOnHidden(e -> {
            verwerfeSuche.run();
            leseauftraege.close();
        });

        Button btnVorherigeTreffer = new Button("← Vorherige Treffer");
        btnVorherigeTreffer.setDisable(true);
        btnVorherigeTreffer.setStyle("""
        -fx-background-color: #f3eadb;
        -fx-border-color: #c9b28e;
        -fx-border-radius: 5;
        -fx-background-radius: 5;
        -fx-text-fill: #4f3b26;
        -fx-padding: 6 12 6 12;
        """);

        Button btnWeitereTreffer = new Button("Weitere Treffer →");
        btnWeitereTreffer.setDisable(true);
        btnWeitereTreffer.setStyle("""
        -fx-background-color: #f3eadb;
        -fx-border-color: #c9b28e;
        -fx-border-radius: 5;
        -fx-background-radius: 5;
        -fx-text-fill: #4f3b26;
        -fx-padding: 6 12 6 12;
        """);

        Label lblStatus = new Label("Noch keine Suche gestartet.");
        lblStatus.setMaxWidth(Double.MAX_VALUE);
        lblStatus.setPadding(new Insets(6, 10, 6, 10));
        lblStatus.setStyle("""
        -fx-font-size: 12px;
        -fx-text-fill: #5a4632;
        -fx-background-color: #fff8e8;
        -fx-border-color: #d6c3a3;
        -fx-border-radius: 5;
        -fx-background-radius: 5;
        """);

        TableView<SeitenOCRSuchtreffer> tblTreffer = new TableView<>();

        Label lblKeineTreffer = new Label("Keine Treffer vorhanden");
        lblKeineTreffer.setStyle("""
        -fx-font-size: 13px;
        -fx-text-fill: #6b5438;
        """);

        tblTreffer.setPlaceholder(lblKeineTreffer);

        TableColumn<SeitenOCRSuchtreffer, String> colGebiet = new TableColumn<>("Gebiet");
        colGebiet.setCellValueFactory(cellData ->
                new javafx.beans.property.SimpleStringProperty(
                        cellData.getValue().getGebiet() != null
                                ? cellData.getValue().getGebiet()
                                : ""
                )
        );
        colGebiet.setPrefWidth(110);

        TableColumn<SeitenOCRSuchtreffer, String> colBand = new TableColumn<>("Band");
        colBand.setCellValueFactory(cellData ->
                new javafx.beans.property.SimpleStringProperty(
                        cellData.getValue().getBandAnzeige() != null
                                ? cellData.getValue().getBandAnzeige()
                                : ""
                )
        );
        colBand.setPrefWidth(150);

        TableColumn<SeitenOCRSuchtreffer, String> colDateiname = new TableColumn<>("Dateiname");
        colDateiname.setCellValueFactory(cellData ->
                new javafx.beans.property.SimpleStringProperty(
                        cellData.getValue().getDateiname() != null
                                ? cellData.getValue().getDateiname()
                                : ""
                )
        );
        colDateiname.setPrefWidth(110);

        TableColumn<SeitenOCRSuchtreffer, String> colSeite = new TableColumn<>("Seite");
        colSeite.setCellValueFactory(cellData ->
                new javafx.beans.property.SimpleStringProperty(
                        cellData.getValue().getLogischeSeite() != null
                                ? cellData.getValue().getLogischeSeite()
                                : ""
                )
        );
        colSeite.setPrefWidth(105);

        TableColumn<SeitenOCRSuchtreffer, String> colTrefferArt = new TableColumn<>("Trefferart");
        colTrefferArt.setCellValueFactory(cellData ->
                new javafx.beans.property.SimpleStringProperty(
                        cellData.getValue().getTrefferArt() != null
                                ? cellData.getValue().getTrefferArt()
                                : ""
                )
        );
        colTrefferArt.setPrefWidth(140);

        TableColumn<SeitenOCRSuchtreffer, String> colAusschnitt = new TableColumn<>("Textausschnitt");
        colAusschnitt.setCellValueFactory(cellData ->
                new javafx.beans.property.SimpleStringProperty(
                        cellData.getValue().getTextAusschnitt() != null
                                ? cellData.getValue().getTextAusschnitt()
                                : ""
                )
        );
        colAusschnitt.setPrefWidth(620);

        colAusschnitt.setCellFactory(column -> new TableCell<>() {

            @Override
            protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);

                if (empty || text == null || text.isBlank()) {
                    setText(null);
                    setTooltip(null);
                } else {
                    setText(text);
                    setTooltip(new Tooltip(text));
                }
            }
        });

        tblTreffer.getColumns().addAll(colGebiet, colBand, colDateiname, colSeite, colTrefferArt, colAusschnitt);
        tblTreffer.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tblTreffer.setPrefHeight(460);
        tblTreffer.setFixedCellSize(28);
        tblTreffer.setStyle("""
        -fx-font-size: 12px;
        -fx-table-cell-border-color: #e1d8c8;
        -fx-control-inner-background: #fffdf8;
        -fx-background-color: #fffdf8;
        -fx-border-color: #cfc0a8;
        -fx-border-radius: 4;
        -fx-background-radius: 4;
        """);

        tblTreffer.setRowFactory(tv -> {
            TableRow<SeitenOCRSuchtreffer> row = new TableRow<>();

            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    SeitenOCRSuchtreffer treffer = row.getItem();

                    if (onTrefferAuswahl != null && treffer != null) {
                        onTrefferAuswahl.accept(treffer);
                    }

                }
            });

            return row;
        });

        txtSuche.textProperty().addListener((obs, alt, neu) -> {
            boolean suchfeldLeer = neu == null || neu.trim().isBlank();

            btnSuchen.setDisable(suchfeldLeer);

            if (!suchfeldLeer) {
                btnZuruecksetzen.setDisable(false);
            }
        });

        Consumer<Suchanfrage> suche = anfrage -> {
            verwerfeSuche.run();
            angezeigteSuche[0] = null;
            tblTreffer.getItems().clear();
            btnVorherigeTreffer.setDisable(true);
            btnWeitereTreffer.setDisable(true);
            btnAbbrechen.setDisable(false);
            lblStatus.setText("Suche läuft: " + anfrage.begriff());
            var abbruch = new OcrSuchabbruch();
            laufendeSuche[0] = abbruch;

            leseauftraege.lade(pruefe -> suche(repository, anfrage, bandId, gebiet, bandAnzeige, abbruch),
                    treffer -> {
                        laufendeSuche[0] = null;
                        angezeigteSuche[0] = anfrage;
                        btnAbbrechen.setDisable(true);
                        tblTreffer.setItems(FXCollections.observableArrayList(treffer));
                        btnVorherigeTreffer.setDisable(anfrage.offset() == 0);
                        btnWeitereTreffer.setDisable(treffer.size() < TREFFER_PRO_SEITE);
                        lblStatus.setText(anfrage.status(treffer.size()));
                    },
                    fehler -> {
                        laufendeSuche[0] = null;
                        btnAbbrechen.setDisable(true);
                        lblStatus.setText("Suche fehlgeschlagen (kein Suchergebnis): " + anfrage.begriff());
                        Alert alert = new Alert(Alert.AlertType.ERROR);
                        alert.setTitle("OCR-Suche");
                        alert.setHeaderText("Die Suche ist fehlgeschlagen");
                        alert.setContentText(fehler.getMessage());
                        alert.initOwner(dialog);
                        alert.show();
                    });
        };

        btnAbbrechen.setOnAction(e -> {
            verwerfeSuche.run();
            lblStatus.setText("Suche abgebrochen.");
        });

        btnSuchen.setOnAction(e -> {
            String suchbegriff = txtSuche.getText() != null
                    ? txtSuche.getText().trim()
                    : "";

            if (suchbegriff.isBlank()) {
                return;
            }

            String jahrVonText = txtJahrVon.getText() != null
                    ? txtJahrVon.getText().trim()
                    : "";

            String jahrBisText = txtJahrBis.getText() != null
                    ? txtJahrBis.getText().trim()
                    : "";

            if ((!jahrVonText.isBlank() && jahrVonText.length() != 4)
                    || (!jahrBisText.isBlank() && jahrBisText.length() != 4)) {

                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("OCR-Suche");
                alert.setHeaderText("Ungültige Jahresangabe");
                alert.setContentText("Jahresangaben müssen leer oder vierstellig sein.");
                alert.initOwner(dialog);
                alert.showAndWait();
                return;
            }

            Integer jahrVon = jahrVonText.isBlank()
                    ? null
                    : Integer.parseInt(jahrVonText);

            Integer jahrBis = jahrBisText.isBlank()
                    ? null
                    : Integer.parseInt(jahrBisText);

            if (jahrVon != null && jahrBis != null && jahrVon > jahrBis) {

                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("OCR-Suche");
                alert.setHeaderText("Ungültiger Jahrbereich");
                alert.setContentText("„Jahr von“ darf nicht größer als „Jahr bis“ sein.");
                alert.initOwner(dialog);
                alert.showAndWait();

                txtJahrVon.requestFocus();
                return;
            }

            String suchart = cmbSuchart.getValue() != null
                    ? cmbSuchart.getValue()
                    : "enthält";

            String suchbereich = cmbSuchbereich.getValue() != null
                    ? cmbSuchbereich.getValue()
                    : "aktueller Band";

            // ORD-SEC-01a.2: Die Mehrwortsuche ist eine registrierte, endliche Abfrageform.
            if ("aktuelles Gebiet".equals(suchbereich)
                    && "enthält alle Wörter".equals(suchart)
                    && suchbegriff.split("\\s+").length > OcrGebietssuche.MAX_SUCHWOERTER) {

                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("OCR-Suche");
                alert.setHeaderText("Zu viele Suchwörter");
                alert.setContentText("Die Suche „enthält alle Wörter“ ist auf höchstens "
                        + OcrGebietssuche.MAX_SUCHWOERTER + " Wörter begrenzt.");
                alert.initOwner(dialog);
                alert.showAndWait();

                txtSuche.requestFocus();
                return;
            }

            suche.accept(new Suchanfrage(suchbegriff, suchart, suchbereich, jahrVon, jahrBis, 0));
        });

        btnWeitereTreffer.setOnAction(e -> {
            var anfrage = angezeigteSuche[0];
            if (anfrage != null) {
                suche.accept(anfrage.mitOffset(anfrage.offset() + TREFFER_PRO_SEITE));
            }
        });

        btnVorherigeTreffer.setOnAction(e -> {
            var anfrage = angezeigteSuche[0];
            if (anfrage != null) {
                suche.accept(anfrage.mitOffset(Math.max(0, anfrage.offset() - TREFFER_PRO_SEITE)));
            }
        });

        btnZuruecksetzen.setOnAction(e -> {
            txtSuche.clear();

            if (aktuellesJahr != null) {
                txtJahrVon.setText(String.valueOf(aktuellesJahr));
                txtJahrBis.setText(String.valueOf(aktuellesJahr));
            } else {
                txtJahrVon.clear();
                txtJahrBis.clear();
            }

            verwerfeSuche.run();
            angezeigteSuche[0] = null;

            tblTreffer.getItems().clear();

            lblStatus.setText("Noch keine Suche gestartet.");

            btnVorherigeTreffer.setDisable(true);
            btnWeitereTreffer.setDisable(true);
            btnSuchen.setDisable(true);
            btnZuruecksetzen.setDisable(true);

            tblTreffer.getSelectionModel().clearSelection();
        });

        btnSuchhilfe.setOnAction(e -> zeigeSuchhilfeDialog(dialog));

        txtSuche.setOnAction(e -> {
            if (!btnSuchen.isDisabled()) {
                btnSuchen.fire();
            }
        });

        Button btnSchliessen = new Button("Schließen");
        btnSchliessen.setStyle("""
        -fx-background-color: #eeeeee;
        -fx-border-color: #c8c8c8;
        -fx-border-radius: 5;
        -fx-background-radius: 5;
        -fx-text-fill: #333333;
        -fx-padding: 6 14 6 14;
        """);
        btnSchliessen.setOnAction(e -> dialog.close());

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(10));
        grid.setStyle("""
        -fx-background-color: #fbf7ef;
        -fx-border-color: #d8c7aa;
        -fx-border-radius: 6;
        -fx-background-radius: 6;
        """);

        Label lblSuchbereich = new Label("Suchbereich:");
        Label lblSuchart = new Label("Suchart:");
        Label lblSuchbegriff = new Label("Suchbegriff:");
        Label lblJahrVon = new Label("Jahr von:");
        Label lblJahrBis = new Label("Jahr bis:");

        Runnable aktualisiereJahrbereichZustand = () -> {

            boolean jahrbereichAktiv =
                    "aktuelles Gebiet".equals(cmbSuchbereich.getValue());

            txtJahrVon.setDisable(!jahrbereichAktiv);
            txtJahrBis.setDisable(!jahrbereichAktiv);

            lblJahrVon.setDisable(!jahrbereichAktiv);
            lblJahrBis.setDisable(!jahrbereichAktiv);
        };

        cmbSuchbereich.valueProperty().addListener(
                (obs, alterBereich, neuerBereich) ->
                        aktualisiereJahrbereichZustand.run()
        );

        aktualisiereJahrbereichZustand.run();

        lblJahrVon.setStyle("-fx-font-weight: bold; -fx-text-fill: #5a4632;");
        lblJahrBis.setStyle("-fx-font-weight: bold; -fx-text-fill: #5a4632;");

        lblSuchbereich.setStyle("-fx-font-weight: bold; -fx-text-fill: #5a4632;");
        lblSuchart.setStyle("-fx-font-weight: bold; -fx-text-fill: #5a4632;");
        lblSuchbegriff.setStyle("-fx-font-weight: bold; -fx-text-fill: #5a4632;");

        lblGebiet.setStyle("-fx-font-weight: bold; -fx-text-fill: #5a4632;");
        lblBand.setStyle("-fx-font-weight: bold; -fx-text-fill: #5a4632;");

        lblGebietWert.setStyle("-fx-text-fill: #333333;");
        lblBandWert.setStyle("-fx-text-fill: #333333;");

        grid.add(lblGebiet, 0, 0);
        grid.add(lblGebietWert, 1, 0);

        grid.add(lblBand, 0, 1);
        grid.add(lblBandWert, 1, 1);

        grid.add(lblJahrVon, 0, 2);
        grid.add(txtJahrVon, 1, 2);

        grid.add(lblJahrBis, 0, 3);
        grid.add(txtJahrBis, 1, 3);

        grid.add(lblSuchbereich, 0, 4);
        grid.add(cmbSuchbereich, 1, 4);

        grid.add(lblSuchart, 0, 5);
        grid.add(cmbSuchart, 1, 5);

        grid.add(lblSuchbegriff, 0, 6);
        grid.add(txtSuche, 1, 6);
        grid.add(btnSuchen, 2, 6);
        grid.add(btnZuruecksetzen, 3, 6);
        grid.add(btnSuchhilfe, 4, 6);

        Label lblTrefferNavigation = new Label("Trefferblöcke:");
        lblTrefferNavigation.setStyle("""
        -fx-font-size: 12px;
        -fx-text-fill: #6b5438;
        -fx-font-weight: bold;
        """);

        HBox trefferNavigation = new HBox(8, lblTrefferNavigation, btnVorherigeTreffer, btnWeitereTreffer);
        trefferNavigation.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        Region buttonAbstand = new Region();
        HBox.setHgrow(buttonAbstand, Priority.ALWAYS);

        HBox buttons = new HBox(8, trefferNavigation, buttonAbstand, btnAbbrechen, btnSchliessen);
        buttons.setPadding(new Insets(8, 0, 0, 0));
        buttons.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        VBox root = new VBox(12);
        root.setPadding(new Insets(14));

        Label lblTrefferHinweis = new Label("Hinweis: Doppelklick auf einen Treffer öffnet die Seite und markiert den OCR-Treffer.");
        lblTrefferHinweis.setStyle("""
        -fx-font-size: 11px;
        -fx-text-fill: #7a684f;
        """);

        root.getChildren().addAll(
                lblTitel,
                grid,
                lblStatus,
                lblTrefferHinweis,
                tblTreffer,
                buttons
        );

        Scene scene = new Scene(root, 1250, 650);
        dialog.setScene(scene);
        dialog.show();
    }

    private static List<SeitenOCRSuchtreffer> suche(SeitenOCRRepository repository, Suchanfrage anfrage,
                                                   int bandId, String gebiet, String bandAnzeige,
                                                   OcrSuchabbruch abbruch) {
        return switch (anfrage.bereich()) {
            case "aktuelles Gebiet" -> repository.sucheOcrTextImGebiet(gebiet, anfrage.begriff(), anfrage.art(),
                    anfrage.jahrVon(), anfrage.jahrBis(), anfrage.offset(), TREFFER_PRO_SEITE, abbruch);
            case "alle Gebiete" -> repository.sucheOcrTextAlleGebiete(anfrage.begriff(), anfrage.art(),
                    anfrage.offset(), TREFFER_PRO_SEITE, abbruch);
            default -> {
                var treffer = repository.sucheOcrText(bandId, anfrage.begriff(), anfrage.art(),
                        anfrage.offset(), TREFFER_PRO_SEITE, abbruch);
                for (var t : treffer) {
                    t.setGebiet(gebiet);
                    t.setBandAnzeige(bandAnzeige);
                }
                yield treffer;
            }
        };
    }

    private record Suchanfrage(String begriff, String art, String bereich, Integer jahrVon, Integer jahrBis, int offset) {
        Suchanfrage mitOffset(int neuerOffset) {
            return new Suchanfrage(begriff, art, bereich, jahrVon, jahrBis, neuerOffset);
        }

        String status(int anzahl) {
            String zusatz = begriff + " | Bereich: " + bereich + " | Suchart: " + art;
            if (anzahl == 0) {
                return offset == 0 ? "Keine Treffer für: " + zusatz
                        : "Keine weiteren Treffer ab Treffer " + (offset + 1) + " für: " + zusatz;
            }
            return "Treffer " + (offset + 1) + "-" + (offset + anzahl) + " für: " + zusatz;
        }
    }

    private static void zeigeSuchhilfeDialog(Stage owner) {

        Stage hilfeDialog = new Stage();
        hilfeDialog.setTitle("Hilfe zur OCR-Suche");
        hilfeDialog.initOwner(owner);
        hilfeDialog.initModality(Modality.APPLICATION_MODAL);

        Label lblTitel = new Label("Hilfe zur OCR-Suche");
        lblTitel.setStyle("""
            -fx-font-size: 18px;
            -fx-font-weight: bold;
            -fx-text-fill: #2b2b2b;
            """);

        Label lblUntertitel = new Label(
                "Suchbereiche, Jahrbereich, Sucharten, Trefferblöcke und Wildcards"
        );

        lblUntertitel.setStyle("""
            -fx-font-size: 13px;
            -fx-text-fill: #666666;
            """);

        TextArea txtHilfe = new TextArea();
        txtHilfe.setEditable(false);
        txtHilfe.setWrapText(true);

        txtHilfe.setStyle("""
            -fx-font-family: 'Consolas';
            -fx-font-size: 13px;
            -fx-control-inner-background: #fffdf7;
            """);

        txtHilfe.setText(
                """
                Die OCR-Suche durchsucht:
        
                  • Original-OCR
                  • korrigierte OCR-Fassung
        
                Wenn eine korrigierte Fassung vorhanden ist, wird sie bevorzugt
                für Trefferanzeige, Textausschnitt und Markierung verwendet.
        
        
                SUCHBEREICHE
                ============================================================
        
                1) aktueller Band
                ------------------------------------------------------------
                Sucht nur im gerade geöffneten Band/Jahr.
        
                Diese Suche ist sinnvoll, wenn man gezielt im aktuell ausgewählten
                Band kontrollieren möchte.
        
        
                2) aktuelles Gebiet
                ------------------------------------------------------------
                Sucht in allen Bänden/Jahren des aktuell ausgewählten Gebietes.
        
                Beispiel:
                  Wenn als Gebiet Baden gewählt ist, wird über die Baden-Bände
                  gesucht.
        
        
                3) alle Gebiete
                ------------------------------------------------------------
                Sucht über alle erfassten Gebiete und Bände hinweg.
        
                Diese Suche ist besonders nützlich, wenn man nicht weiß, in welchem
                Gebiet oder Jahr ein Begriff vorkommt.
        
            
                JAHRBEREICH
                ============================================================

                Die Felder „Jahr von“ und „Jahr bis“ grenzen die Suche
                zeitlich ein.

                Der Jahrbereich wird derzeit bei der Suche im
                „aktuellen Gebiet“ berücksichtigt.

                Beispiele:

                  Jahr von: 1853
                  Jahr bis: 1855

                Die Suche berücksichtigt dann die Bände des aktuellen Gebietes,
                die in diesen Zeitraum fallen.

                Beide Jahresangaben müssen leer oder vierstellig sein.

                „Jahr von“ darf nicht größer als „Jahr bis“ sein.

                Bleibt eines der Felder leer, wird für diese Seite des
                Zeitraums keine Grenze verwendet.

                Beim Öffnen der OCR-Suche werden beide Felder zunächst mit
                dem Jahr des aktuell ausgewählten Bandes vorbelegt.

                
        
                SUCHARTEN
                ============================================================
        
                1) enthält
                ------------------------------------------------------------
                Findet den Suchbegriff irgendwo im OCR-Text.
        
                Beispiel:
                  Suchbegriff: könig
        
                Findet z. B.:
                  könig
                  königlich
                  königlichen
                  Königreich
        
        
                2) enthält alle Wörter
                ------------------------------------------------------------
                Findet OCR-Seiten, auf denen alle eingegebenen Suchwörter
                vorkommen.

                Die Wörter werden durch Leerzeichen getrennt.

                Beispiel:
                  Suchbegriff: Augsburg München

                Gefunden werden auch Seiten, auf denen die Wörter:

                  • in anderer Reihenfolge stehen
                  • weit auseinanderliegen
                  • mehrfach vorkommen

                Es können auch mehr als zwei Wörter eingegeben werden.

                Beispiel:
                  Augsburg München Nürnberg Bahnpost Grenze

                Alle Wörter müssen auf derselben OCR-Seite vorkommen.

                Sie müssen außerdem gemeinsam entweder:

                  • im Original-OCR oder
                  • in der korrigierten OCR-Fassung

                enthalten sein.

                Ein Wort nur im Original-OCR und ein anderes Wort nur in der
                korrigierten Fassung zählt nicht als Treffer.

                Nach dem Öffnen eines Treffers werden alle einzelnen
                Suchwörter im OCR-Fenster markiert.

                
                3) exakt
                ------------------------------------------------------------
                Findet den Suchbegriff als eigenes Wort oder genaue Phrase.
        
                Beispiel:
                  Suchbegriff: königlich
        
                Findet:
                  königlich
        
                Findet nicht:
                  königlichen
        
                Hinweis:
                  Diese Suchart ist gut, wenn ein Begriff nicht nur als Teil
                  eines längeren Wortes gefunden werden soll.
        
        
                4) beginnt mit
                ------------------------------------------------------------
                Findet Wörter, die mit dem Suchbegriff beginnen.
        
                Beispiel:
                  Suchbegriff: könig
        
                Findet z. B.:
                  könig
                  königlich
                  königlichen
                  Königreich
        
                Findet nicht:
                  großköniglich, wenn könig nicht am Wortanfang steht.
        
        
                5) endet mit
                ------------------------------------------------------------
                Findet Wörter, die mit dem Suchbegriff enden.
        
                Beispiel:
                  Suchbegriff: lich
        
                Findet z. B.:
                  königlich
                  amtlich
                  schriftlich
        
                Findet nicht:
                  lichter, weil nach lich noch weitere Buchstaben folgen.
        
        
                6) Wildcard
                ------------------------------------------------------------
                Erlaubt Platzhalter.
        
                  %   = beliebig viele Zeichen
                  _   = genau ein Zeichen
        
                Beispiele:
        
                  könig%
                  findet z. B. königlich, königlichen, Königreich
        
                  %lich
                  findet z. B. königlich, amtlich, schriftlich
        
                  k_nig%
                  findet z. B. könig..., wenn genau ein Zeichen zwischen
                  k und nig steht
        
        
                TREFFERBLÖCKE / PAGINIERUNG
                ============================================================
        
                Die OCR-Suche lädt Treffer blockweise.
        
                Standardmäßig werden bis zu 1000 Treffer angezeigt.
        
                Gibt es weitere Treffer, wird der Button aktiv:
        
                  Weitere Treffer →
        
                Damit wird der nächste Trefferblock geladen, zum Beispiel:
        
                  Treffer 1–1000 für: könig
                  Treffer 1001–2000 für: könig
                  Treffer 2001–3000 für: könig
        
                Mit dem Button
        
                  ← Vorherige Treffer
        
                kann man wieder zum vorherigen Trefferblock zurückblättern.
        
                Wenn weniger als 1000 Treffer im aktuellen Block gefunden werden,
                gibt es keinen weiteren Trefferblock und der Button „Weitere Treffer →“
                bleibt deaktiviert.
        
        
                STATUSANZEIGE
                ============================================================
        
                Die Statuszeile oberhalb der Trefferliste zeigt an, welcher Bereich
                gerade angezeigt wird.
        
                Beispiele:
        
                  Noch keine Suche gestartet.
        
                  Treffer 1–555 für: könig
        
                  Treffer 1–1000 für: könig
        
                  Treffer 1001–1800 für: könig
        
                  Keine Treffer für: könig
        
                  Keine weiteren Treffer ab Treffer 1001 für: könig
        
        
                WICHTIGE HINWEISE
                ============================================================
        
                • Bei Wildcard werden % und _ bewusst als Platzhalter verwendet.
        
                • Bei den anderen Sucharten werden % und _ wie normaler Text
                  behandelt.
        
                • Die Trefferliste zeigt, ob der Treffer im Original-OCR,
                  in der korrigierten Fassung oder in beiden Fassungen gefunden wurde.
        
                • Per Doppelklick auf einen Treffer springt Ordinata zur Seite
                  und markiert den gefundenen Begriff im OCR-Feld.
        
                • Bei Treffern aus anderen Gebieten oder Bänden wechselt Ordinata
                  automatisch in den passenden Kontext.
        
                • Mit den Pfeilbuttons im OCR-Bereich kann man bei mehreren
                  Treffern auf einer Seite vor- und zurückspringen.
                """
        );

        Button btnSchliessen = new Button("Schließen");
        btnSchliessen.setOnAction(e -> hilfeDialog.close());

        HBox buttonLeiste = new HBox(btnSchliessen);
        buttonLeiste.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);

        VBox root = new VBox(8, lblTitel, lblUntertitel, txtHilfe, buttonLeiste);
        root.setPadding(new Insets(14));
        root.setStyle("""
            -fx-background-color: #f8f5ef;
            """);

        VBox.setVgrow(txtHilfe, Priority.ALWAYS);

        Scene scene = new Scene(root, 760, 680);
        hilfeDialog.setScene(scene);
        hilfeDialog.showAndWait();
    }
}