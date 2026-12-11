package de.kluecki.db.UI;

import de.kluecki.db.UI.gestaltung.Datensatznavigation;
import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Fensterregeln;
import de.kluecki.db.UI.gestaltung.Symbole;

import de.kluecki.db.InhaltTabellenEintrag;
import de.kluecki.db.model.HeftEintrag;
import de.kluecki.db.repository.InhaltseinheitRepository;
import de.kluecki.db.repository.InhaltstypRepository;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import java.util.function.IntConsumer;
import de.kluecki.db.model.Inhaltstyp;


public class InhaltseinheitenWindow {

    private static TextField txtNr;
    private static TextField txtTitel;
    private static TextField txtSeiteVon;
    private static TextField txtSeiteBis;
    private static TextArea txtBeschreibung;
    private static ComboBox<Inhaltstyp> cmbTyp;

    public static void open(HeftEintrag heftEintrag, Runnable onChanged, IntConsumer onSeiteAuswaehlen) {

        txtNr = new TextField();
        txtNr.setEditable(false);
        txtNr.setFocusTraversable(false);
        txtTitel = new TextField();
        txtSeiteVon = new TextField();
        txtSeiteBis = new TextField();

        cmbTyp = new ComboBox<>();

        InhaltstypRepository inhaltstypRepository = new InhaltstypRepository();
        cmbTyp.getItems().addAll(inhaltstypRepository.findAllInhaltstypen());

        cmbTyp.setEditable(false);

        txtSeiteVon.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!newVal.matches("\\d*")) {
                txtSeiteVon.setText(newVal.replaceAll("[^\\d]", ""));
            }
        });

        txtSeiteBis.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!newVal.matches("\\d*")) {
                txtSeiteBis.setText(newVal.replaceAll("[^\\d]", ""));
            }
        });

        txtBeschreibung = new TextArea();

        txtNr.setOnAction(e -> txtTitel.requestFocus());
        txtTitel.setOnAction(e -> txtSeiteVon.requestFocus());
        txtSeiteVon.setOnAction(e -> txtSeiteBis.requestFocus());

        txtSeiteBis.focusedProperty().addListener((obs, alt, neu) -> {
            if (neu) {
                return;
            }

            String seiteVonText = txtSeiteVon.getText().trim();
            String seiteBisText = txtSeiteBis.getText().trim();

            if (seiteVonText.isEmpty() || seiteBisText.isEmpty()) {
                return;
            }

            int von = Integer.parseInt(seiteVonText);
            int bis = Integer.parseInt(seiteBisText);

            if (bis < von) {
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Hinweis");
                alert.setHeaderText(null);
                alert.setContentText("Seite bis darf nicht kleiner als Seite von sein.");
                alert.showAndWait();

                txtSeiteBis.clear();
                Platform.runLater(() -> txtSeiteBis.requestFocus());
            }
        });

        Stage stage = new Stage();
        stage.setTitle("Inhaltseinheiten");
        stage.initModality(Modality.APPLICATION_MODAL);

        Label lblKopf = new Label("HeftEintrag");
        lblKopf.getStyleClass().add("ord-fenstertitel");

        Label lblBetreff = new Label(heftEintrag.getTitel());

        String seitenText;
        if (heftEintrag.getSeiteBis() == null || heftEintrag.getSeiteBis().equals(heftEintrag.getSeiteVon())) {
            seitenText = "Seiten: " + heftEintrag.getSeiteVon();
        } else {
            seitenText = "Seiten: " + heftEintrag.getSeiteVon() + " - " + heftEintrag.getSeiteBis();
        }

        Label lblSeiten = new Label(seitenText);

        VBox topBox = new VBox(6, lblKopf, lblBetreff, lblSeiten);
        topBox.setPadding(new Insets(10));

        Label lblListe = new Label("Inhalt");
        lblListe.getStyleClass().add("ord-feldtitel");

        TableView<InhaltTabellenEintrag> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        ObservableList<InhaltTabellenEintrag> daten = FXCollections.observableArrayList();
        InhaltseinheitRepository repository = new InhaltseinheitRepository();

        // ORD-REST-04 (ORD-085): bei Lesefehler nicht mit leerer Liste oeffnen
        if (!ladeNeu(daten, repository, heftEintrag.getHeftEintragID())) {
            return;
        }

        TableColumn<InhaltTabellenEintrag, String> colNr = new TableColumn<>("Nr.");
        TableColumn<InhaltTabellenEintrag, String> colTitel = new TableColumn<>("Titel");
        TableColumn<InhaltTabellenEintrag, String> colSeiten = new TableColumn<>("Seite");
        TableColumn<InhaltTabellenEintrag, String> colTyp = new TableColumn<>("Typ");

        colNr.setPrefWidth(45);
        colSeiten.setPrefWidth(110);
        colTyp.setPrefWidth(120);
        colTitel.setPrefWidth(220);

        colTitel.setMinWidth(200);
        colTitel.setMaxWidth(Double.MAX_VALUE);
        colTitel.setResizable(true);

        colTitel.prefWidthProperty().bind(
                table.widthProperty()
                        .subtract(colNr.widthProperty())
                        .subtract(colSeiten.widthProperty())
                        .subtract(colTyp.widthProperty())
                        .subtract(10)
        );

        colNr.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().getNrAnzeige()));

        colTitel.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().getTitel()));

        colSeiten.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().getSeite()));

        colTyp.setCellValueFactory(data ->
                        new SimpleStringProperty(
                                data.getValue().getTyp() != null
                                        ? data.getValue().getTyp().getBezeichnung()
                                        : ""
                        )
        );

        table.getColumns().addAll(colNr, colTitel, colSeiten, colTyp);

        table.setRowFactory(tv -> {
            TableRow<InhaltTabellenEintrag> row = new TableRow<>();

            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    txtTitel.requestFocus();
                }
            });

            return row;
        });

        Dialogbausteine.tabelle(table);
        table.setItems(daten);

        txtNr.setText(ermittleNaechsteNr(table));
        java.util.function.Supplier<java.util.List<Object>> formulierterStand = () ->
                Datensatznavigation.stand(txtNr, txtTitel, txtSeiteVon, txtSeiteBis, cmbTyp, txtBeschreibung);
        var ausgang = new java.util.concurrent.atomic.AtomicReference<>(formulierterStand.get());
        java.util.function.BooleanSupplier wechselErlaubt = () ->
                ausgang.get().equals(formulierterStand.get()) || Datensatznavigation.verwerfen(stage);
        var stelleAuswahlWiederHer = new java.util.concurrent.atomic.AtomicBoolean();
        var navigation = new Datensatznavigation<>(table::getItems,
                table.getSelectionModel()::getSelectedItem, ziel -> {
                    table.getSelectionModel().select(ziel);
                    table.scrollTo(ziel);
                }, () -> true);
        daten.addListener((javafx.collections.ListChangeListener<InhaltTabellenEintrag>) c ->
                Platform.runLater(navigation::aktualisiere));

        table.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> {
            navigation.aktualisiere();
            if (neu == null || stelleAuswahlWiederHer.get()) return;
            if (!wechselErlaubt.getAsBoolean()) {
                stelleAuswahlWiederHer.set(true);
                try {
                    if (alt == null) table.getSelectionModel().clearSelection();
                    else table.getSelectionModel().select(alt);
                } finally {
                    stelleAuswahlWiederHer.set(false);
                    navigation.aktualisiere();
                }
                return;
            }

            txtNr.setText(neu.getNr() == null ? "" : neu.getNr());   // ORD-REST-03b: ohne Nr. = leer
            txtTitel.setText(neu.getTitel());
            System.out.println("DB Typ: [" + neu.getTyp() + "]");
            cmbTyp.setValue(neu.getTyp());
            txtBeschreibung.setText(neu.getBeschreibung());

            txtSeiteVon.setText(String.valueOf(neu.getSeiteVon()));

            if (neu.getSeiteBis() != null) {
                txtSeiteBis.setText(String.valueOf(neu.getSeiteBis()));
            } else {
                txtSeiteBis.clear();
            }

            ausgang.set(formulierterStand.get());
            if (onSeiteAuswaehlen != null) {
                String seiteText = txtSeiteVon.getText().trim();
                if (!seiteText.isEmpty()) {
                    onSeiteAuswaehlen.accept(Integer.parseInt(seiteText));
                }
            }
        });

        VBox leftBox = new VBox(8, lblListe, table);
        leftBox.setPadding(new Insets(10));
        VBox.setVgrow(table, Priority.ALWAYS);

        Label lblBearbeitungMitte = new Label("Details");
        lblBearbeitungMitte.getStyleClass().add("ord-feldtitel");

        Label lblNr = new Label("Nr:");
        Label lblTitelFeld = new Label("Titel:");
        Label lblSeiteVon = new Label("Seite von:");
        Label lblSeiteBis = new Label("Seite bis:");
        Label lblTyp = new Label("Typ:");
        Label lblBeschreibung = new Label("Beschreibung:");

        txtBeschreibung.setPrefHeight(120);

        Button btnOCR = new Button("OCR-Text");
        Button btnNeu = new Button("Neu");
        Button btnSpeichern = new Button("Speichern");
        Button btnLoeschen = new Button("Löschen");

        // ORD-SEC-01: Speichern und Löschen im aktuellen Betriebsmodus sperren
        btnSpeichern.setDisable(
                !de.kluecki.ordinata.security.Schreibschutz.istErlaubt(
                        de.kluecki.ordinata.security.Schreibeinstieg.INHALT_ANLEGEN)
                && !de.kluecki.ordinata.security.Schreibschutz.istErlaubt(
                        de.kluecki.ordinata.security.Schreibeinstieg.INHALT_AENDERN));
        btnLoeschen.setDisable(
                !de.kluecki.ordinata.security.Schreibschutz.istErlaubt(
                        de.kluecki.ordinata.security.Schreibeinstieg.INHALT_LOESCHEN));

        btnNeu.setOnAction(e -> {
            if (!wechselErlaubt.getAsBoolean()) return;
            table.getSelectionModel().clearSelection();

            txtNr.setText(ermittleNaechsteNr(table));

            txtTitel.clear();
            txtSeiteVon.clear();
            txtSeiteBis.clear();

            cmbTyp.getSelectionModel().clearSelection();

            txtBeschreibung.clear();
            ausgang.set(formulierterStand.get());

            Platform.runLater(() -> txtTitel.requestFocus());
        });

        btnSpeichern.setOnAction(e -> {

            String nr = txtNr.getText().trim();
            String titel = txtTitel.getText().trim();
            String seiteVon = txtSeiteVon.getText().trim();
            String seiteBis = txtSeiteBis.getText().trim();

            if (nr.isEmpty()) {
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Hinweis");
                alert.setHeaderText(null);
                alert.setContentText("Bitte eine Nummer eingeben.");
                alert.showAndWait();
                return;
            }

            if (!nr.matches("\\d+")) {
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Hinweis");
                alert.setHeaderText(null);
                alert.setContentText("Die Nummer muss numerisch sein.");
                alert.showAndWait();
                return;
            }

            if (!seiteBis.isEmpty()) {
                int von = Integer.parseInt(seiteVon);
                int bis = Integer.parseInt(seiteBis);

                if (bis < von) {
                    Alert alert = new Alert(Alert.AlertType.WARNING);
                    alert.setTitle("Hinweis");
                    alert.setHeaderText(null);
                    alert.setContentText("Seite bis darf nicht kleiner als Seite von sein.");
                    alert.showAndWait();

                    txtSeiteBis.requestFocus();
                    return;
                }
            }

            Inhaltstyp typ = cmbTyp.getValue();
            String beschreibung = txtBeschreibung.getText().trim();

            if (titel.isEmpty()) {
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Hinweis");
                alert.setHeaderText(null);
                alert.setContentText("Bitte einen Titel eingeben.");
                alert.showAndWait();
                return;
            }

            if (typ == null) {
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Hinweis");
                alert.setHeaderText(null);
                alert.setContentText("Bitte einen Typ auswählen.");
                alert.showAndWait();
                cmbTyp.requestFocus();
                return;
            }

            if (seiteVon.isEmpty()) {
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Hinweis");
                alert.setHeaderText(null);
                alert.setContentText("Bitte Seite von eingeben.");
                alert.showAndWait();
                return;
            }

            int lfdNr = Integer.parseInt(nr);
            int inhaltstypId = typ.getInhaltstypID();
            int seiteVonInt = Integer.parseInt(seiteVon);

            Integer seiteBisInt = null;
            if (!seiteBis.isEmpty()) {
                seiteBisInt = Integer.parseInt(seiteBis);
            }

            int heftVon = heftEintrag.getSeiteVon();
            int heftBis = heftEintrag.getSeiteBis();

            if (seiteVonInt < heftVon) {

                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Hinweis");
                alert.setHeaderText(null);
                alert.setContentText(
                        "Seite liegt vor dem HeftEintrag Bereich.\n" +
                                "Erlaubt: " + heftVon + " - " + heftBis
                );

                alert.showAndWait();
                return;
            }

            if (seiteBisInt != null && seiteBisInt > heftBis) {

                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Hinweis");
                alert.setHeaderText(null);
                alert.setContentText(
                        "Seite liegt hinter dem HeftEintrag Bereich.\n" +
                                "Erlaubt: " + heftVon + " - " + heftBis
                );

                alert.showAndWait();
                return;
            }

            String seite = seiteVon;
            if (!seiteBis.isEmpty()) {
                if (seiteVon.equals(seiteBis)) {
                    seite = seiteVon;
                } else {
                    seite = seiteVon + "-" + seiteBis;
                }
            }

            InhaltTabellenEintrag aktuellBearbeitet =
                    table.getSelectionModel().getSelectedItem();

            for (InhaltTabellenEintrag eintrag : table.getItems()) {

                if (eintrag == aktuellBearbeitet) {
                    continue;
                }

                String vorhandeneSeite = eintrag.getSeite();

                int vorhandenVon;
                int vorhandenBis;

                if (vorhandeneSeite.contains("-")) {

                    String[] teile = vorhandeneSeite.split("-");

                    vorhandenVon = Integer.parseInt(teile[0].trim());
                    vorhandenBis = Integer.parseInt(teile[1].trim());

                } else {

                    vorhandenVon = Integer.parseInt(vorhandeneSeite);
                    vorhandenBis = vorhandenVon;
                }

                int neuVon = seiteVonInt;
                int neuBis = seiteBisInt != null ? seiteBisInt : seiteVonInt;

                boolean ueberschneidung =
                        neuVon < vorhandenBis &&
                                neuBis > vorhandenVon;


                if (ueberschneidung) {

                    Alert alert = new Alert(Alert.AlertType.WARNING);
                    alert.setTitle("Hinweis");
                    alert.setHeaderText(null);
                    alert.setContentText(
                            "Überschneidung mit Inhalt Nr. "
                                    + eintrag.getNrAnzeige()
                                    + " (" + eintrag.getSeite() + ")"
                    );

                    alert.showAndWait();

                    return;
                }
            }

            for (InhaltTabellenEintrag eintrag : table.getItems()) {
                if (eintrag == aktuellBearbeitet) {
                    continue;
                }

                if (nr.equals(eintrag.getNr())) {
                    Alert alert = new Alert(Alert.AlertType.WARNING);
                    alert.setTitle("Hinweis");
                    alert.setHeaderText(null);
                    alert.setContentText("Diese Nummer existiert bereits.");
                    alert.showAndWait();
                    return;
                }
            }

            // ORD-REST-03: Aendern nur mit eindeutiger ID aus der Datenbank, nie ueber die Nummer
            if (aktuellBearbeitet != null && !hatIdentitaet(aktuellBearbeitet)) {
                zeigeOhneIdentitaet();
                return;
            }

            // ORD-SEC-02b (ORD-021): Tabelle erst nach nachgewiesener Speicherung aendern;
            // bei Fehler bleiben die Eingaben im Formular erhalten.
            try {
                if (aktuellBearbeitet == null) {
                    repository.insert(
                            heftEintrag.getHeftEintragID(),
                            lfdNr,
                            titel,
                            inhaltstypId,
                            seiteVonInt,
                            seiteBisInt,
                            beschreibung
                    );
                } else {
                    repository.update(
                            aktuellBearbeitet.getInhaltseinheitId(),
                            heftEintrag.getHeftEintragID(),
                            aktuellBearbeitet.getLfdNrWert(),
                            lfdNr,
                            titel,
                            inhaltstypId,
                            seiteVonInt,
                            seiteBisInt,
                            beschreibung
                    );
                }
            } catch (RuntimeException schreibfehler) {
                SchreibfehlerAnzeige.zeige(table.getScene() != null ? table.getScene().getWindow() : null,
                        "Inhaltseintrag speichern", schreibfehler);
                if (!SchreibfehlerAnzeige.istGespeichert(schreibfehler)) {
                    return;
                }
            }

            ausgang.set(formulierterStand.get());
            if (onChanged != null) {
                onChanged.run();
            }

            if (aktuellBearbeitet == null) {
                // ORD-REST-03: neu laden, damit auch der neue Eintrag seine Datenbank-ID traegt
                if (!ladeNeu(daten, repository, heftEintrag.getHeftEintragID())) {
                    // ORD-REST-04: gespeichert, aber Liste nicht lesbar - nicht mit veralteter Liste weiterarbeiten
                    stage.close();
                    return;
                }

                table.getSelectionModel().clearSelection();

                txtNr.setText(ermittleNaechsteNr(table));
                txtTitel.clear();
                txtSeiteVon.clear();
                txtSeiteBis.clear();
                cmbTyp.setValue(null);
                txtBeschreibung.clear();

                Platform.runLater(() -> txtTitel.requestFocus());
            } else{

                aktuellBearbeitet.setNr(nr);
                aktuellBearbeitet.setTitel(titel);
                aktuellBearbeitet.setSeite(seite);
                aktuellBearbeitet.setSeiteVon(seiteVonInt);
                aktuellBearbeitet.setSeiteBis(seiteBisInt);
                aktuellBearbeitet.setTyp(typ);
                aktuellBearbeitet.setBeschreibung(beschreibung);

                // ORD-REST-03: Reihenfolge nach (ggf. geaenderter) Nummer, Auswahl bleibt am selben Datensatz
                FXCollections.sort(daten, REIHENFOLGE);
                table.getSelectionModel().select(aktuellBearbeitet);
                table.refresh();
            }
            ausgang.set(formulierterStand.get());
            navigation.aktualisiere();
        });

        btnLoeschen.setOnAction(e -> {
            InhaltTabellenEintrag ausgewaehlt =
                    table.getSelectionModel().getSelectedItem();

            if (ausgewaehlt == null) {
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Hinweis");
                alert.setHeaderText(null);
                alert.setContentText("Bitte zuerst einen Eintrag auswählen.");
                alert.showAndWait();
                return;
            }

            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Löschen");
            confirm.setHeaderText(null);
            confirm.setContentText("Eintrag wirklich löschen?");

            if (!hatIdentitaet(ausgewaehlt)) {
                zeigeOhneIdentitaet();
                return;
            }

            if (confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {

                Integer lfdNr = ausgewaehlt.getLfdNrWert();   // ORD-REST-03b: null = ohne Nr.

                try {
                    // ORD-REST-03: genau dieser Datensatz (ID), Hefteintrag und angezeigte Nummer werden geprueft
                    repository.delete(
                            ausgewaehlt.getInhaltseinheitId(),
                            heftEintrag.getHeftEintragID(),
                            lfdNr
                    );
                } catch (RuntimeException schreibfehler) {
                    // ORD-SEC-02b (ORD-053): z. B. abhaengige Personen-/Ortsbezuege (FK) - nicht als erledigt behandeln
                    SchreibfehlerAnzeige.zeige(table.getScene() != null ? table.getScene().getWindow() : null,
                            "Inhaltseintrag löschen", schreibfehler);
                    if (!SchreibfehlerAnzeige.istGespeichert(schreibfehler)) {
                        return;
                    }
                }

                if (onChanged != null) {
                    onChanged.run();
                }

                ausgang.set(formulierterStand.get());
                daten.remove(ausgewaehlt);
                table.getSelectionModel().clearSelection();

                txtNr.setText(ermittleNaechsteNr(table));
                txtTitel.clear();
                txtSeiteVon.clear();
                txtSeiteBis.clear();
                cmbTyp.setValue(null);
                txtBeschreibung.clear();
                ausgang.set(formulierterStand.get());
            }
        });

        Dialogbausteine.aktion(btnNeu, Symbole.Linie.PLUS, false);
        Dialogbausteine.aktion(btnSpeichern, Symbole.Linie.SAVE, true);
        Dialogbausteine.aktion(btnLoeschen, Symbole.Linie.TRASH_2, false);
        Dialogbausteine.aktion(btnOCR, Symbole.Linie.FILE_TEXT, false);
        var buttonBox = Dialogbausteine.aktionsleiste(btnOCR, btnNeu, btnLoeschen, btnSpeichern);

        VBox rightBox = new VBox(
                6,
                lblBearbeitungMitte,
                lblNr, txtNr,
                lblTitelFeld, txtTitel,
                lblSeiteVon, txtSeiteVon,
                lblSeiteBis, txtSeiteBis,
                lblTyp, cmbTyp,
                lblBeschreibung, txtBeschreibung
        );

        rightBox.getStyleClass().add("ord-formular");
        var rollen = new javafx.scene.control.ScrollPane(rightBox);
        rollen.setFitToWidth(true);
        var bearbeitung = new BorderPane(rollen, navigation.leiste(), null, buttonBox, null);

        SplitPane splitPane = new SplitPane();
        splitPane.getItems().addAll(leftBox, bearbeitung);
        splitPane.setDividerPositions(0.5);

        BorderPane root = new BorderPane();
        root.setTop(topBox);
        root.setCenter(splitPane);

        Scene scene = new Scene(root, 1100, 700);

        stage.setOnCloseRequest(e -> {
            if (!wechselErlaubt.getAsBoolean()) e.consume();
        });
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                stage.fireEvent(new javafx.stage.WindowEvent(stage, javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST));
                e.consume();
            }
        });

        stage.setScene(scene);
        Fensterregeln.platziereStartfenster(stage, 1100, 700, 760, 500);
        stage.showAndWait();
    }

    /** ORD-REST-03: Anzeige- und Bearbeitungsreihenfolge nach laufender Nummer, bei Gleichstand nach ID. */
    static final java.util.Comparator<InhaltTabellenEintrag> REIHENFOLGE = java.util.Comparator
            .comparingInt((InhaltTabellenEintrag e) -> e.getNr() != null && e.getNr().matches("\\d+")
                    ? Integer.parseInt(e.getNr()) : Integer.MAX_VALUE)
            .thenComparing(InhaltTabellenEintrag::getInhaltseinheitId,
                    java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()));

    /**
     * ORD-REST-03: Ein Eintrag ist nur mit Datenbank-ID aenderbar/loeschbar. ORD-REST-03b: Eine fehlende Nummer
     * (SQL NULL) ist zulaessig und wird als "ohne Nr." geprueft; eine vorhandene muss numerisch sein.
     */
    static boolean hatIdentitaet(InhaltTabellenEintrag e) {
        return e != null && e.getInhaltseinheitId() != null && e.getInhaltseinheitId() > 0
                && (e.getNr() == null || e.getNr().matches("\\d+"));
    }

    private static void zeigeOhneIdentitaet() {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Hinweis");
        alert.setHeaderText(null);
        alert.setContentText("Der Eintrag ist nicht eindeutig bestimmt. Bitte das Fenster schließen und neu öffnen.");
        alert.showAndWait();
    }

    /** ORD-REST-04 (ORD-085): false bei Lesefehler; die Liste ist dann leer und der Fehler wurde gemeldet. */
    private static boolean ladeNeu(ObservableList<InhaltTabellenEintrag> daten, InhaltseinheitRepository repository,
                                   int heftEintragId) {
        RuntimeException fehler = ersetze(daten, () -> repository.findByHeftEintragId(heftEintragId));
        if (fehler == null) {
            return true;
        }
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Inhalt");
        alert.setHeaderText("Die Inhaltseinträge konnten nicht geladen werden.");
        alert.setContentText(fehler.getMessage() + "\n\nBitte das Fenster später erneut öffnen.");
        alert.showAndWait();
        return false;
    }

    /**
     * ORD-REST-04: ersetzt den Listeninhalt durch das Leseergebnis. Bei Lesefehler wird die Liste geleert
     * (keine veralteten Eintraege) und der Fehler zurueckgegeben; sonst null.
     */
    static RuntimeException ersetze(ObservableList<InhaltTabellenEintrag> daten,
                                    java.util.function.Supplier<java.util.List<InhaltTabellenEintrag>> lader) {
        try {
            daten.setAll(lader.get());
            return null;
        } catch (RuntimeException e) {
            daten.clear();
            return de.kluecki.db.Lesefehler.alsAusnahme("Inhaltseinträge", e);
        }
    }

    private static String ermittleNaechsteNr(TableView<InhaltTabellenEintrag> table) {
        int maxNr = 0;

        for (InhaltTabellenEintrag eintrag : table.getItems()) {
            String nrText = eintrag.getNr();

            if (nrText != null && nrText.matches("\\d+")) {
                int nr = Integer.parseInt(nrText);
                if (nr > maxNr) {
                    maxNr = nr;
                }
            }
        }

        return String.valueOf(maxNr + 1);
    }
}