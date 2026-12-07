package de.kluecki.ordinata.security;

import de.kluecki.db.model.BandNavigationEintrag;
import de.kluecki.db.model.Heft;
import de.kluecki.db.repository.HeftEintragRepository;
import de.kluecki.db.repository.HeftRepository;
import de.kluecki.db.repository.QuelleRepository;
import de.kluecki.db.repository.SeitenMappingRepository;
import de.kluecki.db.repository.SeitenOCRRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * ORD-SEC-01a.4 (E2): lesende Laufzeitmessung weniger repraesentativer Bedienvorgaenge gegen die echte
 * Datenbank. Laeuft NUR auf ausdruecklichen Aufruf, mit externer Konfiguration und gesetztem Gebiet:
 * <pre>
 * mvnw.cmd -B test -Dordinata.test.ausgeschlossen= -Dgroups=produktivMessung -Dtest=MessungBedienvorgaengeTest
 *          -Dordinata.messung.gebiet=&lt;Gebiet&gt; [-Dordinata.messung.suchwort=Post]
 * </pre>
 * Jeder Vorgang spielt die Repository-Aufrufe seines Oberflaechenhandlers ueber den echten Pfad ab
 * (je Aufruf eine Verbindung mit Identitaetspruefung; Rechtepruefung einmal beim Start). Nur Leseabfragen
 * des Katalogs; ausgegeben werden nur Zeiten. Ergebnis: {@code target/ordinata-messung/}. Repository-Fehler
 * erscheinen nur auf der Konsole - diese ist mit zu pruefen.
 */
@Tag("produktivMessung")
class MessungBedienvorgaengeTest {

    private static final int AUFWAERMLAEUFE = 2;
    private static final int MESSLAEUFE = 10;

    private interface Schritt {
        void aus() throws Exception;
    }

    private record Vorgang(String name, int aufrufe, Schritt schritt) {
    }

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    @Test
    void messeBedienvorgaenge() throws Exception {
        String eigenschaft = System.getProperty(KonfigurationLader.SYSTEM_EIGENSCHAFT);
        String umgebung = System.getenv(KonfigurationLader.UMGEBUNGSVARIABLE);
        Assumptions.assumeTrue((eigenschaft != null && !eigenschaft.isBlank()) || (umgebung != null && !umgebung.isBlank()),
                "Keine externe Konfiguration gesetzt - Messung uebersprungen");
        String gebiet = System.getProperty("ordinata.messung.gebiet");
        Assumptions.assumeTrue(gebiet != null && !gebiet.isBlank(), "-Dordinata.messung.gebiet fehlt - Messung uebersprungen");
        String wort = System.getProperty("ordinata.messung.suchwort", "Post");

        long t0 = System.nanoTime();
        SicherheitsKontext k = SicherheitsStart.starteStandard();
        long start = System.nanoTime() - t0;

        QuelleRepository quelle = new QuelleRepository();
        HeftRepository hefte = new HeftRepository();
        HeftEintragRepository eintraege = new HeftEintragRepository();
        SeitenMappingRepository mapping = new SeitenMappingRepository();
        SeitenOCRRepository ocr = new SeitenOCRRepository();

        List<BandNavigationEintrag> baende = quelle.findBandNavigationByGebiet(gebiet);
        Assumptions.assumeFalse(baende.isEmpty(), "Keine Baende im Gebiet - Messung uebersprungen");
        int bandId = baende.get(0).getQuelleId();
        List<Heft> heftListe = hefte.findByBand(bandId);
        int heftId = heftListe.isEmpty() ? -1 : heftListe.get(0).getHeftID();

        List<Vorgang> vorgaenge = List.of(
                new Vorgang("Verbindung (oeffnen, Identitaet, schliessen)", 1, () -> {
                    try (Connection c = k.verbindungsFabrik().oeffneGeprueft().verbindung()) {
                        // nur Aufbau und Identitaetspruefung
                    }
                }),
                new Vorgang("Band oeffnen", 3, () -> {
                    hefte.findByBand(bandId);
                    mapping.countByBandId(bandId);
                    mapping.findByBandId(bandId);
                }),
                new Vorgang("Heft oeffnen", 2, () -> {
                    eintraege.findByHeft(heftId);
                    eintraege.findAllTypen();
                }),
                new Vorgang("Hefteintrag-Suche", 1, () -> eintraege.findByTitelContains(wort)),
                new Vorgang("OCR-Suche, alle Gebiete", 1, () -> ocr.sucheOcrTextAlleGebiete(wort, "enthält")));

        List<String> z = new ArrayList<>();
        z.add("# ORD-SEC-01a4 - Messung Bedienvorgaenge (E2)");
        z.add("");
        z.add(String.format(Locale.ROOT, "Zeitpunkt: %s - Programmstart einschliesslich Rechtepruefung: %.1f ms. "
                        + "Je Vorgang %d Aufwaermlaeufe verworfen, %d Messlaeufe. Nur Zeiten.",
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), start / 1e6,
                AUFWAERMLAEUFE, MESSLAEUFE));
        z.add("");
        z.add("| Vorgang | Verbindungen | Median ms | P95 ms | Max ms |");
        z.add("|---|---|---|---|---|");
        for (Vorgang v : vorgaenge) {
            for (int i = 0; i < AUFWAERMLAEUFE; i++) {
                v.schritt().aus();
            }
            long[] d = new long[MESSLAEUFE];
            for (int i = 0; i < MESSLAEUFE; i++) {
                long s = System.nanoTime();
                v.schritt().aus();
                d[i] = System.nanoTime() - s;
            }
            Arrays.sort(d);
            z.add(String.format(Locale.ROOT, "| %s | %d | %.1f | %.1f | %.1f |", v.name(), v.aufrufe(),
                    d[d.length / 2] / 1e6, d[(int) Math.ceil(0.95 * d.length) - 1] / 1e6, d[d.length - 1] / 1e6));
        }
        Path ordner = Files.createDirectories(Path.of("target", "ordinata-messung"));
        Path datei = ordner.resolve("Messung_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".md");
        Files.write(datei, z, StandardCharsets.UTF_8);
        z.forEach(System.out::println);
        System.out.println("Bericht: " + datei.toAbsolutePath());
    }
}
