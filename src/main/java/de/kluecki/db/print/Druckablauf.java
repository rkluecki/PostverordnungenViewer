package de.kluecki.db.print;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * ORD-REST-02 (ORD-120): Ablaufsteuerung des Seitendrucks ohne JavaFX-Abhaengigkeit, damit Vorpruefung,
 * Fehlerpfade, Abbruch und Sperre ohne Drucker testbar sind. Die Druck-API wird ueber {@link Druckziel}
 * angebunden (in der Anwendung: {@code javafx.print.PrinterJob}).
 *
 * <p>Regeln: Ein Druckauftrag wird nur abgeschlossen ({@link Druckziel#beende()}), wenn jede Seite des
 * Bereichs geladen und an das Druckziel uebergeben wurde. Bei jedem Fehler oder Abbruch wird der Auftrag
 * abgebrochen ({@link Druckziel#breche()}), auch bei unerwarteten Ausnahmen. Bereits uebergebene Seiten
 * kann das Drucksystem je nach Treiber trotzdem ausgeben; das Ergebnis nennt deshalb ihre Anzahl.
 */
public final class Druckablauf {

    private Druckablauf() {
    }

    // --------------------------------------------------------------------------------------------
    // Sperre: hoechstens ein Druckauftrag gleichzeitig (von der Vorpruefung bis zum Auftragsende)
    // --------------------------------------------------------------------------------------------

    private static final AtomicBoolean DRUCK_LAEUFT = new AtomicBoolean(false);

    /** Belegt die Drucksperre; false, wenn bereits ein Druck laeuft. */
    static boolean belege() {
        return DRUCK_LAEUFT.compareAndSet(false, true);
    }

    static void gibFrei() {
        DRUCK_LAEUFT.set(false);
    }

    /** Zustand der Drucksperre (geordnetes Programmende, Tests). */
    public static boolean laeuft() {
        return DRUCK_LAEUFT.get();
    }

    // --------------------------------------------------------------------------------------------
    // Vorpruefung der Seitenverfuegbarkeit vor dem Druckauftrag
    // --------------------------------------------------------------------------------------------

    /** Hoechstens so viele Einzelbefunde werden aufgefuehrt; der Rest wird gezaehlt. */
    static final int MAX_BEFUNDE = 10;

    /**
     * Prueft vor dem Druck, ob jede Bildposition des Bereichs (1-basiert, wie SeiteVon/SeiteBis) in der
     * Seitenliste existiert und als lesbares Bild erkannt wird: Datei vorhanden und lesbar, Bildformat
     * erkannt, Abmessungen lesbar. Die vollstaendige Dekodierung erfolgt erst beim Druck der Seite.
     *
     * @return Befunde; leer, wenn alle Seiten verfuegbar sind
     */
    static List<String> pruefeVerfuegbarkeit(List<Path> seiten, int von, int bis) {
        List<String> befunde = new ArrayList<>();
        if (seiten == null) {
            befunde.add("Die Seitenliste des Bandes ist nicht verfuegbar.");
            return befunde;
        }
        if (von < 1 || bis < von) {
            befunde.add("Ungueltiger Seitenbereich " + von + "-" + bis + ".");
            return befunde;
        }
        int weitere = 0;
        for (int position = von; position <= bis; position++) {
            String befund = pruefeSeite(seiten, position);
            if (befund == null) {
                continue;
            }
            if (befunde.size() < MAX_BEFUNDE) {
                befunde.add(befund);
            } else {
                weitere++;
            }
        }
        if (weitere > 0) {
            befunde.add("... sowie " + weitere + " weitere Seite(n).");
        }
        return befunde;
    }

    private static String pruefeSeite(List<Path> seiten, int position) {
        if (position > seiten.size()) {
            return "Bildposition " + position + ": nicht im Bildordner vorhanden (der Band hat "
                    + seiten.size() + " Bilder).";
        }
        Path datei = seiten.get(position - 1);
        String name = "Bildposition " + position + " (" + datei.getFileName() + ")";
        if (!Files.isRegularFile(datei)) {
            return name + ": Datei fehlt.";
        }
        if (!Files.isReadable(datei)) {
            return name + ": Datei nicht lesbar.";
        }
        try (ImageInputStream ein = ImageIO.createImageInputStream(datei.toFile())) {
            if (ein == null) {
                return name + ": Datei nicht lesbar.";
            }
            Iterator<ImageReader> leser = ImageIO.getImageReaders(ein);
            if (!leser.hasNext()) {
                return name + ": kein erkennbares Bildformat.";
            }
            ImageReader r = leser.next();
            try {
                r.setInput(ein, true, true);
                if (r.getWidth(0) <= 0 || r.getHeight(0) <= 0) {
                    return name + ": Bild ohne gueltige Abmessungen.";
                }
            } finally {
                r.dispose();
            }
        } catch (Exception | LinkageError e) {
            return name + ": Bild nicht lesbar (" + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage()) + ").";
        }
        return null;
    }

    // --------------------------------------------------------------------------------------------
    // Druckausfuehrung
    // --------------------------------------------------------------------------------------------

    /** Laedt die druckfertige Seite zur Position (0-basiert im Bereich). Liefert nie null bei Erfolg. */
    interface Seitenquelle<S> {
        S lade(int index) throws Exception;
    }

    /** Anbindung der Druck-API. */
    interface Druckziel<S> {
        /** Uebergibt eine Seite; false = Seite wurde nicht gedruckt. */
        boolean druckeSeite(S seite) throws Exception;

        /** Schliesst den Auftrag ab; false = Auftrag nicht abgeschlossen. */
        boolean beende() throws Exception;

        /** Bricht den Auftrag ab (frueheste Gelegenheit, ggf. asynchron). */
        void breche() throws Exception;
    }

    interface Fortschritt {
        void melde(int erledigt, int gesamt);
    }

    enum Status { ERFOLG, ABGEBROCHEN, FEHLER }

    /**
     * @param uebergeben Anzahl der an das Druckziel uebergebenen Seiten
     * @param meldung    Erlaeuterung fuer den Benutzer (bei ERFOLG leer)
     */
    record Ergebnis(Status status, int gesamt, int uebergeben, String meldung) {
    }

    /**
     * Druckt {@code gesamt} Seiten nacheinander. Laeuft im Hintergrund-Thread; blockiert nur diesen.
     * Jede Ausnahme fuehrt zu FEHLER und Abbruch des Auftrags; ein Abbruchwunsch wird vor jeder Seite und
     * vor dem Abschluss geprueft (eine laufende Seitenuebergabe ist nicht unterbrechbar).
     */
    static <S> Ergebnis fuehreAus(int gesamt, Seitenquelle<S> quelle, Druckziel<S> ziel,
                                  BooleanSupplier abgebrochen, Fortschritt fortschritt) {
        int uebergeben = 0;
        boolean auftragBeendet = false;
        try {
            if (gesamt <= 0) {
                return new Ergebnis(Status.FEHLER, gesamt, 0, "Der Seitenbereich enthaelt keine Seiten.");
            }
            for (int i = 0; i < gesamt; i++) {
                if (abgebrochen.getAsBoolean()) {
                    return new Ergebnis(Status.ABGEBROCHEN, gesamt, uebergeben, "Der Druck wurde abgebrochen.");
                }
                S seite;
                try {
                    seite = quelle.lade(i);
                } catch (Exception e) {
                    return new Ergebnis(Status.FEHLER, gesamt, uebergeben,
                            "Seite " + (i + 1) + " von " + gesamt + " konnte nicht geladen werden: " + text(e));
                }
                if (seite == null) {
                    return new Ergebnis(Status.FEHLER, gesamt, uebergeben,
                            "Seite " + (i + 1) + " von " + gesamt + " konnte nicht geladen werden.");
                }
                boolean gedruckt;
                try {
                    gedruckt = ziel.druckeSeite(seite);
                } catch (Exception e) {
                    return new Ergebnis(Status.FEHLER, gesamt, uebergeben,
                            "Fehler beim Drucken von Seite " + (i + 1) + " von " + gesamt + ": " + text(e));
                }
                if (!gedruckt) {
                    return new Ergebnis(Status.FEHLER, gesamt, uebergeben,
                            "Seite " + (i + 1) + " von " + gesamt + " wurde vom Drucksystem nicht angenommen.");
                }
                uebergeben++;
                fortschritt.melde(uebergeben, gesamt);
            }
            if (abgebrochen.getAsBoolean()) {
                return new Ergebnis(Status.ABGEBROCHEN, gesamt, uebergeben, "Der Druck wurde abgebrochen.");
            }
            boolean beendet;
            try {
                beendet = ziel.beende();
            } catch (Exception e) {
                return new Ergebnis(Status.FEHLER, gesamt, uebergeben,
                        "Der Druckauftrag konnte nicht abgeschlossen werden: " + text(e));
            }
            if (!beendet) {
                return new Ergebnis(Status.FEHLER, gesamt, uebergeben,
                        "Der Druckauftrag konnte nicht abgeschlossen werden.");
            }
            auftragBeendet = true;
            return new Ergebnis(Status.ERFOLG, gesamt, uebergeben, "");
        } finally {
            // auch bei unerwarteten Fehlern (z. B. Speichermangel): Auftrag nicht offen lassen
            if (!auftragBeendet) {
                try {
                    ziel.breche();
                } catch (Exception ignoriert) {
                    // Der Abbruch ist bestmoeglich; der eigentliche Fehler bleibt massgeblich.
                }
            }
        }
    }

    /** Meldetext fuer den Benutzer nach Ende des Auftrags; null bei Erfolg. */
    static String fehlertext(Ergebnis e) {
        if (e.status() == Status.ERFOLG) {
            return null;
        }
        String text = e.meldung();
        if (e.uebergeben() > 0) {
            text += "\n\nDer Auftrag wurde abgebrochen. " + e.uebergeben() + " von " + e.gesamt()
                    + " Seite(n) waren bereits an das Drucksystem uebergeben; je nach Drucker koennen diese "
                    + "trotzdem ausgegeben werden.";
        } else {
            text += "\n\nEs wurde keine Seite an das Drucksystem uebergeben.";
        }
        return text;
    }

    private static String text(Throwable t) {
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }
}
