package de.kluecki.db;

import de.kluecki.db.UI.gestaltung.Listenzustand;
import de.kluecki.db.UI.gestaltung.Stilklassen;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.UI.gestaltung.Symbole.Linie;
import javafx.beans.value.ChangeListener;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToolBar;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.io.File;
import java.util.List;
import java.util.function.Function;

/**
 * ORD-R05.2: schreibgeschützte Originalquelle des Recherchearbeitsplatzes. Zeigt eine Seite aus der Bildliste
 * des Trefferbandes (Seitenidentität = Band und Position in der Bildliste, wie im Hauptfenster); Blättern
 * bleibt innerhalb dieses Bandes. Bilder laden im Hintergrund, solange zeigt die Fläche den Ladering.
 */
final class Seitenvorschau extends VBox {

    private final ImageView bild = new ImageView();
    private final StackPane bildflaeche = new StackPane(new Group(bild));
    private final ScrollPane rollen = new ScrollPane(bildflaeche);
    private final StackPane inhalt = new StackPane();
    private final Label seite = new Label();
    private final Button zurueck = Symbole.taste(Linie.CHEVRON_LEFT, "Vorherige Seite");
    private final Button weiter = Symbole.taste(Linie.CHEVRON_RIGHT, "Nächste Seite");
    private final Button anpassen = Symbole.taste(Linie.MAXIMIZE, "Seite einpassen");
    private final Button groesser = Symbole.taste(Linie.ZOOM_IN, "Vergrößern");
    private final Button kleiner = Symbole.taste(Linie.ZOOM_OUT, "Verkleinern");
    private final Button links = Symbole.taste(Linie.ROTATE_CCW, "Nach links drehen");
    private final Button rechts = Symbole.taste(Linie.ROTATE_CW, "Nach rechts drehen");
    private final Function<File, Image> lader;
    private final boolean blaettern;
    private List<File> bilder = List.of();
    private int index = -1;
    private double zoom = 1;
    private boolean eingepasst = true;
    private int drehung;
    private Image geladen;
    private ChangeListener<Number> fortschritt;

    Seitenvorschau() {
        this(datei -> new Image(datei.toURI().toString(), true));
    }

    Seitenvorschau(boolean blaettern) {
        this(datei -> new Image(datei.toURI().toString(), true), blaettern);
    }

    Seitenvorschau(Function<File, Image> lader) {
        this(lader, true);
    }

    private Seitenvorschau(Function<File, Image> lader, boolean blaettern) {
        this.lader = lader;
        this.blaettern = blaettern;
        getStyleClass().add("ord-seitenvorschau");
        bild.setPreserveRatio(true);
        bild.setSmooth(true);
        bildflaeche.getStyleClass().add("ord-bildflaeche");
        bildflaeche.minWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> rollen.getViewportBounds().getWidth(), rollen.viewportBoundsProperty()));
        bildflaeche.minHeightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> rollen.getViewportBounds().getHeight(), rollen.viewportBoundsProperty()));
        rollen.setPannable(true);
        rollen.viewportBoundsProperty().addListener((obs, alt, neu) -> passeAn());
        seite.getStyleClass().add(Stilklassen.HINWEIS);
        seite.setMinWidth(0);
        seite.setMaxWidth(Double.MAX_VALUE);
        zurueck.setOnAction(e -> blaettere(-1));
        weiter.setOnAction(e -> blaettere(1));
        anpassen.setOnAction(e -> {
            eingepasst = true;
            passeAn();
        });
        groesser.setOnAction(e -> zoome(1.25));
        kleiner.setOnAction(e -> zoome(0.8));
        links.setOnAction(e -> drehe(-90));
        rechts.setOnAction(e -> drehe(90));
        Region abstand = new Region();
        javafx.scene.layout.HBox.setHgrow(abstand, Priority.ALWAYS);
        ToolBar leiste = new ToolBar(seite, abstand, anpassen, kleiner, groesser, links, rechts);
        if (blaettern) {
            leiste.getItems().addFirst(zurueck);
            leiste.getItems().add(2, weiter);
        }
        leiste.getStyleClass().add("ord-vorschau-leiste");
        javafx.scene.layout.HBox.setHgrow(seite, Priority.SOMETIMES);
        VBox.setVgrow(inhalt, Priority.ALWAYS);
        getChildren().addAll(inhalt, leiste);
        leer("Treffer auswählen, um die Originalseite zu sehen.");
    }

    /** Seite {@code position} (0-basiert) aus der Bildliste des Trefferbandes zeigen. */
    void zeige(List<File> liste, int position) {
        bilder = List.copyOf(liste);
        if (position < 0 || position >= bilder.size()) {
            fehler("Die Fundstelle liegt außerhalb der Bildliste des Bandes (" + bilder.size() + " Bilder).");
            return;
        }
        index = position;
        drehung = 0;
        eingepasst = true;
        ladeBild();
    }

    boolean laedtBild() {
        return fortschritt != null;
    }

    void laedt(String meldung) {
        zustand(Listenzustand.laedt(meldung));
    }

    void fehler(String meldung) {
        zustand(Listenzustand.fehler(meldung, null));
    }

    void leer(String meldung) {
        bilder = List.of();
        index = -1;
        zustand(Listenzustand.keineAuswahl(meldung));
    }

    private void zustand(Node platzhalter) {
        loeseFortschritt();
        geladen = null;
        bild.setImage(null);
        inhalt.getChildren().setAll(platzhalter);
        aktualisiereLeiste();
    }

    private void blaettere(int schritt) {
        int ziel = index + schritt;
        if (ziel >= 0 && ziel < bilder.size()) {
            index = ziel;
            ladeBild();
        }
    }

    private void ladeBild() {
        File datei = bilder.get(index);
        loeseFortschritt();
        Image neu = lader.apply(datei);
        geladen = neu;
        aktualisiereLeiste();
        if (neu.getProgress() >= 1 || neu.isError()) {
            uebernimm(neu, datei);
            return;
        }
        inhalt.getChildren().setAll(Listenzustand.laedt("Seite wird geladen …"));
        fortschritt = (obs, alt, wert) -> {
            if (geladen == neu && (wert.doubleValue() >= 1 || neu.isError())) {
                uebernimm(neu, datei);
            }
        };
        neu.progressProperty().addListener(fortschritt);
        neu.errorProperty().addListener((obs, alt, fehler) -> {
            if (fehler && geladen == neu) {
                uebernimm(neu, datei);
            }
        });
    }

    private void uebernimm(Image neu, File datei) {
        loeseFortschritt();
        if (neu.isError()) {
            inhalt.getChildren().setAll(Listenzustand.fehler(
                    "Das Seitenbild konnte nicht geladen werden: " + datei.getName(), null));
            return;
        }
        bild.setImage(neu);
        bild.setRotate(drehung);
        inhalt.getChildren().setAll(rollen);
        passeAn();
    }

    private void loeseFortschritt() {
        if (fortschritt != null && geladen != null) {
            geladen.progressProperty().removeListener(fortschritt);
        }
        fortschritt = null;
    }

    private void zoome(double faktor) {
        if (bild.getImage() == null) {
            return;
        }
        if (eingepasst) {
            zoom = bild.getFitWidth() > 0 ? bild.getFitWidth() / bildbreite() : 1;
        }
        eingepasst = false;
        zoom = Math.clamp(zoom * faktor, 0.1, 8);
        passeAn();
    }

    private void drehe(int grad) {
        drehung = Math.floorMod(drehung + grad, 360);
        bild.setRotate(drehung);
        passeAn();
    }

    private boolean quer() {
        return drehung % 180 != 0;
    }

    private double bildbreite() {
        Image b = bild.getImage();
        return b == null ? 1 : Math.max(1, quer() ? b.getHeight() : b.getWidth());
    }

    private void passeAn() {
        Image b = bild.getImage();
        if (b == null) {
            return;
        }
        double breite;
        double hoehe;
        if (eingepasst) {
            breite = Math.max(1, rollen.getViewportBounds().getWidth() - 8);
            hoehe = Math.max(1, rollen.getViewportBounds().getHeight() - 8);
        } else {
            breite = (quer() ? b.getHeight() : b.getWidth()) * zoom;
            hoehe = (quer() ? b.getWidth() : b.getHeight()) * zoom;
        }
        // Bei Drehung um 90° liegen Breite und Höhe des Bildes quer zur Fläche.
        bild.setFitWidth(quer() ? hoehe : breite);
        bild.setFitHeight(quer() ? breite : hoehe);
    }

    private void aktualisiereLeiste() {
        boolean mitBild = index >= 0 && index < bilder.size();
        String position = blaettern ? "Bild " + (index + 1) + " / " + bilder.size() + " · " : "";
        seite.setText(mitBild ? position + bilder.get(index).getName() : "");
        zurueck.setDisable(!mitBild || index == 0);
        weiter.setDisable(!mitBild || index >= bilder.size() - 1);
        for (Button taste : List.of(anpassen, groesser, kleiner, links, rechts)) {
            taste.setDisable(!mitBild);
        }
    }

    // ---------------------------------------------------------------- Prüfzugriffe (Tests)

    int index() {
        return index;
    }

    File datei() {
        return index >= 0 && index < bilder.size() ? bilder.get(index) : null;
    }

    Image angezeigtesBild() {
        return bild.getImage();
    }

    Node inhalt() {
        return inhalt.getChildren().isEmpty() ? null : inhalt.getChildren().get(0);
    }

    Button weiterTaste() {
        return weiter;
    }
}
