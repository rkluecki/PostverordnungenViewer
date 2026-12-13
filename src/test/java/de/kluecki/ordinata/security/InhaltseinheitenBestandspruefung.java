package de.kluecki.ordinata.security;

import de.kluecki.db.repository.Seitenbereich;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;

/** ORD-R10.4.4a.2a. Manueller Aufruf wie im Prüfbericht, kein automatischer Testlauf. */
public final class InhaltseinheitenBestandspruefung {
    private static final String EINHEITEN = """
            SELECT i.InhaltseinheitID, i.HeftEintragID, i.LfdNr, i.SeiteVon, i.SeiteBis,
                   i.BandID, e.HeftEintragID, e.BandID, e.SeiteVon, e.SeiteBis,
                   i.MappingIDVon, mv.BandID, mv.BildIndex, i.MappingIDBis, mb.BandID, mb.BildIndex
            FROM dbo.Inhaltseinheit i
            LEFT JOIN dbo.HeftEintrag e ON e.HeftEintragID = i.HeftEintragID
            LEFT JOIN dbo.SeitenMapping mv ON mv.MappingID = i.MappingIDVon
            LEFT JOIN dbo.SeitenMapping mb ON mb.MappingID = i.MappingIDBis
            ORDER BY i.InhaltseinheitID
            """;
    private static final String HEFTE = """
            SELECT h.HeftID, h.SeiteVon FROM dbo.Heft h
            LEFT JOIN dbo.HeftEintrag e ON e.HeftID = h.HeftID
            WHERE e.HeftEintragID IS NULL ORDER BY h.HeftID
            """;

    enum Befund {
        ELTERNBEZUG, ELTERNBEREICH, VOR_ANFANG, NACH_ENDE, BEREICH_UNGUELTIG,
        ANFANG_FEHLT, MAPPING_FEHLT, MAPPING_UNPASSEND, NUMMER_FEHLT, NUMMER_DOPPELT, UEBERSCHNEIDUNG
    }

    record Zeile(int id, Integer eltern, Integer nr, Integer von, Integer bis) {
        Seitenbereich seiten() {
            return von == null ? null : new Seitenbereich(von, bis);
        }
        boolean gueltig() {
            return von != null && von > 0 && seiten().ende() >= von;
        }
    }

    private final Map<Integer, Zeile> daten = new TreeMap<>();
    private final Map<Befund, Set<Integer>> fehler = new EnumMap<>(Befund.class);
    private final List<String> paare = new ArrayList<>();
    private final Set<Integer> ohneAnfang = new TreeSet<>();
    private int leereHefte;
    private int gemeinsam;

    private void merke(Befund art, Zeile z) {
        fehler.computeIfAbsent(art, b -> new TreeSet<>()).add(z.id);
    }

    private void zuordnung(Zeile z, Integer band, Integer seite, Integer ref, Integer zielBand, Integer index) {
        if (ref == null) {
            if (seite != null) merke(Befund.MAPPING_FEHLT, z);
        } else if (index == null || band == null || !band.equals(zielBand) || !index.equals(seite)) {
            merke(Befund.MAPPING_UNPASSEND, z);
        }
    }

    private void lese(ResultSet r) throws SQLException {
        Zeile z = new Zeile(r.getInt(1), (Integer) r.getObject(2), (Integer) r.getObject(3),
                (Integer) r.getObject(4), (Integer) r.getObject(5));
        if (daten.put(z.id, z) != null) throw new IllegalStateException("Mehrfach gelesene ID " + z.id);
        Integer band = (Integer) r.getObject(6);
        Integer elternBand = (Integer) r.getObject(8);
        Integer von = (Integer) r.getObject(9);
        Integer bis = (Integer) r.getObject(10);
        if (z.nr == null) merke(Befund.NUMMER_FEHLT, z);
        if (z.von == null) merke(Befund.ANFANG_FEHLT, z);
        if (!z.gueltig()) merke(Befund.BEREICH_UNGUELTIG, z);
        if (r.getObject(7) == null || band == null || !band.equals(elternBand)) merke(Befund.ELTERNBEZUG, z);
        if (r.getObject(7) != null) {
            if (von == null || von < 1 || (bis != null && bis < von)) merke(Befund.ELTERNBEREICH, z);
            if (von != null && z.von != null && z.von < von) merke(Befund.VOR_ANFANG, z);
            Integer ende = bis == null ? von : bis;
            Integer kindEnde = z.bis == null ? z.von : z.bis;
            if (ende != null && kindEnde != null && kindEnde > ende) merke(Befund.NACH_ENDE, z);
        }
        zuordnung(z, band, z.von, (Integer) r.getObject(11), (Integer) r.getObject(12), (Integer) r.getObject(13));
        zuordnung(z, band, z.bis, (Integer) r.getObject(14), (Integer) r.getObject(15), (Integer) r.getObject(16));
    }

    private void paar(Befund art, Zeile a, Zeile b) {
        merke(art, a);
        merke(art, b);
        paare.add(art + " HE " + a.eltern + " IE " + a.id + " / " + b.id);
    }

    private String auswertung() {
        Map<Integer, List<Zeile>> gruppen = new TreeMap<>();
        for (var z : daten.values()) {
            if (z.eltern == null) continue;
            var gruppe = gruppen.computeIfAbsent(z.eltern, k -> new ArrayList<>());
            for (var a : gruppe) {
                if (a.nr != null && a.nr.equals(z.nr)) paar(Befund.NUMMER_DOPPELT, a, z);
                if (!a.gueltig() || !z.gueltig()) continue;
                if (a.seiten().ueberschneidet(z.seiten())) paar(Befund.UEBERSCHNEIDUNG, a, z);
                else if (a.seiten().ende() == z.von || z.seiten().ende() == a.von) gemeinsam++;
            }
            gruppe.add(z);
        }
        var text = new StringBuilder("Einheiten " + daten.size() + ", Eltern-IDs " + gruppen.size()
                + ", Ende leer " + daten.values().stream().filter(z -> z.bis == null).count()
                + ", gemeinsame Grenzpaare " + gemeinsam + "\n");
        Set<Integer> betroffen = new TreeSet<>();
        for (var art : Befund.values()) {
            var ids = fehler.getOrDefault(art, Set.of());
            betroffen.addAll(ids);
            text.append(art).append(" ").append(ids.size()).append("\n");
        }
        text.append("Betroffene Einheiten ").append(betroffen.size()).append("\n");
        text.append("Hefte ohne Eintrag ").append(leereHefte).append(", davon ohne Anfang ")
                .append(ohneAnfang.size()).append(" ").append(ohneAnfang).append("\n");
        for (var id : betroffen) {
            text.append(daten.get(id)).append(" ");
            fehler.forEach((art, ids) -> { if (ids.contains(id)) text.append(art).append(" "); });
            text.append("\n");
        }
        for (var paar : paare) text.append(paar).append("\n");
        for (var g : gruppen.entrySet()) {
            text.append("HE ").append(g.getKey()).append(" Einheiten ").append(g.getValue().size())
                    .append(" auffällig ").append(g.getValue().stream().filter(z -> betroffen.contains(z.id)).count())
                    .append("\n");
        }
        return text.toString();
    }

    private void pruefe(Connection c) throws SQLException {
        for (String sql : List.of(EINHEITEN, HEFTE)) {
            if (!SqlLeseKlassifizierer.istLesend(sql)) throw new IllegalStateException("Keine Leseabfrage");
            try (var ps = c.prepareStatement(sql)) {
                ps.setQueryTimeout(60);
                try (var rs = ps.executeQuery()) {
                    while (rs.next()) {
                        if (sql.equals(EINHEITEN)) lese(rs);
                        else {
                            leereHefte++;
                            if (rs.getObject(2) == null) ohneAnfang.add(rs.getInt(1));
                        }
                    }
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        try {
            var k = KonfigurationLader.lade(KonfigurationLader.ermittlePfad(
                    System.getProperty(KonfigurationLader.SYSTEM_EIGENSCHAFT), null));
            if (k.modus() != Betriebsmodus.NUR_LESEN) throw new IllegalStateException("NUR_LESEN erforderlich");
            String url = VerbindungsFabrik.baueUrl(k);
            if (!url.contains(";applicationIntent=ReadOnly;")) throw new IllegalStateException("Leseprofil erforderlich");
            var pruefung = new InhaltseinheitenBestandspruefung();
            var p = new Properties();
            var z = new WindowsAnmeldeinformationen().lese(k.zugangsdatenZiel());
            char[] pw = z.passwortKopie();
            try {
                p.setProperty("user", k.anmeldung());
                p.setProperty("password", new String(pw));
            } finally {
                Arrays.fill(pw, '\0');
                z.loeschen();
            }
            try (Connection c = DriverManager.getConnection(url, p)) {
                p.clear();
                c.setReadOnly(true);
                DatenbankIdentitaet.lese(c).pruefeGegen(k);
                EffektiveRechte.lese(c).pruefeLeseprofil();
                pruefung.pruefe(c);
            } finally {
                p.clear();
            }
            Files.writeString(Path.of("target", "ORD-R10.4.4a.2a-A1.txt"), pruefung.auswertung());
        } catch (Exception e) {
            System.err.println("Prüfung abgebrochen: " + e.getClass().getSimpleName());
            System.exit(1);
        }
    }
}
