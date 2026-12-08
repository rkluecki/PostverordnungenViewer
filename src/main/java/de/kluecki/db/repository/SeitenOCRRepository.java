package de.kluecki.db.repository;

import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.ordinata.security.OcrGebietssuche;
import de.kluecki.ordinata.security.Schreibeinstieg;
import de.kluecki.ordinata.security.Schreibvorgang;
import de.kluecki.db.DatabaseConnection;
import de.kluecki.db.model.SeitenOCR;
import de.kluecki.db.model.SeitenOCRSuchtreffer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class SeitenOCRRepository {

    private static final int STANDARD_SUCH_LIMIT = 1000;
    private static final int MAX_SUCH_LIMIT = 5000;

    private int bereinigeOffset(int offset) {
        return Math.max(0, offset);
    }

    private int bereinigeLimit(int limit) {
        if (limit <= 0) {
            return STANDARD_SUCH_LIMIT;
        }

        return Math.min(limit, MAX_SUCH_LIMIT);
    }

    /** ORD-SEC-02c.6i: Mehr als ein OCR-Datensatz des Bandes ist mit dem Dateinamen identisch. */
    public static final class MehrdeutigeZuordnung extends IllegalStateException {
        public MehrdeutigeZuordnung(String meldung) {
            super(meldung);
        }
    }

    /**
     * ORD-SEC-02c.6i: OCR-Datensatz der Bilddatei nach der gemeinsamen Identitaetsregel
     * ({@link SeitenMappingRepository#identischeZeilen}), dieselbe wie beim TXT-Import und bei der
     * Originalersetzung; ein nur kollationsgleicher Datensatz einer anderen Datei wird nicht geliefert.
     *
     * @return der Datensatz oder null (keiner vorhanden, kein Dateiname, Lesefehler)
     * @throws MehrdeutigeZuordnung wenn mehrere Datensaetze identisch sind
     */
    public SeitenOCR findByBandIdAndDateiname(int bandId, String dateiname) {

        if (dateiname == null || dateiname.isBlank()) {
            return null;
        }

        try (Connection conn = DatabaseConnection.getConnection()) {

            List<String[]> kandidaten = new ArrayList<>();
            try (PreparedStatement stmt = conn.prepareStatement(LeseAbfrage.SEITENOCR_DATEINAMEN_ZU_BAND.sql())) {
                stmt.setInt(1, bandId);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        kandidaten.add(new String[]{String.valueOf(rs.getInt("SeitenOCRID")), rs.getString("Dateiname")});
                    }
                }
            }
            List<String[]> treffer = SeitenMappingRepository.identischeZeilen(kandidaten, dateiname);
            if (treffer.size() > 1) {
                throw new MehrdeutigeZuordnung("Zur Bilddatei '" + dateiname + "' gibt es " + treffer.size()
                        + " OCR-Datensaetze (mehrdeutige Zuordnung). Bitte bereinigen.");
            }
            if (treffer.isEmpty()) {
                return null;
            }

            try (PreparedStatement stmt = conn.prepareStatement(LeseAbfrage.SEITENOCR_NACH_ID.sql())) {

                stmt.setInt(1, Integer.parseInt(treffer.get(0)[0]));

                try (ResultSet rs = stmt.executeQuery()) {

                    if (rs.next()) {
                        SeitenOCR ocr = new SeitenOCR();

                        ocr.setSeitenOCRID(rs.getInt("SeitenOCRID"));
                        ocr.setBandID(rs.getInt("BandID"));
                        ocr.setBildIndex(rs.getInt("BildIndex"));
                        ocr.setDateiname(rs.getString("Dateiname"));
                        ocr.setLogischeSeite(rs.getString("LogischeSeite"));
                        ocr.setOcrText(rs.getString("OCRText"));
                        ocr.setOcrTextKorrigiert(rs.getString("OCRTextKorrigiert"));
                        ocr.setOcrKorrekturStatus(rs.getString("OCRKorrekturStatus"));
                        ocr.setOcrQuelle(rs.getString("OCRQuelle"));
                        ocr.setOcrFormat(rs.getString("OCRFormat"));

                        if (rs.getTimestamp("ErstelltAm") != null) {
                            ocr.setErstelltAm(rs.getTimestamp("ErstelltAm").toLocalDateTime());
                        }

                        if (rs.getTimestamp("GeaendertAm") != null) {
                            ocr.setGeaendertAm(rs.getTimestamp("GeaendertAm").toLocalDateTime());
                        }

                        if (rs.getTimestamp("KorrigiertAm") != null) {
                            ocr.setKorrigiertAm(rs.getTimestamp("KorrigiertAm").toLocalDateTime());
                        }

                        if (rs.getTimestamp("GeprueftAm") != null) {
                            ocr.setGeprueftAm(rs.getTimestamp("GeprueftAm").toLocalDateTime());
                        }

                        return ocr;
                    }
                }
            }

        } catch (MehrdeutigeZuordnung e) {
            throw e;
        } catch (Exception e) {
            e.printStackTrace();
        }

        return null;
    }

    public boolean existsByBandIdAndDateiname(int bandId, String dateiname) {

        String sql = LeseAbfrage.SEITENOCR_VORHANDEN.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setInt(1, bandId);
            stmt.setString(2, dateiname);

            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }

        } catch (Exception e) {
            // ORD-SEC-02b: fail closed (Entscheidung ueber Ersetzen/Neuanlage)
            throw new IllegalStateException("Vorhandenes OCR konnte nicht geprueft werden.", e);
        }
    }

    public List<SeitenOCRSuchtreffer> sucheOcrText(int bandId, String suchbegriff, String suchart) {
        return sucheOcrText(bandId, suchbegriff, suchart, 0, STANDARD_SUCH_LIMIT);
    }

    public List<SeitenOCRSuchtreffer> sucheOcrText(
            int bandId,
            String suchbegriff,
            String suchart,
            int offset,
            int limit
    ) {

        List<SeitenOCRSuchtreffer> treffer = new ArrayList<>();

        if (suchbegriff == null || suchbegriff.trim().isBlank()) {
            return treffer;
        }

        int offsetBereinigt = bereinigeOffset(offset);
        int limitBereinigt = bereinigeLimit(limit);

        String sql = LeseAbfrage.OCRSUCHE_BAND.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            String suchbegriffBereinigt = suchbegriff.trim();
            String muster = baueLikeMuster(suchbegriffBereinigt, suchart);

            stmt.setInt(1, bandId);
            stmt.setString(2, muster);
            stmt.setString(3, muster);
            stmt.setInt(4, offsetBereinigt);
            stmt.setInt(5, limitBereinigt);

            try (ResultSet rs = stmt.executeQuery()) {

                while (rs.next()) {
                    SeitenOCRSuchtreffer suchtreffer = new SeitenOCRSuchtreffer();

                    String ocrText = rs.getString("OCRText");
                    String ocrTextKorrigiert = rs.getString("OCRTextKorrigiert");

                    boolean trefferOriginal =
                            passtSuchbegriff(ocrText, suchbegriffBereinigt, suchart);

                    boolean trefferKorrigiert =
                            passtSuchbegriff(ocrTextKorrigiert, suchbegriffBereinigt, suchart);

                    if (!trefferOriginal && !trefferKorrigiert) {
                        continue;
                    }

                    String trefferArt;
                    String textFuerAusschnitt;

                    if (trefferOriginal && trefferKorrigiert) {
                        trefferArt = "Original + korrigiert";
                        textFuerAusschnitt = ocrTextKorrigiert;
                    } else if (trefferKorrigiert) {
                        trefferArt = "Korrigierte Fassung";
                        textFuerAusschnitt = ocrTextKorrigiert;
                    } else {
                        trefferArt = "Original-OCR";
                        textFuerAusschnitt = ocrText;
                    }

                    suchtreffer.setSeitenOCRID(rs.getInt("SeitenOCRID"));
                    suchtreffer.setBandID(rs.getInt("BandID"));
                    suchtreffer.setBildIndex(rs.getInt("BildIndex"));
                    suchtreffer.setDateiname(rs.getString("Dateiname"));
                    suchtreffer.setLogischeSeite(rs.getString("LogischeSeite"));
                    suchtreffer.setOcrQuelle(rs.getString("OCRQuelle"));
                    suchtreffer.setOcrFormat(rs.getString("OCRFormat"));

                    suchtreffer.setTrefferArt(trefferArt);
                    suchtreffer.setSuchbegriff(suchbegriffBereinigt);
                    suchtreffer.setSuchart(suchart);
                    suchtreffer.setTextAusschnitt(
                            erstelleTextAusschnitt(textFuerAusschnitt, suchbegriffBereinigt, suchart)
                    );

                    treffer.add(suchtreffer);
                }
            }

        } catch (Exception e) {
            // ORD-SEC-02b (ORD-028/085): Fehler nicht als leere Trefferliste darstellen
            throw new IllegalStateException("OCR-Suche fehlgeschlagen: " + e.getMessage(), e);
        }

        return treffer;
    }

    public List<SeitenOCRSuchtreffer> sucheOcrTextImGebiet(String gebiet, String suchbegriff, String suchart) {
        return sucheOcrTextImGebiet(gebiet, suchbegriff, suchart, 0, STANDARD_SUCH_LIMIT);
    }

    public List<SeitenOCRSuchtreffer> sucheOcrTextImGebiet(
            String gebiet,
            String suchbegriff,
            String suchart,
            int offset,
            int limit
    ) {
        return sucheOcrTextImGebiet(
                gebiet,
                suchbegriff,
                suchart,
                null,
                null,
                offset,
                limit
        );
    }

    public List<SeitenOCRSuchtreffer> sucheOcrTextImGebiet(
            String gebiet,
            String suchbegriff,
            String suchart,
            Integer jahrVon,
            Integer jahrBis,
            int offset,
            int limit
    ) {

        List<SeitenOCRSuchtreffer> treffer = new ArrayList<>();

        if (gebiet == null || gebiet.trim().isBlank()) {
            return treffer;
        }

        if (suchbegriff == null || suchbegriff.trim().isBlank()) {
            return treffer;
        }

        int offsetBereinigt = bereinigeOffset(offset);
        int limitBereinigt = bereinigeLimit(limit);

        boolean enthaeltAlleWoerter =
                "enthält alle Wörter".equals(suchart);

        String[] suchwoerter = enthaeltAlleWoerter
                ? suchbegriff.trim().split("\\s+")
                : new String[0];

        // ORD-SEC-01a.2: SQL-Text ausschliesslich aus der registrierten dynamischen Form des Abfragekatalogs
        String sql = enthaeltAlleWoerter
                ? OcrGebietssuche.alleWoerter(suchwoerter.length).sql()
                : OcrGebietssuche.einzelmuster().sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            String suchbegriffBereinigt = suchbegriff.trim();
            String muster = baueLikeMuster(suchbegriffBereinigt, suchart);

            int parameterIndex = 1;

            stmt.setString(parameterIndex++, gebiet.trim());

            stmt.setObject(parameterIndex++, jahrVon);
            stmt.setObject(parameterIndex++, jahrVon);

            stmt.setObject(parameterIndex++, jahrBis);
            stmt.setObject(parameterIndex++, jahrBis);

            if (enthaeltAlleWoerter) {

                for (String wort : suchwoerter) {
                    stmt.setString(parameterIndex++, "%" + wort + "%");
                }

                for (String wort : suchwoerter) {
                    stmt.setString(parameterIndex++, "%" + wort + "%");
                }

            } else {

                stmt.setString(parameterIndex++, muster);
                stmt.setString(parameterIndex++, muster);
            }

            stmt.setInt(parameterIndex++, offsetBereinigt);
            stmt.setInt(parameterIndex, limitBereinigt);

            try (ResultSet rs = stmt.executeQuery()) {

                while (rs.next()) {
                    SeitenOCRSuchtreffer suchtreffer = new SeitenOCRSuchtreffer();

                    String ocrText = rs.getString("OCRText");
                    String ocrTextKorrigiert = rs.getString("OCRTextKorrigiert");

                    boolean trefferOriginal =
                            passtSuchbegriff(ocrText, suchbegriffBereinigt, suchart);

                    boolean trefferKorrigiert =
                            passtSuchbegriff(ocrTextKorrigiert, suchbegriffBereinigt, suchart);

                    if (!trefferOriginal && !trefferKorrigiert) {
                        continue;
                    }

                    String trefferArt;
                    String textFuerAusschnitt;

                    if (trefferOriginal && trefferKorrigiert) {
                        trefferArt = "Original + korrigiert";
                        textFuerAusschnitt = ocrTextKorrigiert;
                    } else if (trefferKorrigiert) {
                        trefferArt = "Korrigierte Fassung";
                        textFuerAusschnitt = ocrTextKorrigiert;
                    } else {
                        trefferArt = "Original-OCR";
                        textFuerAusschnitt = ocrText;
                    }

                    Integer bandJahr = (Integer) rs.getObject("Jahr");
                    Integer bandJahrVon = (Integer) rs.getObject("JahrVon");
                    Integer bandJahrBis = (Integer) rs.getObject("JahrBis");

                    suchtreffer.setSeitenOCRID(rs.getInt("SeitenOCRID"));
                    suchtreffer.setBandID(rs.getInt("BandID"));
                    suchtreffer.setBildIndex(rs.getInt("BildIndex"));
                    suchtreffer.setDateiname(rs.getString("Dateiname"));
                    suchtreffer.setLogischeSeite(rs.getString("LogischeSeite"));
                    suchtreffer.setOcrQuelle(rs.getString("OCRQuelle"));
                    suchtreffer.setOcrFormat(rs.getString("OCRFormat"));

                    suchtreffer.setGebiet(rs.getString("Land"));
                    suchtreffer.setBandAnzeige(
                            baueBandAnzeige(bandJahr, bandJahrVon, bandJahrBis)
                    );

                    suchtreffer.setTrefferArt(trefferArt);
                    suchtreffer.setSuchbegriff(suchbegriffBereinigt);
                    suchtreffer.setSuchart(suchart);
                    suchtreffer.setTextAusschnitt(
                            erstelleTextAusschnitt(
                                    textFuerAusschnitt,
                                    suchbegriffBereinigt,
                                    suchart
                            )
                    );

                    treffer.add(suchtreffer);
                }
            }

        } catch (Exception e) {
            // ORD-SEC-02b (ORD-028/085): Fehler nicht als leere Trefferliste darstellen
            throw new IllegalStateException("OCR-Suche fehlgeschlagen: " + e.getMessage(), e);
        }

        return treffer;
    }

    public List<SeitenOCRSuchtreffer> sucheOcrTextAlleGebiete(String suchbegriff, String suchart) {
        return sucheOcrTextAlleGebiete(suchbegriff, suchart, 0, STANDARD_SUCH_LIMIT);
    }

    public List<SeitenOCRSuchtreffer> sucheOcrTextAlleGebiete(
            String suchbegriff,
            String suchart,
            int offset,
            int limit
    ) {

        List<SeitenOCRSuchtreffer> treffer = new ArrayList<>();

        if (suchbegriff == null || suchbegriff.trim().isBlank()) {
            return treffer;
        }

        int offsetBereinigt = bereinigeOffset(offset);
        int limitBereinigt = bereinigeLimit(limit);

        String sql = LeseAbfrage.OCRSUCHE_ALLE_GEBIETE.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            String suchbegriffBereinigt = suchbegriff.trim();
            String muster = baueLikeMuster(suchbegriffBereinigt, suchart);

            stmt.setString(1, muster);
            stmt.setString(2, muster);
            stmt.setInt(3, offsetBereinigt);
            stmt.setInt(4, limitBereinigt);

            try (ResultSet rs = stmt.executeQuery()) {

                while (rs.next()) {
                    SeitenOCRSuchtreffer suchtreffer = new SeitenOCRSuchtreffer();

                    String ocrText = rs.getString("OCRText");
                    String ocrTextKorrigiert = rs.getString("OCRTextKorrigiert");

                    boolean trefferOriginal =
                            passtSuchbegriff(ocrText, suchbegriffBereinigt, suchart);

                    boolean trefferKorrigiert =
                            passtSuchbegriff(ocrTextKorrigiert, suchbegriffBereinigt, suchart);

                    if (!trefferOriginal && !trefferKorrigiert) {
                        continue;
                    }

                    String trefferArt;
                    String textFuerAusschnitt;

                    if (trefferOriginal && trefferKorrigiert) {
                        trefferArt = "Original + korrigiert";
                        textFuerAusschnitt = ocrTextKorrigiert;
                    } else if (trefferKorrigiert) {
                        trefferArt = "Korrigierte Fassung";
                        textFuerAusschnitt = ocrTextKorrigiert;
                    } else {
                        trefferArt = "Original-OCR";
                        textFuerAusschnitt = ocrText;
                    }

                    Integer jahr = (Integer) rs.getObject("Jahr");
                    Integer jahrVon = (Integer) rs.getObject("JahrVon");
                    Integer jahrBis = (Integer) rs.getObject("JahrBis");

                    suchtreffer.setSeitenOCRID(rs.getInt("SeitenOCRID"));
                    suchtreffer.setBandID(rs.getInt("BandID"));
                    suchtreffer.setBildIndex(rs.getInt("BildIndex"));
                    suchtreffer.setDateiname(rs.getString("Dateiname"));
                    suchtreffer.setLogischeSeite(rs.getString("LogischeSeite"));
                    suchtreffer.setOcrQuelle(rs.getString("OCRQuelle"));
                    suchtreffer.setOcrFormat(rs.getString("OCRFormat"));

                    suchtreffer.setGebiet(rs.getString("Land"));
                    suchtreffer.setBandAnzeige(baueBandAnzeige(jahr, jahrVon, jahrBis));

                    suchtreffer.setTrefferArt(trefferArt);
                    suchtreffer.setSuchbegriff(suchbegriffBereinigt);
                    suchtreffer.setSuchart(suchart);
                    suchtreffer.setTextAusschnitt(
                            erstelleTextAusschnitt(textFuerAusschnitt, suchbegriffBereinigt, suchart)
                    );

                    treffer.add(suchtreffer);
                }
            }

        } catch (Exception e) {
            // ORD-SEC-02b (ORD-028/085): Fehler nicht als leere Trefferliste darstellen
            throw new IllegalStateException("OCR-Suche fehlgeschlagen: " + e.getMessage(), e);
        }

        return treffer;
    }

    private String baueBandAnzeige(Integer jahr, Integer jahrVon, Integer jahrBis) {

        if (jahrVon != null && jahrBis != null && !jahrVon.equals(jahrBis)) {
            return jahrVon + "-" + jahrBis;
        }

        if (jahr != null) {
            return String.valueOf(jahr);
        }

        if (jahrVon != null && jahrBis != null) {
            return jahrVon + "-" + jahrBis;
        }

        if (jahrVon != null) {
            return String.valueOf(jahrVon);
        }

        return "";
    }

    private String baueLikeMuster(String suchbegriff, String suchart) {

        if (suchbegriff == null) {
            return "";
        }

        String wert = suchbegriff.trim();

        if (suchart == null || suchart.isBlank()) {
            return "%" + wert + "%";
        }

        return switch (suchart) {
            case "exakt" -> "%" + wert + "%";
            case "beginnt mit" -> "%" + wert + "%";
            case "endet mit" -> "%" + wert + "%";
            case "Wildcard" -> "%" + wert + "%";
            case "enthält" -> "%" + wert + "%";
            default -> "%" + wert + "%";
        };
    }

    private boolean passtSuchbegriff(String text, String suchbegriff, String suchart) {

        if (text == null || text.isBlank()) {
            return false;
        }

        if (suchbegriff == null || suchbegriff.isBlank()) {
            return false;
        }

        String textKlein = text.toLowerCase();
        String suchbegriffKlein = suchbegriff.trim().toLowerCase();

        if (suchart == null || suchart.isBlank()) {
            return textKlein.contains(suchbegriffKlein);
        }

        return switch (suchart) {
            case "exakt" -> passtExakterBegriff(textKlein, suchbegriffKlein);
            case "beginnt mit" -> passtWortBeginntMit(text, suchbegriff);
            case "endet mit" -> passtWortEndetMit(text, suchbegriff);
            case "Wildcard" -> passtWildcardMuster(textKlein, suchbegriffKlein);
            case "enthält alle Wörter" -> passtAlleWoerter(textKlein, suchbegriffKlein);
            case "enthält" -> textKlein.contains(suchbegriffKlein);
            default -> textKlein.contains(suchbegriffKlein);
        };
    }

    private boolean passtAlleWoerter(String text, String suchbegriffe) {

        if (text == null || text.isBlank()) {
            return false;
        }

        if (suchbegriffe == null || suchbegriffe.isBlank()) {
            return false;
        }

        String[] woerter = suchbegriffe.trim().split("\\s+");

        for (String wort : woerter) {
            if (!text.contains(wort)) {
                return false;
            }
        }

        return true;
    }

    private boolean passtWortBeginntMit(String text, String suchbegriff) {

        if (text == null || text.isBlank()) {
            return false;
        }

        if (suchbegriff == null || suchbegriff.isBlank()) {
            return false;
        }

        String regex = "(?<![\\p{L}\\p{N}])"
                + java.util.regex.Pattern.quote(suchbegriff);

        return java.util.regex.Pattern
                .compile(regex, java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE)
                .matcher(text)
                .find();
    }

    private boolean passtWortEndetMit(String text, String suchbegriff) {

        if (text == null || text.isBlank()) {
            return false;
        }

        if (suchbegriff == null || suchbegriff.isBlank()) {
            return false;
        }

        String regex = java.util.regex.Pattern.quote(suchbegriff)
                + "(?![\\p{L}\\p{N}])";

        return java.util.regex.Pattern
                .compile(regex, java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE)
                .matcher(text)
                .find();
    }

    private boolean passtExakterBegriff(String text, String suchbegriff) {

        if (text == null || text.isBlank()) {
            return false;
        }

        if (suchbegriff == null || suchbegriff.isBlank()) {
            return false;
        }

        String regex = "(?<![\\p{L}\\p{N}])"
                + java.util.regex.Pattern.quote(suchbegriff)
                + "(?![\\p{L}\\p{N}])";

        return java.util.regex.Pattern
                .compile(regex, java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE)
                .matcher(text)
                .find();
    }

    private boolean passtWildcardMuster(String text, String muster) {

        if (text == null || text.isBlank()) {
            return false;
        }

        if (muster == null || muster.isBlank()) {
            return false;
        }

        String regex = sqlLikeMusterZuRegex(muster);

        return java.util.regex.Pattern
                .compile(regex, java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE)
                .matcher(text)
                .find();
    }

    private String sqlLikeMusterZuRegex(String muster) {

        StringBuilder regex = new StringBuilder();

        for (int i = 0; i < muster.length(); i++) {
            char zeichen = muster.charAt(i);

            if (zeichen == '%') {
                regex.append(".*");
            } else if (zeichen == '_') {
                regex.append(".");
            } else {
                regex.append(java.util.regex.Pattern.quote(String.valueOf(zeichen)));
            }
        }

        return regex.toString();
    }

    private String erstelleTextAusschnitt(String text, String suchbegriff, String suchart) {

        if (text == null || text.isBlank()) {
            return "";
        }

        if (suchbegriff == null || suchbegriff.isBlank()) {
            return text.length() > 160 ? text.substring(0, 160) + "..." : text;
        }

        int position = findeAusschnittPosition(text, suchbegriff, suchart);

        if (position < 0) {
            return text.length() > 160 ? text.substring(0, 160) + "..." : text;
        }

        int start = Math.max(0, position - 70);
        int ende = Math.min(text.length(), position + suchbegriff.length() + 90);

        String ausschnitt = text.substring(start, ende)
                .replace("\r", " ")
                .replace("\n", " ")
                .replaceAll("\\s+", " ")
                .trim();

        if (start > 0) {
            ausschnitt = "... " + ausschnitt;
        }

        if (ende < text.length()) {
            ausschnitt = ausschnitt + " ...";
        }

        return ausschnitt;
    }

    private int findeAusschnittPosition(String text, String suchbegriff, String suchart) {

        if (text == null || text.isBlank()) {
            return -1;
        }

        if (suchbegriff == null || suchbegriff.isBlank()) {
            return -1;
        }

        if ("enthält alle Wörter".equals(suchart)) {

            String[] woerter = suchbegriff.trim().split("\\s+");

            if (woerter.length == 0) {
                return -1;
            }

            return text.toLowerCase().indexOf(
                    woerter[0].toLowerCase()
            );
        }

        if ("exakt".equals(suchart)) {
            return findeRegexPosition(
                    text,
                    "(?<![\\p{L}\\p{N}])"
                            + java.util.regex.Pattern.quote(suchbegriff)
                            + "(?![\\p{L}\\p{N}])"
            );
        }

        if ("beginnt mit".equals(suchart)) {
            return findeRegexPosition(
                    text,
                    "(?<![\\p{L}\\p{N}])"
                            + java.util.regex.Pattern.quote(suchbegriff)
            );
        }

        if ("endet mit".equals(suchart)) {
            return findeRegexPosition(
                    text,
                    java.util.regex.Pattern.quote(suchbegriff)
                            + "(?![\\p{L}\\p{N}])"
            );
        }

        if ("Wildcard".equals(suchart)) {
            return findeRegexPosition(
                    text,
                    sqlLikeMusterZuRegexFuerAusschnitt(suchbegriff)
            );
        }

        return text.toLowerCase().indexOf(suchbegriff.toLowerCase());
    }

    private int findeRegexPosition(String text, String regex) {

        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                regex,
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE
        );

        java.util.regex.Matcher matcher = pattern.matcher(text);

        if (matcher.find()) {
            return matcher.start();
        }

        return -1;
    }

    private String sqlLikeMusterZuRegexFuerAusschnitt(String muster) {

        StringBuilder regex = new StringBuilder();

        for (int i = 0; i < muster.length(); i++) {
            char zeichen = muster.charAt(i);

            if (zeichen == '%') {
                regex.append("[\\p{L}\\p{N}]*");
            } else if (zeichen == '_') {
                regex.append("[\\p{L}\\p{N}]");
            } else {
                regex.append(java.util.regex.Pattern.quote(String.valueOf(zeichen)));
            }
        }

        return regex.toString();
    }

    /** Ergebnis einer OCR-Uebernahme (ORD-SEC-02b, ORD-031). */
    public enum ImportErgebnis {
        /** Neue Seite angelegt. */
        NEU,
        /** Vorhandene Seite ohne OCR-Text ergaenzt. */
        ERGAENZT,
        /** Vorhandenes Original-OCR bewusst beibehalten (nur Zuordnung aktualisiert). */
        ORIGINAL_BEHALTEN
    }

    /** Kennzeichnung einer manuellen Korrektur, deren Original-OCR ersetzt wurde (ORD-SEC-02b, E7). */
    public static final String STATUS_PRUEFEN = "pruefen";

    /**
     * Uebernimmt OCR fuer eine Seite in einer eigenen Transaktion (E8: seitenweise). Vorhandenes
     * Original-OCR und manuelle Korrekturen werden nie ueberschrieben.
     */
    public ImportErgebnis insertOrUpdate(SeitenOCR ocr) {
        return uebernehme(ocr, false);
    }

    /**
     * ORD-SEC-02c.6f: TXT-Import einer Seite. Der BildIndex wird ausschliesslich innerhalb der
     * Schreibtransaktion aus dem eindeutigen Mapping-Eintrag (BandID, Dateiname) uebernommen, fuer
     * Neuanlage und Aktualisierung, ebenso die logische Seite (ORD-SEC-02c.6i); uebergebene Werte werden
     * ignoriert. Fehlt der Eintrag oder ist er mehrdeutig, wird ohne Datenaenderung abgebrochen.
     */
    public ImportErgebnis importiereTxt(SeitenOCR ocr) {
        return uebernehme(ocr, true);
    }

    /**
     * ORD-SEC-02c.6h: Zeilen des Bandes, deren Dateiname nach der einzigen Identitaetsregel
     * ({@link SeitenMappingRepository#identischeZeilen}, ORD-SEC-02c.6i: dieselbe wie im Lesepfad) mit
     * {@code dateiname} uebereinstimmt; die Pruefung erfolgt in Java, unabhaengig von der Spaltenkollation. Alle Zeilen des Bandes und alle von der
     * Datenbank als gleich behandelten Zeilen sind bis Transaktionsende gesperrt. Ein kollationsgleicher,
     * aber nicht identischer Treffer oder mehr als eine identische Zeile fuehrt zum Abbruch (Rollback).
     *
     * @param spalten erste Spalte = Datensatzschluessel, zweite = Dateiname, weitere beliebig
     * @return hoechstens eine Zeile
     */
    static List<String[]> identischeZeilen(Schreibvorgang v, String tabelle, List<String> spalten, int bandId,
                                           String dateiname) throws SQLException {
        if (dateiname == null || dateiname.isBlank()) {
            throw new Schreibvorgang.FachlicheAblehnung("Es ist kein Dateiname angegeben; es wurde nichts gespeichert.");
        }
        List<String[]> identisch = SeitenMappingRepository.identischeZeilen(
                v.leseAlleGesperrt(tabelle, spalten, "BandID = ?", bandId), dateiname);
        java.util.Set<String> identischeIds = new java.util.HashSet<>();
        for (String[] z : identisch) {
            identischeIds.add(z[0]);
        }
        for (String[] k : v.leseAlleGesperrt(tabelle, spalten.subList(0, 2), "BandID = ? AND Dateiname = ?",
                bandId, dateiname)) {
            if (!identischeIds.contains(k[0])) {
                throw new Schreibvorgang.FachlicheAblehnung("Der Eintrag '" + k[1] + "' in " + tabelle
                        + " wird von der Datenbank als gleichnamig mit '" + dateiname + "' behandelt, bezeichnet aber "
                        + "nicht dieselbe Datei (kollationsgleich, nicht identisch). Bitte manuell klaeren; "
                        + "es wurde nichts gespeichert.");
            }
        }
        if (identisch.size() > 1) {
            throw new Schreibvorgang.FachlicheAblehnung("Die Bilddatei '" + dateiname + "' ist in " + tabelle
                    + " des Bandes " + identisch.size() + "-mal eingetragen (mehrdeutige Zuordnung). Bitte bereinigen; "
                    + "es wurde nichts gespeichert.");
        }
        return identisch;
    }

    /** BildIndex und logische Seite aus genau einer identischen Mapping-Zeile (ORD-SEC-02c.6i). */
    record MappingSeite(int bildIndex, String logischeSeite) {
    }

    /**
     * ORD-SEC-02c.6f/6h/6i: BildIndex und logische Seite der Seite aus derselben Mapping-Zeile (gesperrt
     * bis Transaktionsende). Genau ein identischer Eintrag mit gesetztem BildIndex ist erforderlich, sonst
     * fachliche Ablehnung (Rollback).
     */
    static MappingSeite seiteAusMapping(Schreibvorgang v, int bandId, String dateiname) throws SQLException {
        List<String[]> treffer = identischeZeilen(v, "dbo.SeitenMapping",
                List.of("MappingID", "Dateiname", "BildIndex", "LogischeSeite"), bandId, dateiname);
        if (treffer.isEmpty()) {
            throw new Schreibvorgang.FachlicheAblehnung("Fuer die Bilddatei '" + dateiname
                    + "' gibt es im Seitenmapping des Bandes keinen Eintrag. Bitte zuerst das Mapping ergaenzen; "
                    + "es wurde nichts gespeichert.");
        }
        String wert = treffer.get(0)[2];
        int bildIndex;
        try {
            bildIndex = wert == null ? 0 : Integer.parseInt(wert.trim());
        } catch (NumberFormatException e) {
            bildIndex = 0;
        }
        if (bildIndex <= 0) {
            throw new Schreibvorgang.FachlicheAblehnung("Der Mapping-Eintrag der Bilddatei '" + dateiname
                    + "' hat keinen gueltigen BildIndex. Bitte das Mapping pruefen; es wurde nichts gespeichert.");
        }
        return new MappingSeite(bildIndex, treffer.get(0)[3]);
    }

    /**
     * ORD-SEC-02c.6h: SeitenOCRID der identischen OCR-Zeile (oder null), siehe {@link #identischeZeilen}.
     */
    static Integer identischeOcrId(Schreibvorgang v, int bandId, String dateiname) throws SQLException {
        List<String[]> z = identischeZeilen(v, "dbo.SeitenOCR", List.of("SeitenOCRID", "Dateiname"), bandId, dateiname);
        return z.isEmpty() ? null : Integer.valueOf(z.get(0)[0].trim());
    }

    private ImportErgebnis uebernehme(SeitenOCR ocr, boolean indexAusMapping) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.OCR_IMPORT);

        String sqlUpdate = """
                UPDATE dbo.SeitenOCR
                SET
                   BildIndex = ?,
                   LogischeSeite = ?,
                   OCRText = CASE
                      WHEN OCRText IS NULL OR LTRIM(RTRIM(OCRText)) = '' THEN ?
                      ELSE OCRText
                   END,
                   OCRQuelle = CASE
                      WHEN OCRQuelle IS NULL OR LTRIM(RTRIM(OCRQuelle)) = '' THEN ?
                      ELSE OCRQuelle
                   END,
                   OCRFormat = CASE
                      WHEN OCRFormat IS NULL OR LTRIM(RTRIM(OCRFormat)) = '' THEN ?
                      ELSE OCRFormat
                   END,
                   GeaendertAm = SYSUTCDATETIME()
                WHERE BandID = ?
                  AND Dateiname = ?
                """;
        // ORD-SEC-02c.6h: gleiche Aenderung, adressiert ueber die SeitenOCRID (TXT-Import)
        String sqlUpdateNachId = sqlUpdate.substring(0, sqlUpdate.indexOf("WHERE BandID = ?"))
                + "WHERE SeitenOCRID = ?\n";
        String sqlInsert = """
                INSERT INTO dbo.SeitenOCR
                (BandID, BildIndex, Dateiname, LogischeSeite, OCRText, OCRQuelle, OCRFormat)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;

        return Schreibvorgang.ausfuehren(Schreibeinstieg.OCR_IMPORT,
                "OCR Band " + ocr.getBandID() + " Datei " + ocr.getDateiname() + " (" + ocr.getOcrFormat() + ")", v -> {
            Connection conn = v.verbindung();
            v.sichereBand(ocr.getBandID());
            // ORD-SEC-02c.6i: TXT-Import uebernimmt BildIndex und logische Seite aus derselben Mapping-Zeile
            MappingSeite seite = indexAusMapping ? seiteAusMapping(v, ocr.getBandID(), ocr.getDateiname()) : null;
            int bildIndex = seite != null ? seite.bildIndex() : ocr.getBildIndex();
            String logischeSeite = seite != null ? seite.logischeSeite() : ocr.getLogischeSeite();
            // ORD-SEC-02c.6h: TXT-Import adressiert die OCR-Zeile nur ueber die identische SeitenOCRID
            Integer ocrId = indexAusMapping ? identischeOcrId(v, ocr.getBandID(), ocr.getDateiname()) : null;
            Schreibvorgang.Gelesen bestand = !indexAusMapping
                    ? v.leseGesperrt("dbo.SeitenOCR", "OCRText",
                            "BandID = ? AND Dateiname = ?", ocr.getBandID(), ocr.getDateiname())
                    : ocrId == null
                            ? new Schreibvorgang.Gelesen(false, null)
                            : v.leseGesperrt("dbo.SeitenOCR", "OCRText", "SeitenOCRID = ?", ocrId);
            boolean vorhanden = bestand.vorhanden();
            boolean textVorhanden = bestand.wert() != null && !bestand.wert().isBlank();
            if (!vorhanden) {
                try (PreparedStatement stmt = conn.prepareStatement(sqlInsert)) {
                    stmt.setInt(1, ocr.getBandID());
                    stmt.setInt(2, bildIndex);
                    stmt.setString(3, ocr.getDateiname());
                    stmt.setString(4, logischeSeite);
                    stmt.setString(5, ocr.getOcrText());
                    stmt.setString(6, ocr.getOcrQuelle());
                    stmt.setString(7, ocr.getOcrFormat());
                    Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "OCR-Seite anlegen");
                }
                v.detail("NEU, BildIndex " + bildIndex + ", Zeichen " + laenge(ocr.getOcrText()));
                return ImportErgebnis.NEU;
            }
            try (PreparedStatement stmt = conn.prepareStatement(indexAusMapping ? sqlUpdateNachId : sqlUpdate)) {
                int i = 1;
                stmt.setInt(i++, bildIndex);
                stmt.setString(i++, logischeSeite);
                stmt.setString(i++, ocr.getOcrText());
                stmt.setString(i++, ocr.getOcrQuelle());
                stmt.setString(i++, ocr.getOcrFormat());
                if (indexAusMapping) {
                    stmt.setInt(i, ocrId);
                } else {
                    stmt.setInt(i++, ocr.getBandID());
                    stmt.setString(i, ocr.getDateiname());
                }
                Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "OCR-Seite aktualisieren");
            }
            ImportErgebnis ergebnis = textVorhanden ? ImportErgebnis.ORIGINAL_BEHALTEN : ImportErgebnis.ERGAENZT;
            v.detail(ergebnis + ", BildIndex " + bildIndex + ", Zeichen " + laenge(ocr.getOcrText()));
            return ergebnis;
        });
    }

    private static int laenge(String s) {
        return s == null ? 0 : s.length();
    }

    /**
     * Ersetzt das Original-OCR einer Seite (R3). ORD-SEC-02b (E7): Eine vorhandene manuelle
     * Korrektur bleibt erhalten und wird als ueberpruefungsbeduerftig gekennzeichnet
     * ({@link #STATUS_PRUEFEN}). Vorher-Werte stehen im Schreibjournal. ORD-SEC-02c.6f/6i: BildIndex
     * und logische Seite werden ausschliesslich aus dem eindeutigen Mapping-Eintrag uebernommen; fehlt
     * er oder ist er mehrdeutig, wird ohne Datenaenderung abgebrochen.
     *
     * @return true, wenn eine vorhandene Korrektur gekennzeichnet wurde
     */
    public boolean ersetzeOriginalOcr(SeitenOCR ocr) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.OCR_ORIGINAL_ERSETZEN);

        String sql = """
            UPDATE dbo.SeitenOCR
            SET
                BildIndex = ?,
                LogischeSeite = ?,
                OCRText = ?,
                OCRQuelle = ?,
                OCRFormat = ?,
                OCRKorrekturStatus = CASE
                    WHEN OCRTextKorrigiert IS NOT NULL AND LTRIM(RTRIM(OCRTextKorrigiert)) <> '' THEN ?
                    ELSE OCRKorrekturStatus
                END,
                GeaendertAm = SYSUTCDATETIME()
            OUTPUT CASE WHEN INSERTED.OCRTextKorrigiert IS NOT NULL
                         AND LTRIM(RTRIM(INSERTED.OCRTextKorrigiert)) <> '' THEN 1 ELSE 0 END
            WHERE SeitenOCRID = ?
            """;

        return Schreibvorgang.ausfuehren(Schreibeinstieg.OCR_ORIGINAL_ERSETZEN,
                "Original-OCR ersetzen Band " + ocr.getBandID() + " Datei " + ocr.getDateiname(), v -> {
            MappingSeite seite = seiteAusMapping(v, ocr.getBandID(), ocr.getDateiname());
            // ORD-SEC-02c.6h: nur die identische OCR-Zeile, adressiert ueber ihre SeitenOCRID
            Integer ocrId = identischeOcrId(v, ocr.getBandID(), ocr.getDateiname());
            if (ocrId == null) {
                throw new Schreibvorgang.FachlicheAblehnung("Fuer die Bilddatei '" + ocr.getDateiname()
                        + "' ist kein OCR-Datensatz vorhanden, der ersetzt werden koennte; es wurde nichts gespeichert.");
            }
            v.vorher("dbo.SeitenOCR", "SeitenOCRID = ?", ocrId);
            int zeilen = 0;
            boolean korrekturGekennzeichnet = false;
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {
                stmt.setInt(1, seite.bildIndex());
                stmt.setString(2, seite.logischeSeite());
                stmt.setString(3, ocr.getOcrText());
                stmt.setString(4, ocr.getOcrQuelle());
                stmt.setString(5, ocr.getOcrFormat());
                stmt.setString(6, STATUS_PRUEFEN);
                stmt.setInt(7, ocrId);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        zeilen++;
                        korrekturGekennzeichnet |= rs.getInt(1) == 1;
                    }
                }
            }
            Schreibvorgang.erwarte(zeilen, 1, "Original-OCR ersetzen");
            v.detail("ersetzt durch " + ocr.getOcrQuelle() + ", BildIndex " + seite.bildIndex() + ", Zeichen " + laenge(ocr.getOcrText())
                    + (korrekturGekennzeichnet ? "; manuelle Korrektur erhalten und als '" + STATUS_PRUEFEN
                    + "' gekennzeichnet" : ""));
            return korrekturGekennzeichnet;
        });
    }

    /**
     * Speichert die korrigierte Fassung. ORD-SEC-02b (ORD-020): Fehler werden weitergegeben, die
     * Zeilenzahl wird geprueft, die vorherige Fassung steht im Schreibjournal.
     */
    public void updateKorrigiertenText(int seitenOCRID, String korrigierterText) {
        de.kluecki.ordinata.security.Schreibschutz.pruefe(
                de.kluecki.ordinata.security.Schreibeinstieg.OCR_KORREKTUR_SPEICHERN);

        String sql = """
            UPDATE dbo.SeitenOCR
            SET
                OCRTextKorrigiert = ?,
                OCRKorrekturStatus = ?,
                KorrigiertAm = SYSUTCDATETIME(),
                GeaendertAm = SYSUTCDATETIME()
            WHERE SeitenOCRID = ?
            """;

        Schreibvorgang.ausfuehren(Schreibeinstieg.OCR_KORREKTUR_SPEICHERN, "OCR-Korrektur SeitenOCRID " + seitenOCRID, v -> {
            v.vorher("dbo.SeitenOCR", "SeitenOCRID = ?", seitenOCRID);
            try (PreparedStatement stmt = v.verbindung().prepareStatement(sql)) {

                stmt.setString(1, korrigierterText);

                if (korrigierterText == null || korrigierterText.trim().isBlank()) {
                    stmt.setString(2, "leer");
                } else {
                    stmt.setString(2, "korrigiert");
                }

                stmt.setInt(3, seitenOCRID);

                Schreibvorgang.erwarte(stmt.executeUpdate(), 1, "OCR-Korrektur speichern (SeitenOCRID " + seitenOCRID + ")");
            }
            v.detail("neu: " + korrigierterText);
            return null;
        });
    }

}
