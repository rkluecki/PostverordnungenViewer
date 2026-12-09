package de.kluecki.db.repository;

import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.model.OcrPruefungEintrag;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * OCR-Pruefung eines Bandes. ORD-DATA-01b: Die OCR-Zeile einer Seite wird ueber die konsolidierte
 * Dateinamenidentitaet aus SEC-02 ({@link SeitenMappingRepository#schluessel}) zugeordnet, nicht ueber
 * Indexgleichheit. Nicht eindeutige oder abweichende Zuordnungen werden als eigener Status ausgewiesen und
 * nicht stillschweigend aufgeloest. Die Pruefentscheidung bleibt an (BandID, BildIndex) der Mapping-Zeile.
 */
public class OcrPruefungRepository {

    public static final String STATUS_KEIN_OCR = "Kein OCR-Datensatz";
    public static final String STATUS_LEER = "OCR leer";
    public static final String STATUS_VORHANDEN = "OCR vorhanden";
    /** OCR der Datei vorhanden, ihr BildIndex weicht aber vom Mapping ab (Altdaten, ORD-DATA-01a). */
    public static final String STATUS_INDEX_ABWEICHEND = "OCR-Index abweichend";
    /** Dieselbe Datei steht mehrfach im Mapping (z. B. Band 126); keine eindeutige Seitenzuordnung. */
    public static final String STATUS_MAPPING_MEHRDEUTIG = "Mapping mehrdeutig";
    /** Mehrere OCR-Zeilen bezeichnen dieselbe Datei (kollationsverschiedene Schreibweisen). */
    public static final String STATUS_OCR_MEHRDEUTIG = "OCR mehrdeutig";

    /** Trennzeichen zwischen gleichzeitig vorliegenden Befunden im Status. */
    public static final String TRENNER = " | ";

    /** Eine OCR-Zeile des Bandes (nur die fuer die Pruefung noetigen Felder). */
    public record OcrZeile(int seitenOcrId, String dateiname, Integer bildIndex, String quelle, String format,
                           boolean ohneText) {
    }

    public List<OcrPruefungEintrag> pruefeBand(
            int bandID,
            String ansicht
    ) {
        List<OcrPruefungEintrag> seiten = new ArrayList<>();
        List<OcrZeile> ocr = new ArrayList<>();

        try (Connection connection = DatabaseConnection.getConnection()) {
            boolean stabilesSchema = de.kluecki.ordinata.security.SicherheitsKontext.aktuell().hatStabilesSeitenschema();
            String sql = stabilesSchema ? LeseAbfrage.OCRPRUEFUNG_BAND.sql() : LeseAbfrage.OCRPRUEFUNG_BAND_ALT.sql();
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setInt(1, bandID);
                try (ResultSet rs = statement.executeQuery()) {
                    while (rs.next()) {
                        OcrPruefungEintrag e = new OcrPruefungEintrag();
                        e.setBandID(rs.getInt("BandID"));
                        if (stabilesSchema) {
                            e.setMappingID(rs.getInt("MappingID"));
                        }
                        e.setBildIndex(rs.getInt("BildIndex"));
                        e.setDateiname(rs.getString("Dateiname"));
                        e.setLogischeSeite(rs.getString("LogischeSeite"));
                        e.setEntscheidungsart(rs.getString("Entscheidungsart"));
                        e.setPruefBemerkung(rs.getString("PruefBemerkung"));
                        e.setGepruefteQuelle(rs.getString("GepruefteQuelle"));
                        boolean erledigt = rs.getBoolean("IstErledigt");
                        e.setIstErledigt(rs.wasNull() ? null : erledigt);
                        seiten.add(e);
                    }
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(LeseAbfrage.OCRPRUEFUNG_OCR_ZU_BAND.sql())) {
                statement.setInt(1, bandID);
                try (ResultSet rs = statement.executeQuery()) {
                    while (rs.next()) {
                        int index = rs.getInt("BildIndex");
                        Integer bildIndex = rs.wasNull() ? null : index;
                        ocr.add(new OcrZeile(rs.getInt("SeitenOCRID"), rs.getString("Dateiname"), bildIndex,
                                rs.getString("OCRQuelle"), rs.getString("OCRFormat"), rs.getInt("OhneText") == 1));
                    }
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

        return bewerte(seiten, ocr, ansicht);
    }

    /**
     * Ordnet jeder Mapping-Seite ihre OCR-Zeile ueber den Dateischluessel zu, setzt den Status und liefert
     * die pruefbeduerftigen Seiten (alle ausser "OCR vorhanden") gefiltert nach der Ansicht
     * (ALLE / OFFEN = ohne oder unerledigte Entscheidung / GEKLAERT = erledigte Entscheidung).
     */
    public static List<OcrPruefungEintrag> bewerte(List<OcrPruefungEintrag> seiten, List<OcrZeile> ocr,
                                                   String ansicht) {
        Map<String, List<OcrZeile>> ocrNachSchluessel = new HashMap<>();
        for (OcrZeile z : ocr) {
            if (z.dateiname() != null && !z.dateiname().isBlank()) {
                ocrNachSchluessel.computeIfAbsent(SeitenMappingRepository.schluessel(z.dateiname()),
                        k -> new ArrayList<>()).add(z);
            }
        }
        Map<String, Integer> mappingAnzahl = new HashMap<>();
        for (OcrPruefungEintrag s : seiten) {
            if (s.getDateiname() != null && !s.getDateiname().isBlank()) {
                mappingAnzahl.merge(SeitenMappingRepository.schluessel(s.getDateiname()), 1, Integer::sum);
            }
        }

        List<OcrPruefungEintrag> ergebnis = new ArrayList<>();
        for (OcrPruefungEintrag s : seiten) {
            String k = s.getDateiname() == null || s.getDateiname().isBlank()
                    ? null : SeitenMappingRepository.schluessel(s.getDateiname());
            List<OcrZeile> treffer = k == null ? List.of() : ocrNachSchluessel.getOrDefault(k, List.of());
            s.setSeitenOCRID(null);
            s.setOcrQuelle(null);
            s.setOcrFormat(null);
            // ORD-DATA-01b.1: alle gleichzeitig vorliegenden Auffaelligkeiten, keine verdeckt eine andere
            List<String> befunde = new ArrayList<>();
            boolean mappingMehrdeutig = k != null && mappingAnzahl.getOrDefault(k, 0) > 1;
            if (mappingMehrdeutig) {
                befunde.add(STATUS_MAPPING_MEHRDEUTIG);
            }
            if (treffer.isEmpty()) {
                befunde.add(STATUS_KEIN_OCR);
            } else if (treffer.size() > 1) {
                befunde.add(STATUS_OCR_MEHRDEUTIG);
            } else {
                OcrZeile z = treffer.get(0);
                if (!mappingMehrdeutig) {
                    s.setSeitenOCRID(z.seitenOcrId());
                    s.setOcrQuelle(z.quelle());
                    s.setOcrFormat(z.format());
                }
                if (z.ohneText()) {
                    befunde.add(STATUS_LEER);
                }
                if (!mappingMehrdeutig && (z.bildIndex() == null || z.bildIndex() != s.getBildIndex())) {
                    befunde.add(STATUS_INDEX_ABWEICHEND);
                }
            }
            s.setOcrStatus(befunde.isEmpty() ? STATUS_VORHANDEN : String.join(TRENNER, befunde));
            if (!STATUS_VORHANDEN.equals(s.getOcrStatus()) && passtZurAnsicht(s, ansicht)) {
                ergebnis.add(s);
            }
        }
        return ergebnis;
    }

    private static boolean passtZurAnsicht(OcrPruefungEintrag s, String ansicht) {
        if ("OFFEN".equals(ansicht)) {
            return s.getIstErledigt() == null || !s.getIstErledigt();
        }
        if ("GEKLAERT".equals(ansicht)) {
            return Boolean.TRUE.equals(s.getIstErledigt());
        }
        return "ALLE".equals(ansicht);
    }
}
