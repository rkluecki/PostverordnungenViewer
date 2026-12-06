package de.kluecki.ordinata.security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Zentraler SQL-Abfragekatalog (ORD-SEC-01a.2, Architekturentscheidung E1).
 *
 * <p>Im Modus NUR_LESEN laesst die Schutzhuelle ({@link SchreibgeschuetzteVerbindung}) nur
 * SQL-Texte an den Treiber, die dieser Katalog als registrierte Leseabfrage der Anwendung
 * erkennt: zeichengenau gleich einem Eintrag des beim Aufbau erzeugten Textindex, der alle
 * statischen Eintraege ({@link LeseAbfrage}) und alle Varianten der registrierten dynamischen
 * Formen ({@link DynamischeAbfrageForm}) enthaelt. Es gibt
 * keine allgemeine Freigabe beliebiger SQL-Texte und keine Normalisierung vor dem Vergleich.</p>
 *
 * <p>Beim Aufbau wird jeder Eintrag geprueft: eindeutige Kennung, eindeutiger Text,
 * Zugriffsart LESEN, Anwendungsabfragen zusaetzlich lesend nach
 * {@link SqlLeseKlassifizierer} und Platzhalterzahl gleich Anzahl der Parametertypen (fuer alle
 * Varianten dynamischer Formen gleichermassen).
 * Ein fehlerhafter Katalog verhindert damit bereits den Start.</p>
 *
 * <p>Erweiterungspunkt Schreib-Gateway (ORD-SEC-02, noch nicht umgesetzt): Schreibende
 * Eintraege ({@link RegistrierteAbfrage.Zugriffsart#SCHREIBEN}) werden derzeit abgewiesen.
 * Ein spaeteres Gateway erhaelt einen eigenen Katalog bzw. eigene Pruefung; die Schutzhuelle
 * des Modus NUR_LESEN bleibt davon unberuehrt.</p>
 */
public final class SqlAbfrageKatalog {

    private static final Pattern KENNUNG = Pattern.compile("[A-Z][A-Z0-9_]*(\\.[A-Z][A-Z0-9_]*)+");

    /** Der Katalog der Anwendung. */
    public static final SqlAbfrageKatalog STANDARD = new SqlAbfrageKatalog(
            Arrays.stream(LeseAbfrage.values()).map(LeseAbfrage::abfrage).toList(),
            List.of(OcrGebietssuche.FORM));

    /**
     * ORD-SEC-01a.2 K02: Gemeinsamer, unveraenderlicher Textindex aller statischen Abfragen und
     * saemtlicher endlichen Varianten dynamischer Formen. Eindeutigkeit, Inventar ({@link #alle()})
     * und Laufzeitfreigabe ({@link #erkenne(String)}) beruhen ausschliesslich auf dieser einmal beim
     * Aufbau geprueften Menge; zur Laufzeit gibt es keine weitere (dynamische) Freigabeentscheidung.
     */
    private final Map<String, RegistrierteAbfrage> nachText;
    private final Map<String, RegistrierteAbfrage> nachKennung;
    private final List<DynamischeAbfrageForm> formen;

    /** Fuer Tests im Paket; die Anwendung verwendet ausschliesslich {@link #STANDARD}. */
    SqlAbfrageKatalog(Collection<RegistrierteAbfrage> statisch, List<DynamischeAbfrageForm> formen) {
        this.formen = List.copyOf(formen);
        List<RegistrierteAbfrage> alle = new ArrayList<>(statisch);
        for (DynamischeAbfrageForm f : this.formen) {
            alle.addAll(f.alleVarianten());
        }
        Map<String, RegistrierteAbfrage> text = new LinkedHashMap<>();
        Map<String, RegistrierteAbfrage> kennung = new LinkedHashMap<>();
        for (RegistrierteAbfrage a : alle) {
            pruefe(a);
            if (kennung.putIfAbsent(a.kennung(), a) != null) {
                throw new IllegalArgumentException("Abfragekennung doppelt registriert: " + a.kennung());
            }
            if (text.putIfAbsent(a.sql(), a) != null) {
                throw new IllegalArgumentException("SQL-Text doppelt registriert: " + a.kennung());
            }
        }
        this.nachText = Collections.unmodifiableMap(text);
        this.nachKennung = Collections.unmodifiableMap(kennung);
    }

    private static void pruefe(RegistrierteAbfrage a) {
        if (!KENNUNG.matcher(a.kennung()).matches() && !a.kennung().matches(KENNUNG.pattern() + "\\[\\d+]")) {
            throw new IllegalArgumentException("Ungueltige Abfragekennung: " + a.kennung());
        }
        if (a.zugriffsart() != RegistrierteAbfrage.Zugriffsart.LESEN) {
            throw new IllegalArgumentException("Schreibende Abfragen sind erst mit dem Schreib-Gateway "
                    + "(ORD-SEC-02) registrierbar: " + a.kennung());
        }
        if (a.bereich() == RegistrierteAbfrage.Bereich.ANWENDUNG) {
            String grund = SqlLeseKlassifizierer.ablehnungsgrund(a.sql());
            if (grund != null) {
                throw new IllegalArgumentException("Registrierte Abfrage ist nicht lesend (" + grund + "): "
                        + a.kennung());
            }
            int platzhalter = zaehlePlatzhalter(a.sql());
            if (platzhalter != a.parameter().size()) {
                throw new IllegalArgumentException("Platzhalterzahl " + platzhalter + " passt nicht zu "
                        + a.parameter().size() + " Parametertypen: " + a.kennung());
            }
        }
    }

    /**
     * Liefert die registrierte Abfrage zur Kennung.
     *
     * @throws SicherheitsAusnahme (Art ABFRAGEKATALOG) bei unbekannter Kennung
     */
    public RegistrierteAbfrage abfrage(String kennung) {
        RegistrierteAbfrage a = kennung == null ? null : nachKennung.get(kennung);
        if (a == null) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ABFRAGEKATALOG,
                    "Unbekannte Abfragekennung: " + kennung);
        }
        return a;
    }

    /**
     * Erkennt einen SQL-Text als registrierte Abfrage (zeichengenauer Vergleich).
     *
     * @return die Abfrage oder {@code null}, wenn der Text nicht registriert ist
     */
    public RegistrierteAbfrage erkenne(String sql) {
        return sql == null ? null : nachText.get(sql);
    }

    /** Alle registrierten Abfragen einschliesslich saemtlicher Varianten dynamischer Formen. */
    public Collection<RegistrierteAbfrage> alle() {
        return nachText.values();
    }

    /** Der unveraenderliche Textindex (fuer Pruefungen im Paket). */
    Map<String, RegistrierteAbfrage> textindex() {
        return nachText;
    }

    public List<DynamischeAbfrageForm> formen() {
        return formen;
    }

    /** Zaehlt Platzhalter {@code ?} ausserhalb von Literalen ('...') und Bezeichnern ([...], "..."). */
    static int zaehlePlatzhalter(String sql) {
        int anzahl = 0;
        char ende = 0;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (ende != 0) {
                if (c == ende) {
                    ende = 0; // verdoppeltes Schlusszeichen beginnt sofort wieder: gleichwertig
                }
            } else if (c == '\'' || c == '"') {
                ende = c;
            } else if (c == '[') {
                ende = ']';
            } else if (c == '?') {
                anzahl++;
            }
        }
        return anzahl;
    }
}
