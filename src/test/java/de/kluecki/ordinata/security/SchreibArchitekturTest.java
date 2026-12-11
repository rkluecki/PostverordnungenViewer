package de.kluecki.ordinata.security;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ORD-SEC-02b: statische Regeln des Schreibbetriebs. */
class SchreibArchitekturTest {

    private static final Path QUELLEN = Path.of("src/main/java");

    private static List<Path> javaDateien() throws IOException {
        try (Stream<Path> s = Files.walk(QUELLEN)) {
            return s.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }

    /** Schreibverbindungen werden nur vom Transaktionsrahmen (und der Startpruefung) angefordert. */
    @Test
    void schreibverbindungNurUeberSchreibvorgang() throws IOException {
        Set<String> erlaubt = Set.of("VerbindungsFabrik.java", "Schreibvorgang.java", "SicherheitsStart.java");
        List<String> verstoesse = new ArrayList<>();
        for (Path p : javaDateien()) {
            if (Files.readString(p, StandardCharsets.UTF_8).contains("oeffneSchreibend(")
                    && !erlaubt.contains(p.getFileName().toString())) {
                verstoesse.add(p.getFileName().toString());
            }
        }
        assertTrue(verstoesse.isEmpty(), "oeffneSchreibend ausserhalb des Transaktionsrahmens: " + verstoesse);
    }

    /**
     * Jede Repository-Methode mit Schreibschutz schreibt ueber Schreibvorgang, nutzt keine
     * Leseverbindung und verschluckt keine Fehler (ORD-005/021).
     */
    @Test
    void schreibmethodenNutzenSchreibvorgangUndVerschluckenNichts() throws IOException {
        List<String> verstoesse = new ArrayList<>();
        int geprueft = 0;
        try (Stream<Path> s = Files.walk(QUELLEN.resolve("de/kluecki/db/repository"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).toList()) {
                String code = Files.readString(p, StandardCharsets.UTF_8).replace("\r", "");
                String[] methoden = code.split("\n    public ");
                for (String m : methoden) {
                    if (!m.contains("Schreibschutz.pruefe(")) {
                        continue;
                    }
                    geprueft++;
                    String name = p.getFileName() + "#" + m.substring(0, Math.min(60, m.indexOf('('))).trim();
                    if (!m.contains("Schreibvorgang.ausfuehren(")) {
                        verstoesse.add(name + " ohne Schreibvorgang");
                    }
                    if (m.contains("printStackTrace")) {
                        verstoesse.add(name + " mit printStackTrace");
                    }
                    if (m.contains("DatabaseConnection.getConnection()") || m.contains("connection.prepareStatement")) {
                        verstoesse.add(name + " mit Leseverbindung");
                    }
                }
            }
        }
        assertEquals(32, geprueft, "Anzahl Methoden mit separater Schreibschutzprüfung");
        String arbeitsstand = Files.readString(QUELLEN.resolve("de/kluecki/db/repository/OcrArbeitsstandRepository.java"));
        assertTrue(arbeitsstand.contains("return Schreibvorgang.ausfuehren(einstieg,"));
        assertEquals(5, arbeitsstand.split("return aendere\\(Schreibeinstieg\\.", -1).length - 1);
        assertTrue(verstoesse.isEmpty(), verstoesse.toString());
    }

    /** Die Schreibprofil-Abfrage ist rein lesend und enthaelt den vollstaendigen Schreibbedarf. */
    @Test
    void schreibprofilAbfrageIstLesendUndVollstaendig() {
        assertTrue(SqlLeseKlassifizierer.istLesend(EffektiveRechte.ABFRAGE_SCHREIBEN),
                SqlLeseKlassifizierer.ablehnungsgrund(EffektiveRechte.ABFRAGE_SCHREIBEN));
        assertTrue(EffektiveRechte.ABFRAGE_SCHREIBEN.contains("AS DarfSchreiben"));
        assertTrue(EffektiveRechte.ABFRAGE_SCHREIBEN.contains("CROSS JOIN Schreiben AS sw"));
        int rechte = EffektiveRechte.SOLL_SCHREIBEN.values().stream().mapToInt(List::size).sum();
        assertEquals(rechte, EffektiveRechte.ABFRAGE_SCHREIBEN.split("UNION ALL SELECT N'", -1).length
                - EffektiveRechte.ABFRAGE.split("UNION ALL SELECT N'", -1).length + 1);
        assertEquals(List.of("INSERT"), EffektiveRechte.SOLL_SCHREIBEN.get("OcrSeitenHistorie"));
        assertTrue(EffektiveRechte.SOLL_TABELLEN.containsAll(EffektiveRechte.SOLL_SCHREIBEN.keySet()));
        assertTrue(Schreibvorgang.TABELLEN.stream().allMatch(t -> EffektiveRechte.SOLL_SCHREIBEN.containsKey(t.substring(4))));
    }
}
