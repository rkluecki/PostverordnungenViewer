package de.kluecki.db.repository;

import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.model.OcrPruefungEintrag;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

public class OcrPruefungRepository {

    public List<OcrPruefungEintrag> pruefeBand(
            int bandID,
            String ansicht
    ) {

        String sql = LeseAbfrage.OCRPRUEFUNG_BAND.sql();

        List<OcrPruefungEintrag> ergebnisse =
                new ArrayList<>();

        try (
                Connection connection =
                        DatabaseConnection.getConnection();

                PreparedStatement statement =
                        connection.prepareStatement(sql)
        ) {
            statement.setInt(1, bandID);
            statement.setString(2, ansicht);
            statement.setString(3, ansicht);
            statement.setString(4, ansicht);

            try (ResultSet resultSet =
                         statement.executeQuery()) {

                while (resultSet.next()) {

                    OcrPruefungEintrag eintrag =
                            new OcrPruefungEintrag();

                    eintrag.setBandID(
                            resultSet.getInt("BandID")
                    );

                    eintrag.setBildIndex(
                            resultSet.getInt("BildIndex")
                    );

                    eintrag.setDateiname(
                            resultSet.getString("Dateiname")
                    );

                    eintrag.setLogischeSeite(
                            resultSet.getString("LogischeSeite")
                    );

                    int seitenOCRID =
                            resultSet.getInt("SeitenOCRID");

                    if (resultSet.wasNull()) {
                        eintrag.setSeitenOCRID(null);
                    } else {
                        eintrag.setSeitenOCRID(seitenOCRID);
                    }

                    eintrag.setOcrQuelle(
                            resultSet.getString("OCRQuelle")
                    );

                    eintrag.setOcrFormat(
                            resultSet.getString("OCRFormat")
                    );

                    eintrag.setOcrStatus(
                            resultSet.getString("OCRStatus")
                    );

                    eintrag.setEntscheidungsart(
                            resultSet.getString(
                                    "Entscheidungsart"
                            )
                    );

                    eintrag.setPruefBemerkung(
                            resultSet.getString(
                                    "PruefBemerkung"
                            )
                    );

                    eintrag.setGepruefteQuelle(
                            resultSet.getString(
                                    "GepruefteQuelle"
                            )
                    );

                    boolean istErledigt =
                            resultSet.getBoolean(
                                    "IstErledigt"
                            );

                    if (resultSet.wasNull()) {
                        eintrag.setIstErledigt(null);
                    } else {
                        eintrag.setIstErledigt(
                                istErledigt
                        );
                    }

                    ergebnisse.add(eintrag);
                }
            }

        } catch (Exception ex) {
            throw new RuntimeException(
                    "Die OCR-Prüfung für BandID "
                            + bandID
                            + " ist fehlgeschlagen.",
                    ex
            );
        }

        return ergebnisse;
    }
}