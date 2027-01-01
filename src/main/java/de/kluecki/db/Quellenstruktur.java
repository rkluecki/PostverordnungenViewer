package de.kluecki.db;

import de.kluecki.db.UI.HilfeKontext;
import de.kluecki.db.UI.Hilfeziel;
import de.kluecki.db.UI.gestaltung.Gestaltung;
import de.kluecki.db.UI.gestaltung.Symbole;
import de.kluecki.db.UI.gestaltung.Symbole.Linie;
import de.kluecki.db.model.Heft;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.Group;
import javafx.scene.input.MouseButton;
import javafx.scene.input.ScrollEvent;
import javafx.scene.transform.Scale;
import javafx.stage.WindowEvent;
import javafx.event.EventHandler;
import java.util.function.BiConsumer;
import javafx.beans.property.SimpleObjectProperty;
import de.kluecki.db.UI.gestaltung.Fensterregeln;
import java.util.function.Consumer;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.*;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.Supplier;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import de.kluecki.db.print.PrintPdfService;
import de.kluecki.db.UI.gestaltung.Dialogbausteine;
import de.kluecki.db.UI.gestaltung.Meldungsdialoge;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.io.IOException;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import de.kluecki.db.Explorersteuerung.Strukturziel;

final class Quellenstruktur {
    private static final int KARTENBREITE = 250;
    private static final DateTimeFormatter DATUM = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    record Knoten(String art, Linie symbol, String nummer, String titel, LocalDate datum,
                  Integer von, Integer bis, List<Knoten> kinder, Strukturziel ziel) {
        Knoten mitKindern(List<Knoten> liste) {
            return new Knoten(art, symbol, nummer, titel, datum, von, bis, liste, ziel);
        }

        String kopf() {
            return nummer == null || nummer.isBlank() ? art : art + " " + nummer;
        }

        String angaben() {
            StringJoiner meta = new StringJoiner("   ·   ");
            if (datum != null) meta.add(DATUM.format(datum));
            if (von != null && von > 0) {
                meta.add("S. " + von + (bis != null && bis > 0 && !bis.equals(von) ? "–" + bis : ""));
            } else if (bis != null && bis > 0) meta.add("bis S. " + bis);
            return meta.toString();
        }
    }

    private final SimpleObjectProperty<Stage> offen = new SimpleObjectProperty<>();
    private Ansicht ansicht;

    void geaendert() {
        if (ansicht != null) ansicht.aktualisieren();
    }

    javafx.beans.binding.BooleanBinding geschlossen() {
        return offen.isNull();
    }

    Stage oeffnen(Window haupt, String quelle, String band, Integer bandId, List<Heft> hefte, Supplier<Heft> auswahl, Explorersteuerung.Quellen quellen,
                  BiConsumer<Explorersteuerung.Strukturziel, Runnable> sprung) {
        if (offen.get() != null) {
            if (bandId != null && bandId != ansicht.bandId) {
                var rahmen = (BorderPane) offen.get().getScene().getRoot();
                ansicht.schliessen();
                ansicht = new Ansicht(quelle, band, bandId, hefte, auswahl, quellen, sprung);
                ((VBox) rahmen.getTop()).getChildren().set(1, ansicht.leiste);
                rahmen.setCenter(ansicht.diagramm);
                ansicht.wechseln();
            } else if (ansicht.unsicher.get()) {
                ansicht.aktualisieren();
            }
            Fensterregeln.aktiviereHauptfenster(offen.get());
            return offen.get();
        }
        Stage fenster = new Stage();
        // Ein besessenes Fenster bliebe auch nach dem Seitensprung vor dem Hauptfenster.
        EventHandler<WindowEvent> schliessen = e -> fenster.close();
        if (haupt != null) haupt.addEventHandler(WindowEvent.WINDOW_HIDDEN, schliessen);
        fenster.setTitle("Quellenstruktur");
        HilfeKontext.setze(fenster, Hilfeziel.H03_1);
        BorderPane rahmen = new BorderPane(new Label("Quellenstruktur wird geladen …"));
        Label kopf = new Label("Quellenstruktur", Symbole.linie(Linie.BOOK_OPEN_TEXT));
        kopf.getStyleClass().add("struktur-kopf");
        kopf.getGraphic().getStyleClass().add("ord-helles-symbol");
        kopf.setMaxWidth(Double.MAX_VALUE);
        VBox leisten = new VBox(kopf);
        rahmen.setTop(leisten);
        Scene szene = new Scene(rahmen, 1230, 740);
        Gestaltung.anwenden(szene);
        fenster.setScene(szene);
        ansicht = new Ansicht(quelle, band, bandId == null ? hefte.getFirst().getBandID() : bandId,
                hefte, auswahl, quellen, sprung);
        leisten.getChildren().add(ansicht.leiste);
        rahmen.setCenter(ansicht.diagramm);
        fenster.setOnHidden(e -> {
            offen.set(null);
            ansicht.schliessen();
            ansicht = null;
            if (haupt != null) haupt.removeEventHandler(WindowEvent.WINDOW_HIDDEN, schliessen);
        });
        offen.set(fenster);
        fenster.show();
        ansicht.wechseln();
        return fenster;
    }

    private static final class Diagramm extends ScrollPane {
        private final HBox baum;
        private final Scale massstab = new Scale();
        private final Label anzeige = new Label("100 %");

        Diagramm(HBox baum) {
            // Group überträgt die skalierten Grenzen in die Scrollfläche. Alle Maße sind logisch.
            super(new Group(baum));
            this.baum = baum;
            baum.getTransforms().add(massstab);
            getStyleClass().add("struktur-flaeche");
            setPannable(true);
            addEventFilter(ScrollEvent.SCROLL, e -> {
                if (!e.isControlDown() || e.getDeltaY() == 0) return;
                var punkt = baum.sceneToLocal(e.getSceneX(), e.getSceneY());
                skaliere(schritt(e.getDeltaY() > 0), punkt.getX(), punkt.getY());
                e.consume();
            });
        }

        ToolBar werkzeuge() {
            Button kleiner = Symbole.taste(Linie.ZOOM_OUT, "Verkleinern");
            Button groesser = Symbole.taste(Linie.ZOOM_IN, "Vergrößern");
            Button original = new Button("100 %");
            Button passend = new Button("Anpassen", Symbole.linie(Linie.MAXIMIZE));
            kleiner.setOnAction(e -> zentriert(schritt(false)));
            groesser.setOnAction(e -> zentriert(schritt(true)));
            original.setOnAction(e -> zentriert(1));
            passend.setOnAction(e -> {
                var sicht = getViewportBounds();
                skaliere(Math.min((sicht.getWidth() - 2) / baum.getWidth(),
                        (sicht.getHeight() - 2) / baum.getHeight()), 0, 0);
                setHvalue(0);
                setVvalue(0);
            });
            anzeige.setMinWidth(60);
            anzeige.setAlignment(Pos.CENTER);
            return new ToolBar(kleiner, anzeige, groesser, new Separator(), original, passend);
        }

        private double schritt(boolean hinein) {
            double alt = massstab.getX();
            return hinein ? Math.max(alt, Math.min(4, alt * 1.2)) : Math.max(Math.min(alt, .05), alt / 1.2);
        }

        private void zentriert(double faktor) {
            var sicht = getViewportBounds();
            skaliere(faktor, mitte(baum.getWidth(), sicht.getWidth(), getHvalue()),
                    mitte(baum.getHeight(), sicht.getHeight(), getVvalue()));
        }

        private double mitte(double laenge, double sichtbar, double position) {
            double gesamt = laenge * massstab.getX();
            return (Math.max(0, gesamt - sichtbar) * position + Math.min(gesamt, sichtbar) / 2) / massstab.getX();
        }

        private void skaliere(double faktor, double x, double y) {
            if (faktor <= 0 || !Double.isFinite(faktor)) return;
            double alt = massstab.getX();
            var sicht = getViewportBounds();
            double links = getHvalue() * Math.max(0, baum.getWidth() * alt - sicht.getWidth());
            double oben = getVvalue() * Math.max(0, baum.getHeight() * alt - sicht.getHeight());
            massstab.setX(faktor);
            massstab.setY(faktor);
            anzeige.setText(faktor < .1 ? String.format("%.2f %%", faktor * 100) : Math.round(faktor * 100) + " %");
            requestLayout();
            layout();
            var neu = getViewportBounds();
            setHvalue(anteil(links + x * (faktor - alt), baum.getWidth() * faktor - neu.getWidth()));
            setVvalue(anteil(oben + y * (faktor - alt), baum.getHeight() * faktor - neu.getHeight()));
        }

        private static double anteil(double wert, double bereich) {
            return bereich <= 0 ? 0 : Math.clamp(wert / bereich, 0, 1);
        }
    }

    static Knoten heftkarte(Heft heft) {
        return new Knoten("Heft", Linie.BOOK_OPEN, heft.getHeftNummer(), heft.getTitel(),
                heft.getAusgabeDatum(), heft.getSeiteVon(), heft.getSeiteBis(), null,
                new Strukturziel(heft.getBandID(), heft.getHeftID(), null, null, null));
    }

    /** Der Export kann den fensterlokalen Cache nach einem Abbruch weiterhin lesen.
     *  kinder == null bedeutet noch ungeöffnet, die leere Liste ein bekanntes Blatt. */
    static final class Lader {
        private final Explorersteuerung.Quellen quellen;
        private final Map<Strukturziel, List<Knoten>> cache = new ConcurrentHashMap<>();

        Lader(Explorersteuerung.Quellen quellen) {
            this.quellen = quellen;
        }

        List<Knoten> hefte(int bandId) throws IOException {
            try {
                var liste = quellen.hefte(bandId);
                Set<Integer> ids = new HashSet<>();
                for (Heft h : liste) {
                    if (h.getBandID() != bandId || !ids.add(h.getHeftID())) {
                        throw new IOException("Uneindeutige Heftzuordnung.");
                    }
                }
                return liste.stream().map(Quellenstruktur::heftkarte).toList();
            } catch (Exception ex) {
                throw new IOException("Heftliste konnte nicht sicher gelesen werden.", ex);
            }
        }

        Lader frisch() { return new Lader(quellen); }

        List<Knoten> lese(Strukturziel ziel, boolean komplett, BooleanSupplier abbruch) throws Exception {
            if (abbruch.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new CancellationException();
            var kinder = cache.get(ziel);
            if (kinder == null) {
                kinder = direkt(ziel);
                cache.put(ziel, kinder);
            }
            if (!komplett) return kinder;
            List<Knoten> alle = new ArrayList<>();
            for (var k : kinder) {
                alle.add(k.kinder != null ? k : k.mitKindern(lese(k.ziel, true, abbruch)));
            }
            return alle;
        }

        private List<Knoten> direkt(Strukturziel ziel) throws Exception {
            List<Knoten> liste = new ArrayList<>();
            if (ziel.eintrag() == null) {
                for (var e : quellen.hefteintraege(ziel.heft())) {
                    liste.add(new Knoten("Hefteintrag", Linie.FILE_TEXT, e.getNro(), e.getTitel(), e.getDatum(),
                            e.getSeiteVon(), e.getSeiteBis(), null, ziel.kind(e.getHeftEintragID())));
                }
            } else {
                boolean abschnitt = ziel.inhalt() != null;
                var zeilen = abschnitt ? quellen.abschnitte(ziel.inhalt()) : quellen.inhalte(ziel.eintrag());
                for (var z : zeilen) {
                    liste.add(new Knoten(abschnitt ? "Abschnitt" : "Inhaltseinheit",
                            abschnitt ? Linie.ALIGN_LEFT : Linie.LIST, z.getNr(), z.getTitel(), null,
                            z.getSeiteVon(), z.getSeiteBis(), abschnitt ? List.of() : null,
                            ziel.kind(z.getInhaltseinheitId())));
                }
            }
            return liste;
        }
    }

    private static final class Ansicht {
        private final HBox baum = new HBox();
        private final Diagramm diagramm = new Diagramm(baum);
        private final ToolBar leiste = diagramm.werkzeuge();
        private final ComboBox<String> modus = new ComboBox<>();
        private final ProgressBar fortschritt = new ProgressBar();
        private final Label status = new Label();
        private final SimpleBooleanProperty aktiv = new SimpleBooleanProperty();
        private final ExecutorService leser = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().daemon().name("Quellenstruktur").factory());
        private final Supplier<Heft> auswahl;
        private final int bandId;
        private Knoten band;
        private Lader lader;
        private final SimpleBooleanProperty unsicher = new SimpleBooleanProperty();
        private volatile long stand;
        private Task<Knoten> erneuerung;
        private final Set<Strukturziel> offenVorAenderung = new HashSet<>();
        private final Consumer<Knoten> navigiere;
        private Knoten aktuell;
        private Ast wurzel;
        private Task<List<Knoten>> auftrag;
        private int lauf;

        Ansicht(String quelle, String titel, int bandId, List<Heft> hefte, Supplier<Heft> auswahl, Explorersteuerung.Quellen quellen,
                BiConsumer<Strukturziel, Runnable> sprung) {
            this.auswahl = auswahl;
            this.bandId = bandId;
            lader = new Lader(quellen);
            band = new Knoten("Band", Linie.BOOK_TEXT, null, titel, null, null, null,
                    hefte.stream().map(Quellenstruktur::heftkarte).toList(), null);
            aktuell = ausgewaehlt();
            boolean nurBand = aktuell == null;
            if (nurBand && !band.kinder.isEmpty()) aktuell = band.kinder.getFirst();
            navigiere = k -> {
                if (k.ziel == null) return;
                status.setText("");
                if (k.von == null || k.von < 1) status.setText("Keine Startseite hinterlegt.");
                else sprung.accept(k.ziel, () -> status.setText("Ziel im aktuellen Band nicht verfügbar."));
            };
            baum.setPadding(new Insets(28));
            modus.getItems().addAll("Aktuelles Heft", "Gesamter Band");
            modus.getSelectionModel().select(nurBand ? 1 : 0);
            modus.setOnAction(e -> wechseln());
            modus.disableProperty().bind(unsicher);
            Button auf = new Button("Alle aufklappen", Symbole.linie(Linie.CHEVRONS_RIGHT));
            Button zu = new Button("Alle zuklappen", Symbole.linie(Linie.CHEVRONS_LEFT));
            auf.disableProperty().bind(aktiv.or(unsicher));
            zu.disableProperty().bind(unsicher);
            auf.setOnAction(e -> alle());
            zu.setOnAction(e -> {
                abbrechen();
                if (wurzel.daten.ziel == null) {
                    wurzel.zeigen(true);
                    wurzel.aeste.forEach(ast -> ast.klappen(false));
                } else wurzel.klappen(false);
            });
            fortschritt.setPrefWidth(100);
            fortschritt.visibleProperty().bind(aktiv);
            fortschritt.managedProperty().bind(aktiv);
            Button pdf = new Button("PDF exportieren");
            Symbole.beschrifte(pdf, Linie.FILE_TEXT, "Aktuell sichtbare oder vollständig aufgeklappte Quellenstruktur als PDF speichern");
            pdf.disableProperty().bind(aktiv.or(unsicher));
            pdf.setOnAction(e -> exportieren(quelle));
            leiste.getItems().addAll(new Separator(), modus, auf, zu, fortschritt, pdf, status);
        }

        void schliessen() {
            stand++;
            abbrechen();
            if (erneuerung != null) erneuerung.cancel();
            leser.shutdownNow();
        }

        void aktualisieren() {
            long version = ++stand;
            if (!unsicher.get()) {
                offenVorAenderung.clear();
                wurzel.merkeOffeneZweige();
                if (auftrag != null && wurzel.daten.ziel != null) offenVorAenderung.add(wurzel.daten.ziel);
            }
            boolean bandansicht = wurzel.daten.ziel == null;
            boolean bandOffen = bandansicht && wurzel.kinder != null && wurzel.kinder.isVisible();
            var bisher = aktuell == null ? null : aktuell.ziel;
            var offene = Set.copyOf(offenVorAenderung);
            abbrechen();
            if (erneuerung != null) erneuerung.cancel();
            unsicher.set(true);
            aktiv.set(true);
            fortschritt.setProgress(-1);
            status.setText("Aktualisierung …");
            baum.getChildren().clear();
            Lader neu = lader.frisch();
            Knoten alteWurzel = band;
            erneuerung = new Task<>() {
                @Override protected Knoten call() throws Exception {
                    List<Knoten> hefte = new ArrayList<>();
                    for (Knoten heft : neu.hefte(bandId)) hefte.add(erneuere(heft));
                    return alteWurzel.mitKindern(hefte);
                }

                private Knoten erneuere(Knoten k) throws Exception {
                    if (!offene.contains(k.ziel)) return k;
                    List<Knoten> kinder = new ArrayList<>();
                    for (Knoten kind : neu.lese(k.ziel, false, this::isCancelled)) kinder.add(erneuere(kind));
                    return k.mitKindern(kinder);
                }
            };
            erneuerung.setOnSucceeded(e -> {
                if (stand != version) return;
                var gelesen = erneuerung.getValue();
                if (gelesen.kinder.isEmpty()) {
                    nichtVerfuegbar("Keine Hefte im Band.");
                    return;
                }
                lader = neu;
                band = gelesen.mitKindern(gelesen.kinder.stream().map(h -> h.mitKindern(null)).toList());
                var heft = gelesen.kinder.stream().filter(h -> h.ziel.equals(bisher)).findFirst();
                aktuell = heft.orElse(band.kinder.getFirst()).mitKindern(null);
                boolean gesamt = bandansicht || heft.isEmpty();
                wurzel = new Ast(gesamt ? gelesen : heft.orElseThrow());
                if (gesamt) {
                    wurzel.zeigen(bandOffen || !bandansicht);
                    modus.getSelectionModel().select(1);
                }
                baum.getChildren().setAll(wurzel);
                status.setText("");
                unsicher.set(false);
                aktiv.set(false);
            });
            erneuerung.setOnFailed(e -> {
                if (stand == version) nichtVerfuegbar("Quellenstruktur konnte nicht aktualisiert werden.");
            });
            leser.execute(erneuerung);
        }

        private void nichtVerfuegbar(String text) {
            Button erneut = new Button("Erneut laden");
            erneut.setOnAction(e -> aktualisieren());
            baum.getChildren().setAll(new Label(text), erneut);
            status.setText("");
            aktiv.set(false);
        }

        private void exportieren(String quelle) {
            long version = stand;
            Window fenster = diagramm.getScene().getWindow();
            String umfang = wurzel.daten.ziel == null ? "Gesamter Band" : wurzel.daten.kopf();
            String sichtbar = "Aktuell sichtbare Struktur";
            var dialog = new ChoiceDialog<>(sichtbar, sichtbar, "Vollständig aufgeklappte Struktur");
            dialog.initOwner(fenster);
            dialog.setTitle("PDF exportieren");
            HilfeKontext.setze(dialog, Hilfeziel.H03_1);
            dialog.setHeaderText(umfang + " · " + band.titel);
            dialog.setContentText("Umfang");
            Meldungsdialoge.kopfsymbol(dialog, Linie.FILE_TEXT);
            var weiter = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
            weiter.setText("Weiter");
            Dialogbausteine.aktion(weiter, Linie.FILE_TEXT, true);
            dialog.showAndWait().ifPresent(wahl -> {
                if (stand != version || unsicher.get()) return;
                boolean komplett = !sichtbar.equals(wahl);
                Knoten start = komplett ? wurzel.daten : wurzel.sichtbar();
                String name = PrintPdfService.vorschlagsname("Quellenstruktur", band.titel, umfang, null);
                new PrintPdfService(fenster).exportiereStruktur(name,
                        StrukturPdf.inhalt(quelle, band.titel, start, komplett, lader, LocalDate.now()),
                        () -> stand == version);
            });
        }

        private Knoten ausgewaehlt() {
            Heft heft = auswahl.get();
            if (heft == null) return null;
            return band.kinder.stream().filter(k -> k.ziel.heft() == heft.getHeftID()
                    && k.ziel.band() == heft.getBandID()).findFirst().orElse(null);
        }

        void wechseln() {
            if (unsicher.get()) return;
            abbrechen();
            boolean gesamt = modus.getSelectionModel().getSelectedIndex() == 1;
            var wahl = ausgewaehlt();
            if (wahl != null) aktuell = wahl;
            wurzel = new Ast(gesamt ? band : aktuell);
            if (band.kinder.isEmpty()) {
                unsicher.set(true);
                nichtVerfuegbar("Band " + band.titel + " enthält keine Hefte.");
                return;
            }
            baum.getChildren().setAll(wurzel);
            diagramm.setHvalue(0);
            diagramm.setVvalue(0);
            if (!gesamt) alle();
        }

        void abbrechen() {
            lauf++;
            if (auftrag != null) auftrag.cancel();
            auftrag = null;
            aktiv.set(false);
            status.setText("");
        }

        private void alle() {
            if (wurzel.daten.ziel == null) wurzel.zeigen(true);
            lade(wurzel.daten.ziel == null ? wurzel.aeste : List.of(wurzel), 0, true, lauf);
        }

        private void lade(List<Ast> ziele, int index, boolean komplett, int nummer) {
            if (nummer != lauf) return;
            if (index == ziele.size()) {
                aktiv.set(false);
                status.setText("");
                return;
            }
            aktiv.set(true);
            Ast ast = ziele.get(index);
            Lader aktuellerLader = lader;
            int anzahl = ziele.size();
            fortschritt.setProgress(anzahl == 1 ? -1 : (double) index / anzahl);
            status.setText(anzahl == 1 ? "Lädt …" : "Heft " + (index + 1) + " von " + anzahl);
            if (ast.vollstaendig) {
                ast.klappen(true);
                Platform.runLater(() -> lade(ziele, index + 1, komplett, nummer));
                return;
            }
            auftrag = new Task<>() {
                @Override protected List<Knoten> call() throws Exception {
                    return aktuellerLader.lese(ast.daten.ziel, komplett, this::isCancelled);
                }
            };
            auftrag.setOnSucceeded(e -> {
                if (nummer != lauf) return;
                ast.fuelle(auftrag.getValue());
                ast.vollstaendig = komplett || ast.aeste.isEmpty();
                auftrag = null;
                // Zwischen zwei Heften Eingabe und Layout zulassen.
                Platform.runLater(() -> lade(ziele, index + 1, komplett, nummer));
            });
            auftrag.setOnFailed(e -> {
                if (nummer != lauf) return;
                abbrechen();
                status.setText("Laden fehlgeschlagen. Bitte erneut öffnen.");
            });
            leser.execute(auftrag);
        }

        private final class Ast extends HBox {
            // Karten haben feste Breite. Die Höhe hängt daher nicht von der Breite
            // des gesamten Asts ab. JavaFX kann die Maße fertiger Äste wiederverwenden.
            @Override public javafx.geometry.Orientation getContentBias() { return null; }

            @Override protected double computePrefHeight(double breite) {
                double hoehe = getChildren().getFirst().prefHeight(KARTENBREITE);
                return kinder != null && kinder.isManaged() ? Math.max(hoehe, kinder.prefHeight(-1)) : hoehe;
            }

            @Override protected double computeMinHeight(double breite) { return prefHeight(-1); }

            final Knoten daten;
            final List<Ast> aeste = new ArrayList<>();
            private Kinder kinder;
            private Button taste;
            boolean geladen;
            boolean vollstaendig;

            Ast(Knoten daten) {
                this.daten = daten;
                if (daten.kinder != null && daten.kinder.isEmpty()) {
                    getChildren().add(karte(daten, navigiere, null));
                    return;
                }
                kinder = new Kinder();
                kinder.setVisible(false);
                taste = Symbole.taste(Linie.CHEVRON_RIGHT, "Zweig aufklappen");
                taste.addEventHandler(javafx.scene.input.MouseEvent.MOUSE_MOVED, e -> e.consume());
                taste.disableProperty().bind(aktiv);
                getChildren().addAll(karte(daten, navigiere, taste), kinder);
                kinder.managedProperty().bind(kinder.visibleProperty());
                taste.setOnAction(e -> {
                    if (!geladen) lade(List.of(this), 0, false, lauf);
                    else zeigen(!kinder.isVisible());
                });
                if (daten.kinder != null) fuelle(daten.kinder);
            }

            void fuelle(List<Knoten> liste) {
                geladen = true;
                kinder.getChildren().removeAll(aeste);
                aeste.clear();
                for (Knoten k : liste) aeste.add(new Ast(k));
                kinder.getChildren().addAll(aeste);
                taste.setVisible(!liste.isEmpty());
                taste.setManaged(!liste.isEmpty());
                zeigen(!liste.isEmpty());
            }

            void zeigen(boolean offen) {
                if (kinder == null || kinder.isVisible() == offen) return;
                kinder.setVisible(offen);
                Symbole.beschrifte(taste, offen ? Linie.CHEVRON_DOWN : Linie.CHEVRON_RIGHT,
                        offen ? "Zweig zuklappen" : "Zweig aufklappen");
            }

            void merkeOffeneZweige() {
                if (daten.ziel != null && (daten.ziel.abschnitt() == null && daten.kinder != null && daten.kinder.isEmpty()
                        || geladen && aeste.isEmpty()
                        || kinder != null && kinder.isVisible())) offenVorAenderung.add(daten.ziel);
                for (Ast ast : aeste) ast.merkeOffeneZweige();
            }

            Knoten sichtbar() {
                return daten.mitKindern(kinder != null && kinder.isVisible()
                        ? aeste.stream().map(Ast::sichtbar).toList() : List.of());
            }

            void klappen(boolean offen) {
                if (!geladen || aeste.isEmpty()) return;
                zeigen(offen);
                aeste.forEach(ast -> ast.klappen(offen));
            }
        }
    }

    private static Label text(String wert, String stil) {
        Label label = new Label(wert);
        label.getStyleClass().add(stil);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        label.setMaxWidth(Double.MAX_VALUE);
        label.setMnemonicParsing(false);
        return label;
    }

    private static VBox karte(Knoten daten, Consumer<Knoten> sprung, Button taste) {
        VBox karte = new VBox(8);
        if (daten.von() != null && daten.von() > 0) {
            Tooltip.install(karte, new Tooltip("Doppelklick: Seite " + daten.von() + " im Hauptfenster öffnen"));
        }
        karte.setOnMouseClicked(e -> {
            if (e.getButton() != MouseButton.PRIMARY || e.getClickCount() != 2 || !e.isStillSincePress()) return;
            for (var ziel = e.getPickResult().getIntersectedNode(); ziel != null; ziel = ziel.getParent()) {
                if (ziel instanceof ButtonBase) return;
                if (ziel == karte) break;
            }
            sprung.accept(daten);
            e.consume();
        });
        karte.getStyleClass().add("struktur-karte");
        karte.setMinWidth(KARTENBREITE);
        karte.setPrefWidth(KARTENBREITE);
        karte.setMaxWidth(KARTENBREITE);
        karte.setMaxHeight(Region.USE_PREF_SIZE);
        Label art = text(daten.kopf(), "struktur-art");
        HBox.setHgrow(art, Priority.ALWAYS);
        HBox kopf = new HBox(8, Symbole.linie(daten.symbol), art);
        kopf.getStyleClass().add("struktur-leiste");
        kopf.setAlignment(Pos.CENTER_LEFT);
        karte.getChildren().add(kopf);
        if (daten.titel != null && !daten.titel.isBlank())
            karte.getChildren().add(text(daten.titel, "struktur-titel"));
        String meta = daten.angaben();
        if (!meta.isEmpty()) karte.getChildren().add(text(meta, "struktur-meta"));

        if (taste != null) kopf.getChildren().add(taste);
        return karte;
    }

    /** Die Anschlüsse liegen auf Höhe der Kartenköpfe, unabhängig von der Länge der Titel. */
    private static final class Kinder extends VBox {
        private final Path linien = new Path();

        Kinder() {
            super(18);
            setPadding(new Insets(0, 0, 0, 46));
            linien.getStyleClass().add("struktur-linien");
            linien.setManaged(false);
            linien.setMouseTransparent(true);
            getChildren().add(linien);
        }

        @Override protected void layoutChildren() {
            super.layoutChildren();
            var pfad = linien.getElements();
            pfad.clear();
            pfad.addAll(new MoveTo(0, 26), new HLineTo(23));
            for (var kind : getManagedChildren()) {
                double y = kind.getLayoutY() + 26;
                pfad.addAll(new VLineTo(y), new HLineTo(46), new MoveTo(23, y));
            }
        }
    }
}
