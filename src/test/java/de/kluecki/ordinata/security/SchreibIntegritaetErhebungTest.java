package de.kluecki.ordinata.security;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SEC-02b, Abschnitt 2: lesende Erhebung von Fremdschluesseln, eindeutigen Indizes,
 * CHECK-Einschraenkungen, Triggern und verwaisten Datensaetzen am echten Ziel.
 *
 * <p>Nur auf ausdruecklichen Aufruf (Gruppe {@code produktivLesend}) und nur mit externer
 * Konfiguration. Anmeldung ausschliesslich {@code Ordinata_Pruefung} (DB-seitig nur SELECT,
 * nachgewiesen in ORD-SEC-01a.4); Zielidentitaet wird vor der ersten Abfrage geprueft.
 * Jede Abfrage muss den Leseklassifizierer bestehen. Die Ergebnisdatei enthaelt keine
 * Zugangsdaten und wird in {@code pfad.protokoll/../nachweise/ORD-SEC-02b} abgelegt.</p>
 */
@Tag("produktivLesend")
class SchreibIntegritaetErhebungTest {

    private static final String TABELLEN = "'Heft','HeftEintrag','Inhaltseinheit','Quelle','SeitenMapping','SeitenOCR',"
            + "'OcrPruefentscheidung','OrdinataOcrKontrolle','HilfeThema','HilfeSchritt','HilfeHinweis','Inhaltstyp','HeftEintragTyp'";

    private static final Map<String, String> ABFRAGEN = new LinkedHashMap<>();

    static {
        ABFRAGEN.put("Fremdschluessel (sichtbar fuer Ordinata_Pruefung)", """
                SELECT tp.name AS Tabelle, fk.name AS Fremdschluessel,
                       tr.name AS Verweist_auf,
                       fk.is_disabled AS Deaktiviert, fk.is_not_trusted AS Nicht_vertraut,
                       fk.delete_referential_action_desc AS Bei_Loeschen
                FROM sys.foreign_keys AS fk
                JOIN sys.objects AS tp ON tp.object_id = fk.parent_object_id
                JOIN sys.objects AS tr ON tr.object_id = fk.referenced_object_id
                ORDER BY tp.name, fk.name
                """);
        ABFRAGEN.put("Eindeutige Indizes und Constraints", """
                SELECT o.name AS Tabelle, i.name AS Indexname, i.is_primary_key AS PK,
                       i.is_unique_constraint AS UQ, i.has_filter AS Gefiltert, i.is_disabled AS Deaktiviert,
                       STRING_AGG(c.name, ',') AS Spalten
                FROM sys.indexes AS i
                JOIN sys.objects AS o ON o.object_id = i.object_id
                JOIN sys.index_columns AS ic ON ic.object_id = i.object_id AND ic.index_id = i.index_id
                JOIN sys.columns AS c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                WHERE i.is_unique = 1 AND ic.is_included_column = 0
                  AND o.name IN (%s)
                GROUP BY o.name, i.name, i.is_primary_key, i.is_unique_constraint, i.has_filter, i.is_disabled
                ORDER BY o.name, i.name
                """.formatted(TABELLEN));
        ABFRAGEN.put("CHECK-Einschraenkungen", """
                SELECT o.name AS Tabelle, cc.name AS Einschraenkung,
                       cc.is_disabled AS Deaktiviert, cc.is_not_trusted AS Nicht_vertraut
                FROM sys.check_constraints AS cc
                JOIN sys.objects AS o ON o.object_id = cc.parent_object_id
                ORDER BY o.name, cc.name
                """);
        ABFRAGEN.put("Trigger", """
                SELECT o.name AS Tabelle, t.name AS Triggername, t.is_disabled AS Deaktiviert
                FROM sys.triggers AS t
                LEFT JOIN sys.objects AS o ON o.object_id = t.parent_id
                ORDER BY t.name
                """);
        ABFRAGEN.put("Verwaiste Datensaetze", """
                SELECT 'Heft.BandID ohne Quelle' AS Pruefung,
                       (SELECT COUNT(*) FROM dbo.Heft AS h WHERE NOT EXISTS
                           (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = h.BandID)) AS Anzahl
                UNION ALL SELECT 'Heft.BandID auf Nicht-BAND',
                       (SELECT COUNT(*) FROM dbo.Heft AS h JOIN dbo.Quelle AS q ON q.QuelleID = h.BandID
                        WHERE q.EbeneTyp <> 'BAND')
                UNION ALL SELECT 'Inhaltseinheit.HeftEintragID ohne HeftEintrag',
                       (SELECT COUNT(*) FROM dbo.Inhaltseinheit AS i WHERE i.HeftEintragID IS NOT NULL
                        AND NOT EXISTS (SELECT 1 FROM dbo.HeftEintrag AS e WHERE e.HeftEintragID = i.HeftEintragID))
                UNION ALL SELECT 'SeitenMapping.BandID ohne Quelle',
                       (SELECT COUNT(*) FROM dbo.SeitenMapping AS m WHERE NOT EXISTS
                           (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = m.BandID))
                UNION ALL SELECT 'SeitenOCR.BandID ohne Quelle',
                       (SELECT COUNT(*) FROM dbo.SeitenOCR AS o WHERE NOT EXISTS
                           (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = o.BandID))
                UNION ALL SELECT 'OcrPruefentscheidung.BandID ohne Quelle',
                       (SELECT COUNT(*) FROM dbo.OcrPruefentscheidung AS p WHERE NOT EXISTS
                           (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = p.BandID))
                UNION ALL SELECT 'Quelle.ParentQuelleID ohne Quelle',
                       (SELECT COUNT(*) FROM dbo.Quelle AS c WHERE c.ParentQuelleID IS NOT NULL AND NOT EXISTS
                           (SELECT 1 FROM dbo.Quelle AS q WHERE q.QuelleID = c.ParentQuelleID))
                UNION ALL SELECT 'BAND-Dubletten (Land, Jahr, ohne Parent)',
                       (SELECT COUNT(*) FROM (SELECT Land, Jahr FROM dbo.Quelle WHERE EbeneTyp = 'BAND'
                        AND ParentQuelleID IS NULL GROUP BY Land, Jahr HAVING COUNT(*) > 1) AS d)
                UNION ALL SELECT 'Inhaltseinheit mit HeftEintragID (gesamt)',
                       (SELECT COUNT(*) FROM dbo.Inhaltseinheit WHERE HeftEintragID IS NOT NULL)
                UNION ALL SELECT 'SeitenOCR mit Korrektur (gesamt)',
                       (SELECT COUNT(*) FROM dbo.SeitenOCR WHERE OCRTextKorrigiert IS NOT NULL)
                """);
        ABFRAGEN.put("Werte OCRKorrekturStatus", """
                SELECT ISNULL(OCRKorrekturStatus, '(NULL)') AS Status, COUNT(*) AS Anzahl
                FROM dbo.SeitenOCR
                GROUP BY OCRKorrekturStatus
                ORDER BY OCRKorrekturStatus
                """);
    }

    @Test
    void erhebeIntegritaetLesend() throws Exception {
        String eigenschaft = System.getProperty(KonfigurationLader.SYSTEM_EIGENSCHAFT);
        String umgebung = System.getenv(KonfigurationLader.UMGEBUNGSVARIABLE);
        Assumptions.assumeTrue((eigenschaft != null && !eigenschaft.isBlank()) || (umgebung != null && !umgebung.isBlank()),
                "Keine externe Konfiguration gesetzt - Erhebung uebersprungen");
        SicherheitsKonfiguration k = KonfigurationLader.lade(KonfigurationLader.ermittlePfad(eigenschaft, umgebung));
        assertTrue(k.modus() == Betriebsmodus.NUR_LESEN, "Erhebung nur im Modus NUR_LESEN");
        String url = VerbindungsFabrik.baueUrl(k);
        assertTrue(url.contains(";applicationIntent=ReadOnly;"), url);

        StringBuilder bericht = new StringBuilder("# ORD-SEC-02b Integritaetserhebung (lesend)\n\nZeitpunkt: ")
                .append(LocalDateTime.now()).append("  \nAnmeldung: ").append(k.anmeldung()).append("\n");
        Zugangsdaten z = new WindowsAnmeldeinformationen().lese(k.zugangsdatenZiel());
        Properties p = new Properties();
        p.setProperty("user", k.anmeldung());
        char[] pw = z.passwortKopie();
        try {
            p.setProperty("password", new String(pw));
        } finally {
            java.util.Arrays.fill(pw, '\0');
            z.loeschen();
        }
        try (Connection c = DriverManager.getConnection(url, p)) {
            p.clear();
            c.setReadOnly(true);
            DatenbankIdentitaet.lese(c).pruefeGegen(k);
            for (Map.Entry<String, String> e : ABFRAGEN.entrySet()) {
                assertTrue(SqlLeseKlassifizierer.istLesend(e.getValue()),
                        e.getKey() + ": " + SqlLeseKlassifizierer.ablehnungsgrund(e.getValue()));
                bericht.append("\n## ").append(e.getKey()).append("\n\n");
                try (Statement st = c.createStatement()) {
                    st.setQueryTimeout(60);
                    try (ResultSet rs = st.executeQuery(e.getValue())) {
                        tabelle(rs, bericht);
                    }
                } catch (SQLException fehler) {
                    bericht.append("FEHLER: ").append(fehler.getMessage()).append("\n");
                }
            }
        }
        Path ziel = k.protokollWurzel().getParent().resolve("nachweise").resolve("ORD-SEC-02b");
        Files.createDirectories(ziel);
        Path datei = ziel.resolve("Integritaetserhebung_" + LocalDateTime.now().toString().replace(':', '-') + ".md");
        Files.writeString(datei, bericht, StandardCharsets.UTF_8);
        System.out.println(bericht);
        System.out.println("Ergebnisdatei: " + datei);
    }

    private static void tabelle(ResultSet rs, StringBuilder sb) throws SQLException {
        ResultSetMetaData md = rs.getMetaData();
        int n = md.getColumnCount();
        sb.append('|');
        for (int i = 1; i <= n; i++) {
            sb.append(' ').append(md.getColumnLabel(i)).append(" |");
        }
        sb.append("\n|").append("---|".repeat(n)).append('\n');
        int zeilen = 0;
        while (rs.next()) {
            zeilen++;
            sb.append('|');
            for (int i = 1; i <= n; i++) {
                sb.append(' ').append(rs.getString(i)).append(" |");
            }
            sb.append('\n');
        }
        if (zeilen == 0) {
            sb.append("(keine Zeilen sichtbar)\n");
        }
    }
}
