package de.kluecki.ordinata.security;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * S18: Quelltextregeln, die den Security Core dauerhaft wirksam halten.
 * Ein Verstoss laesst den Build fehlschlagen.
 */
class ArchitekturTest {

    private static final Path QUELLEN = Path.of("src/main/java");
    private static final String CORE = "de/kluecki/ordinata/security/".replace('/', java.io.File.separatorChar);
    private static final Map<Path, String> DATEIEN = new LinkedHashMap<>();
    private static final Pattern DATEISYSTEM_SCHREIBZUGRIFF = Pattern.compile(
            "\\.mkdirs?\\(|\\.renameTo\\(|\\.delete\\(\\)|"
            + "Files\\.(write\\w*|delete\\w*|move|copy|createDirector\\w*"
            + "|createTempFile|newOutputStream|newBufferedWriter)\\s*\\("
            + "|\\.save\\(|new FileOutputStream|new FileWriter|ImageIO\\.write|FileChannel\\.open\\(");

    @BeforeAll
    static void lesen() throws IOException {
        try (Stream<Path> s = Files.walk(QUELLEN)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).toList()) {
                DATEIEN.put(p, Files.readString(p, StandardCharsets.UTF_8));
            }
        }
        assertTrue(DATEIEN.size() > 50, "Quellen nicht gefunden");
    }

    private static boolean imCore(Path p) {
        return p.toString().contains(CORE);
    }

    private static List<String> literale(String code) {
        List<String> l = new ArrayList<>();
        Matcher m = Pattern.compile("\"(?:[^\"\\\\\\n]|\\\\.)*\"").matcher(code);
        while (m.find()) {
            l.add(m.group());
        }
        return l;
    }

    @Test
    void nurDerCoreOeffnetDatenbankverbindungen() {
        DATEIEN.forEach((p, c) -> {
            if (!imCore(p)) {
                assertFalse(c.contains("DriverManager"), "DriverManager ausserhalb des Core: " + p);
            }
        });
    }

    @Test
    void keinFestEingetragenerDatenbanknameOderWindowsAnmeldung() {
        // Eine JDBC-URL nennt ein Subprotokoll. Die bloße Vorsilbe darf als Filtermuster vorkommen.
        Pattern jdbcUrl = Pattern.compile("(?i)jdbc:[a-z0-9._-]+:");
        DATEIEN.forEach((p, c) -> {
            for (String l : literale(c)) {
                assertFalse(l.contains("QuellenDB"), "Fester DB-Name in " + p + ": " + l);
                if (!imCore(p)) {
                    assertFalse(l.toLowerCase().contains("integratedsecurity"), "Windows-Anmeldung in " + p);
                    assertFalse(jdbcUrl.matcher(l).find(), "JDBC-URL ausserhalb des Core: " + p);
                }
            }
        });
    }

    @Test
    void keineFestenLaufwerkspfade() {
        Pattern laufwerk = Pattern.compile("\"[A-Za-z]:(\\\\\\\\|/)");
        DATEIEN.forEach((p, c) -> assertFalse(laufwerk.matcher(c).find(), "Fester Laufwerkspfad in " + p));
    }

    @Test
    void preferencesNurLesendImCore() {
        DATEIEN.forEach((p, c) -> {
            if (c.contains("java.util.prefs")) {
                assertTrue(p.endsWith(Path.of("SicherheitsStart.java")), "Preferences ausserhalb des Startes: " + p);
                assertFalse(Pattern.compile("\\.(put\\w*|remove|removeNode|clear|flush|sync)\\(").matcher(c).find(),
                        "Schreibender Preferences-Zugriff in " + p);
            }
        });
    }

    @Test
    void keineManuellenProduktivwerkzeugeImBuild() {
        assertFalse(Files.exists(QUELLEN.resolve("de/kluecki/db/tools")), "db.tools gehoert nicht in src/main");
    }

    /** Jede Methode der Repository-Schicht, die schreibt, prueft zuerst den Schreibschutz. */
    @Test
    void jedeSchreibendeRepositoryMethodeIstGesperrt() {
        Pattern kopf = Pattern.compile("(public|private|protected)\\s+[\\w<>\\[\\], ]+\\s+(\\w+)\\s*\\(");
        List<String> verstoesse = new ArrayList<>();
        int gepruefteMethoden = 0;
        for (Map.Entry<Path, String> e : DATEIEN.entrySet()) {
            if (!e.getKey().toString().contains("repository")) {
                continue;
            }
            String c = e.getValue();
            Matcher m = kopf.matcher(c);
            while (m.find()) {
                int start = c.indexOf('{', m.end());
                if (start < 0) {
                    continue;
                }
                int ende = blockEnde(c, start);
                String rumpf = c.substring(start, ende);
                // Schreibend sind auch Anweisungen ueber executeQuery (z. B. INSERT ... OUTPUT INSERTED).
                boolean schreibt = rumpf.contains("executeUpdate") || rumpf.contains("executeBatch")
                        || Pattern.compile("\\.execute\\(").matcher(rumpf).find()
                        || Pattern.compile("(\"\"\"|\")\\s*(INSERT|UPDATE|DELETE|MERGE|IF\\s+EXISTS)\\b",
                        Pattern.CASE_INSENSITIVE).matcher(rumpf).find();
                if (!schreibt) {
                    continue;
                }
                // ORD-SEC-02b.1: private Helfer mit Schreibvorgang-Parameter laufen nur innerhalb eines bereits
                // freigegebenen Vorgangs (die Pruefung erfolgt am oeffentlichen Einstieg); sie werden nicht gezaehlt.
                if (m.group(1).equals("private") && c.substring(m.end(), start).contains("Schreibvorgang ")) {
                    continue;
                }
                gepruefteMethoden++;
                int sperre = rumpf.indexOf("Schreibschutz.pruefe(");
                int ersteTry = rumpf.indexOf("try");
                if (sperre < 0 || (ersteTry >= 0 && sperre > ersteTry)) {
                    verstoesse.add(e.getKey().getFileName() + "#" + m.group(2));
                }
            }
        }
        // ORD-SEC-02b.1: 32 (Mapping-Bereinigung atomar; Neuaufbau in privatem Helfer mit Schreibvorgang-Parameter)
        // ORD-DATA-01d.2: 31 (updateLogischeSeite entfernt, E-D1)
        // ORD-R06.2: OCR-Korrektur läuft über den gemeinsamen Arbeitsstand-Transaktionspfad (SchreibArchitekturTest).
        // ORD-040.1: 28 (Anlegen/Aendern/Loeschen beider Stufen ueber private Helfer mit Schreibvorgang-Parameter: -3;
        //            verschiebeAbschnitt: +1). Die oeffentlichen Einstiege zaehlt SchreibArchitekturTest.
        assertEquals(28, gepruefteMethoden, "Anzahl schreibender Repository-Methoden hat sich geaendert - "
                + "neue Methoden in Schreibeinstieg eintragen und absichern");
        assertTrue(verstoesse.isEmpty(), "Ohne vorgelagerten Schreibschutz: " + verstoesse);
    }

    /** Dateisystem-Schreibzugriffe nur an bekannten, abgesicherten Stellen. */
    @Test
    void dateisystemSchreibzugriffeNurAnBekanntenStellen() {
        Map<String, Integer> erlaubt = Map.of(
                "PostverordnungenApp.java", 6,   // Gebiet/Band anlegen, loeschen, umbenennen - alle hinter Schreibschutz
                "PrintPdfService.java", 4,        // PDF-Ausgabe nur nach Pfadpruefung: Teildatei anlegen und speichern,
                                                  // auf das geprueftes Ziel umbenennen, bei Fehler loeschen
                "Sicherheitsprotokoll.java", 1,   // Protokoll
                "Schreibjournal.java", 4);        // ORD-SEC-02b(.1/.2b/.3a): Journal/Bindung nur Anhaengen, zentrale Instanzsperre + Ordner, GUID-Kennung (CREATE_NEW)
        DATEIEN.forEach((p, c) -> {
            String name = p.getFileName().toString();
            if (name.equals("FensterzustandSpeicher.java")) {
                assertTrue(p.endsWith(Path.of("de/kluecki/db/FensterzustandSpeicher.java")));
                pruefeAnzahlSchreibstellen(name, c, 5);
                for (String schreibstelle : List.of("Files.createDirectory(ordner)",
                        "Files.createTempFile(ordner, \"fensterzustand-\", \".tmp\")",
                        "Files.write(temporaer, ausgabe.toByteArray(), LinkOption.NOFOLLOW_LINKS)",
                        "Files.move(temporaer, datei, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)",
                        "Files.deleteIfExists(temporaer)")) {
                    assertTrue(c.contains(schreibstelle), schreibstelle);
                }
                assertTrue(c.contains("System.getenv(\"LOCALAPPDATA\")"));
                assertTrue(c.contains("basis.resolve(\"Ordinata\")"));
                assertTrue(c.contains("ordner.resolve(DATEI)"));
                assertTrue(c.contains("DATEI = \"fensterzustand.properties\""));
            } else {
                pruefeAnzahlSchreibstellen(p.toString(), c, erlaubt.getOrDefault(name, 0));
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"Files.createTempFile(ordner, \"test\", \".tmp\")",
            "Files.newOutputStream(datei)", "java.nio.file.Files.newBufferedWriter(datei)"})
    void nichtErlaubteSchreibstelleWirdAbgewiesen(String aufruf) {
        assertThrows(AssertionError.class,
                () -> pruefeAnzahlSchreibstellen("NeueKlasse.java", aufruf, 0));
    }

    private static void pruefeAnzahlSchreibstellen(String datei, String quelltext, int erlaubt) {
        assertEquals(erlaubt, DATEISYSTEM_SCHREIBZUGRIFF.matcher(quelltext).results().count(),
                "Dateisystem-Schreibzugriffe in " + datei);
    }

    @Test
    void keineKonfigurationsOderZugangsdatenImRepository() throws IOException {
        Path wurzel = Path.of("").toAbsolutePath();
        try (Stream<Path> s = Files.walk(wurzel)) {
            List<Path> funde = s.filter(Files::isRegularFile)
                    .filter(p -> !p.toString().contains(java.io.File.separator + "target" + java.io.File.separator))
                    .filter(p -> !p.toString().contains(java.io.File.separator + ".git" + java.io.File.separator))
                    .filter(p -> {
                        String n = p.getFileName().toString().toLowerCase();
                        return n.equals("ordinata.properties") || n.endsWith(".credentials")
                                || n.endsWith(".kennwort") || n.endsWith(".passwort");
                    })
                    .toList();
            assertTrue(funde.isEmpty(), "Konfigurations-/Zugangsdateien im Repository: " + funde);
        }
    }

    private static int blockEnde(String c, int start) {
        int tiefe = 0;
        boolean inText = false;
        for (int i = start; i < c.length(); i++) {
            if (c.startsWith("\"\"\"", i)) {
                inText = !inText;
                i += 2;
                continue;
            }
            if (inText) {
                continue;
            }
            char z = c.charAt(i);
            if (z == '{') {
                tiefe++;
            } else if (z == '}') {
                tiefe--;
                if (tiefe == 0) {
                    return i + 1;
                }
            }
        }
        return c.length();
    }

    // ------------------------------------------------------------------ ORD-NAV-04 (AK57)

    /** Methoden, in denen die Dokumentseite geschrieben werden darf: zentraler Sprungweg, Bandladen, Bandleeren. */
    static final java.util.Set<String> SEITENSCHREIBER = java.util.Set.of("springe", "setzeBandAnzeige",
            "leereBandAnzeige");

    @Test
    void dokumentseiteWirdNurImZentralenSprungwegGeschrieben() throws IOException {
        String app = Files.readString(QUELLEN.resolve("de/kluecki/db/PostverordnungenApp.java"), StandardCharsets.UTF_8);
        assertEquals(List.of(), fremdeSeitenzuweisungen(app),
                "aktuellerBildIndex nur im Sprungweg setzen (ORD-NAV-04 Schritt 2, Bestandsaufnahme W1–W12)");
        assertEquals(3, zuweisungen(app), "springe, setzeBandAnzeige und leereBandAnzeige");
    }

    @Test
    void gegenprobeEineDirekteSeitenzuweisungWirdErkannt() {
        String quelle = """
                class X {
                    private int aktuellerBildIndex = -1;
                    private boolean springe(int index, Object art) {
                        aktuellerBildIndex = index;
                        return aktuellerBildIndex == index;
                    }
                    private void oeffneVonAussen(int ziel) {
                        if (aktuellerBildIndex >= 0 && aktuellerBildIndex != ziel) aktuellerBildIndex = ziel;
                        aktuellerBildIndex++;
                        // aktuellerBildIndex = 0; im Kommentar zählt nicht
                    }
                }
                """;
        assertEquals(List.of("oeffneVonAussen: if (aktuellerBildIndex >= 0 && aktuellerBildIndex != ziel) aktuellerBildIndex = ziel;",
                "oeffneVonAussen: aktuellerBildIndex++;"), fremdeSeitenzuweisungen(quelle));
    }

    private static final Pattern SEITE_SCHREIBEN = Pattern.compile(
            "\\baktuellerBildIndex\\s*(?:=(?!=)|\\+=|-=|\\+\\+|--)|(?:\\+\\+|--)\\s*aktuellerBildIndex\\b");
    private static final Pattern METHODENKOPF = Pattern.compile(
            "^\\s*(?:(?:private|public|protected|static|final|synchronized)\\s+)+[\\w<>\\[\\],.? ]+?\\s+(\\w+)\\s*\\(");

    /** Schreibzugriffe auf {@code aktuellerBildIndex} außerhalb von {@link #SEITENSCHREIBER} (Methode: Zeile). */
    static List<String> fremdeSeitenzuweisungen(String quelle) {
        List<String> fremde = new ArrayList<>();
        String methode = null;
        for (String zeile : quelle.split("\\R")) {
            String code = zeile.replaceAll("//.*$", "");
            Matcher kopf = METHODENKOPF.matcher(code);
            if (kopf.find()) methode = kopf.group(1);
            if (code.contains("int aktuellerBildIndex")) continue;   // Deklaration
            if (SEITE_SCHREIBEN.matcher(code).find() && !SEITENSCHREIBER.contains(methode)) {
                fremde.add(methode + ": " + code.strip());
            }
        }
        return fremde;
    }

    private static int zuweisungen(String quelle) {
        int n = 0;
        for (String zeile : quelle.split("\\R")) {
            String code = zeile.replaceAll("//.*$", "");
            if (!code.contains("int aktuellerBildIndex") && SEITE_SCHREIBEN.matcher(code).find()) n++;
        }
        return n;
    }
}
