package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Bereich;
import de.kluecki.db.UI.gestaltung.Stilklassen;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.function.Function;

/** Enthält die Explorer-Ansicht. Auswahl, Leseaufträge und Aktionen gehören dem Arbeitsplatz. */
final class Quellenexplorer extends VBox {
    Quellenexplorer(TableView<Heft> hefte, TableView<HeftEintrag> eintraege,
                    TableView<InhaltTabellenEintrag> inhalte, ComboBox<String> filter,
                    Button bearbeiten, Runnable schliessen) {
        getStyleClass().add("ord-quellenexplorer");
        setMinHeight(0);
        Button ausblenden = new Button("Schließen");
        ausblenden.setOnAction(e -> schliessen.run());
        Label geplant = new Label("Geplant");
        geplant.getStyleClass().add(Stilklassen.GEPLANT_ETIKETT);
        Bereich abschnitte = new Bereich("Abschnitte", new VBox(geplant));
        abschnitte.getStyleClass().add(Stilklassen.GEPLANT);
        abschnitte.setDisable(true);

        GridPane spalten = new GridPane();
        spalten.setHgap(6);
        for (int i = 0; i < 4; i++) {
            ColumnConstraints breite = new ColumnConstraints();
            breite.setPercentWidth(25);
            spalten.getColumnConstraints().add(breite);
        }
        spalten.addRow(0, spalte("Hefte", hefte, null),
                spalte("Hefteinträge", eintraege, filter), spalte("Inhaltseinheiten", inhalte, bearbeiten), abschnitte);
        for (var spalte : spalten.getChildren()) GridPane.setVgrow(spalte, Priority.ALWAYS);
        Bereich explorer = new Bereich("Quellenexplorer", Symbole.Symbol.DOKUMENT, spalten);
        explorer.kopfRechts(ausblenden);
        explorer.setMinHeight(0);
        VBox.setVgrow(explorer, Priority.ALWAYS);
        getChildren().add(explorer);
    }

    static SplitPane angedockt(Node dokument, Quellenexplorer explorer, ToggleButton schalter) {
        SplitPane arbeitsbereich = new SplitPane(dokument);
        arbeitsbereich.setOrientation(Orientation.VERTICAL);
        schalter.setSelected(false);
        schalter.selectedProperty().addListener((obs, alt, offen) -> {
            if (offen) {
                arbeitsbereich.getItems().add(explorer);
                arbeitsbereich.setDividerPositions(0.70);
            } else {
                arbeitsbereich.getItems().remove(explorer);
            }
        });
        return arbeitsbereich;
    }

    private static Bereich spalte(String text, TableView<?> liste, Control aktion) {
        liste.getStyleClass().add(Stilklassen.TABELLE);
        liste.setMinSize(0, 0);
        VBox inhalt = new VBox(3, liste);
        inhalt.getStyleClass().add("ord-explorertabelle");
        VBox.setVgrow(liste, Priority.ALWAYS);
        if (aktion != null) inhalt.getChildren().add(new ToolBar(aktion));
        Bereich bereich = new Bereich(text, inhalt);
        bereich.setMinSize(0, 0);
        bereich.setAnzahl(liste.getItems().size());
        liste.getItems().addListener((javafx.beans.InvalidationListener) aenderung ->
                bereich.setAnzahl(liste.getItems().size()));
        return bereich;
    }

    @SafeVarargs
    static <T> TableView<T> tabelle(TableColumn<T, String>... spalten) {
        TableView<T> tabelle = new TableView<>();
        tabelle.setFixedCellSize(28);
        tabelle.getColumns().addAll(spalten);
        tabelle.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        return tabelle;
    }

    static <T> TableColumn<T, String> spalte(String titel, double breite, Function<T, String> text) {
        TableColumn<T, String> spalte = new TableColumn<>(titel);
        spalte.setPrefWidth(breite);
        spalte.setSortable(false);
        spalte.setCellValueFactory(zeile -> new ReadOnlyStringWrapper(text.apply(zeile.getValue())));
        spalte.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String wert, boolean leer) {
                super.updateItem(wert, leer);
                setText(leer ? null : wert);
                setTooltip(leer || wert == null || wert.isBlank() ? null : new Tooltip(wert));
            }
        });
        return spalte;
    }
}
