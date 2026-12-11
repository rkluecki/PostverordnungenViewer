package de.kluecki.db.repository;

import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.Lesefehler;
import de.kluecki.db.model.OcrSeitenstand;
import de.kluecki.db.model.OcrSeitenstand.Aktion;
import de.kluecki.db.model.OcrSeitenstand.Auffaelligkeit;
import de.kluecki.db.model.OcrSeitenstand.Bewertung;
import de.kluecki.db.model.OcrSeitenstand.Ereignis;
import de.kluecki.db.model.OcrSeitenstand.Qualitaet;
import de.kluecki.ocr.OcrBereich;
import de.kluecki.ocr.OcrStatus;
import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibvorgang;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class OcrArbeitsstandRepository {
    public OcrSeitenstand lade(int id) {
        try (var conn = DatabaseConnection.getConnection()) {
            return leseStand(conn, id);
        } catch (SQLException e) {
            throw Lesefehler.alsAusnahme("OCR-Arbeitsstand", e);
        }
    }

    public OcrBereich ladeBereich(int bandId, Integer heftId) {
        try (var conn = DatabaseConnection.getConnection();
             var stmt = conn.prepareStatement(LeseAbfrage.OCR_ARBEITSBEREICH.sql())) {
            stmt.setInt(1, bandId);
            var seiten = new ArrayList<OcrBereich.Seite>();
            try (var rs = stmt.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("SeitenOCRID");
                    Integer ocrId = rs.wasNull() ? null : id;
                    String original = rs.getString("OCRText");
                    var gruppe = OcrStatus.ermittle(ocrId != null, original, rs.getString("OCRTextKorrigiert"),
                            rs.getString("OCRKorrekturStatus"), rs.getTimestamp("GeprueftAm") != null);
                    seiten.add(new OcrBereich.Seite(rs.getInt("MappingID"), rs.getInt("BildIndex"),
                            rs.getString("Dateiname"), ocrId, gruppe, leer(original) ? null : qualitaet(rs),
                            auffaelligkeit(rs), rs.getString("Bemerkung"),
                            OcrBereich.letzteAenderung(OcrBereich.letzteAenderung(zeit(rs, "GeaendertAm"),
                                    zeit(rs, "KorrigiertAm")), zeit(rs, "BewertetAm")), zeit(rs, "GeprueftAm")));
                }
            }
            var bereich = new OcrBereich(seiten);
            return heftId == null ? bereich : heft(conn, bereich, bandId, heftId);
        } catch (SQLException e) {
            throw Lesefehler.alsAusnahme("OCR-Arbeitsbereich", e);
        }
    }

    private static OcrBereich heft(Connection conn, OcrBereich bereich, int bandId, int heftId) throws SQLException {
        try (var stmt = conn.prepareStatement(LeseAbfrage.OCR_HEFTGRENZEN.sql())) {
            stmt.setInt(1, bandId);
            stmt.setInt(2, heftId);
            try (var rs = stmt.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("Das Heft gehört nicht zum gewählten Band.");
                return bereich.heft(rs.getInt("MappingIDVon"), rs.getInt("MappingIDBis"));
            }
        }
    }

    public List<Ereignis> historie(int seitenOcrId) {
        try (var conn = DatabaseConnection.getConnection();
             var stmt = conn.prepareStatement(LeseAbfrage.OCR_HISTORIE.sql())) {
            stmt.setInt(1, seitenOcrId);
            var ereignisse = new ArrayList<Ereignis>();
            try (var rs = stmt.executeQuery()) {
                while (rs.next()) {
                    long referenz = rs.getLong("WiederhergestelltAus");
                    Long quelle = rs.wasNull() ? null : referenz;
                    ereignisse.add(new Ereignis(rs.getLong("HistorieID"), zeit(rs, "Zeitpunkt"),
                            rs.getString("SqlAnmeldung"), Aktion.valueOf(rs.getString("Aktion")),
                            rs.getString("WertVorher"), rs.getString("WertNachher"),
                            quelle));
                }
            }
            return List.copyOf(ereignisse);
        } catch (SQLException e) {
            throw Lesefehler.alsAusnahme("OCR-Historie", e);
        }
    }

    public OcrSeitenstand speichereKorrektur(OcrSeitenstand stand, String text, Bewertung bewertung) {
        return aendere(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN, stand,
                (v, alt) -> speichere(v, alt, text, bewertung, false, false, null));
    }

    public OcrSeitenstand wiederaufnehmen(OcrSeitenstand stand) {
        return aendere(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN, stand,
                (v, alt) -> speichere(v, alt, alt.korrektur(), alt.bewertung(), false, true, null));
    }

    public OcrSeitenstand abschliessen(OcrSeitenstand stand, String text, Bewertung bewertung) {
        return aendere(Schreibeinstieg.OCR_PRUEFUNG_ABSCHLIESSEN, stand,
                (v, alt) -> speichere(v, alt, text, bewertung, true, false, null));
    }

    public OcrSeitenstand speichereBewertung(OcrSeitenstand stand, Bewertung bewertung) {
        return aendere(Schreibeinstieg.OCR_BEWERTUNG_SPEICHERN, stand,
                (v, alt) -> bewertungSpeichern(v, alt, bewertung));
    }

    public OcrSeitenstand wiederherstellen(OcrSeitenstand stand, long historieId) {
        return aendere(Schreibeinstieg.OCR_FASSUNG_WIEDERHERSTELLEN, stand, (v, alt) -> {
            String text;
            try (var stmt = v.verbindung().prepareStatement(LeseAbfrage.OCR_HISTORISCHE_FASSUNG.sql())) {
                stmt.setInt(1, alt.id());
                stmt.setString(2, Long.toString(historieId));
                try (var rs = stmt.executeQuery()) {
                    if (!rs.next()) throw new Schreibvorgang.FachlicheAblehnung("Korrekturfassung nicht gefunden.");
                    text = rs.getString(1);
                }
            }
            speichere(v, alt, text, alt.bewertung(), false, true, historieId);
        });
    }

    @FunctionalInterface
    private interface Aenderung {
        void speichere(Schreibvorgang v, OcrSeitenstand alt) throws SQLException;
    }

    private static OcrSeitenstand aendere(Schreibeinstieg einstieg, OcrSeitenstand erwartet, Aenderung aenderung) {
        Objects.requireNonNull(erwartet);
        return Schreibvorgang.ausfuehren(einstieg, "OCR-Arbeitsstand " + erwartet.id(), v -> {
            OcrSeitenstand aktuell = sperreStand(v, erwartet.id());
            if (!erwartet.equals(aktuell)) {
                throw new Schreibvorgang.FachlicheAblehnung("Die OCR-Seite wurde inzwischen geändert. Bitte neu laden.");
            }
            aenderung.speichere(v, aktuell);
            return leseStand(v.verbindung(), erwartet.id());
        });
    }

    /** Alle Arbeitswege sperren in derselben Reihenfolge OCR-Zeile und Bewertungszeile (auch die Schlüssellücke). */
    static OcrSeitenstand sperreStand(Schreibvorgang v, int id) throws SQLException {
        Schreibvorgang.erwarte(v.vorher("dbo.SeitenOCR", "SeitenOCRID = ?", id), 1, "OCR-Arbeitsstand sperren");
        v.vorher("dbo.OcrSeitenbewertung", "SeitenOCRID = ?", id);
        return leseStand(v.verbindung(), id);
    }

    private static OcrSeitenstand leseStand(Connection conn, int id) throws SQLException {
        try (var stmt = conn.prepareStatement(LeseAbfrage.OCR_ARBEITSSTAND.sql())) {
            stmt.setInt(1, id);
            try (var rs = stmt.executeQuery()) {
                if (!rs.next()) return null;
                return new OcrSeitenstand(id, rs.getInt("MappingID"), rs.getString("OCRText"),
                        rs.getString("OCRTextKorrigiert"), rs.getString("OCRQuelle"), rs.getString("OCRFormat"),
                        rs.getString("OCRKorrekturStatus"), zeit(rs, "GeprueftAm"), zeit(rs, "KorrigiertAm"),
                        zeit(rs, "GeaendertAm"), new Bewertung(qualitaet(rs), auffaelligkeit(rs),
                        rs.getString("Bemerkung")), rs.getLong("LetzteHistorieID"), zeit(rs, "BewertetAm"));
            }
        }
    }

    private static void speichere(Schreibvorgang v, OcrSeitenstand alt, String text, Bewertung bewertung,
                                  boolean abschluss, boolean wiederaufnahme, Long quelle) throws SQLException {
        if (abschluss && text == null && leer(alt.original())) text = "";
        boolean textGeaendert = !Objects.equals(text, alt.korrektur());
        String status = alt.status();
        if (abschluss) {
            status = text == null || text.equals(alt.original()) && !text.isBlank() ? "geprueft"
                    : text.isBlank() ? "leer" : "korrigiert";
        } else if (textGeaendert || wiederaufnahme) {
            status = "pruefen".equals(alt.status()) ? alt.status() : "in_bearbeitung";
        }
        boolean statusGeaendert = !Objects.equals(status, alt.status());
        boolean neuerAbschluss = abschluss && (alt.geprueftAm() == null || statusGeaendert || textGeaendert);
        boolean pruefungVerworfen = !abschluss && alt.geprueftAm() != null && (textGeaendert || wiederaufnahme);
        if (textGeaendert || statusGeaendert || neuerAbschluss || pruefungVerworfen) {
            try (var stmt = v.verbindung().prepareStatement("""
                    UPDATE dbo.SeitenOCR SET OCRTextKorrigiert = ?, OCRKorrekturStatus = ?,
                        KorrigiertAm = CASE WHEN ? = 1 THEN SYSUTCDATETIME() ELSE KorrigiertAm END,
                        GeprueftAm = CASE WHEN ? = 1 THEN SYSUTCDATETIME() ELSE NULL END,
                        GeaendertAm = SYSUTCDATETIME()
                    WHERE SeitenOCRID = ?
                    """)) {
                stmt.setNString(1, text);
                stmt.setNString(2, status);
                stmt.setBoolean(3, textGeaendert);
                stmt.setBoolean(4, abschluss);
                stmt.setInt(5, alt.id());
                Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "OCR-Arbeitsstand speichern");
            }
        }
        if (textGeaendert || quelle != null) {
            historie(v, alt.id(), quelle == null ? Aktion.KORREKTUR_GESPEICHERT : Aktion.KORREKTUR_WIEDERHERGESTELLT,
                    alt.korrektur(), text, quelle);
        }
        if (statusGeaendert) {
            historie(v, alt.id(), Aktion.STATUS_GEAENDERT, alt.status(), status, null);
        }
        if (pruefungVerworfen) {
            historie(v, alt.id(), Aktion.PRUEFUNG_ZURUECKGESETZT, alt.geprueftAm().toString(), null, null);
        }
        if (neuerAbschluss) {
            historie(v, alt.id(), Aktion.PRUEFUNG_ABGESCHLOSSEN,
                    alt.geprueftAm() == null ? null : alt.geprueftAm().toString(), status, null);
        }
        bewertungSpeichern(v, alt, bewertung);
    }

    static void bewertungSpeichern(Schreibvorgang v, OcrSeitenstand alt, Bewertung neu) throws SQLException {
        Objects.requireNonNull(neu);
        var vorher = alt.bewertung();
        if (neu.equals(vorher)) return;
        try (var stmt = v.verbindung().prepareStatement("""
                UPDATE dbo.OcrSeitenbewertung
                SET Qualitaet = ?, Auffaelligkeit = ?, Bemerkung = ?,
                    GeaendertAm = SYSUTCDATETIME(), GeaendertVon = ORIGINAL_LOGIN()
                WHERE SeitenOCRID = ?
                """)) {
            bindeBewertung(stmt, alt.id(), neu);
            int geaendert = stmt.executeUpdate();
            if (geaendert == 0) {
                try (var insert = v.verbindung().prepareStatement("""
                        INSERT INTO dbo.OcrSeitenbewertung (Qualitaet, Auffaelligkeit, Bemerkung, SeitenOCRID)
                        VALUES (?, ?, ?, ?)
                        """)) {
                    bindeBewertung(insert, alt.id(), neu);
                    Schreibvorgang.erwarte(insert.executeUpdate(), 1, "OCR-Bewertung anlegen");
                }
            } else {
                Schreibvorgang.erwarte(geaendert, 1, "OCR-Bewertung aktualisieren");
            }
        }
        if (vorher.qualitaet() != neu.qualitaet()) {
            historie(v, alt.id(), Aktion.QUALITAET_GEAENDERT, vorher.qualitaet().name(), neu.qualitaet().name(), null);
        }
        if (vorher.auffaelligkeit() != neu.auffaelligkeit()) {
            historie(v, alt.id(), Aktion.AUFFAELLIGKEIT_GEAENDERT, vorher.auffaelligkeit().name(),
                    neu.auffaelligkeit().name(), null);
        }
        if (!Objects.equals(vorher.bemerkung(), neu.bemerkung())) {
            historie(v, alt.id(), Aktion.BEMERKUNG_GEAENDERT, vorher.bemerkung(), neu.bemerkung(), null);
        }
    }

    private static void bindeBewertung(java.sql.PreparedStatement stmt, int id, Bewertung wert) throws SQLException {
        stmt.setNString(1, wert.qualitaet().name());
        stmt.setNString(2, wert.auffaelligkeit().name());
        stmt.setNString(3, wert.bemerkung());
        stmt.setInt(4, id);
    }

    static void importHistorie(Schreibvorgang v, int mappingId, String original) throws SQLException {
        try (var stmt = v.verbindung().prepareStatement("""
                INSERT INTO dbo.OcrSeitenHistorie (SeitenOCRID, Aktion, WertNachher)
                SELECT SeitenOCRID, N'OCR_IMPORTIERT', ? FROM dbo.SeitenOCR WHERE MappingID = ?
                """)) {
            stmt.setNString(1, original);
            stmt.setInt(2, mappingId);
            Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "OCR-Import historisieren");
        }
    }

    static void historie(Schreibvorgang v, int id, Aktion aktion, String vorher, String nachher, Long ref)
            throws SQLException {
        try (var stmt = v.verbindung().prepareStatement("""
                INSERT INTO dbo.OcrSeitenHistorie (SeitenOCRID, Aktion, WertVorher, WertNachher, WiederhergestelltAus)
                VALUES (?, ?, ?, ?, ?)
                """)) {
            stmt.setInt(1, id);
            stmt.setNString(2, aktion.name());
            stmt.setNString(3, vorher);
            stmt.setNString(4, nachher);
            if (ref == null) stmt.setNull(5, java.sql.Types.BIGINT);
            else stmt.setLong(5, ref);
            Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "OCR-Historie ergänzen");
        }
    }

    private static boolean leer(String text) {
        return text == null || text.isBlank();
    }

    private static LocalDateTime zeit(ResultSet rs, String spalte) throws SQLException {
        var zeit = rs.getTimestamp(spalte);
        return zeit == null ? null : zeit.toLocalDateTime();
    }

    private static Qualitaet qualitaet(ResultSet rs) throws SQLException {
        String wert = rs.getString("Qualitaet");
        return wert == null ? Qualitaet.NICHT_BEWERTET : Qualitaet.valueOf(wert);
    }

    private static Auffaelligkeit auffaelligkeit(ResultSet rs) throws SQLException {
        String wert = rs.getString("Auffaelligkeit");
        return wert == null ? Auffaelligkeit.NICHT_BEURTEILT : Auffaelligkeit.valueOf(wert);
    }
}
