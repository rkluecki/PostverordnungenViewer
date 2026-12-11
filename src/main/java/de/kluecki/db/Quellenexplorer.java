package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Dialogbausteine;

import de.kluecki.db.UI.gestaltung.Bereich;
import de.kluecki.db.UI.gestaltung.Stilklassen;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.model.Heft;
import de.kluecki.db.model.HeftEintrag;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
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
                    Button bearbeiten, Runnable schliessen, Node... kopfaktionen) {
        getStyleClass().add("ord-quellenexplorer");
        setMinHeight(0);
        Button ausblenden = Symbole.taste(Symbole.Linie.X, "Quellenexplorer schließen");
        ausblenden.setOnAction(e -> schliessen.run());
        Label geplant = new Label("Geplant");
        geplant.getStyleClass().add(Stilklassen.GEPLANT_ETIKETT);
        Bereich abschnitte = new Bereich("Abschnitte", new VBox(geplant));
        abschnitte.getStyleClass().add(Stilklassen.GEPLANT);
        abschnitte.setDisable(true);

        GridPane spalten = new GridPane();
        spalten.setHgap(8);
        for (int i = 0; i < 4; i++) {
            ColumnConstraints breite = new ColumnConstraints();
            breite.setPercentWidth(25);
            spalten.getColumnConstraints().add(breite);
        }
        spalten.addRow(0, spalte("Hefte", hefte, null),
                spalte("Hefteinträge", eintraege, filter), spalte("Inhaltseinheiten", inhalte, bearbeiten), abschnitte);
        for (var spalte : spalten.getChildren()) GridPane.setVgrow(spalte, Priority.ALWAYS);
        Bereich explorer = new Bereich("Quellenexplorer", spalten);
        explorer.getStyleClass().add("ord-explorer-kopf");
        var ordner = Symbole.linie(Symbole.Linie.FOLDER_OPEN);
        ordner.getStyleClass().add("ord-helles-symbol");
        explorer.getKopf().getChildren().addFirst(ordner);
        var aktionen = new java.util.ArrayList<>(java.util.List.of(kopfaktionen));
        aktionen.add(ausblenden);
        explorer.kopfMitUeberlauf(aktionen.toArray(Node[]::new));
        explorer.setMinHeight(0);
        VBox.setVgrow(explorer, Priority.ALWAYS);
        getChildren().add(explorer);
    }


    private static Bereich spalte(String text, TableView<?> liste, Control aktion) {
        liste.getStyleClass().add(Stilklassen.TABELLE);
        liste.setMinSize(0, 0);
        VBox inhalt = new VBox(4, liste);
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
        Dialogbausteine.tabelle(tabelle);
        for (TableColumn<T, String> spalte : spalten) {
            if ("Seiten".equals(spalte.getText()) || "Nr.".equals(spalte.getText())) {
                kompakt(spalte, spalte.getPrefWidth());
            } else {
                spalte.setMinWidth(45);
            }
        }
        return tabelle;
    }

    static void kompakt(TableColumn<?, ?> spalte, double breite) {
        spalte.setMinWidth(breite);
        spalte.setPrefWidth(breite);
        spalte.setMaxWidth(breite);
        spalte.setResizable(false);
    }

    static void zusatzspalten(TableView<?> tabelle, TableColumn<?, ?> typ, TableColumn<?, ?> datum) {
        kompakt(typ, 94);
        kompakt(datum, 88);
        typ.visibleProperty().bind(tabelle.widthProperty().greaterThanOrEqualTo(345));
        datum.visibleProperty().bind(tabelle.widthProperty().greaterThanOrEqualTo(430));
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
