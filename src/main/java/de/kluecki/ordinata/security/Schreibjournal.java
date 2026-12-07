package de.kluecki.ordinata.security;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/**
 * Persistentes Schreibjournal (ORD-SEC-02b, Entscheidung E4; strenges Format ORD-SEC-02b.1).
 *
 * <p>Eine Datei je Tag ({@code schreibjournal-JJJJ-MM-TT.log}) im Protokollordner; Eintraege
 * werden nur angehaengt und mit {@code SYNC} geschrieben. Zeilenformat (genau fuenf Felder):
 * {@code Zeitpunkt | TYP | VorgangsId | Text | ENDE} gefolgt von einem Zeilenumbruch. Texte sind
 * umkehrbar kodiert ({@link #kodiere}) und enthalten daher kein {@code |}. Eine Zeile gilt nur als
 * gueltig, wenn der Zeitpunkt lesbar, der Typ bekannt, die Kennung zulaessig, das Endfeld
 * {@code ENDE} vorhanden <em>und</em> die Zeile mit einem Zeilenumbruch abgeschlossen ist. Eine
 * abgebrochene Zeile (auch ein teilweise geschriebener COMMIT oder AUFGEHOBEN) schliesst daher nie
 * einen Vorgang ab, sondern sperrt als unlesbare Zeile.</p>
 *
 * <p><b>Wiederanlaufschutz:</b> Beim Oeffnen werden <em>alle</em> Journaldateien gelesen (damit
 * ueber Tageswechsel und Neustarts hinweg). Ein Vorgang gilt als abgeschlossen nur mit
 * {@code COMMIT}, {@code ROLLBACK} oder {@code AUFGEHOBEN}. Ein {@code BEGINN} ohne Abschluss,
 * ein {@code UNKLAR}-Vorgang, eine {@code INKONSISTENZ} ohne {@code AUFGEHOBEN} oder eine
 * unlesbare Zeile sperren alle Schreibvorgaenge. Aufheben nur durch den Auftraggeber
 * ({@code werkzeuge-manuell/ORD-SEC-02b_Schreibsperre_aufheben.ps1}), Vorgang fuer Vorgang.</p>
 *
 * <p><b>Instanzsperre (K2, ORD-SEC-02b.2b):</b> Schreibende Instanzen oeffnen das Journal mit
 * {@link #oeffneExklusiv}. Vor dem Lesen wird eine betriebssystemgestuetzte exklusive Sperre auf
 * {@code <GUID>.sperre} im konfigurationsunabhaengigen Ordner {@code %ProgramData%\Ordinata\Schreibsperre}
 * gesetzt, also je Datenbankidentitaet und unabhaengig vom Protokollordner. Daneben bindet
 * {@code <GUID>.journalordner} die Datenbank an genau einen Journalordner (bei der ersten schreibenden
 * Nutzung festgelegt). Ein abweichender Protokollordner fuer dieselbe GUID sperrt; offene Vorgaenge
 * lassen sich so nicht ueber eine andere Konfiguration umgehen. Das Aufhebungsskript nutzt dieselbe
 * Sperre und Bindung. Das Betriebssystem gibt die Sperre beim Prozessende frei.</p>
 *
 * <p><b>Abgebrochene Zeilen (W2):</b> Vor jedem Anhaengen an eine Datei ohne abschliessenden
 * Zeilenumbruch und beim exklusiven Oeffnen wird die abgebrochene Zeile mit {@value #ABBRUCH}
 * versiegelt. Sie bleibt dadurch dauerhaft ungueltig, auch wenn spaeter ein Zeilenumbruch folgt.</p>
 *
 * <p><b>Uebergeordnete Vorgaenge (K1):</b> {@link #beginneGesamt} eroeffnet einen Vorgang, der
 * Datenbank- und Dateisystemschritte umfasst. Solange er in dieser Instanz aktiv ist, sperrt er
 * nur sich selbst nicht; bleibt er ohne Abschluss, sperrt er im Speicher und nach Neustart.</p>
 *
 * <p>Zugangsdaten werden nie uebergeben.</p>
 */
public final class Schreibjournal {

    public static final String PRAEFIX = "schreibjournal-";
    /** Pflicht-Endfeld jeder Zeile. */
    public static final String ENDE = "ENDE";
    /** ORD-SEC-02b.3a: Kennung im Journalordner - die einzige Datenbank-GUID, der dieser Ordner dient. */
    public static final String GUID_KENNUNG = "schreibjournal.guid";
    /** Versiegelung einer abgebrochenen Zeile (macht sie dauerhaft ungueltig). */
    static final String ABBRUCH = " | ABGEBROCHEN";
    /**
     * Strenges Zeitstempelmuster; identisch im Aufhebungsskript (dort zusaetzlich dieselbe Kalender-
     * und Bereichspruefung wie {@link OffsetDateTime#parse}).
     */
    static final String ZEITPUNKT_MUSTER = "^([0-9]{4})-([0-9]{2})-([0-9]{2})T([0-9]{2}):([0-9]{2})"
            + "(?::([0-9]{2})(?:\\.[0-9]{1,9})?)?(?:Z|[+-]([0-9]{2}):([0-9]{2}))$";
    private static final Pattern ZEITPUNKT = Pattern.compile(ZEITPUNKT_MUSTER);
    private static final Pattern GUID_FORM = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    /** Konfigurationsunabhaengiger Ordner fuer Instanzsperre und Journalbindung (Tests: im Paket ersetzbar). */
    static volatile Path zentraleWurzel = System.getenv("ProgramData") == null ? null
            : Path.of(System.getenv("ProgramData"), "Ordinata", "Schreibsperre");
    private static final String TRENNER = " | ";
    private static final DateTimeFormatter DATEI = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    /** Zulaessige Vorgangskennungen (neueId, Kennungen unlesbarer Zeilen, Testkennungen). */
    private static final Pattern KENNUNG = Pattern.compile("[A-Za-z0-9][A-Za-z0-9:._-]{0,159}");

    public static final String BEGINN = "BEGINN";
    public static final String VORHER = "VORHER";
    public static final String DETAIL = "DETAIL";
    public static final String COMMIT = "COMMIT";
    public static final String ROLLBACK = "ROLLBACK";
    public static final String UNKLAR = "UNKLAR";
    public static final String INKONSISTENZ = "INKONSISTENZ";
    public static final String AUFGEHOBEN = "AUFGEHOBEN";
    private static final Set<String> TYPEN = Set.of(BEGINN, VORHER, DETAIL, COMMIT, ROLLBACK, UNKLAR,
            INKONSISTENZ, AUFGEHOBEN);

    /** Ausfall beim Schreiben eines Journaleintrags. */
    public static final class JournalAusfall extends Exception {
        JournalAusfall(String meldung, Throwable ursache) {
            super(meldung, ursache);
        }
    }

    private final Path ordner;
    private final Clock uhr;
    /** Offene bzw. sperrende Vorgaenge: Id -> Grund. */
    private final Map<String, String> sperrende = new LinkedHashMap<>();
    /** In dieser Instanz laufende uebergeordnete Vorgaenge (sperren nur, wenn sie unterbrochen werden). */
    private final Set<String> aktiveGesamt = new LinkedHashSet<>();
    private volatile boolean ausgefallen;
    private volatile String ausfallGrund;
    private FileChannel sperrKanal;
    private FileLock sperre;
    private final boolean exklusiv;

    /** Nicht exklusiv (Lesebetrieb, Anzeige offener Vorgaenge, Tests). */
    public Schreibjournal(Path ordner, Clock uhr) {
        this(ordner, uhr, null);
    }

    private Schreibjournal(Path ordner, Clock uhr, String guid) {
        this.ordner = ordner;
        this.uhr = uhr;
        this.exklusiv = guid != null;
        if (exklusiv && !sperreSetzen(guid)) {
            return;
        }
        lese();
    }

    /**
     * Fuer schreibende Instanzen: setzt zuerst die exklusive Instanzsperre der Datenbankidentitaet,
     * prueft die Journalbindung und liest danach das Journal. Ohne Sperre oder bei abweichender
     * Bindung ist das Journal gesperrt (keine Schreibvorgaenge).
     */
    public static Schreibjournal oeffneExklusiv(Path ordner, Clock uhr, String datenbankGuid) {
        return new Schreibjournal(ordner, uhr, datenbankGuid == null ? "" : datenbankGuid);
    }

    private boolean sperreSetzen(String guid) {
        if (ordner == null || !Files.isDirectory(ordner)) {
            fallAus("Protokollordner fuer das Schreibjournal nicht vorhanden: " + ordner);
            return false;
        }
        if (!GUID_FORM.matcher(guid).matches()) {
            fallAus("Datenbank-GUID fuer die Instanzsperre fehlt oder ist ungueltig.");
            return false;
        }
        String schluessel = guid.toLowerCase(java.util.Locale.ROOT);
        Path wurzel = zentraleWurzel;
        if (wurzel == null) {
            fallAus("Zentraler Sperrordner nicht bestimmbar (Umgebungsvariable ProgramData fehlt).");
            return false;
        }
        FileChannel kanal = null;
        try {
            Files.createDirectories(wurzel);
            kanal = FileChannel.open(wurzel.resolve(schluessel + ".sperre"), StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE);
            FileLock lock;
            try {
                lock = kanal.tryLock(0, 1, false);
            } catch (OverlappingFileLockException e) {
                lock = null;
            }
            if (lock == null) {
                kanal.close();
                fallAus("Das Schreibjournal ist durch eine andere Ordinata-Instanz oder eine laufende manuelle "
                        + "Aufhebung fuer diese Datenbank gesperrt (" + wurzel.resolve(schluessel + ".sperre")
                        + "). Schreibvorgaenge sind in dieser Instanz nicht moeglich.");
                return false;
            }
            sperrKanal = kanal;
            sperre = lock;
            // Bindung in beiden Richtungen (ORD-SEC-02b.3a). Reihenfolge: erst pruefen, dann anlegen - ein
            // abgewiesener Versuch hinterlaesst keine Zuordnung.
            // (1) Datenbank -> Journalordner: vorhandene Bindung muss auf diesen Ordner zeigen
            Path bindung = wurzel.resolve(schluessel + ".journalordner");
            String eigener = ordner.toAbsolutePath().normalize().toString();
            if (Files.exists(bindung)) {
                String gebunden = Files.readString(bindung, StandardCharsets.UTF_8).strip();
                if (!gebunden.equalsIgnoreCase(eigener)) {
                    fallAus("Fuer diese Datenbank ist das Schreibjournal an den Ordner " + gebunden + " gebunden; "
                            + "konfiguriert ist " + eigener + ". Offene Vorgaenge koennen nicht ueber einen anderen "
                            + "Protokollordner umgangen werden. Schreibvorgaenge sind gesperrt (Bindung: " + bindung + ").");
                    return false;
                }
            }
            // (2) Altbestand zuerst (ORD-SEC-02b.4): keine andere GUID darf zentral auf diesen Ordner zeigen -
            //     vor dem Anlegen der Kennung, damit ein abgewiesener Versuch keine falsche Kennung hinterlaesst
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(wurzel, "*.journalordner")) {
                for (Path andere : ds) {
                    if (!andere.getFileName().equals(bindung.getFileName())
                            && Files.readString(andere, StandardCharsets.UTF_8).strip().equalsIgnoreCase(eigener)) {
                        fallAus("Der Journalordner " + eigener + " ist zusaetzlich an eine andere Datenbank gebunden ("
                                + andere.getFileName() + "). Schreibvorgaenge sind gesperrt.");
                        return false;
                    }
                }
            }
            // (3) Journalordner -> Datenbank: genau eine GUID je Ordner. Die Kennung wird atomar exklusiv angelegt
            //     (CREATE_NEW); bei gleichzeitigem Erststart zweier Datenbanken gewinnt genau eine.
            Path kennung = ordner.resolve(GUID_KENNUNG);
            try {
                Files.writeString(kennung, schluessel + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE, StandardOpenOption.SYNC);
            } catch (java.nio.file.FileAlreadyExistsException bereitsZugeordnet) {
                // vorhandene Zuordnung pruefen
            }
            String ordnerGuid = Files.readString(kennung, StandardCharsets.UTF_8).strip();
            if (!ordnerGuid.equalsIgnoreCase(schluessel)) {
                fallAus("Der Journalordner " + eigener + " ist einer anderen Datenbank zugeordnet ("
                        + (ordnerGuid.isEmpty() ? "Zuordnung unvollstaendig" : ordnerGuid) + "). Ein Journalordner "
                        + "darf nur einer Datenbank-GUID dienen. Schreibvorgaenge sind gesperrt (" + kennung + ").");
                return false;
            }
            // (4) erst jetzt die zentrale Bindung anlegen
            if (!Files.exists(bindung)) {
                haengeAn(bindung, eigener + "\n", false);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            if (kanal != null) {
                try {
                    kanal.close();
                } catch (IOException ignoriert) {
                    // bereits im Fehlerpfad
                }
            }
            fallAus("Instanzsperre des Schreibjournals nicht setzbar: " + e.getMessage());
            return false;
        }
    }

    /** true, solange diese Instanz die exklusive Sperre haelt. */
    public synchronized boolean haeltInstanzsperre() {
        return sperre != null && sperre.isValid();
    }

    /** Gibt die Instanzsperre frei (Programmende, Tests). Danach ist das Journal gesperrt. */
    public synchronized void freigeben() {
        if (sperrKanal != null) {
            try {
                sperrKanal.close();
            } catch (IOException ignoriert) {
                // Prozessende gibt die Sperre ohnehin frei
            }
        }
        if (sperre != null) {
            sperre = null;
            sperrKanal = null;
            fallAus("Instanzsperre des Schreibjournals freigegeben.");
        }
    }

    private void fallAus(String grund) {
        ausgefallen = true;
        ausfallGrund = grund;
    }

    private void lese() {
        if (ordner == null || !Files.isDirectory(ordner)) {
            fallAus("Protokollordner fuer das Schreibjournal nicht vorhanden: " + ordner);
            return;
        }
        if (!Files.isWritable(ordner)) {
            fallAus("Protokollordner fuer das Schreibjournal nicht beschreibbar: " + ordner);
            return;
        }
        TreeSet<Path> dateien = new TreeSet<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(ordner, PRAEFIX + "*.log")) {
            ds.forEach(dateien::add);
        } catch (IOException e) {
            fallAus("Schreibjournal nicht lesbar: " + e.getMessage());
            return;
        }
        for (Path datei : dateien) {
            String inhalt;
            try {
                inhalt = Files.readString(datei, StandardCharsets.UTF_8);
            } catch (IOException e) {
                fallAus("Journaldatei nicht lesbar: " + datei.getFileName() + " (" + e.getMessage() + ")");
                return;
            }
            if (exklusiv && !inhalt.isEmpty() && !inhalt.endsWith("\n")) {
                // W2: abgebrochene letzte Zeile sofort versiegeln (bleibt dauerhaft ungueltig)
                try {
                    haengeAn(datei, "", true);
                } catch (IOException e) {
                    fallAus("Abgebrochene Journalzeile nicht versiegelbar: " + datei.getFileName());
                    return;
                }
            }
            verarbeiteDatei(inhalt, datei.getFileName().toString());
        }
    }

    /** Zerlegt eine Datei in Zeilen; nur mit Zeilenumbruch abgeschlossene Zeilen gelten als vollstaendig. */
    private void verarbeiteDatei(String inhalt, String datei) {
        int nr = 0;
        int start = 0;
        while (start < inhalt.length()) {
            nr++;
            int lf = inhalt.indexOf('\n', start);
            if (lf < 0) {
                sperrende.put(unlesbarId(datei, nr), "unvollstaendige letzte Zeile ohne Zeilenabschluss");
                return;
            }
            String zeile = inhalt.substring(start, lf);
            if (zeile.endsWith("\r")) {
                zeile = zeile.substring(0, zeile.length() - 1);
            }
            start = lf + 1;
            if (zeile.isEmpty()) {
                continue;
            }
            verarbeite(zeile, datei, nr);
        }
    }

    /** Kennung einer unlesbaren Zeile; mit AUFGEHOBEN und dieser Kennung aufhebbar. */
    static String unlesbarId(String datei, int zeile) {
        return "UNLESBAR:" + datei + ":" + zeile;
    }

    /**
     * Prueft eine Zeile streng; liefert {@code null} bei gueltiger Zeile, sonst den Grund.
     * Gemeinsame Regel fuer Lesen und Tests; das Aufhebungsskript bildet sie nach.
     */
    static String formatFehler(String zeile) {
        String[] teile = zeile.split(" \\| ", -1);
        if (teile.length != 5) {
            return "Feldanzahl " + teile.length + " statt 5";
        }
        if (!ENDE.equals(teile[4])) {
            return "Endfeld ENDE fehlt";
        }
        if (!ZEITPUNKT.matcher(teile[0]).matches()) {
            return "Zeitpunkt unlesbar";
        }
        try {
            OffsetDateTime.parse(teile[0]);
        } catch (DateTimeParseException e) {
            return "Zeitpunkt unlesbar";
        }
        if (!TYPEN.contains(teile[1])) {
            return "unbekannter Eintragstyp '" + teile[1] + "'";
        }
        if (!KENNUNG.matcher(teile[2]).matches()) {
            return "unzulaessige Vorgangskennung";
        }
        return null;
    }

    private void verarbeite(String zeile, String datei, int nr) {
        String fehler = formatFehler(zeile);
        if (fehler != null) {
            sperrende.put(unlesbarId(datei, nr), "unlesbare Zeile (" + fehler + ")");
            return;
        }
        String[] teile = zeile.split(" \\| ", -1);
        String typ = teile[1];
        String id = teile[2];
        switch (typ) {
            case BEGINN -> sperrende.put(id, "BEGINN ohne Abschluss (" + datei + ")");
            case UNKLAR -> sperrende.put(id, "Transaktionsausgang unklar (" + datei + ")");
            case INKONSISTENZ -> sperrende.put(id, "unvollstaendige Ausgleichsoperation (" + datei + ")");
            case COMMIT, ROLLBACK -> {
                // UNKLAR und INKONSISTENZ bleiben bis zur ausdruecklichen Aufhebung sperrend
                String grund = sperrende.get(id);
                if (grund != null && grund.startsWith("BEGINN")) {
                    sperrende.remove(id);
                }
            }
            case AUFGEHOBEN -> sperrende.remove(id);
            default -> {
                // VORHER, DETAIL: reine Nachweiszeilen
            }
        }
    }

    /** true, wenn keine Schreibvorgaenge zugelassen werden duerfen. */
    public synchronized boolean istGesperrt() {
        return ausgefallen || !sperrende.isEmpty();
    }

    public synchronized String sperrgrund() {
        if (ausgefallen) {
            return ausfallGrund;
        }
        if (sperrende.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("Schreibjournal enthaelt ").append(sperrende.size())
                .append(" nicht abgeschlossene(n) Vorgang/Vorgaenge: ");
        int n = 0;
        for (Map.Entry<String, String> e : sperrende.entrySet()) {
            if (n++ == 3) {
                sb.append(" ...");
                break;
            }
            sb.append(n > 1 ? "; " : "").append(e.getKey()).append(" – ").append(e.getValue());
        }
        return sb.append(". Weitere Schreibvorgaenge sind gesperrt, bis der Auftraggeber die Vorgaenge "
                + "geprueft und einzeln aufgehoben hat.").toString();
    }

    public synchronized List<String> sperrendeVorgaenge() {
        return new ArrayList<>(sperrende.keySet());
    }

    public String neueId() {
        return OffsetDateTime.now(uhr).format(ID) + "-"
                + String.format("%06x", ThreadLocalRandom.current().nextInt(0x1000000));
    }

    public Path aktuelleDatei() {
        return ordner.resolve(PRAEFIX + OffsetDateTime.now(uhr).format(DATEI) + ".log");
    }

    /**
     * Schreibt den BEGINN-Eintrag. Erst nach erfolgreicher Rueckkehr darf die Datenaenderung
     * beginnen. Bei gesperrtem Journal wird nichts geschrieben.
     */
    public synchronized void beginne(String id, String text) throws JournalAusfall {
        if (istGesperrt()) {
            throw new JournalAusfall(sperrgrund(), null);
        }
        // Sperre zuerst setzen: Ist der BEGINN nur teilweise geschrieben, bleibt sie bestehen.
        sperrende.put(id, "BEGINN ohne Abschluss");
        schreibeZeile(BEGINN, id, text);
    }

    /**
     * Eroeffnet einen uebergeordneten Vorgang (K1). Persistent wie {@link #beginne}; im laufenden
     * Programm sperrt er nur bei Unterbrechung ({@link #gesamtUnterbrochen}) oder Ausfall.
     */
    public synchronized void beginneGesamt(String id, String text) throws JournalAusfall {
        if (istGesperrt()) {
            throw new JournalAusfall(sperrgrund(), null);
        }
        try {
            schreibeZeile(BEGINN, id, text);
        } catch (JournalAusfall e) {
            sperrende.put(id, "uebergeordneter Vorgang: BEGINN nicht sicher geschrieben");
            throw e;
        }
        aktiveGesamt.add(id);
    }

    /** Abschluss COMMIT oder ROLLBACK eines uebergeordneten Vorgangs; bei Ausfall bleibt er sperrend. */
    public synchronized void schliesseGesamt(String typ, String id, String text) throws JournalAusfall {
        if (!aktiveGesamt.contains(id)) {
            throw new IllegalStateException("Kein aktiver uebergeordneter Vorgang: " + id);
        }
        try {
            schliesse(typ, id, text);
            aktiveGesamt.remove(id);
        } catch (JournalAusfall e) {
            aktiveGesamt.remove(id);
            sperrende.put(id, "uebergeordneter Vorgang: Abschluss nicht geschrieben");
            throw e;
        }
    }

    /** Ein aktiver uebergeordneter Vorgang endet ohne bestaetigten Abschluss: sperrt bis zur Aufhebung. */
    public synchronized void gesamtUnterbrochen(String id, String grund) {
        if (aktiveGesamt.remove(id)) {
            sperrende.put(id, "uebergeordneter Vorgang ohne bestaetigten Abschluss: " + grund);
        }
    }

    /** INKONSISTENZ eines uebergeordneten Vorgangs: sperrt bis zur Aufhebung. */
    public synchronized void gesamtInkonsistent(String id, String text) {
        aktiveGesamt.remove(id);
        sperre(INKONSISTENZ, id, text);
    }

    public synchronized void notiere(String typ, String id, String text) throws JournalAusfall {
        if (!VORHER.equals(typ) && !DETAIL.equals(typ)) {
            throw new IllegalArgumentException("Nur VORHER oder DETAIL: " + typ);
        }
        schreibeZeile(typ, id, text);
    }

    /** Abschluss COMMIT oder ROLLBACK. Bei Ausfall bleibt der Vorgang offen (Sperre). */
    public synchronized void schliesse(String typ, String id, String text) throws JournalAusfall {
        if (!COMMIT.equals(typ) && !ROLLBACK.equals(typ)) {
            throw new IllegalArgumentException("Nur COMMIT oder ROLLBACK: " + typ);
        }
        schreibeZeile(typ, id, text);
        sperrende.remove(id);
    }

    /** UNKLAR bzw. INKONSISTENZ: sperrt bis zur Aufhebung, auch wenn der Eintrag selbst nicht geschrieben werden kann. */
    public synchronized void sperre(String typ, String id, String text) {
        if (!UNKLAR.equals(typ) && !INKONSISTENZ.equals(typ)) {
            throw new IllegalArgumentException("Nur UNKLAR oder INKONSISTENZ: " + typ);
        }
        sperrende.put(id, UNKLAR.equals(typ) ? "Transaktionsausgang unklar" : "unvollstaendige Ausgleichsoperation");
        try {
            schreibeZeile(typ, id, text);
        } catch (JournalAusfall e) {
            // Sperre besteht im Speicher; persistent bleibt der offene BEGINN bzw. die Meldung im Protokoll.
        }
    }

    /** Formatiert eine vollstaendige Journalzeile einschliesslich Zeilenabschluss. */
    static String zeile(OffsetDateTime zeitpunkt, String typ, String id, String text) {
        return zeitpunkt + TRENNER + typ + TRENNER + id + TRENNER + kodiere(text) + TRENNER + ENDE
                + System.lineSeparator();
    }

    private void schreibeZeile(String typ, String id, String text) throws JournalAusfall {
        if (ausgefallen) {
            throw new JournalAusfall(ausfallGrund, null);
        }
        if (!KENNUNG.matcher(id).matches()) {
            throw new IllegalArgumentException("Unzulaessige Vorgangskennung: " + id);
        }
        String zeile = zeile(OffsetDateTime.now(uhr), typ, id, text);
        try {
            haengeAn(aktuelleDatei(), zeile, true);
        } catch (IOException | RuntimeException e) {
            fallAus("Schreibfehler im Schreibjournal: " + e.getMessage());
            throw new JournalAusfall(ausfallGrund, e);
        }
    }

    /**
     * Haengt Text synchron an. Mit {@code versiegeln}: endet die Datei nicht mit einem Zeilenumbruch,
     * wird die abgebrochene Zeile zuerst mit {@value #ABBRUCH} abgeschlossen (nie fortgesetzt, nie
     * nachtraeglich gueltig).
     */
    private static void haengeAn(Path datei, String text, boolean versiegeln) throws IOException {
        try (FileChannel kanal = FileChannel.open(datei, StandardOpenOption.CREATE, StandardOpenOption.READ,
                StandardOpenOption.WRITE, StandardOpenOption.SYNC)) {
            long groesse = kanal.size();
            String vorspann = "";
            if (versiegeln && groesse > 0) {
                ByteBuffer letztes = ByteBuffer.allocate(1);
                kanal.read(letztes, groesse - 1);
                if (letztes.get(0) != '\n') {
                    vorspann = ABBRUCH + System.lineSeparator();
                }
            }
            ByteBuffer daten = ByteBuffer.wrap((vorspann + text).getBytes(StandardCharsets.UTF_8));
            kanal.position(groesse);
            while (daten.hasRemaining()) {
                kanal.write(daten);
            }
        }
    }

    /** Umkehrbare Kodierung: Backslash, Zeilenumbrueche und Trennzeichen werden maskiert. */
    public static String kodiere(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\r' -> sb.append("\\r");
                case '\n' -> sb.append("\\n");
                case '|' -> sb.append("\\p");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String dekodiere(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                char n = text.charAt(++i);
                switch (n) {
                    case 'r' -> sb.append('\r');
                    case 'n' -> sb.append('\n');
                    case 'p' -> sb.append('|');
                    default -> sb.append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
