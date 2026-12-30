package de.kluecki.recherche;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * ORD-167: belegte Ortsnamenvarianten aus einer Exportdatei von Itinerarium, nur gelesen und nur im Speicher.
 * Ordinata pflegt keine eigenen Ortsdaten. Aufbau der Datei: ORD-SUCHE.03, Schnittstelle Ortsnamenvarianten.
 *
 * <p>Eine beschädigte oder unvollständige Datei wird ganz abgewiesen. Eine Schreibweise ohne Quellenangabe gilt
 * nicht als belegt; sie wird nie gesucht, zählt aber mit, wenn zu entscheiden ist, ob ein Name eindeutig ist.</p>
 */
public final class Variantenverzeichnis {
    static final String KENNUNG = "#Ortsnamenvarianten";
    static final String SPALTEN = "OrtID\tAnsetzungsname\tLandStaat\tOrtNameHistorischID\tHistorischerName\t"
            + "ZeitraumVon\tZeitraumBis\tSpracheOderKontext\tQuelleHinweis";
    private static final Set<String> KOPFFELDER =
            Set.of("Format", "Herkunft", "Exportversion", "ExportiertAm", "Datensaetze");
    private static final long MAX_BYTES = 64L << 20;

    /** Herkunft und Versionsstand; die Prüfsumme bezeichnet genau diese Datei. */
    public record Stand(String datei, String herkunft, String exportversion, String exportiertAm, String pruefsumme,
                        int orte, int varianten, List<String> abgewiesen) {
        public String kurz() {
            return herkunft + ", Version " + exportversion + ", exportiert am " + exportiertAm;
        }
    }

    public record Ort(int id, String name, String land) {
        public String anzeige() {
            return name + " (" + (land.isEmpty() ? "" : land + ", ") + "Ort " + id + ")";
        }
    }

    /** Ein Nachweis einer Schreibweise. */
    public record Beleg(int id, Ort ort, String schreibweise, LocalDate von, LocalDate bis, String kontext,
                        String quelle) {
        boolean ohneZeitraum() {
            return von == null && bis == null;
        }

        /** Ohne Zeitraumangabe oder überschneidend; bei unbekanntem Jahr der Quelle nicht feststellbar. */
        boolean gilt(Zeitraum z) {
            return ohneZeitraum() || z.bekannt() && (von == null || von.getYear() <= z.bis())
                    && (bis == null || bis.getYear() >= z.von());
        }

        /**
         * Nur mit vollständigem Belegzeitraum, der alle Jahre der Quelle ganz umfasst. Eine fehlende Angabe ist
         * kein Nachweis unbegrenzter Gültigkeit (ORD-SUCHE.03b).
         */
        boolean giltSicher(Zeitraum z) {
            return von != null && bis != null && z.bekannt() && !von.isAfter(LocalDate.of(z.von(), 1, 1))
                    && !bis.isBefore(LocalDate.of(z.bis(), 12, 31));
        }

        String nachweis() {
            String zeit = ohneZeitraum() ? "Zeitraum nicht angegeben"
                    : von == null ? "belegt bis " + bis.getYear() : bis == null ? "belegt ab " + von.getYear()
                    : "belegt " + (von.getYear() == bis.getYear() ? "" + von.getYear() : von.getYear() + "–" + bis.getYear());
            return zeit + (kontext.isEmpty() ? "" : ", " + kontext) + ", Quelle: " + quelle;
        }
    }

    /**
     * Zusätzlich gesuchte Schreibweise.
     *
     * @param ansetzung    heutiger Ansetzungsname; {@code belege} weisen dann das eingegebene Suchwort nach
     * @param mehrdeutig   auch für einen anderen Ort verzeichnet, nur nach ausdrücklicher Ortswahl verwendet
     */
    public record Schreibweise(String text, Ort ort, List<Beleg> belege, boolean ansetzung, boolean mehrdeutig,
                               String suchwort) {
        /** Darf hinter NICHT ausschließen. Für den Ansetzungsnamen ist keine Gültigkeit verzeichnet. */
        boolean schliesstAus(Zeitraum z) {
            return !ansetzung && belege.stream().anyMatch(b -> b.giltSicher(z));
        }

        String begruendung(Zeitraum z) {
            String t;
            if (ansetzung) {
                t = "„" + text + "“ ist der Ansetzungsname von " + ort.anzeige() + "; Suchwort „" + suchwort + "“ "
                        + belege.stream().map(Beleg::nachweis).collect(Collectors.joining(" / "));
            } else {
                List<Beleg> passend = belege.stream().filter(b -> b.gilt(z)).toList();
                t = "„" + text + "“ zu " + ort.anzeige() + ", " + (passend.isEmpty() ? belege : passend).stream()
                        .map(Beleg::nachweis).collect(Collectors.joining(" / "));
                if (passend.isEmpty()) {
                    t += z.bekannt() ? " · " + z.text() + " außerhalb des Belegzeitraums"
                            : " · Jahr der Fundstelle unbekannt, Zeitraum nicht prüfbar";
                }
            }
            return mehrdeutig ? t + " · Schreibweise auch für einen anderen Ort verzeichnet" : t;
        }
    }

    /**
     * Zuordnung eines Suchworts.
     *
     * @param orte        alle Orte, für die das Suchwort als Name verzeichnet ist
     * @param ort         verwendeter Ort oder {@code null}, wenn keiner oder nicht eindeutig
     * @param gewaehlt    der Ort wurde ausdrücklich gewählt
     * @param verwendet   zusätzlich gesuchte Schreibweisen
     * @param mehrdeutige Schreibweisen des Orts, die ohne ausdrückliche Ortswahl nicht verwendet werden
     */
    public record Deutung(String suchwort, String schluessel, List<Ort> orte, Ort ort, boolean gewaehlt,
                          List<Schreibweise> verwendet, List<String> mehrdeutige) {
        /** Gibt es etwas, das nur die suchende Person entscheiden kann? */
        public boolean wahlMoeglich() {
            return gewaehlt || offen() || !mehrdeutige.isEmpty();
        }

        /** Der Name ist verzeichnet, aber nicht eindeutig einem Ort zugeordnet; es wird keine Variante verwendet. */
        public boolean offen() {
            return ort == null && !orte.isEmpty();
        }
    }

    private final Stand stand;
    /** Name in Vergleichsform → alle Orte mit diesem Namen, auch aus unbelegten Angaben. */
    private final Map<String, Set<Integer>> namen = new HashMap<>();
    /** Nur Ansetzungsnamen und belegte Schreibweisen. */
    private final Map<String, Set<Integer>> suchbar = new HashMap<>();
    private final Map<Integer, Ort> orte = new LinkedHashMap<>();
    private final Map<Integer, List<Beleg>> belege = new HashMap<>();

    public static Variantenverzeichnis lies(Path datei) throws IOException {
        if (Files.size(datei) > MAX_BYTES) {
            throw new IOException("Die Datei ist größer als 64 MB.");
        }
        return new Variantenverzeichnis(datei.getFileName().toString(), Files.readAllBytes(datei));
    }

    Variantenverzeichnis(String datei, byte[] inhalt) throws IOException {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(inhalt)).toString();
        } catch (CharacterCodingException e) {
            throw new IOException("Die Datei ist nicht als UTF-8 gespeichert.");
        }
        String[] zeilen = (text.startsWith("\uFEFF") ? text.substring(1) : text).split("\r?\n", -1);
        if (!zeilen[0].equals(KENNUNG)) {
            throw new IOException("Die Datei ist kein Export von Ortsnamenvarianten (Kennung in Zeile 1 fehlt).");
        }
        Map<String, String> kopf = new HashMap<>();
        int i = 1;
        for (; i < zeilen.length && zeilen[i].startsWith("#"); i++) {
            String[] f = zeilen[i].substring(1).split("\t", -1);
            if (f.length != 2 || !KOPFFELDER.contains(f[0]) || f[1].isBlank() || kopf.put(f[0], f[1].strip()) != null) {
                throw new IOException("Zeile " + (i + 1) + ": ungültige, leere oder doppelte Kopfangabe.");
            }
        }
        if (!kopf.keySet().equals(KOPFFELDER)) {
            Set<String> fehlt = new TreeSet<>(KOPFFELDER);
            fehlt.removeAll(kopf.keySet());
            throw new IOException("Kopfangaben fehlen: " + String.join(", ", fehlt) + ".");
        }
        if (!kopf.get("Format").equals("1")) {
            throw new IOException("Dateiformat " + kopf.get("Format") + " ist nicht bekannt; erwartet wird 1.");
        }
        try {
            LocalDateTime.parse(kopf.get("ExportiertAm"));
        } catch (DateTimeParseException e) {
            throw new IOException("ExportiertAm ist kein gültiger Zeitpunkt (JJJJ-MM-TTThh:mm:ss).");
        }
        if (i >= zeilen.length || !zeilen[i].equals(SPALTEN)) {
            throw new IOException("Zeile " + (i + 1) + ": Die Spaltenüberschriften stimmen nicht mit Format 1 überein.");
        }
        List<String> abgewiesen = new ArrayList<>();
        Set<Integer> kennungen = new HashSet<>();
        int datensaetze = 0;
        int varianten = 0;
        for (i++; i < zeilen.length; i++) {
            if (zeilen[i].isEmpty()) {
                if (i == zeilen.length - 1) {
                    break;
                }
                throw new IOException("Zeile " + (i + 1) + " ist leer.");
            }
            varianten += lies(i + 1, zeilen[i].split("\t", -1), kennungen, abgewiesen) ? 1 : 0;
            datensaetze++;
        }
        if (!kopf.get("Datensaetze").equals(String.valueOf(datensaetze))) {
            throw new IOException("Die Datei ist unvollständig: " + kopf.get("Datensaetze")
                    + " Datensätze angekündigt, " + datensaetze + " vorhanden.");
        }
        stand = new Stand(datei, kopf.get("Herkunft"), kopf.get("Exportversion"), kopf.get("ExportiertAm"),
                pruefsumme(inhalt), orte.size(), varianten, List.copyOf(abgewiesen));
    }

    /** @return ob die Zeile eine belegte Schreibweise enthält */
    private boolean lies(int zeile, String[] f, Set<Integer> kennungen, List<String> abgewiesen) throws IOException {
        if (f.length != 9) {
            throw new IOException("Zeile " + zeile + ": 9 Spalten erwartet, " + f.length + " gefunden.");
        }
        for (int k = 0; k < f.length; k++) {
            f[k] = Normalizer.normalize(f[k].strip(), Normalizer.Form.NFC);
        }
        int ortId = kennung(zeile, "OrtID", f[0]);
        if (schluessel(f[1]).isEmpty()) {
            throw new IOException("Zeile " + zeile + ": Der Ansetzungsname fehlt.");
        }
        Ort ort = new Ort(ortId, f[1], f[2]);
        Ort bekannt = orte.putIfAbsent(ortId, ort);
        if (bekannt != null && !bekannt.equals(ort)) {
            throw new IOException("Zeile " + zeile + ": Die OrtID " + ortId + " steht für zwei verschiedene Orte.");
        }
        merke(namen, f[1], ortId);
        merke(suchbar, f[1], ortId);
        if (f[3].isEmpty()) {
            if (!String.join("", List.of(f).subList(4, 9)).isEmpty()) {
                throw new IOException("Zeile " + zeile + ": Die OrtNameHistorischID fehlt.");
            }
            return false;   // Ort ohne historische Namen; nötig, um gleichnamige Orte zu erkennen
        }
        int id = kennung(zeile, "OrtNameHistorischID", f[3]);
        if (!kennungen.add(id)) {
            throw new IOException("Zeile " + zeile + ": Die OrtNameHistorischID " + id + " kommt mehrfach vor.");
        }
        LocalDate von = datum(zeile, f[5]);
        LocalDate bis = datum(zeile, f[6]);
        String grund = schluessel(f[4]).isEmpty() ? "kein Name"
                : f[8].codePoints().noneMatch(Character::isLetterOrDigit) ? "ohne Quellenangabe"
                : von != null && bis != null && von.isAfter(bis) ? "Zeitraum endet vor seinem Beginn" : null;
        merke(namen, f[4], ortId);
        if (grund != null) {
            abgewiesen.add("Zeile " + zeile + ": „" + f[4] + "“ zu " + ort.anzeige() + " – " + grund);
            return false;
        }
        merke(suchbar, f[4], ortId);
        belege.computeIfAbsent(ortId, x -> new ArrayList<>()).add(new Beleg(id, ort, f[4], von, bis, f[7], f[8]));
        return true;
    }

    private static void merke(Map<String, Set<Integer>> ziel, String name, int ortId) {
        ziel.computeIfAbsent(schluessel(name), x -> new LinkedHashSet<>()).add(ortId);
    }

    private static int kennung(int zeile, String spalte, String wert) throws IOException {
        if (!wert.matches("[1-9]\\d{0,8}")) {
            throw new IOException("Zeile " + zeile + ": " + spalte + " ist keine gültige Kennung.");
        }
        return Integer.parseInt(wert);
    }

    private static LocalDate datum(int zeile, String wert) throws IOException {
        try {
            return wert.isEmpty() ? null : LocalDate.parse(wert);
        } catch (DateTimeParseException e) {
            throw new IOException("Zeile " + zeile + ": „" + wert + "“ ist kein gültiges Datum (JJJJ-MM-TT).");
        }
    }

    private static String pruefsumme(byte[] inhalt) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(inhalt));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Vergleichsform eines Namens nach denselben Regeln wie im Suchkern. */
    static String schluessel(String name) {
        StringBuilder b = new StringBuilder();
        for (char c : name.strip().replaceAll("\\s+", " ").toCharArray()) {
            b.append(Vergleichstext.vergleichszeichen(c));
        }
        return b.toString();
    }

    public Stand stand() {
        return stand;
    }

    /**
     * @param wortlaut Suchwort ohne Maskierung
     * @param wahlen   ausdrücklich gewählte OrtID je Suchwort; eine unpassende Wahl gilt als keine
     */
    Deutung deute(String suchwort, String wortlaut, Map<String, Integer> wahlen) {
        String schluessel = schluessel(wortlaut);
        Integer wahl = wahlen.get(schluessel);
        List<Ort> moeglich = suchbar.getOrDefault(schluessel, Set.of()).stream().map(orte::get).toList();
        Ort gewaehlt = moeglich.stream().filter(o -> wahl != null && o.id() == wahl).findFirst().orElse(null);
        // Auch ein unbelegter Name eines anderen Orts macht das Suchwort mehrdeutig.
        boolean eindeutig = moeglich.size() == 1 && namen.get(schluessel).size() == 1;
        Ort ort = gewaehlt != null ? gewaehlt : eindeutig ? moeglich.getFirst() : null;
        List<Schreibweise> verwendet = new ArrayList<>();
        List<String> mehrdeutige = new ArrayList<>();
        if (ort != null) {
            Map<String, List<Beleg>> nachName = new LinkedHashMap<>();
            for (Beleg b : belege.getOrDefault(ort.id(), List.of())) {
                nachName.computeIfAbsent(schluessel(b.schreibweise()), x -> new ArrayList<>()).add(b);
            }
            String ansetzung = schluessel(ort.name());
            if (!ansetzung.equals(schluessel) && !nachName.containsKey(ansetzung)) {
                uebernimm(new Schreibweise(ort.name(), ort, List.copyOf(nachName.get(schluessel)), true,
                        namen.get(ansetzung).size() > 1, suchwort), gewaehlt != null, verwendet, mehrdeutige);
            }
            nachName.forEach((name, liste) -> {
                if (!name.equals(schluessel)) {
                    uebernimm(new Schreibweise(liste.getFirst().schreibweise(), ort, List.copyOf(liste), false,
                            namen.get(name).size() > 1, suchwort), gewaehlt != null, verwendet, mehrdeutige);
                }
            });
        }
        return new Deutung(suchwort, schluessel, moeglich, ort, gewaehlt != null, List.copyOf(verwendet),
                List.copyOf(mehrdeutige));
    }

    private static void uebernimm(Schreibweise s, boolean gewaehlt, List<Schreibweise> verwendet,
                                  List<String> mehrdeutige) {
        if (s.mehrdeutig() && !gewaehlt) {
            mehrdeutige.add(s.text());
        } else {
            verwendet.add(s);
        }
    }
}
