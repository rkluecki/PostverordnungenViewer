package de.kluecki.ordinata.security;

import de.kluecki.db.InhaltTabellenEintrag;
import de.kluecki.db.model.HeftEintrag;
import de.kluecki.db.repository.HeftEintragRepository;
import de.kluecki.db.repository.InhaltseinheitRepository;
import de.kluecki.db.repository.SeitenMappingRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ORD-040.1 – Abschnittsebene gegen einen echten SQL Server: Integritätsregeln bei unmittelbaren SQL-Zugriffen,
 * Repository und konkurrierende Sitzungen. Nur gegen die temporäre Testdatenbank {@code QuellenDB_TMP_R06} mit
 * {@code werkzeuge-manuell/ORD-040.1_Testdaten.sql} und ausgeführter Migration {@code ORD-040.1_Abschnitte_Admin.sql}.
 * Aufruf: {@code mvnw.cmd -B -o test -Ptemptest -Dtest=AbschnittSqlServerTest "-Dordinata.testkonfiguration=<Pfad>"}.
 */
@Tag("tempTest")
class AbschnittSqlServerTest {
    private static final String ZIEL = "QuellenDB_TMP_R06";
    private static final String PROD_GUID = "EDD25FC7-A58A-4D81-9B3F-33049090C499";
    private static final int VERLETZT_FK_CK = 547;
    private static final int VERLETZT_UNIQUE_INDEX = 2601;

    private static SicherheitsKontext kontext;
    /** Unmittelbare SQL-Verbindung der Schreibanmeldung (Autocommit), ohne Programmlogik. */
    private static Connection direkt;
    private static int band;
    private static int eintragA;
    private static int eintragB;
    private static int typ;

    private final InhaltseinheitRepository repo = new InhaltseinheitRepository();
    /** Inhaltseinheiten der ersten Stufe: X (A, Nr. 1, S. 5–10), Y (A, Nr. 2, S. 10–20), Z (B, Nr. 1, S. 5–20). */
    private int x;
    private int y;
    private int z;

    @BeforeAll
    static void start() throws Exception {
        String datei = System.getProperty("ordinata.testkonfiguration");
        org.junit.jupiter.api.Assumptions.assumeTrue(datei != null && !datei.isBlank(), "Keine Testkonfiguration");
        Path pfad = Path.of(datei);
        SicherheitsKonfiguration k = KonfigurationLader.lade(pfad);
        assertEquals(ZIEL, k.datenbankName());
        assertNotEquals(PROD_GUID, k.datenbankGuid().toUpperCase());
        SicherheitsKontext.zuruecksetzenNurFuerTests();
        kontext = SicherheitsStart.starte(pfad, new WindowsAnmeldeinformationen(), VerbindungsFabrik.TREIBER,
                Clock.systemDefaultZone());
        assertEquals(ZIEL, kontext.identitaet().datenbank());
        assertTrue(k.datenbankGuid().equalsIgnoreCase(kontext.identitaet().datenbankGuid()));
        assertTrue(kontext.hatStabilesSeitenschema(), "Migration ORD-040.1 erforderlich");
        assertEquals(Betriebsmodus.KORREKTUR, kontext.modus(), () -> kontext.warnungen().toString());
        direkt = kontext.verbindungsFabrik().oeffneSchreibend();
        band = zahl("SELECT QuelleID FROM dbo.Quelle WHERE Jahr = 1848");
        eintragA = zahl("SELECT HeftEintragID FROM dbo.HeftEintrag WHERE Titel = N'ABS-A'");
        eintragB = zahl("SELECT HeftEintragID FROM dbo.HeftEintrag WHERE Titel = N'ABS-B'");
        typ = zahl("SELECT InhaltstypID FROM dbo.Inhaltstyp WHERE Bezeichnung = N'Abschnitt'");
    }

    @AfterAll
    static void ende() throws Exception {
        if (direkt != null) direkt.close();
        SicherheitsKontext.zuruecksetzenNurFuerTests();
    }

    @BeforeEach
    void bestand() throws Exception {
        repo.insert(eintragA, 1, "X", typ, 5, 10, null);
        repo.insert(eintragA, 2, "Y", typ, 10, 20, null);
        repo.insert(eintragB, 1, "Z", typ, 5, 20, null);
        x = id(eintragA, "X");
        y = id(eintragA, "Y");
        z = id(eintragB, "Z");
    }

    /** Erst Abschnitte, dann Inhaltseinheiten der beiden Testeinträge; der übrige Bestand bleibt unberührt. */
    @AfterEach
    void aufraeumen() throws Exception {
        if (kontext == null) return;
        String wo = " AND HeftEintragID IN (" + eintragA + ", " + eintragB + ")";
        sql("DELETE dbo.Inhaltseinheit WHERE ParentInhaltseinheitID IS NOT NULL" + wo);
        sql("DELETE dbo.Inhaltseinheit WHERE ParentInhaltseinheitID IS NULL" + wo);
        if (zahl("SELECT COUNT(*) FROM dbo.SeitenMapping WHERE BandID = " + band
                + " AND Dateiname <> CONCAT('abs-', RIGHT(CONCAT('0', BildIndex), 2), '.jpg')") > 0) {
            ordne(bilder());
        }
    }

    // ------------------------------------------------------------------ ORD-040.2: Oberfläche bis Datenbank

    /** Produktiver Weg: Fenster „Inhaltseinheiten“ → „Abschnitte bearbeiten“ → Repository → SQL Server. */
    @Test
    void erfassungsfensterSpeichertUeberDenProduktivenWeg() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        try {
            javafx.application.Platform.startup(() -> { });
        } catch (IllegalStateException bereitsAktiv) {
            // Toolkit läuft bereits
        }
        javafx.application.Platform.setImplicitExit(false);
        HeftEintrag eintrag = new HeftEintrag();
        eintrag.setHeftEintragID(eintragA);
        eintrag.setTitel("ABS-A");
        eintrag.setSeiteVon(5);
        eintrag.setSeiteBis(20);
        List<Integer> gemeldet = java.util.Collections.synchronizedList(new ArrayList<>());
        javafx.application.Platform.runLater(() -> de.kluecki.db.UI.InhaltseinheitenWindow.open(
                eintrag, null, gemeldet::add, null));
        var liste = fenster("Inhaltseinheiten");
        try {
            fx(() -> {
                tabelle(liste).getSelectionModel().select(0);
                javafx.application.Platform.runLater(taste(liste, "Abschnitte bearbeiten")::fire);   // modal
                return null;
            });
            var s = fenster("Abschnitte bearbeiten");
            fx(() -> {
                erfasse(s, "Eins", "5", "6");
                erfasse(s, "Zwei", "6", "");
                assertEquals(List.of("Eins 1", "Zwei 2"), nummern());
                var gelesen = repo.findAbschnitte(x).getLast();
                assertEquals("Abschnitt", gelesen.getTyp().getBezeichnung(), "Vorbelegung aus dbo.Inhaltstyp");
                assertNull(gelesen.getSeiteBis());
                tabelle(s).getSelectionModel().select(1);
                taste(s, "Nach oben").fire();
                assertEquals(List.of("Zwei 1", "Eins 2"), nummern());
                felder(s).get(1).setText("Zwei geändert");
                taste(s, "Speichern").fire();
                assertEquals(List.of("Zwei geändert 1", "Eins 2"), nummern());
                assertEquals("1.1", felder(s).get(0).getText());
                assertEquals(List.of(x, x, x, x), gemeldet);
                s.hide();
                return null;
            });
        } finally {
            fx(() -> {
                liste.hide();
                return null;
            });
        }
    }

    private List<String> nummern() {
        return repo.findAbschnitte(x).stream().map(a -> a.getTitel() + " " + a.getNr()).toList();
    }

    private static <T> T fx(Callable<T> arbeit) throws Exception {
        var auftrag = new java.util.concurrent.FutureTask<>(arbeit);
        javafx.application.Platform.runLater(auftrag);
        return auftrag.get(20, TimeUnit.SECONDS);
    }

    private static javafx.stage.Stage fenster(String titel) throws Exception {
        for (int i = 0; i < 100; i++) {
            var gefunden = fx(() -> javafx.stage.Window.getWindows().stream()
                    .filter(w -> w instanceof javafx.stage.Stage s && titel.equals(s.getTitle()) && s.isShowing())
                    .map(javafx.stage.Stage.class::cast).findFirst().orElse(null));
            if (gefunden != null) return gefunden;
            Thread.sleep(100);
        }
        return fail("Fenster fehlt: " + titel);
    }

    private static javafx.scene.control.TableView<?> tabelle(javafx.stage.Stage s) {
        return (javafx.scene.control.TableView<?>) s.getScene().getRoot().lookup(".table-view");
    }

    private static javafx.scene.control.Button taste(javafx.stage.Stage s, String text) {
        return s.getScene().getRoot().lookupAll(".button").stream()
                .filter(k -> k instanceof javafx.scene.control.Button b && text.equals(b.getText()))
                .map(javafx.scene.control.Button.class::cast).findFirst().orElseThrow();
    }

    /** 0 Nummer, 1 Titel, 2 Seite von, 3 Seite bis. */
    private static List<javafx.scene.control.TextField> felder(javafx.stage.Stage s) {
        return s.getScene().getRoot().lookupAll(".text-field").stream().map(javafx.scene.control.TextField.class::cast)
                .sorted(java.util.Comparator.comparingDouble(f -> f.getBoundsInParent().getMinY())).toList();
    }

    private static void erfasse(javafx.stage.Stage s, String titel, String von, String bis) {
        felder(s).get(1).setText(titel);
        felder(s).get(2).setText(von);
        felder(s).get(3).setText(bis);
        taste(s, "Speichern").fire();
    }

    // ------------------------------------------------------------------ unmittelbare SQL-Zugriffe

    @Test
    void sqlZulaessigeElternbeziehungen() throws Exception {
        int a = abschnittSql(x, eintragA, 1, 5, 6);
        abschnittSql(x, eintragA, 2, 7, null);
        abschnittSql(y, eintragA, 1, 10, 10);
        abschnittSql(z, eintragB, 1, 5, 5);
        assertEquals(2, zahl("SELECT Stufe FROM dbo.Inhaltseinheit WHERE InhaltseinheitID = " + a));
        assertEquals(1, zahl("SELECT Stufe FROM dbo.Inhaltseinheit WHERE InhaltseinheitID = " + x));
    }

    @Test
    void sqlFremderHefteintragWirdAbgewiesen() throws Exception {
        abgewiesen(VERLETZT_FK_CK, einfuegen(x, eintragB, 1, 5, 6));
        int a = abschnittSql(x, eintragA, 1, 5, 6);
        abgewiesen(VERLETZT_FK_CK, "UPDATE dbo.Inhaltseinheit SET ParentInhaltseinheitID = " + z + " WHERE InhaltseinheitID = " + a);
        abgewiesen(VERLETZT_FK_CK, "UPDATE dbo.Inhaltseinheit SET HeftEintragID = " + eintragB + " WHERE InhaltseinheitID = " + a);
        abgewiesen(VERLETZT_FK_CK, "UPDATE dbo.Inhaltseinheit SET HeftEintragID = " + eintragB
                + ", LfdNr = 9 WHERE InhaltseinheitID = " + x);
    }

    @Test
    void sqlSelbstbezugZyklusUndDritteStufeWerdenAbgewiesen() throws Exception {
        abgewiesen(VERLETZT_FK_CK, "UPDATE dbo.Inhaltseinheit SET ParentInhaltseinheitID = InhaltseinheitID WHERE InhaltseinheitID = " + x);
        abgewiesen(VERLETZT_FK_CK, "UPDATE dbo.Inhaltseinheit SET ParentInhaltseinheitID = CASE InhaltseinheitID WHEN "
                + x + " THEN " + y + " ELSE " + x + " END WHERE InhaltseinheitID IN (" + x + ", " + y + ")");
        int a = abschnittSql(x, eintragA, 1, 5, 6);
        abgewiesen(VERLETZT_FK_CK, einfuegen(a, eintragA, 1, 5, 5));
        abgewiesen(VERLETZT_FK_CK, "UPDATE dbo.Inhaltseinheit SET ParentInhaltseinheitID = " + a + " WHERE InhaltseinheitID = " + y);
        abgewiesen(VERLETZT_FK_CK, "UPDATE dbo.Inhaltseinheit SET ParentInhaltseinheitID = " + y + " WHERE InhaltseinheitID = " + x);
        var fehler = assertThrows(SQLException.class, () -> sql("UPDATE dbo.Inhaltseinheit SET Stufe = 1 WHERE InhaltseinheitID = " + a));
        assertEquals(271, fehler.getErrorCode(), fehler.getMessage());
    }

    @Test
    void sqlDoppelteNummernWerdenJeStufeAbgewiesen() throws Exception {
        abschnittSql(x, eintragA, 1, 5, 6);
        abschnittSql(y, eintragA, 1, 10, 11);   // gleiche Nummer unter anderer Inhaltseinheit ist zulässig
        abgewiesen(VERLETZT_UNIQUE_INDEX, einfuegen(x, eintragA, 1, 7, 7));
        abgewiesen(VERLETZT_UNIQUE_INDEX, "UPDATE dbo.Inhaltseinheit SET LfdNr = 2 WHERE InhaltseinheitID = " + x);
        abgewiesen(VERLETZT_UNIQUE_INDEX, einfuegen(null, eintragA, 1, 7, 7));
    }

    @Test
    void sqlPflichtangabenUndSeitengrenzenWerdenErzwungen() throws Exception {
        abgewiesen(VERLETZT_FK_CK, einfuegen(x, eintragA, 1, null, null));
        abgewiesen(VERLETZT_FK_CK, einfuegen(x, eintragA, null, 5, 6));
        abgewiesen(VERLETZT_FK_CK, einfuegen(x, eintragA, 0, 5, 6));
        abgewiesen(VERLETZT_FK_CK, einfuegen(x, eintragA, 1, 7, 6));
        abgewiesen(VERLETZT_FK_CK, einfuegen(x, eintragA, 1, 0, 6));
        abgewiesen(VERLETZT_FK_CK, einfuegen(x, null, 1, 5, 6));
    }

    @Test
    void sqlElternteilMitAbschnittenIstNichtLoeschbar() throws Exception {
        abschnittSql(x, eintragA, 1, 5, 6);
        abgewiesen(VERLETZT_FK_CK, "DELETE dbo.Inhaltseinheit WHERE InhaltseinheitID = " + x);
        assertEquals(1, repo.findAbschnitte(x).size());
    }

    /** Bekannte Grenze: Die Lage im Seitenbereich des Elternteils prüft wie bisher das Programm, nicht das Schema. */
    @Test
    void sqlBereichAusserhalbDerInhaltseinheitVerhindertNurDasProgramm() throws Exception {
        abschnittSql(x, eintragA, 1, 15, 16);
        assertTrue(meldung(() -> repo.update(x, eintragA, 1, 1, "X", typ, 5, 10, null)).contains("Ein vorhandener Abschnitt"));
    }

    // ------------------------------------------------------------------ Repository

    @Test
    void anlegenNummeriertUndTrenntDieStufen() throws Exception {
        assertEquals(1, repo.insertAbschnitt(x, eintragA, "a", typ, 5, 6, "Text"));
        assertEquals(2, repo.insertAbschnitt(x, eintragA, "b", typ, 6, null, null));
        assertEquals(1, repo.insertAbschnitt(y, eintragA, "c", typ, 10, 20, null));
        assertEquals(List.of("1 a 5-6", "2 b 6"), abschnitte(x));
        InhaltTabellenEintrag a = repo.findAbschnitte(x).getFirst();
        assertEquals(x, a.getElternId());
        assertEquals(eintragA, a.getHeftEintragId());
        assertEquals("Abschnitt", a.getTyp().getBezeichnung());
        assertEquals("Text", a.getBeschreibung());
        assertEquals(List.of("X", "Y"), repo.findByHeftEintragId(eintragA).stream().map(InhaltTabellenEintrag::getTitel).toList(),
                "erste Stufe ohne Abschnitte");
        assertEquals(2, zahl("SELECT COUNT(*) FROM dbo.Inhaltseinheit WHERE ParentInhaltseinheitID = " + x
                + " AND BandID = " + band + " AND MappingIDVon IS NOT NULL"));
    }

    @Test
    void anlegenPrueftElternteilTitelUndSeiten() throws Exception {
        assertTrue(meldung(() -> repo.insertAbschnitt(x, eintragB, "a", typ, 5, 6, null)).contains("anderen Hefteintrag"));
        assertTrue(meldung(() -> repo.insertAbschnitt(x, eintragA, " ", typ, 5, 6, null)).contains("Titel"));
        assertTrue(meldung(() -> repo.insertAbschnitt(x, eintragA, "a", typ, 4, 6, null)).contains("innerhalb der Inhaltseinheit"));
        assertTrue(meldung(() -> repo.insertAbschnitt(x, eintragA, "a", typ, 10, 11, null)).contains("innerhalb der Inhaltseinheit"));
        assertTrue(meldung(() -> repo.insertAbschnitt(x, eintragA, "a", typ, 11, null, null)).contains("innerhalb der Inhaltseinheit"));
        assertTrue(meldung(() -> repo.insertAbschnitt(x, eintragA, "a", typ, 7, 6, null)).contains("innerhalb der Inhaltseinheit"));
        repo.insertAbschnitt(x, eintragA, "a", typ, 5, 7, null);
        int a = abschnittId(x, "a");
        assertTrue(meldung(() -> repo.insertAbschnitt(a, eintragA, "dritte Stufe", typ, 5, 5, null)).contains("selbst ein Abschnitt"));
        assertTrue(meldung(() -> repo.insertAbschnitt(x, eintragA, "b", typ, 6, 9, null)).contains("überschneidet sich mit Abschnitt Nr. 1"));
        assertTrue(meldung(() -> repo.insertAbschnitt(x, eintragA, "b", typ, 6, null, null)).contains("überschneidet"));
        assertEquals(List.of("1 a 5-7"), abschnitte(x));
    }

    @Test
    void grenzseiteUndMehrereAufEinerEinzelseiteSindZulaessig() throws Exception {
        repo.insertAbschnitt(x, eintragA, "a", typ, 5, 7, null);
        repo.insertAbschnitt(x, eintragA, "b", typ, 7, null, null);
        repo.insertAbschnitt(x, eintragA, "c", typ, 7, 7, null);
        repo.insertAbschnitt(x, eintragA, "d", typ, 7, 10, null);
        assertEquals(List.of("1 a 5-7", "2 b 7", "3 c 7", "4 d 7-10"), abschnitte(x));
    }

    @Test
    void aendernSetztGeaendertAmUndBleibtImElternteil() throws Exception {
        repo.insertAbschnitt(x, eintragA, "a", typ, 5, 6, null);
        int a = abschnittId(x, "a");
        sql("UPDATE dbo.Inhaltseinheit SET GeaendertAm = '2026-01-01' WHERE InhaltseinheitID IN (" + a + ", " + x + ")");
        repo.updateAbschnitt(a, x, eintragA, 1, "a neu", typ, 6, 10, "Bem");
        repo.update(x, eintragA, 1, 1, "X", typ, 5, 10, null);
        assertEquals(List.of("1 a neu 6-10"), abschnitte(x));
        assertEquals(2, zahl("SELECT COUNT(*) FROM dbo.Inhaltseinheit WHERE InhaltseinheitID IN (" + a + ", " + x
                + ") AND GeaendertAm > DATEADD(minute, -5, SYSDATETIME())"));
        assertTrue(meldung(() -> repo.updateAbschnitt(a, y, eintragA, 1, "a", typ, 10, 10, null)).contains("anderen Inhaltseinheit"));
        assertTrue(meldung(() -> repo.updateAbschnitt(a, x, eintragA, 2, "a", typ, 6, 6, null)).contains("veraltet"));
        assertTrue(meldung(() -> repo.updateAbschnitt(a, x, eintragA, 1, "a", typ, 6, 11, null)).contains("innerhalb der Inhaltseinheit"));
        assertTrue(meldung(() -> repo.update(a, eintragA, 1, 1, "a", typ, 6, 6, null)).contains("ist ein Abschnitt"));
        assertTrue(meldung(() -> repo.delete(a, eintragA, 1)).contains("ist ein Abschnitt"));
        assertEquals(List.of("1 a neu 6-10"), abschnitte(x));
    }

    @Test
    void reihenfolgetauschAuchUeberLuecken() throws Exception {
        for (String t : List.of("a", "b", "c")) repo.insertAbschnitt(x, eintragA, t, typ, 5, null, null);
        repo.deleteAbschnitt(abschnittId(x, "b"), x, eintragA, 2);
        repo.verschiebeAbschnitt(abschnittId(x, "c"), x, eintragA, 3, true);
        assertEquals(List.of("1 c 5", "3 a 5"), abschnitte(x));
        repo.verschiebeAbschnitt(abschnittId(x, "c"), x, eintragA, 1, false);
        assertEquals(List.of("1 a 5", "3 c 5"), abschnitte(x));
        assertTrue(meldung(() -> repo.verschiebeAbschnitt(abschnittId(x, "a"), x, eintragA, 1, true)).contains("erster Stelle"));
        assertTrue(meldung(() -> repo.verschiebeAbschnitt(abschnittId(x, "c"), x, eintragA, 3, false)).contains("letzter Stelle"));
    }

    @Test
    void elternaenderungenDuerfenAbschnitteNichtUngueltigMachen() throws Exception {
        repo.insertAbschnitt(x, eintragA, "a", typ, 6, 9, null);
        assertTrue(meldung(() -> repo.update(x, eintragA, 1, 1, "X", typ, 7, 10, null)).contains("Ein vorhandener Abschnitt"));
        assertTrue(meldung(() -> repo.update(x, eintragA, 1, 1, "X", typ, 6, null, null)).contains("Ein vorhandener Abschnitt"));
        repo.update(x, eintragA, 1, 7, "X umnummeriert", typ, 6, 9, null);
        assertEquals(List.of("1 a 6-9"), abschnitte(x));
        var eintraege = new HeftEintragRepository();
        HeftEintrag e = eintraege.findByHeft(zahl("SELECT HeftID FROM dbo.Heft WHERE BandID = " + band)).stream()
                .filter(h -> h.getHeftEintragID() == eintragA).findFirst().orElseThrow();
        e.setSeiteVon(7);
        assertTrue(meldung(() -> eintraege.update(e)).contains("liegt außerhalb"));
        assertTrue(meldung(() -> repo.delete(x, eintragA, 7)).contains("noch 1 Abschnitt"));
        repo.deleteAbschnitt(abschnittId(x, "a"), x, eintragA, 1);
        repo.delete(x, eintragA, 7);
        assertEquals(1, repo.findByHeftEintragId(eintragA).size());
    }

    @Test
    void altbestandBleibtLesbarUndErsteStufeUnveraendertNutzbar() throws Exception {
        int bestand = zahl("SELECT HeftEintragID FROM dbo.HeftEintrag WHERE Titel = N'ABS-Bestand'");
        List<InhaltTabellenEintrag> liste = repo.findByHeftEintragId(bestand);
        assertEquals(List.of("–", "–", "0", "1", "3"), liste.stream().map(InhaltTabellenEintrag::getNrAnzeige).toList());
        assertTrue(meldung(() -> repo.insert(eintragA, 2, "doppelt", typ, 5, 5, null)).contains("bereits vergeben"));
    }

    // ------------------------------------------------------------------ ORD-040.1a (B1): Mapping-Umordnung

    /** Bildfolge des Bandes 1848 (abs-01 bis abs-30). */
    private static List<String> bilder() {
        return new ArrayList<>(IntStream.rangeClosed(1, 30).mapToObj("abs-%02d.jpg"::formatted).toList());
    }

    private static List<String> verschoben(int bild, int neuePosition) {
        List<String> l = bilder();
        l.add(neuePosition - 1, l.remove(bild - 1));
        return l;
    }

    private static void ordne(List<String> folge) {
        var mapping = new SeitenMappingRepository();
        mapping.synchronisiereBildIndexNachDateinamen(band, folge, mapping.vorschau(band, folge, List.of(), true, false).hash());
    }

    /** Vollständiger Inhalt aller vom Mapping mitgeführten Tabellen des Bandes. */
    private static String abbild() throws SQLException {
        StringBuilder s = new StringBuilder();
        for (String t : List.of("SeitenMapping", "Heft", "HeftEintrag", "Inhaltseinheit", "SeitenOCR", "OcrPruefentscheidung")) {
            try (var st = direkt.createStatement(); var rs = st.executeQuery("SELECT CONVERT(nvarchar(max), (SELECT * FROM dbo." + t
                    + " WHERE BandID = " + band + " ORDER BY 1 FOR JSON PATH, INCLUDE_NULL_VALUES))")) {
                assertTrue(rs.next());
                s.append(t).append(rs.getString(1)).append('\n');
            }
        }
        return s.toString();
    }

    /** Alle drei umordnenden Schreibwege weisen ab; danach ist der Bestand zeichengleich. */
    private static void alleWegeAbgewiesen(List<String> folge, String erwartet) throws Exception {
        var mapping = new SeitenMappingRepository();
        String vorher = abbild();
        List<String> mitNeuer = new ArrayList<>(folge);
        mitNeuer.add("abs-neu.jpg");
        List<String> ohneLetzte = new ArrayList<>(folge);
        assertTrue(ohneLetzte.remove("abs-29.jpg"));
        String[] meldungen = {
                meldung(() -> ordne(folge)),
                meldung(() -> mapping.synchronisiereMappingMitDateiliste(band, mitNeuer,
                        mapping.vorschau(band, mitNeuer, List.of(), true, true).hash())),
                meldung(() -> mapping.bereinigeMapping(band, List.of("abs-29.jpg"), ohneLetzte, true,
                        mapping.vorschau(band, ohneLetzte, List.of("abs-29.jpg"), true, false).hash()))};
        for (String m : meldungen) {
            assertTrue(m.contains("neue Seitenreihenfolge") && m.contains(erwartet), m);
        }
        assertEquals(vorher, abbild(), "Bestand unverändert");
        assertFalse(kontext.schreibjournal().istGesperrt());
    }

    @Test
    void umordnungDarfAbschnittNichtAusDerInhaltseinheitSchieben() throws Exception {
        repo.insertAbschnitt(y, eintragA, "a", typ, 12, 13, null);
        List<String> folge = bilder();
        List<String> block = List.of("abs-12.jpg", "abs-13.jpg");
        folge.removeAll(block);
        folge.addAll(folge.indexOf("abs-22.jpg") + 1, block);
        alleWegeAbgewiesen(folge, "innerhalb der Inhaltseinheit");
    }

    @Test
    void umordnungDarfGeschwisterNichtUeberschneiden() throws Exception {
        repo.insertAbschnitt(y, eintragA, "a", typ, 12, 13, null);
        repo.insertAbschnitt(y, eintragA, "b", typ, 14, 15, null);
        alleWegeAbgewiesen(verschoben(14, 13), "überschneidet sich mit Abschnitt Nr. 2");
    }

    @Test
    void zulaessigeUmordnungFuehrtAbschnitteMit() throws Exception {
        repo.insertAbschnitt(y, eintragA, "a", typ, 12, 13, null);
        repo.insertAbschnitt(y, eintragA, "b", typ, 13, 15, null);   // gemeinsame Grenzseite
        repo.insertAbschnitt(y, eintragA, "c", typ, 17, null, null); // mehrere auf derselben Einzelseite
        repo.insertAbschnitt(y, eintragA, "d", typ, 17, 17, null);
        ordne(verschoben(25, 11));   // Seite rückt in die Inhaltseinheit ein, alles dahinter wandert um 1
        assertEquals(List.of("1 a 13-14", "2 b 14-16", "3 c 18", "4 d 18"), abschnitte(y));
        ordne(verschoben(17, 19));   // nur die Einzelseite wandert innerhalb der Inhaltseinheit
        assertEquals(List.of("1 a 12-13", "2 b 13-15", "3 c 19", "4 d 19"), abschnitte(y));
    }

    // ------------------------------------------------------------------ Konkurrenz

    /**
     * Innerhalb einer Ordinata-Instanz lässt das Schreibjournal nur einen offenen Vorgang zu: Gleichzeitige Aufrufe
     * gelingen vollständig oder werden ohne Änderung abgewiesen; die vergebenen Nummern bleiben lückenlos.
     */
    @Test
    void gleichzeitigeAufrufeEinerInstanzBleibenLueckenlos() throws Exception {
        List<Callable<Integer>> auftraege = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String titel = "p" + i;
            auftraege.add(() -> repo.insertAbschnitt(x, eintragA, titel, typ, 5, null, null));
        }
        List<Integer> nummern = new ArrayList<>();
        for (Future<Integer> f : parallel(auftraege)) {
            try {
                nummern.add(f.get());
            } catch (ExecutionException e) {
                assertTrue(e.getCause() instanceof SicherheitsAusnahme   // vorgelagerter Schreibschutz
                        || e.getCause() instanceof SchreibFehler f1 && f1.art() == SchreibFehler.Art.JOURNAL_VOR_BEGINN,
                        () -> String.valueOf(e.getCause()));
            }
        }
        assertFalse(nummern.isEmpty());
        assertEquals(IntStream.rangeClosed(1, nummern.size()).boxed().toList(), nummern.stream().sorted().toList());
        assertEquals(nummern.size(), abschnitte(x).size());
        assertFalse(kontext.schreibjournal().istGesperrt(), "kein offener Vorgang");
    }

    /** Fremde Sitzung tauscht a und b und hält die Transaktion offen: Ordinata wartet, der eigene Tausch ist dann veraltet. */
    @Test
    void tauschWartetAufFremdenTauschUndWirdDannAbgewiesen() throws Exception {
        for (String t : List.of("a", "b", "c")) repo.insertAbschnitt(x, eintragA, t, typ, 5, null, null);
        int b = abschnittId(x, "b");
        mitFremderSitzung("UPDATE dbo.Inhaltseinheit SET LfdNr = 3 - LfdNr WHERE LfdNr < 3 AND ParentInhaltseinheitID = " + x, 2,
                () -> assertTrue(meldung(() -> repo.verschiebeAbschnitt(b, x, eintragA, 2, true)).contains("veraltet")));
        assertEquals(List.of("1 b 5", "2 a 5", "3 c 5"), abschnitte(x));
    }

    /** Zwei Sitzungen ohne Programm: Die zweite wartet und scheitert am eindeutigen Index. */
    @Test
    void sqlGleichzeitigeGleicheNummerScheitertAmIndex() throws Exception {
        mitFremderSitzung(einfuegen(x, eintragA, 1, 5, 6), 1,
                () -> abgewiesen(VERLETZT_UNIQUE_INDEX, einfuegen(x, eintragA, 1, 7, 8)));
        assertEquals(List.of("1 SQL 5-6"), abschnitte(x));
    }

    /** Fremde Sitzung legt Nr. 1 an und hält die Transaktion offen: Ordinata wartet und vergibt danach Nr. 2. */
    @Test
    void anlegenWartetAufFremdeSitzung() throws Exception {
        mitFremderSitzung(einfuegen(x, eintragA, 1, 5, 6), 1,
                () -> assertEquals(2, repo.insertAbschnitt(x, eintragA, "danach", typ, 7, 8, null)));
        assertEquals(List.of("1 SQL 5-6", "2 danach 7-8"), abschnitte(x));
    }

    /** Löschen des Elternteils wartet auf den gerade entstehenden Abschnitt und wird dann abgewiesen. */
    @Test
    void loeschenDesElternteilsWartetAufNeuenAbschnitt() throws Exception {
        mitFremderSitzung(einfuegen(x, eintragA, 1, 5, 6), 1,
                () -> assertTrue(meldung(() -> repo.delete(x, eintragA, 1)).contains("noch 1 Abschnitt")));
        assertEquals(1, abschnitte(x).size());
    }

    // ------------------------------------------------------------------ Hilfen

    private void mitFremderSitzung(String sql, int zeilen, Ausfuehrung ordinata) throws Exception {
        var ausfuehrer = Executors.newSingleThreadExecutor();
        try (Connection fremd = kontext.verbindungsFabrik().oeffneSchreibend()) {
            fremd.setAutoCommit(false);
            try (var st = fremd.createStatement()) {
                assertEquals(zeilen, st.executeUpdate(sql));
            }
            Future<?> f = ausfuehrer.submit(() -> {
                ordinata.run();
                return null;
            });
            assertThrows(TimeoutException.class, () -> f.get(1200, TimeUnit.MILLISECONDS), "Ordinata muss warten");
            fremd.commit();
            f.get(30, TimeUnit.SECONDS);
        } finally {
            ausfuehrer.shutdownNow();
        }
    }

    private static <T> List<Future<T>> parallel(List<Callable<T>> auftraege) throws InterruptedException {
        var ausfuehrer = Executors.newFixedThreadPool(auftraege.size());
        try {
            return ausfuehrer.invokeAll(auftraege, 60, TimeUnit.SECONDS);
        } finally {
            ausfuehrer.shutdownNow();
        }
    }

    private List<String> abschnitte(int eltern) {
        return repo.findAbschnitte(eltern).stream().map(e -> e.getNr() + " " + e.getTitel() + " " + e.getSeite()).toList();
    }

    private int abschnittId(int eltern, String titel) {
        return repo.findAbschnitte(eltern).stream().filter(e -> titel.equals(e.getTitel())).findFirst().orElseThrow()
                .getInhaltseinheitId();
    }

    private int id(int eintrag, String titel) {
        return repo.findByHeftEintragId(eintrag).stream().filter(e -> titel.equals(e.getTitel())).findFirst().orElseThrow()
                .getInhaltseinheitId();
    }

    private static String einfuegen(Integer eltern, Integer eintrag, Integer nr, Integer von, Integer bis) {
        return "INSERT dbo.Inhaltseinheit (ParentInhaltseinheitID, HeftEintragID, LfdNr, Ueberschrift, InhaltstypID, SeiteVon, "
                + "SeiteBis, BandID" + (eintrag == null ? ", QuelleID" : "") + ") VALUES (" + eltern + ", " + eintrag + ", " + nr
                + ", N'SQL', " + typ + ", " + von + ", " + bis + ", " + band + (eintrag == null ? ", " + band : "") + ")";
    }

    private static int abschnittSql(int eltern, int eintrag, int nr, int von, Integer bis) throws SQLException {
        assertEquals(1, sql(einfuegen(eltern, eintrag, nr, von, bis)));
        return zahl("SELECT InhaltseinheitID FROM dbo.Inhaltseinheit WHERE ParentInhaltseinheitID = " + eltern + " AND LfdNr = " + nr);
    }

    private static void abgewiesen(int fehlernummer, String sql) {
        var fehler = assertThrows(SQLException.class, () -> sql(sql), sql);
        assertEquals(fehlernummer, fehler.getErrorCode(), fehler.getMessage());
    }

    /** Unmittelbarer Schreibzugriff mit der Schreibanmeldung, ohne Programmlogik (Autocommit). */
    private static int sql(String sql) throws SQLException {
        try (var st = direkt.createStatement()) {
            return st.executeUpdate(sql);
        }
    }

    private static int zahl(String sql) throws SQLException {
        try (var st = direkt.createStatement(); var rs = st.executeQuery(sql)) {
            assertTrue(rs.next(), sql);
            return rs.getInt(1);
        }
    }

    private static String meldung(Ausfuehrung aufruf) {
        return assertThrows(SchreibFehler.class, aufruf::run).getMessage();
    }

    @FunctionalInterface
    private interface Ausfuehrung {
        void run() throws Exception;
    }
}
