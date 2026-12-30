package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.recherche.Treffer;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.util.Objects;

/**
 * ORD-SUCHE.03b: zeigt nach dem Sprung zu Hefteintrag, Inhaltseinheit oder Abschnitt dauerhaft, warum gefunden wurde.
 * Der Suchgrund gehört genau zu diesem Ziel: Er verschwindet, sobald etwas anderes gewählt ist, und kommt bei
 * späterer Rückkehr nicht wieder.
 */
final class Suchgrundleiste extends HBox {
    private final Label titel = new Label();
    private final Label text = new Label();
    private final Tooltip tipp = new Tooltip();
    private Treffer treffer;
    private boolean angekommen;

    Suchgrundleiste() {
        titel.getStyleClass().add("ord-begrenzung-titel");
        titel.setGraphic(Symbole.linie(Symbole.Linie.SEARCH));
        titel.setMinWidth(Region.USE_PREF_SIZE);
        text.getStyleClass().add("ord-begrenzung-text");
        text.setWrapText(true);
        text.setMinWidth(0);
        text.setMaxWidth(Double.MAX_VALUE);
        text.setMaxHeight(54);   // höchstens drei Zeilen; der volle Text steht im Tooltip
        text.setTextOverrun(OverrunStyle.ELLIPSIS);
        setHgrow(text, Priority.ALWAYS);
        Button ausblenden = Symbole.taste(Symbole.Linie.X, "Suchgrund ausblenden");
        ausblenden.setMinWidth(Region.USE_PREF_SIZE);
        ausblenden.setOnAction(e -> leere());
        getChildren().addAll(titel, text, ausblenden);
        getStyleClass().addAll("ord-begrenzungsleiste", "ord-suchgrundleiste");
        setAccessibleRole(javafx.scene.AccessibleRole.TEXT);
        tipp.setWrapText(true);
        tipp.setMaxWidth(520);
        Tooltip.install(text, tipp);
        zeige(false);
    }

    /** Vor dem Sprung: Der Suchgrund erscheint erst, wenn das Ziel gewählt ist. */
    void erwarte(Treffer ziel) {
        leere();
        treffer = ziel;
    }

    /** Nach jeder Änderung der Auswahl. {@code sprungLaeuft}: das Ziel wird noch geladen. */
    void aktualisiere(QuellenAuswahl auswahl, boolean sprungLaeuft) {
        if (treffer == null) return;
        var ziel = treffer.eintrag();
        boolean amZiel = Objects.equals(auswahl.band(), treffer.band().id())
                && Objects.equals(auswahl.heft(), ziel.heftId())
                && Objects.equals(auswahl.heftEintrag(), ziel.heftEintragId())
                && Objects.equals(auswahl.inhalt(), ziel.inhaltId())
                && Objects.equals(auswahl.abschnitt(), ziel.abschnittId());
        if (amZiel && !angekommen) {
            angekommen = true;
            String art = treffer.herkunft().text();
            titel.setText("Suchtreffer " + art + ":");
            text.setText("Suchgrund: " + treffer.suchgrund() + " · Fundstelle: " + treffer.ausschnitt());
            tipp.setText("Suchgrund: " + treffer.suchgrund() + "\nFundstelle: " + treffer.ausschnitt());
            setAccessibleText("Suchtreffer " + art + ". " + tipp.getText());
            zeige(true);
        } else if (!amZiel && (angekommen || !sprungLaeuft)) {
            leere();
        }
    }

    void leere() {
        treffer = null;
        angekommen = false;
        titel.setText("");
        text.setText("");
        tipp.setText("");
        setAccessibleText(null);
        zeige(false);
    }

    String text() {
        return text.getText();
    }

    private void zeige(boolean sichtbar) {
        setVisible(sichtbar);
        setManaged(sichtbar);
    }
}
