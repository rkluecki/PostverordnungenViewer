package de.kluecki.ordinata.security;

import de.kluecki.db.repository.SeitenOCRRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SEC-01a.1, B04: Die tatsaechlich zur Laufzeit erzeugten (dynamischen) SQL-Texte der
 * OCR-Suche werden ueber den echten Pfad Repository -> DatabaseConnection -> VerbindungsFabrik
 * -> Schutzhuelle -> Treiberattrappe erzeugt und muessen zugelassen werden. Suchbegriffe werden
 * ausschliesslich als Parameter gebunden; sie erscheinen nie im SQL-Text.
 */
class OcrSucheSqlRegressionTest {

    @TempDir
    Path tmp;

    @AfterEach
    void zuruecksetzen() {
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    @Test
    void tatsaechlichErzeugteOcrSuchabfragenSindZulaessigUndParametrisiert() throws Exception {
        FakeJdbc treiber = FakeJdbc.gueltigesZiel(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
        Path datei = new TestKonfiguration(tmp).schreibeDatei();
        SicherheitsKontext k = SicherheitsStart.starte(datei, TestKonfiguration.zugangsdaten(TestKonfiguration.LOGIN),
                (url, p) -> treiber.verbindung(), Clock.systemDefaultZone());
        int vorher = treiber.sqlTexte.size();

        SeitenOCRRepository repo = new SeitenOCRRepository();
        String boese = "x'; DELETE FROM dbo.Heft --";
        String[] begriffe = {"Post", "Post Amt Brief", "a b c d e f g h", boese};
        String[] arten = {"enthält", "exakt", "beginnt mit", "endet mit", "Wildcard", "enthält alle Wörter", null};
        int aufrufe = 0;
        for (String begriff : begriffe) {
            for (String art : arten) {
                repo.sucheOcrText(5, begriff, art, 0, 50);
                repo.sucheOcrTextImGebiet("Bayern", begriff, art, 1850, 1871, 0, 50);
                repo.sucheOcrTextImGebiet("Bayern", begriff, art, null, null, 10, 50);
                repo.sucheOcrTextAlleGebiete(begriff, art, 0, 50);
                aufrufe += 4;
            }
        }

        List<String> erzeugt = treiber.sqlTexte.subList(vorher, treiber.sqlTexte.size()).stream()
                .filter(s -> s.contains("dbo.SeitenOCR")).toList();
        assertEquals(aufrufe, erzeugt.size(), "jede Suche muss genau eine Abfrage am Treiber erzeugen");
        for (String sql : erzeugt) {
            assertTrue(SqlLeseKlassifizierer.istLesend(sql), SqlLeseKlassifizierer.ablehnungsgrund(sql));
            assertFalse(sql.contains("Post") || sql.contains("DELETE") || sql.contains("Amt"),
                    "Suchbegriff im SQL-Text statt als Parameter: " + sql);
        }
        // Die Mehrwortsuche erzeugt je Wort zwei LIKE-Bedingungen (Original und korrigierter Text)
        assertTrue(erzeugt.stream().anyMatch(s -> s.split("LIKE \\?", -1).length - 1 == 16),
                "dynamische Mehrwortsuche mit 8 Woertern fehlt");
        String protokoll = Files.readString(k.protokoll().aktuelleDatei(), StandardCharsets.UTF_8);
        assertFalse(protokoll.contains("SCHREIBSPERRE_JDBC"), "keine Abweisung bei der Suche erwartet");
    }
}
