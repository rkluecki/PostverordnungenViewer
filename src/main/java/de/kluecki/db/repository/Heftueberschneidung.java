package de.kluecki.db.repository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * ORD-NAV-04 Schritt 7 (D1, ORD-ENT-NAV-09/-10; NAV-03 Abschnitt 5.3): datenbankfreie Einordnung, wie sich der
 * Seitenbereich eines Hefts mit den übrigen Heften desselben Bands überschneidet. Oberfläche (Vorprüfung) und
 * {@link HeftRepository} (Prüfung im Schreibvorgang unter Sperre) verwenden dieselbe Methode {@link #pruefe}.
 *
 * <p>Die Heftnummer spielt keine Rolle (D1c), maßgeblich ist allein die Seitenfolge.
 */
public final class Heftueberschneidung {

    private Heftueberschneidung() {
    }

    /** Einordnung eines Heftpaars mit mindestens einer gemeinsamen Seite, in der Prüfreihenfolge von 5.3. */
    public enum Art {
        IDENTISCH, AUFNAHME, MEHRSEITIG, UEBERGANGSSEITE;

        public boolean sperrt() {
            return this != UEBERGANGSSEITE;
        }
    }

    /**
     * Wirksamer Seitenbereich eines Hefts. Eine fehlende Endseite bedeutet eine einzelne Seite;
     * ein Heft ohne Anfangsseite hat keinen Bereich und wird übergangen.
     */
    public record Heftbereich(int heftId, String nummer, int von, int bis) {

        /** @return {@code null}, wenn das Heft keine gültige Anfangsseite hat */
        public static Heftbereich aus(int heftId, String nummer, Integer von, Integer bis) {
            if (von == null || von <= 0) return null;
            return new Heftbereich(heftId, nummer, von, bis == null || bis < von ? von : bis);
        }

        String text() {
            return "Heft " + (nummer == null || nummer.isBlank() ? "(ohne Nummer)" : nummer)
                    + " (" + seiten(von, bis) + ")";
        }
    }

    /** Ein überschneidendes Heft mit Einordnung und gemeinsamem Bereich. */
    public record Konflikt(Heftbereich heft, Art art, int gemeinsamVon, int gemeinsamBis, boolean umschliesst) {

        public int gemeinsameSeiten() {
            return gemeinsamBis - gemeinsamVon + 1;
        }

        String sperrtext() {
            return switch (art) {
                case IDENTISCH -> "hat denselben Bereich wie " + heft.text();
                case AUFNAHME -> umschliesst ? "umschließt " + heft.text() : "liegt vollständig in " + heft.text();
                case MEHRSEITIG -> "überschneidet sich mit " + heft.text() + " in " + gemeinsameSeiten()
                        + " Seiten (" + seiten(gemeinsamVon, gemeinsamBis) + ")";
                case UEBERGANGSSEITE -> "teilt S. " + gemeinsamVon + " mit " + heft.text();
            };
        }

        String uebergangstext() {
            String lage = gemeinsamVon == heft.bis() ? "letzte" : "erste";
            return "S. " + gemeinsamVon + " ist zugleich die " + lage + " Seite von " + heft.text() + ".";
        }
    }

    /** Ergebnis der Prüfung eines Bereichs gegen alle übrigen Hefte. */
    public record Ergebnis(int von, int bis, List<Konflikt> konflikte) {

        public Ergebnis {
            konflikte = List.copyOf(konflikte);
        }

        public boolean frei() {
            return konflikte.isEmpty();
        }

        public boolean gesperrt() {
            return konflikte.stream().anyMatch(k -> k.art().sperrt());
        }

        /** Nur Übergangsseiten: Speichern nach einer ausdrücklichen Bestätigung. */
        public boolean brauchtBestaetigung() {
            return !konflikte.isEmpty() && !gesperrt();
        }

        public List<Konflikt> sperren() {
            return konflikte.stream().filter(k -> k.art().sperrt()).toList();
        }

        public List<Konflikt> uebergaenge() {
            return konflikte.stream().filter(k -> !k.art().sperrt()).toList();
        }

        /** Meldung bei Sperre; führt alle Konflikte auf, nicht nur den ersten (NAV-03, 5.3). */
        public String sperrmeldung() {
            StringBuilder text = new StringBuilder("Speichern nicht möglich. Der Bereich ")
                    .append(seiten(von, bis));
            List<Konflikt> sperren = sperren();
            if (sperren.size() == 1) {
                text.append(' ').append(sperren.getFirst().sperrtext()).append('.');
            } else {
                text.append(" steht im Konflikt mit mehreren Heften:");
                for (Konflikt k : sperren) text.append("\n– ").append(k.sperrtext());
            }
            return text.append("\n\nZulässig ist höchstens eine gemeinsame Übergangsseite zwischen zwei ")
                    .append("aufeinanderfolgenden Heften.").toString();
        }

        /** Eine gemeinsame Bestätigung für alle Übergangsseiten (D1b). */
        public String bestaetigungsfrage() {
            StringBuilder text = new StringBuilder();
            for (Konflikt k : uebergaenge()) text.append(k.uebergangstext()).append('\n');
            return text.append(uebergaenge().size() == 1 ? "Als gemeinsame Übergangsseite speichern?"
                    : "Als gemeinsame Übergangsseiten speichern?").toString();
        }

        /** Ablehnung im Schreibvorgang, wenn eine Übergangsseite ohne Bestätigung entstünde. */
        public String fehlendeBestaetigung() {
            StringBuilder text = new StringBuilder("Speichern nicht möglich. Der Bereich ")
                    .append(seiten(von, bis)).append(" enthält eine gemeinsame Übergangsseite, die nicht bestätigt ist:");
            for (Konflikt k : uebergaenge()) text.append("\n– ").append(k.uebergangstext());
            return text.toString();
        }

        /** D1d: Hinweis auf einen unzulässigen Altkonflikt im gespeicherten Stand (nur lesend). */
        public String altkonflikthinweis() {
            StringBuilder text = new StringBuilder("Hinweis: Der gespeicherte Bereich ")
                    .append(seiten(von, bis)).append(" überschneidet sich unzulässig:");
            for (Konflikt k : sperren()) text.append("\n– ").append(k.sperrtext());
            return text.append("\nÄnderungen ohne Einfluss auf den Seitenbereich bleiben möglich. ")
                    .append("Ein geänderter Seitenbereich muss die Regeln einhalten.").toString();
        }

        /** Kurzfassung für das Schreibjournal. */
        /**
         * ORD-NAV-04.4 (R1): Text, mit dem der Nutzer genau die angezeigten Übergangsseiten bestätigt
         * (Heft-ID und gemeinsame Seiten); {@code null}, wenn nichts zu bestätigen ist.
         */
        public String bestaetigung() {
            return brauchtBestaetigung() ? nachweis() : null;
        }

        /** R1: Die Bestätigung gilt nur für genau die Konflikte, die bei der Rückfrage angezeigt wurden. */
        public boolean bestaetigtDurch(String bestaetigung) {
            return !brauchtBestaetigung() || nachweis().equals(bestaetigung);
        }

        /** R1: Meldung, wenn sich die Übergangsseiten seit der Bestätigung geändert haben. */
        public String geaenderteBestaetigung() {
            StringBuilder text = new StringBuilder("Speichern nicht möglich. Die gemeinsamen Übergangsseiten des Bereichs ")
                    .append(seiten(von, bis)).append(" haben sich seit der Bestätigung geändert. Aktuell betroffen:");
            for (Konflikt k : uebergaenge()) text.append("\n– ").append(k.uebergangstext());
            return text.append("\n\nBitte erneut speichern und die Übergangsseiten neu bestätigen.").toString();
        }

        public String nachweis() {
            List<String> teile = new ArrayList<>();
            for (Konflikt k : konflikte) {
                teile.add(k.art() + " HeftID " + k.heft().heftId() + " S. " + k.gemeinsamVon() + "-" + k.gemeinsamBis());
            }
            return String.join("; ", teile);
        }
    }

    /**
     * Ordnet den zu speichernden Bereich [von, bis] gegen jedes andere Heft ein (NAV-03, 5.3):
     * n ≤ 0 keine Überschneidung; gleiche Grenzen identisch; Enthaltensein Aufnahme; n ≥ 2 mehrseitig;
     * n = 1 Übergangsseite. {@code null}-Einträge (Hefte ohne Anfangsseite) werden übergangen.
     */
    public static Ergebnis pruefe(int von, int bis, List<Heftbereich> andere) {
        if (von <= 0 || bis < von) {
            throw new IllegalArgumentException("Ungültiger Seitenbereich " + von + "-" + bis);
        }
        List<Konflikt> konflikte = new ArrayList<>();
        for (Heftbereich b : andere) {
            if (b == null) continue;
            int gemeinsamVon = Math.max(von, b.von());
            int gemeinsamBis = Math.min(bis, b.bis());
            if (gemeinsamBis - gemeinsamVon + 1 <= 0) continue;
            boolean inB = von >= b.von() && bis <= b.bis();
            boolean umschliesst = b.von() >= von && b.bis() <= bis;
            Art art;
            if (von == b.von() && bis == b.bis()) art = Art.IDENTISCH;
            else if (inB || umschliesst) art = Art.AUFNAHME;
            else if (gemeinsamBis > gemeinsamVon) art = Art.MEHRSEITIG;
            else art = Art.UEBERGANGSSEITE;
            konflikte.add(new Konflikt(b, art, gemeinsamVon, gemeinsamBis, art == Art.AUFNAHME && !inB));
        }
        konflikte.sort(Comparator.comparingInt((Konflikt k) -> k.heft().von()).thenComparingInt(k -> k.heft().heftId()));
        return new Ergebnis(von, bis, konflikte);
    }

    /** D1d: Ist der wirksame Bereich gegenüber dem gespeicherten unverändert? Leere Endseite = Anfangsseite. */
    public static boolean unveraendert(Integer gespeichertVon, Integer gespeichertBis, Integer neuVon, Integer neuBis) {
        Heftbereich alt = Heftbereich.aus(0, null, gespeichertVon, gespeichertBis);
        Heftbereich neu = Heftbereich.aus(0, null, neuVon, neuBis);
        if (alt == null || neu == null) return alt == null && neu == null;
        return alt.von() == neu.von() && alt.bis() == neu.bis();
    }

    static String seiten(int von, int bis) {
        return von == bis ? "S. " + von : "S. " + von + "–" + bis;
    }
}
