package de.kluecki.db.repository;

import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.Lesefehler;
import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.recherche.Bestand;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * ORD-SUCHE.02: Suchbestand aus der Datenbank für genau einen Suchlauf, nur lesend. Eine Verbindung für den ganzen
 * Lauf; nach einem Lesefehler wird sie geschlossen und für den nächsten Band neu geöffnet.
 */
public final class RechercheRepository implements Bestand {
    private final OcrSuchabbruch abbruch;
    private Connection verbindung;

    public RechercheRepository(OcrSuchabbruch abbruch) {
        this.abbruch = abbruch;
    }

    @FunctionalInterface
    private interface Zeile {
        void lies(ResultSet rs) throws SQLException;
    }

    @Override
    public List<Band> baende() {
        List<Band> liste = new ArrayList<>();
        lies("Bandliste", LeseAbfrage.OCRSUCHE_BAENDE.sql(), null, rs -> liste.add(band(rs)));
        return liste;
    }

    @Override
    public List<Eintrag> hefteintraege() {
        List<Eintrag> liste = new ArrayList<>();
        lies("Hefteinträge", LeseAbfrage.HEFTEINTRAG_SUCHBESTAND.sql(), null, rs -> {
            java.sql.Date datum = rs.getDate("Datum");
            liste.add(new Eintrag(Stufe.HEFTEINTRAG, band(rs), rs.getInt("HeftID"), rs.getString("HeftNummer"),
                    rs.getInt("HeftEintragID"), null, null, null, rs.getString("Nro"), rs.getString("Titel"),
                    datum == null ? null : datum.toLocalDate(), rs.getString("Bemerkung"),
                    rs.getString("Forschungsnotiz"), rs.getInt("SeiteVon"), zahl(rs, "SeiteBis")));
        });
        return liste;
    }

    @Override
    public List<Eintrag> inhalte() {
        List<Eintrag> liste = new ArrayList<>();
        lies("Inhaltseinheiten und Abschnitte", LeseAbfrage.INHALTSEINHEIT_SUCHBESTAND.sql(), null, rs -> {
            int id = rs.getInt("InhaltseinheitID");
            Integer eltern = zahl(rs, "ParentInhaltseinheitID");
            liste.add(new Eintrag(eltern == null ? Stufe.INHALTSEINHEIT : Stufe.ABSCHNITT, band(rs),
                    rs.getInt("HeftID"), rs.getString("HeftNummer"), rs.getInt("HeftEintragID"),
                    eltern == null ? Integer.valueOf(id) : eltern, eltern == null ? null : id,
                    eltern == null ? rs.getString("Titel")
                            : rs.getString("Titel") + " › " + rs.getString("ElternUeberschrift"),
                    rs.getString("LfdNr"), rs.getString("Ueberschrift"), null, rs.getString("Bemerkung"), null,
                    rs.getInt("SeiteVon"), zahl(rs, "SeiteBis")));
        });
        return liste;
    }

    @Override
    public void seiten(int bandId, Consumer<Seite> verarbeite) {
        lies("OCR-Text", LeseAbfrage.OCRSUCHE_BANDSEITEN.sql(), bandId, rs -> verarbeite.accept(new Seite(
                new Seitenort(rs.getInt("SeitenOCRID"), rs.getInt("BildIndex"), rs.getString("Dateiname"),
                        rs.getString("LogischeSeite")), rs.getString("OCRText"), rs.getString("OCRTextKorrigiert"))));
    }

    private void lies(String was, String sql, Integer parameter, Zeile zeile) {
        abbruch.pruefe();
        try {
            if (verbindung == null) {
                verbindung = DatabaseConnection.getConnection();
            }
            try (PreparedStatement stmt = verbindung.prepareStatement(sql);
                 var registrierung = abbruch.registriere(stmt)) {
                if (parameter != null) {
                    stmt.setInt(1, parameter);
                }
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        abbruch.pruefe();
                        zeile.lies(rs);
                    }
                }
            }
            abbruch.pruefe();
        } catch (Exception e) {
            close();
            abbruch.pruefe();
            throw Lesefehler.alsAusnahme(was, e);
        }
    }

    private static Band band(ResultSet rs) throws SQLException {
        return new Band(rs.getInt("BandID"), rs.getString("Land"), zahl(rs, "Jahr"), zahl(rs, "JahrVon"),
                zahl(rs, "JahrBis"), rs.getString("BandTitel"));
    }

    private static Integer zahl(ResultSet rs, String spalte) throws SQLException {
        int wert = rs.getInt(spalte);
        return rs.wasNull() ? null : wert;
    }

    @Override
    public void close() {
        Connection c = verbindung;
        verbindung = null;
        if (c != null) {
            try {
                c.close();
            } catch (SQLException e) {
                // Nur gelesen; eine beim Schließen gestörte Verbindung betrifft das Ergebnis nicht.
            }
        }
    }
}
