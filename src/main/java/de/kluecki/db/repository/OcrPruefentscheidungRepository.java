package de.kluecki.db.repository;

import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibvorgang;

import java.sql.PreparedStatement;

public class OcrPruefentscheidungRepository {

    public void speichernOderAktualisieren(
            int bandID,
            int mappingId,
            String entscheidungsart,
            String bemerkung,
            String gepruefteQuelle,
            boolean istErledigt
    ) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.OCR_PRUEFENTSCHEIDUNG);

        String sql = """
                MERGE dbo.OcrPruefentscheidung AS ziel
                USING (
                    SELECT
                        ? AS BandID,
                        ? AS MappingID,
                        ? AS BildIndex
                ) AS quelle
                    ON ziel.BandID = quelle.BandID
                   AND ziel.MappingID = quelle.MappingID

                WHEN MATCHED THEN
                    UPDATE SET
                        BildIndex = quelle.BildIndex,
                        Entscheidungsart = ?,
                        Bemerkung = ?,
                        GepruefteQuelle = ?,
                        IstErledigt = ?,
                        GeprueftAm = SYSDATETIME()

                WHEN NOT MATCHED THEN
                    INSERT
                    (
                        BandID,
                        MappingID,
                        BildIndex,
                        Entscheidungsart,
                        Bemerkung,
                        GepruefteQuelle,
                        IstErledigt
                    )
                    VALUES
                    (
                        quelle.BandID,
                        quelle.MappingID,
                        quelle.BildIndex,
                        ?,
                        ?,
                        ?,
                        ?
                    );
                """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.OCR_PRUEFENTSCHEIDUNG,  "Pruefentscheidung Band " + bandID + " Mapping " + mappingId, v -> {
        v.sichereBand(bandID);
        var seite = v.leseGesperrt("dbo.SeitenMapping", "BildIndex", "BandID = ? AND MappingID = ?", bandID, mappingId);
        if (!seite.vorhanden() || seite.wert() == null) {
            throw new Schreibvorgang.FachlicheAblehnung("Die ausgewaehlte Bildseite gehoert nicht mehr zum Band.");
        }
        int bildIndex = Integer.parseInt(seite.wert());
        v.vorher("dbo.OcrPruefentscheidung", "BandID = ? AND MappingID = ?", bandID, mappingId);
        try (
                PreparedStatement statement =
                        v.verbindung().prepareStatement(sql)
        ) {
            statement.setInt(1, bandID);
            statement.setInt(2, mappingId);
            statement.setInt(3, bildIndex);

            statement.setString(4, entscheidungsart);
            statement.setString(5, leerZuNull(bemerkung));
            statement.setString(6, leerZuNull(gepruefteQuelle));
            statement.setBoolean(7, istErledigt);
            statement.setString(8, entscheidungsart);
            statement.setString(9, leerZuNull(bemerkung));
            statement.setString(10, leerZuNull(gepruefteQuelle));
            statement.setBoolean(11, istErledigt);

            Schreibvorgang.erwarte(statement.executeUpdate(), 1, "OCR-Pruefentscheidung speichern");

        } catch (Exception ex) {
            throw new RuntimeException(
                    "Die OCR-Prüfentscheidung für BandID "
                            + bandID
                            + ", Bildindex "
                            + bildIndex
                            + " konnte nicht gespeichert werden.",
                    ex
            );
        }
        return null;
        });
    }

    private String leerZuNull(String wert) {

        if (wert == null || wert.isBlank()) {
            return null;
        }

        return wert.trim();
    }
}