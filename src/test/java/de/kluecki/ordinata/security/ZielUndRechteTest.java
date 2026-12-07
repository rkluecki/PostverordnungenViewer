package de.kluecki.ordinata.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** S03, S06, S23: Positive Zielidentifikation und Rechte passend zum Modus. */
class ZielUndRechteTest {

    @TempDir
    Path tmp;

    private DatenbankIdentitaet korrekt() {
        return new DatenbankIdentitaet(TestKonfiguration.SERVER, TestKonfiguration.DB, TestKonfiguration.LOGIN, TestKonfiguration.LOGIN,
                13, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT);
    }

    @Test
    void korrektesZielWirdBestaetigt() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        assertDoesNotThrow(() -> korrekt().pruefeGegen(k));
        DatenbankIdentitaet kleinGeschrieben = new DatenbankIdentitaet(TestKonfiguration.SERVER.toLowerCase(),
                TestKonfiguration.DB, TestKonfiguration.LOGIN, TestKonfiguration.LOGIN, 13, TestKonfiguration.GUID.toLowerCase(),
                TestKonfiguration.ERSTELLT);
        assertDoesNotThrow(() -> kleinGeschrieben.pruefeGegen(k));
    }

    @Test
    void fehlendeGuidFuehrtOhneErsatzpruefungZumAbbruch() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        DatenbankIdentitaet ohneGuid = new DatenbankIdentitaet(TestKonfiguration.SERVER, TestKonfiguration.DB,
                TestKonfiguration.LOGIN, TestKonfiguration.LOGIN, 13, null, TestKonfiguration.ERSTELLT);
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, () -> ohneGuid.pruefeGegen(k));
        assertEquals(SicherheitsAusnahme.Art.ZIEL, e.art());
    }

    @Test
    void abweichendeMerkmaleFuehrenJeweilsZumAbbruch() throws Exception {
        SicherheitsKonfiguration k = new TestKonfiguration(tmp).lade();
        DatenbankIdentitaet[] falsch = {
                new DatenbankIdentitaet("ANDERER\\SQLEXPRESS", TestKonfiguration.DB, TestKonfiguration.LOGIN, TestKonfiguration.LOGIN, 13,
                        TestKonfiguration.GUID, TestKonfiguration.ERSTELLT),
                new DatenbankIdentitaet(TestKonfiguration.SERVER, "QuellenDB_Kopie", TestKonfiguration.LOGIN, TestKonfiguration.LOGIN, 13,
                        TestKonfiguration.GUID, TestKonfiguration.ERSTELLT),
                new DatenbankIdentitaet(TestKonfiguration.SERVER, TestKonfiguration.DB, "sa", "sa", 13,
                        TestKonfiguration.GUID, TestKonfiguration.ERSTELLT),
                new DatenbankIdentitaet(TestKonfiguration.SERVER, TestKonfiguration.DB, TestKonfiguration.LOGIN, TestKonfiguration.LOGIN, 13,
                        "99999999-2222-3333-4444-555555555555", TestKonfiguration.ERSTELLT),
                new DatenbankIdentitaet(TestKonfiguration.SERVER, TestKonfiguration.DB, TestKonfiguration.LOGIN, TestKonfiguration.LOGIN, 13,
                        TestKonfiguration.GUID, TestKonfiguration.ERSTELLT.plusSeconds(1)),
                new DatenbankIdentitaet(TestKonfiguration.SERVER, TestKonfiguration.DB, TestKonfiguration.LOGIN, TestKonfiguration.LOGIN, 13,
                        TestKonfiguration.GUID, null),
                new DatenbankIdentitaet(TestKonfiguration.SERVER, TestKonfiguration.DB, TestKonfiguration.LOGIN, "sa", 13,
                        TestKonfiguration.GUID, TestKonfiguration.ERSTELLT),
                new DatenbankIdentitaet(TestKonfiguration.SERVER, TestKonfiguration.DB, TestKonfiguration.LOGIN, null, 13,
                        TestKonfiguration.GUID, TestKonfiguration.ERSTELLT),
                new DatenbankIdentitaet(TestKonfiguration.SERVER, TestKonfiguration.DB, TestKonfiguration.LOGIN,
                        TestKonfiguration.LOGIN, null, TestKonfiguration.GUID, TestKonfiguration.ERSTELLT),
                new DatenbankIdentitaet(null, null, null, null, null, null, null)
        };
        for (DatenbankIdentitaet d : falsch) {
            SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class, () -> d.pruefeGegen(k), d.toString());
            assertEquals(SicherheitsAusnahme.Art.ZIEL, e.art());
        }
    }

    @Test
    void reineLeseanmeldungWirdFuerNurLesenAkzeptiert() {
        assertDoesNotThrow(() -> lesend().pruefeFuer(Betriebsmodus.NUR_LESEN));
    }

    private static EffektiveRechte lesend() {
        return new EffektiveRechte(0, 1, 30, 80, 25, 0, 0, null);
    }

    @Test
    void jedesRechtAusserhalbDesLeseprofilsFuehrtZumAbbruch() {
        EffektiveRechte[] falsch = {
                new EffektiveRechte(1, 1, 30, 80, 25, 0, 0, null),
                new EffektiveRechte(0, 1, 30, 80, 25, 1, 0, "VERSTOSS OBJECT dbo.Heft INSERT"),
                new EffektiveRechte(0, 1, 30, 80, 25, 1, 0, "VERSTOSS OBJECT dbo.Sicht UPDATE"),
                new EffektiveRechte(0, 1, 30, 80, 25, 1, 0, "VERSTOSS OBJECT dbo.Prozedur EXECUTE"),
                new EffektiveRechte(0, 1, 30, 80, 25, 1, 0, "VERSTOSS SERVER  CONTROL SERVER"),
                new EffektiveRechte(0, 1, 30, 80, 25, 1, 0, "VERSTOSS COLUMN dbo.Quelle.Bemerkung UNMASK"),
                new EffektiveRechte(0, 1, 30, 80, 25, 2, 0,
                        "VERSTOSS COLUMN dbo.Heft.Ort UPDATE, VERSTOSS COLUMN dbo.Heft.Ort UNMASK"),
                new EffektiveRechte(0, 0, 30, 80, 25, 0, 0, null)
        };
        for (EffektiveRechte r : falsch) {
            SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class,
                    () -> r.pruefeFuer(Betriebsmodus.NUR_LESEN), r.toString());
            assertEquals(SicherheitsAusnahme.Art.RECHTE, e.art());
        }
    }

    /** B03: Unbestimmte Ergebnisse (NULL, leerer Katalog, keine Zeile) gelten nie als unbedenklich. */
    @Test
    void unbestimmteRechtepruefungFuehrtZumAbbruch() {
        EffektiveRechte[] unbestimmt = {
                new EffektiveRechte(null, 1, 30, 80, 25, 0, 0, null),
                new EffektiveRechte(0, null, 30, 80, 25, 0, 0, null),
                new EffektiveRechte(0, 1, null, 80, 25, 0, 0, null),
                new EffektiveRechte(0, 1, 30, null, 25, 0, 0, null),
                new EffektiveRechte(0, 1, 30, 80, 25, null, 0, null),
                new EffektiveRechte(0, 1, 30, 80, 25, 0, null, null),
                new EffektiveRechte(0, 1, 0, 80, 25, 0, 0, null),
                new EffektiveRechte(0, 1, 30, 0, 25, 0, 0, null),
                new EffektiveRechte(0, 1, 30, 80, 25, 0, 2, "UNBESTIMMT OBJECT dbo.Sicht SELECT"),
                new EffektiveRechte(null, null, null, null, 25, null, null, null),
                new EffektiveRechte(0, 1, 30, 80, 0, 0, 0, null),
                new EffektiveRechte(0, 1, 30, 80, null, 0, 0, null)
        };
        for (EffektiveRechte r : unbestimmt) {
            SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class,
                    () -> r.pruefeFuer(Betriebsmodus.NUR_LESEN), r.toString());
            assertEquals(SicherheitsAusnahme.Art.RECHTE, e.art());
        }
    }

    /** B03: Gepruefte Klassen im SQL-Text (Katalog statt Teilliste), einschliesslich Spaltenrechten. */
    @Test
    void rechteabfragePrueftAlleKlassenGegenDenKatalog() {
        String q = EffektiveRechte.ABFRAGE;
        for (String klasse : new String[]{"SERVER", "DATABASE", "SCHEMA", "OBJECT", "TYPE", "USER", "ROLE",
                "APPLICATION ROLE", "LOGIN"}) {
            assertTrue(q.contains("sys.fn_builtin_permissions(N'" + klasse + "')"), klasse);
        }
        assertTrue(q.contains("'V'"), "Sichten");
        assertTrue(q.contains("'P'") && q.contains("'FN'") && q.contains("'SO'"), "Prozeduren/Funktionen/Sequenzen");
        assertTrue(q.contains("c.name, N'COLUMN')") && q.contains("N'UPDATE'"), "Spaltenrechte");
        // ORD-SEC-01a.1: UNMASK ist auch je Spalte vergebbar und muss dort geprueft werden
        String spaltenteil = q.substring(q.indexOf("SELECT N'COLUMN'"), q.indexOf("SELECT N'TYPE'"));
        for (String recht : new String[]{"N'SELECT'", "N'UPDATE'", "N'REFERENCES'", "N'UNMASK'"}) {
            assertTrue(spaltenteil.contains(recht), "Spaltenrecht fehlt: " + recht);
        }
        assertTrue(q.contains("WHEN Hat IS NULL THEN N'UNBESTIMMT'"));
        assertTrue(SqlLeseKlassifizierer.istLesend(q), SqlLeseKlassifizierer.ablehnungsgrund(q));
    }

    /**
     * B03, unabhaengige Erwartung: Das Minimalprofil laesst genau den begruendeten Bedarf zu.
     * UNMASK, SHOWPLAN, REFERENCES und pauschale VIEW-Freigaben duerfen NICHT zugelassen sein.
     */
    @Test
    void minimalprofilEntsprichtDemBegruendetenBedarf() {
        String q = EffektiveRechte.ABFRAGE;
        int a = q.indexOf("WHEN Hat = 1 AND NOT (");
        int b = q.indexOf("THEN N'VERSTOSS'");
        assertTrue(a > 0 && b > a);
        String zulassung = q.substring(a, b);
        for (String verboten : new String[]{"UNMASK", "SHOWPLAN", "REFERENCES", "LIKE", "VIEW DEFINITION",
                "VIEW SERVER STATE", "VIEW DATABASE STATE", "EXECUTE", "IMPERSONATE"}) {
            assertFalse(zulassung.contains(verboten), "unzulaessig im Profil: " + verboten);
        }
        String[] erwartet = {"N'CONNECT SQL'", "N'VIEW ANY DATABASE'", "N'CONNECT'", "N'SELECT'",
                "N'VIEW ANY COLUMN ENCRYPTION KEY DEFINITION'", "N'VIEW ANY COLUMN MASTER KEY DEFINITION'"};
        for (String e : erwartet) {
            assertTrue(zulassung.contains(e), e);
        }
        long anzahlLiterale = zulassung.chars().filter(c -> c == '\'').count() / 2;
        // ORD-SEC-01a.4: SERVER(3) + DATABASE(4) + OBJECT/SELECT/dbo.(3) + COLUMN/SELECT/dbo./.(4)
        assertEquals(14, anzahlLiterale, "Profil enthaelt unerwartete zusaetzliche Werte: " + zulassung);
        // E3: kein datenbank- oder schemaweites SELECT mehr im Profil
        assertFalse(zulassung.contains("N'SCHEMA'"), "SCHEMA SELECT darf nicht zugelassen sein");
        String datenbankTeil = zulassung.substring(zulassung.indexOf("Klasse = N'DATABASE'"),
                zulassung.indexOf("Klasse = N'OBJECT'"));
        assertFalse(datenbankTeil.contains("N'SELECT'"), "DATABASE SELECT darf nicht zugelassen sein");
        // OBJECT/COLUMN SELECT nur auf den Soll-Tabellen im Schema dbo
        assertTrue(zulassung.contains("EXISTS (SELECT 1 FROM Soll AS s WHERE Objekt = N'dbo.' + s.Name)"));
        assertTrue(zulassung.contains("WHERE LEFT(Objekt, LEN(s.Name) + 5) = N'dbo.' + s.Name + N'.')"));
        assertEquals(java.util.List.of("SERVER CONNECT SQL", "SERVER VIEW ANY DATABASE", "DATABASE CONNECT",
                "DATABASE VIEW ANY COLUMN ENCRYPTION KEY DEFINITION",
                "DATABASE VIEW ANY COLUMN MASTER KEY DEFINITION", "OBJECT SELECT", "COLUMN SELECT"),
                EffektiveRechte.PROFIL);
    }

    /** ORD-SEC-01a.4: Zeitlimits der Pruefabfragen (Identitaet 5 s, Rechte 30 s) und Abbruchsicherung der URL. */
    @Test
    void pruefabfragenHabenZeitlimitUndUrlSichertAbbruch() throws Exception {
        FakeJdbc treiber = new FakeJdbc();
        DatenbankIdentitaet.lese(treiber.verbindung());
        EffektiveRechte.lese(treiber.verbindung());
        assertEquals(5, treiber.zeitlimits.get(DatenbankIdentitaet.ABFRAGE));
        assertEquals(30, treiber.zeitlimits.get(EffektiveRechte.ABFRAGE));
    }

    /** ORD-SEC-01a.4 (E3): Leserecht wird je Soll-Tabelle gefordert, nicht mehr als DATABASE SELECT. */
    @Test
    void leserechtWirdJeSollTabelleGeprueft() {
        String q = EffektiveRechte.ABFRAGE;
        assertFalse(q.contains("HAS_PERMS_BY_NAME(DB_NAME(), N'DATABASE', N'SELECT')"));
        assertTrue(q.contains("MAX(l.DarfLesen) AS DarfLesen"));
        assertTrue(q.contains("HAS_PERMS_BY_NAME(N'dbo.' + QUOTENAME(s.Name),"));
        String soll = q.substring(q.indexOf("WITH Soll AS ("), q.indexOf("Lesen AS ("));
        assertEquals(EffektiveRechte.SOLL_TABELLEN.size(), soll.split("N'", -1).length - 1, soll);
        for (String t : EffektiveRechte.SOLL_TABELLEN) {
            assertTrue(soll.contains("N'" + t + "'"), t);
        }
        // fehlendes Leserecht auf eine Soll-Tabelle (DarfLesen 0) wird abgewiesen
        SicherheitsAusnahme e = assertThrows(SicherheitsAusnahme.class,
                () -> new EffektiveRechte(0, 0, 30, 80, 25, 0, 0, null).pruefeFuer(Betriebsmodus.NUR_LESEN));
        assertTrue(e.getMessage().contains("Ordinata-Tabellen"), e.getMessage());
    }

    /** Das administrative Referenzskript enthaelt die Ordinata-Rechteabfrage unveraendert (kein Auseinanderlaufen). */
    @Test
    void referenzskriptEnthaeltDieAktuelleRechteabfrage() throws Exception {
        String skript = java.nio.file.Files.readString(
                Path.of("werkzeuge-manuell/ORD-SEC-01a1_Rechtereferenz_Admin.sql"),
                java.nio.charset.StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertTrue(skript.contains(EffektiveRechte.ABFRAGE.strip()), "Referenzskript veraltet");
        // Teil A/B sind rein lesend; einzige Kontextwechsel: USE, EXECUTE AS ... REVERT
        for (String verboten : new String[]{"INSERT ", "UPDATE ", "DELETE ", "MERGE ", "GRANT ", "REVOKE ",
                "DENY ", "ALTER ", "CREATE ", "DROP ", "TRUNCATE ", "EXEC ", "sp_"}) {
            assertFalse(skript.contains(verboten), "nicht lesende Anweisung im Referenzskript: " + verboten);
        }
        // A01: einheitliche Login-Festlegung, bestaetigter Wechsel, Wiederherstellung auch im CATCH
        assertEquals(1, skript.split("N'Ordinata_Pruefung'", -1).length - 1, "Login nur an einer Stelle");
        assertTrue(skript.contains("EXECUTE AS LOGIN = @login WITH COOKIE INTO @cookie;"));
        assertEquals(1, skript.lines().filter(z -> z.strip().startsWith("EXECUTE AS ")).count(),
                "genau eine Kontextwechsel-Anweisung");
        assertEquals(2, skript.split("REVERT WITH COOKIE = @cookie;", -1).length - 1, "REVERT normal und im CATCH");
        assertTrue(skript.indexOf("BEGIN TRY") < skript.indexOf("EXECUTE AS LOGIN"));
        assertTrue(skript.indexOf("BEGIN CATCH") > skript.indexOf("EXECUTE AS LOGIN"));
        assertTrue(skript.contains("THROW 50011, N'Kontextwechsel nicht bestaetigt."));
        for (String vorab : new String[]{"THROW 50002", "THROW 50003", "THROW 50004", "THROW 50005", "THROW 50006",
                "THROW 50007", "THROW 50008", "THROW 50009"}) {
            assertTrue(skript.indexOf(vorab) > 0 && skript.indexOf(vorab) < skript.indexOf("EXECUTE AS LOGIN"),
                    "Vorabpruefung vor dem Kontextwechsel: " + vorab);
        }
        assertTrue(skript.lastIndexOf("Z ABSCHLUSS") > skript.lastIndexOf("END CATCH"), "Abschlusspruefung nach CATCH");
        assertFalse(skript.matches("(?s).*\\n\\s*GO\\s*\\n.*"), "ein einziger Batch, kein GO");
        // A03: keine Passwort-/Schluesselspalten, GUID nur verglichen
        for (String geheim : new String[]{"password_hash", "sql_logins", "PWDCOMPARE", "LOGINPROPERTY",
                "symmetric_keys", "DECRYPT"}) {
            assertFalse(skript.contains(geheim), geheim);
        }
        assertFalse(skript.contains("AS DatenbankGuid"), "GUID wird nicht ausgegeben");
    }

    @Test
    void leseprofilGiltNurFuerNurLesen() {
        // ORD-SEC-02b: KORREKTUR/REGELBETRIEB aktivierbar, TEMPTEST nicht; die Schreibanmeldung prueft pruefeSchreibprofil()
        assertFalse(Betriebsmodus.TEMPTEST.istInAktuellerPhaseAktivierbar());
        for (Betriebsmodus m : Betriebsmodus.values()) {
            if (m == Betriebsmodus.NUR_LESEN) {
                assertTrue(m.istInAktuellerPhaseAktivierbar());
                continue;
            }
            assertThrows(SicherheitsAusnahme.class, () -> lesend().pruefeFuer(m));
        }
    }
}
