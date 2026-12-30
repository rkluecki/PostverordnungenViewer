package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.UI.gestaltung.Stilklassen;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.recherche.Fundstelle;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Path;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.List;

/**
 * ORD-R05.2: lesender Trefferkontext. Alle Fundstellen erscheinen als Markierung hinter dem Text
 * ({@code TextFlow}, Designhandbuch §9 – Mehrfachmarkierung nur in der Lesedarstellung); die aktuelle
 * Fundstelle ist zusätzlich umrandet und wird in den sichtbaren Bereich gerollt.
 */
final class Trefferkontext extends VBox {

    private final Label pfad = new Label();
    private final Label fassung = new Label();
    private final Label grund = new Label();
    private final Label position = new Label();
    private final Button zurueck = Symbole.taste(Symbole.Linie.CHEVRON_LEFT, "Vorherige Fundstelle");
    private final Button weiter = Symbole.taste(Symbole.Linie.CHEVRON_RIGHT, "Nächste Fundstelle");
    private final TextFlow text = new TextFlow();
    private final Pane markierungen = new Pane();
    private final ScrollPane rollen;
    private final StackPane inhalt = new StackPane();
    private List<Fundstelle> fundstellen = List.of();
    private int aktuell = -1;
    private boolean markierungenVeraltet;
    private boolean rollenAusstehend;

    Trefferkontext() {
        getStyleClass().add("ord-trefferkontext");
        pfad.getStyleClass().add("ord-kontext-pfad");
        pfad.setMinWidth(0);
        fassung.getStyleClass().add(Stilklassen.HINWEIS);
        grund.getStyleClass().add(Stilklassen.HINWEIS);
        grund.setWrapText(true);
        position.getStyleClass().add(Stilklassen.HINWEIS);
        position.setMinWidth(Region.USE_PREF_SIZE);
        zurueck.setOnAction(e -> blaettere(-1));
        weiter.setOnAction(e -> blaettere(1));

        Region abstand = new Region();
        HBox.setHgrow(abstand, Priority.ALWAYS);
        ToolBar navigation = new ToolBar(fassung, abstand, position, zurueck, weiter);
        navigation.getStyleClass().add("ord-kontext-navigation");

        markierungen.setMouseTransparent(true);
        text.getStyleClass().add("ord-kontext-textfluss");
        StackPane flaeche = new StackPane(markierungen, text) {
            @Override
            protected void layoutChildren() {
                super.layoutChildren();
                if (markierungenVeraltet) {
                    zeichneMarkierungen();
                }
            }
        };
        flaeche.setAlignment(Pos.TOP_LEFT);
        flaeche.getStyleClass().add("ord-kontext-flaeche");
        text.layoutBoundsProperty().addListener((obs, alt, neu) -> {
            markierungenVeraltet = true;
            flaeche.requestLayout();
        });
        rollen = new ScrollPane(flaeche);
        rollen.setFitToWidth(true);
        rollen.getStyleClass().add("ord-kontext-rollen");

        VBox.setVgrow(inhalt, Priority.ALWAYS);
        getChildren().addAll(pfad, grund, navigation, inhalt);
        leer("Treffer auswählen, um den Kontext zu sehen.");
    }

    /** Text mit allen Fundstellen, zuerst Stelle {@code beginn}; {@code lesetext} wählt die Schrift der OCR-Lesedarstellung. */
    void zeige(String pfadText, String fassungText, String inhaltText, List<Fundstelle> stellen, int beginn,
               boolean lesetext) {
        pfad.setText(pfadText);
        fassung.setText(fassungText);
        String volltext = inhaltText == null ? "" : inhaltText;
        fundstellen = List.copyOf(stellen);
        List<Node> teile = new ArrayList<>();
        int bisher = 0;
        for (Fundstelle stelle : fundstellen) {
            if (stelle.start() < bisher || stelle.ende() > volltext.length()) {
                continue;   // überlappende Fundstellen („alle Wörter“) bleiben im Textfluss ungeteilt
            }
            teile.add(textteil(volltext.substring(bisher, stelle.start()), lesetext, false));
            teile.add(textteil(volltext.substring(stelle.start(), stelle.ende()), lesetext, true));
            bisher = stelle.ende();
        }
        teile.add(textteil(volltext.substring(bisher), lesetext, false));
        text.getChildren().setAll(teile);
        aktuell = fundstellen.isEmpty() ? -1 : beginn;
        aktualisiereNavigation();
        inhalt.getChildren().setAll(rollen);
        rollen.setVvalue(0);
        markierungenVeraltet = true;
        rollenAusstehend = true;
        text.requestLayout();
    }

    void laedt(String meldung) {
        zustand(Listenzustand.laedt(meldung));
    }

    void fehler(String meldung) {
        zustand(Listenzustand.fehler(meldung, null));
    }

    void leer(String meldung) {
        zustand(Listenzustand.keineAuswahl(meldung));
    }

    private void zustand(Node platzhalter) {
        pfad.setText("");
        fassung.setText("");
        fundstellen = List.of();
        aktuell = -1;
        text.getChildren().clear();
        markierungen.getChildren().clear();
        aktualisiereNavigation();
        inhalt.getChildren().setAll(platzhalter);
    }

    private static Text textteil(String inhalt, boolean lesetext, boolean fundstelle) {
        Text teil = new Text(inhalt);
        teil.getStyleClass().add(lesetext ? "ord-kontext-lesetext" : "ord-kontext-titeltext");
        if (fundstelle) {
            teil.getStyleClass().add("ord-kontext-fundstelle");
        }
        return teil;
    }

    private void blaettere(int richtung) {
        if (fundstellen.isEmpty()) {
            return;
        }
        aktuell = Math.floorMod(aktuell + richtung, fundstellen.size());
        aktualisiereNavigation();
        markierungenVeraltet = true;
        rollenAusstehend = true;
        text.getParent().requestLayout();
    }

    private void aktualisiereNavigation() {
        int anzahl = fundstellen.size();
        position.setText(anzahl == 0 ? (text.getChildren().isEmpty() ? "" : "Keine Fundstelle im angezeigten Text")
                : "Fundstelle " + (aktuell + 1) + " / " + anzahl);
        grund.setText(anzahl == 0 ? "" : "Suchgrund: " + fundstellen.get(aktuell).suchgrund());
        zurueck.setDisable(anzahl < 2);
        weiter.setDisable(anzahl < 2);
    }

    private void zeichneMarkierungen() {
        markierungenVeraltet = false;
        List<Node> pfade = new ArrayList<>();
        Path aktuellerPfad = null;
        for (int i = 0; i < fundstellen.size(); i++) {
            Fundstelle stelle = fundstellen.get(i);
            Path form = new Path(text.rangeShape(stelle.start(), stelle.ende()));
            form.getStyleClass().add("ord-kontext-markierung");
            switch (stelle.klasse()) {
                case VERMUTET -> form.getStyleClass().add("ord-kontext-markierung-vermutet");
                case VARIANTE -> form.getStyleClass().add("ord-kontext-markierung-variante");
                case NAEHERUNG -> form.getStyleClass().add("ord-kontext-markierung-naeherung");
                default -> { }
            }
            if (i == aktuell) {
                form.getStyleClass().add("ord-kontext-markierung-aktuell");
                aktuellerPfad = form;
            }
            pfade.add(form);
        }
        markierungen.getChildren().setAll(pfade);
        markierungen.applyCss();   // im Layoutdurchlauf entstanden: Gestaltung sofort, nicht erst im nächsten Puls
        if (rollenAusstehend && aktuellerPfad != null && text.getHeight() > 0) {
            rollenAusstehend = false;
            double sichtbar = rollen.getViewportBounds().getHeight();
            double ueberstand = text.getHeight() - sichtbar;
            if (ueberstand > 0) {
                double ziel = aktuellerPfad.getBoundsInParent().getMinY() - sichtbar / 3;
                rollen.setVvalue(Math.clamp(ziel / ueberstand, 0, 1));
            }
        }
    }

    // ---------------------------------------------------------------- Prüfzugriffe (Tests)

    String suchgrund() {
        return grund.getText();
    }

    int anzahlMarkierungen() {
        return markierungen.getChildren().size();
    }

    int aktuelleFundstelle() {
        return aktuell;
    }

    String angezeigterText() {
        StringBuilder sb = new StringBuilder();
        for (Node teil : text.getChildren()) {
            sb.append(((Text) teil).getText());
        }
        return sb.toString();
    }

    String pfad() {
        return pfad.getText();
    }

    String positionstext() {
        return position.getText();
    }

    Button weiterTaste() {
        return weiter;
    }

    Node inhalt() {
        return inhalt.getChildren().isEmpty() ? null : inhalt.getChildren().get(0);
    }
}
