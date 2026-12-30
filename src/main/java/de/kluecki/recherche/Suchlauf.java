package de.kluecki.recherche;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Ein Durchlauf über den Bestand: erst die erfassten Einträge, dann der OCR-Text Band für Band. Der Lauf hält nur
 * Trefferdaten. Lesefehler werden je Band festgehalten; der Lauf geht mit dem nächsten Band weiter.
 */
public final class Suchlauf {
    /** Nach so vielen unlesbaren Bänden in Folge ist die Datenbank nicht erreichbar; weitere Versuche entfallen. */
    static final int MAX_FEHLER_IN_FOLGE = 3;

    /** @param zuerst Band, der zuerst durchsucht wird (der gerade geöffnete), oder {@code null} */
    public record Auftrag(Suchkern kern, Set<Treffer.Quelle> quellen, Predicate<Bestand.Band> bereich,
                          boolean mitForschungsnotizen, Integer zuerst) {
    }

    /** Zwischenstand; {@code neue} enthält nur die seit der letzten Meldung gefundenen Treffer. */
    public record Fortschritt(int baende, int baendeGesamt, int seiten, List<Treffer> neue) {
    }

    public record Lesefehler(String was, String grund, boolean band) {
    }

    /**
     * @param treffer  vollständig und in {@link Treffer#ORDNUNG}
     * @param seiten   durchsuchte Seiten mit OCR-Text
     * @param ohneOcr  Seiten im Suchbereich ohne OCR-Text, sie bleiben zwangsläufig undurchsucht
     * @param luecken  Bände mit Seiten ohne OCR-Text, mit Anzahl
     * @param assistent Vorschläge, nur nach einem vollständigen Lauf ohne Treffer, sonst {@code null}
     */
    public record Ergebnis(List<Treffer> treffer, int baende, int seiten, int ohneOcr, List<String> luecken,
                           List<Lesefehler> fehler, Suchassistent.Befund assistent) {
        public boolean vollstaendig() {
            return fehler.isEmpty();
        }
    }

    private final Auftrag auftrag;
    private final Runnable pruefeAbbruch;
    private final Consumer<Fortschritt> meldung;
    private final List<Treffer> treffer = new ArrayList<>();
    private final List<Lesefehler> fehler = new ArrayList<>();
    private final List<String> luecken = new ArrayList<>();
    private final Suchassistent assistent;
    private int gemeldet;
    private int seiten;
    private int ohneOcr;

    private Suchlauf(Auftrag auftrag, Runnable pruefeAbbruch, Consumer<Fortschritt> meldung) {
        this.auftrag = auftrag;
        this.pruefeAbbruch = pruefeAbbruch;
        this.meldung = meldung;
        this.assistent = new Suchassistent(auftrag.kern());
    }

    /**
     * @param pruefeAbbruch wirft {@link CancellationException}, sobald der Lauf enden soll
     * @throws RuntimeException wenn keine der gewählten Quellen lesbar war
     */
    public static Ergebnis starte(Bestand bestand, Auftrag auftrag, Runnable pruefeAbbruch,
                                  Consumer<Fortschritt> meldung) {
        return new Suchlauf(auftrag, pruefeAbbruch, meldung).laufe(bestand);
    }

    private Ergebnis laufe(Bestand bestand) {
        RuntimeException ersterFehler = null;
        int gelesen = 0;
        if (auftrag.quellen().contains(Treffer.Quelle.HEFTEINTRAEGE)) {
            RuntimeException f = eintraege("Hefteinträge", bestand::hefteintraege);
            ersterFehler = f;
            gelesen += f == null ? 1 : 0;
        }
        if (auftrag.quellen().contains(Treffer.Quelle.INHALTE)
                || auftrag.quellen().contains(Treffer.Quelle.ABSCHNITTE)) {
            RuntimeException f = eintraege("Inhaltseinheiten und Abschnitte", bestand::inhalte);
            ersterFehler = ersterFehler == null ? f : ersterFehler;
            gelesen += f == null ? 1 : 0;
        }
        int baende = 0;
        if (auftrag.quellen().contains(Treffer.Quelle.OCR)) {
            List<Bestand.Band> liste = null;
            try {
                pruefeAbbruch.run();
                liste = new ArrayList<>(bestand.baende().stream().filter(auftrag.bereich()).toList());
                gelesen++;
            } catch (CancellationException e) {
                throw e;
            } catch (RuntimeException e) {
                ersterFehler = ersterFehler == null ? e : ersterFehler;
                fehler.add(new Lesefehler("OCR-Text", grund(e), false));
            }
            if (liste != null) {
                baende = liste.size();
                ocr(bestand, liste);
            }
        }
        if (gelesen == 0 && ersterFehler != null) {
            throw ersterFehler;
        }
        pruefeAbbruch.run();
        treffer.sort(Treffer.ORDNUNG);
        return new Ergebnis(List.copyOf(treffer), baende, seiten, ohneOcr, List.copyOf(luecken), List.copyOf(fehler),
                treffer.isEmpty() && fehler.isEmpty() ? assistent.befund() : null);
    }

    private RuntimeException eintraege(String was, java.util.function.Supplier<List<Bestand.Eintrag>> lade) {
        try {
            pruefeAbbruch.run();
            for (Bestand.Eintrag e : lade.get()) {
                if (!auftrag.bereich().test(e.band()) || !auftrag.quellen().contains(quelle(e))) {
                    continue;
                }
                Treffer t = Treffer.aus(e, auftrag.mitForschungsnotizen(), auftrag.kern());
                if (t != null) {
                    treffer.add(t);
                } else if (treffer.isEmpty()) {
                    assistent.sammle(List.of(e.suchtext(auftrag.mitForschungsnotizen()).vergleichstext()));
                }
            }
            melde(0, 0);
            return null;
        } catch (CancellationException e) {
            throw e;
        } catch (RuntimeException e) {
            fehler.add(new Lesefehler(was, grund(e), false));
            return e;
        }
    }

    private static Treffer.Quelle quelle(Bestand.Eintrag e) {
        return switch (e.stufe()) {
            case HEFTEINTRAG -> Treffer.Quelle.HEFTEINTRAEGE;
            case INHALTSEINHEIT -> Treffer.Quelle.INHALTE;
            case ABSCHNITT -> Treffer.Quelle.ABSCHNITTE;
        };
    }

    private void ocr(Bestand bestand, List<Bestand.Band> liste) {
        if (auftrag.zuerst() != null) {
            liste.sort(java.util.Comparator.comparing(b -> b.id() != auftrag.zuerst()));
        }
        melde(0, liste.size());
        int inFolge = 0;
        for (int i = 0; i < liste.size(); i++) {
            Bestand.Band band = liste.get(i);
            String name = band.gebiet() + " " + band.anzeige()
                    + (band.titel() == null || band.titel().isBlank() ? "" : " – " + band.titel());
            if (inFolge >= MAX_FEHLER_IN_FOLGE) {
                fehler.add(new Lesefehler(name, "nicht mehr versucht, weil mehrere Bände nacheinander nicht lesbar waren", true));
                continue;
            }
            int vorher = ohneOcr;
            try {
                pruefeAbbruch.run();
                bestand.seiten(band.id(), s -> {
                    pruefeAbbruch.run();
                    if (Suchkern.leer(s.original()) && Suchkern.leer(s.korrigiert())) {
                        ohneOcr++;
                        return;
                    }
                    seiten++;
                    var text = Suchkern.Seitentext.aus(s.original(), s.korrigiert());
                    Treffer t = Treffer.aus(band, s, text, auftrag.kern());
                    if (t != null) {
                        treffer.add(t);
                    } else if (treffer.isEmpty()) {
                        assistent.sammle(text.fassungen());
                    }
                });
                inFolge = 0;
            } catch (CancellationException e) {
                throw e;
            } catch (RuntimeException e) {
                inFolge++;
                fehler.add(new Lesefehler(name, grund(e), true));
            }
            if (ohneOcr > vorher) {
                luecken.add(name + ": " + (ohneOcr - vorher));
            }
            melde(i + 1, liste.size());
        }
    }

    private void melde(int baende, int gesamt) {
        List<Treffer> neue = List.copyOf(treffer.subList(gemeldet, treffer.size()));
        gemeldet = treffer.size();
        meldung.accept(new Fortschritt(baende, gesamt, seiten, neue));
    }

    private static String grund(RuntimeException e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
