package de.kluecki.ordinata.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** Erzeugt gueltige Testkonfigurationen mit temporaeren Ordnern (keine Produktivpfade). */
final class TestKonfiguration {

    static final String SERVER = "TESTRECHNER\\SQLEXPRESS";
    static final String DB = "TestDB";
    static final String LOGIN = "Pruefer";
    static final String GUID = "11111111-2222-3333-4444-555555555555";
    static final LocalDateTime ERSTELLT = LocalDateTime.of(2020, 1, 1, 12, 0, 0, 0); // synthetisch
    static final String ZIEL = "Ordinata/TestDB/Pruefer";

    final Path basis;
    final Path bilder;
    final Path ocr;
    final Path export;
    final Path protokoll;
    final Map<String, String> werte = new LinkedHashMap<>();

    TestKonfiguration(Path basis) throws IOException {
        this.basis = basis;
        this.bilder = Files.createDirectories(basis.resolve("bilder"));
        this.ocr = Files.createDirectories(basis.resolve("ocr"));
        this.export = Files.createDirectories(basis.resolve("export"));
        this.protokoll = Files.createDirectories(basis.resolve("protokoll"));
        // ORD-SEC-02b.2b: zentrale Instanzsperre/Journalbindung in Tests nie unter %ProgramData%
        Schreibjournal.zentraleWurzel = basis.resolve("pd").resolve("Ordinata").resolve("Schreibsperre");
        werte.put("ordinata.modus", "NUR_LESEN");
        werte.put("db.host", "localhost");
        werte.put("db.port", "1433");
        werte.put("db.servername", SERVER.replace("\\", "\\\\"));
        werte.put("db.name", DB);
        werte.put("db.login", LOGIN);
        werte.put("db.guid", GUID);
        werte.put("db.erstelltAm", "2020-01-01T12:00:00.000");
        werte.put("db.verschluesselung", "true");
        werte.put("db.serverzertifikatVertrauen", "true");
        werte.put("zugangsdaten.quelle", "WINDOWS_ANMELDEINFORMATIONEN");
        werte.put("zugangsdaten.ziel", ZIEL);
        werte.put("pfad.bilder", slash(bilder));
        werte.put("pfad.ocr", slash(ocr));
        werte.put("pfad.export", slash(export));
        werte.put("pfad.protokoll", slash(protokoll));
        werte.put("netz.erlaubt", "false");
    }

    static String slash(Path p) {
        return p.toAbsolutePath().toString().replace('\\', '/');
    }

    TestKonfiguration setze(String schluessel, String wert) {
        if (wert == null) {
            werte.remove(schluessel);
        } else {
            werte.put(schluessel, wert);
        }
        return this;
    }

    String text() {
        StringBuilder sb = new StringBuilder("# Testkonfiguration\n");
        werte.forEach((k, v) -> sb.append(k).append('=').append(v).append('\n'));
        return sb.toString();
    }

    SicherheitsKonfiguration lade() {
        return KonfigurationLader.ausText(basis.resolve("ordinata.properties"), text(), "pruefsumme");
    }

    Path schreibeDatei() throws IOException {
        Path datei = basis.resolve("ordinata-test.properties");
        Files.writeString(datei, text(), StandardCharsets.UTF_8);
        return datei;
    }

    static ZugangsdatenQuelle zugangsdaten(String login) {
        return ziel -> new Zugangsdaten(login, "geheim-Test".toCharArray());
    }
}
