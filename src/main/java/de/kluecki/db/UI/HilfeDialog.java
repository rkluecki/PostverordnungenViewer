package de.kluecki.db.UI;

import de.kluecki.db.Leseauftraege;
import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Fensterregeln;
import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.model.HilfeThema;
import de.kluecki.db.repository.HilfeRepository;
import de.kluecki.db.repository.HilfeRepository.HilfeInhalt;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.util.List;

public final class HilfeDialog {
    private static HilfeDialog aktuell;

    private final Stage stage = new Stage();
    private final HilfeRepository repository;
    private final Leseauftraege leseauftraege = new Leseauftraege(Platform::runLater, "Kurzhilfe");
    private final ListView<HilfeThema> themen = new ListView<>();
    private final BorderPane inhaltsbereich = new BorderPane();

    public static void show(Stage owner) {
        show(owner, new HilfeRepository());
    }

    static void show(Stage owner, HilfeRepository repository) {
        if (aktuell != null) {
            aktuell.stage.toFront();
            return;
        }

        var dialog = new HilfeDialog(owner, repository);
        aktuell = dialog;
        dialog.stage.setOnHidden(event -> {
            dialog.leseauftraege.close();
            aktuell = null;
        });
        try {
            dialog.stage.show();
            dialog.ladeStart();
        } catch (RuntimeException e) {
            dialog.stage.close();
            dialog.leseauftraege.close();
            aktuell = null;
            throw e;
        }
    }

    private HilfeDialog(Stage owner, HilfeRepository repository) {
        this.repository = repository;
        stage.setTitle("Hilfe");
        stage.initModality(Modality.WINDOW_MODAL);
        if (owner != null) stage.initOwner(owner);

        themen.setPrefWidth(250);
        themen.setCellFactory(liste -> new ListCell<>() {
            @Override
            protected void updateItem(HilfeThema item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.getTitel());
            }
        });

        var splitPane = new SplitPane(themen, inhaltsbereich);
        splitPane.setDividerPositions(0.3);
        var schliessen = new Button("Schließen");
        Dialogbausteine.aktion(schliessen, Symbole.Linie.X, false);
        schliessen.setCancelButton(true);
        schliessen.setOnAction(e -> stage.close());
        var root = new BorderPane(splitPane);
        root.setBottom(Dialogbausteine.aktionsleiste(schliessen));
        stage.setScene(new Scene(root));
        Fensterregeln.platziereStartfenster(stage, 900, 600, 450, 320);
    }

    private void ladeStart() {
        inhaltsbereich.setCenter(Listenzustand.laedt("Hilfe wird geladen …"));
        leseauftraege.lade(repository::ladeKurzhilfe, start -> {
            themen.getItems().setAll(start.themen());
            if (start.themen().isEmpty()) {
                inhaltsbereich.setCenter(Listenzustand.leer("Keine Hilfethemen vorhanden."));
                return;
            }

            themen.getSelectionModel().selectFirst();
            zeigeThema(start.themen().getFirst(), start.ersterInhalt());
            themen.getSelectionModel().selectedItemProperty().addListener((obs, alt, neu) -> ladeThema(neu));
        }, fehler -> inhaltsbereich.setCenter(Listenzustand.fehler(
                "Die Hilfe konnte nicht geladen werden.", this::ladeStart)));
    }

    private void ladeThema(HilfeThema thema) {
        if (thema == null) {
            leseauftraege.verwerfe();
            inhaltsbereich.setTop(null);
            inhaltsbereich.setCenter(Listenzustand.keineAuswahl("Bitte links ein Thema auswählen"));
            return;
        }

        setzeTitel(thema);
        inhaltsbereich.setCenter(Listenzustand.laedt("Thema wird geladen …"));
        leseauftraege.lade(pruefe -> repository.ladeKurzhilfeThema(thema.getHilfeThemaID(), pruefe),
                inhalt -> zeigeThema(thema, inhalt),
                fehler -> inhaltsbereich.setCenter(Listenzustand.fehler(
                        "Das Hilfethema konnte nicht geladen werden.", () -> ladeThema(thema))));
    }

    private void setzeTitel(HilfeThema thema) {
        var titel = new Label(thema.getTitel(), Symbole.linie(Symbole.Linie.BOOK_OPEN));
        titel.getStyleClass().add("ord-hilfe-kopf");
        titel.setWrapText(true);
        inhaltsbereich.setTop(titel);
    }

    private void zeigeThema(HilfeThema thema, List<HilfeInhalt> inhalt) {
        setzeTitel(thema);
        var schritte = new ListView<String>();

        var text = new StringBuilder();
        for (var eintrag : inhalt) {
            var schritt = eintrag.schritt();
            text.append(schritt.getReihenfolge()).append(". ").append(schritt.getText()).append("\n\n");
            for (var hinweis : eintrag.hinweise()) {
                text.append("      >>> ").append(hinweis.getTyp().toUpperCase()).append(": ")
                        .append(hinweis.getText()).append('\n');
            }
        }
        for (String zeile : text.toString().split("\n")) {
            if (!zeile.trim().isEmpty()) schritte.getItems().add(zeile);
        }

        schritte.setCellFactory(liste -> new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("ord-hilfe-schritt", "ord-hilfe-hinweis");
                setGraphic(null);
                setText(empty ? null : item);
                if (empty || item == null) return;

                setWrapText(true);
                if (item.matches("\\d+\\..*")) getStyleClass().add("ord-hilfe-schritt");
                if (item.stripLeading().startsWith(">>>")) {
                    getStyleClass().add("ord-hilfe-hinweis");
                    setGraphic(Symbole.linie(Symbole.Linie.INFO));
                }
            }
        });
        inhaltsbereich.setCenter(schritte);
    }
}
