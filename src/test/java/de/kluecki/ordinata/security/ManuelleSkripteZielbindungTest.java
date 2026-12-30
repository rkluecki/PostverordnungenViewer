package de.kluecki.ordinata.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-SEC-02b.2d (W7): statische Pruefung der manuellen Admin-Skripte (keine Ausfuehrung, keine Datenbank).
 * Gesichert wird die Reihenfolge der Schutzpruefungen vor jeder Aenderung.
 */
class ManuelleSkripteZielbindungTest {

    private static final Path WERKZEUGE = Path.of("werkzeuge-manuell");

    private static String lies(String datei) throws Exception {
        return Files.readString(WERKZEUGE.resolve(datei), StandardCharsets.UTF_8);
    }

    @Test
    void constraintSkriptWeistFehlendeIstWerteVorJederAenderungAb() throws Exception {
        String s = lies("ORD-SEC-02b_Constraints_Vorschlag_Admin.sql");
        int noexec = s.indexOf("SET NOEXEC ON;");
        int nullPruefung = s.indexOf("IF @istServer IS NULL OR @istDatenbank IS NULL OR @istGuid IS NULL OR @istErstellt IS NULL");
        int throwNull = s.indexOf("THROW 50313");
        int vergleich = s.indexOf("THROW 50312");
        int ersteAenderung = s.indexOf("ALTER TABLE dbo.");
        assertTrue(noexec >= 0 && noexec < nullPruefung, "NOEXEC-Schutz zuerst");
        assertTrue(nullPruefung < throwNull && throwNull < vergleich && vergleich < ersteAenderung,
                "fehlende Ist-Werte und Abweichungen vor der ersten Aenderung abgewiesen");
        // ORD-SEC-02c.6f.1: unabhaengig von Spaltenausrichtung und Anzahl der Leerzeichen
        String n = s.replaceAll("\\s+", " ");
        assertTrue(n.contains("DECLARE @istGuid uniqueidentifier = (SELECT database_guid FROM sys.database_recovery_status"
                + " WHERE database_id = DB_ID());"), "GUID-Ist-Wert aus sys.database_recovery_status der aktuellen DB");
        assertTrue(n.contains("DECLARE @istErstellt datetime = (SELECT create_date FROM sys.databases"
                + " WHERE database_id = DB_ID());"), "Erstellungszeitpunkt aus sys.databases der aktuellen DB");
        assertFalse(n.contains(") <> @zielGuid"), "kein NULL-durchlaessiger Direktvergleich mehr");
    }

    @Test
    void entfernungsskriptEntferntNurGepruefteLoginsUndSperrtBeiNichtPruefbarenDatenbanken() throws Exception {
        String s = lies("ORD-SEC-02b_Testdatenbank_entfernen_Admin.ps1");
        int nichtPruefbar = s.indexOf("state <> 0 OR HAS_DBACCESS(name) IS NULL OR HAS_DBACCESS(name) <> 1");
        int abbruch = s.indexOf("Nicht pruefbare Datenbank(en)");
        int loginSchleife = s.indexOf("foreach ($l in $logins) {");
        int dropDb = s.indexOf("DROP DATABASE");
        assertTrue(nichtPruefbar > 0 && nichtPruefbar < abbruch && abbruch < loginSchleife && loginSchleife < dropDb,
                "nicht pruefbare Datenbanken sperren vor jeder Aenderung");
        assertTrue(s.contains("$geprueft[$l] = [byte[]]$sid"), "nur gepruefte Logins werden vorgemerkt");
        assertTrue(s.contains("foreach ($l in $geprueft.Keys) {"), "Entfernen nur ueber die gepruefte Menge");
        assertTrue(s.contains("WHERE name = @l AND sid = @s AND type = 'S'"), "DROP nur bei unveraendertem Name/SID");
        assertTrue(s.contains("QUOTENAME(@l)"));
        assertFalse(s.contains("DROP LOGIN [$l]"), "kein ungeprueftes Entfernen nach Namen");
        assertTrue(s.contains("ist kein eindeutig identifizierbarer SQL-Login"));
    }

    // ================================================================== ORD-SEC-02b.3b (W7)

    @Test
    void entfernungsskriptPrueftIdentitaetNachBestaetigungImSelbenBatchVorDemDrop() throws Exception {
        String s = lies("ORD-SEC-02b_Testdatenbank_entfernen_Admin.ps1");
        int bestaetigung = s.indexOf("Read-Host \"Genau 'TESTDATENBANK ENTFERNEN' eingeben\"");
        int neuPruefung = s.indexOf("WHERE d.database_id = @i AND d.name = @n");
        int throwIdentitaet = s.indexOf("THROW 50321");
        int throwSitzung = s.indexOf("THROW 50322");
        int drop = s.indexOf("N'DROP DATABASE ' + QUOTENAME(@name)");
        int ausfuehrung = s.indexOf("$geloescht = Wert $con $dropSql");
        int loginDrop = s.indexOf("N'DROP LOGIN '");
        assertTrue(bestaetigung > 0 && bestaetigung < neuPruefung && neuPruefung < throwIdentitaet
                && throwIdentitaet < throwSitzung && throwSitzung < drop && drop < ausfuehrung && ausfuehrung < loginDrop,
                "Identitaet und Sitzungen nach der Bestaetigung vor DROP DATABASE, Logins erst danach");
        assertTrue(s.contains("UPPER(CONVERT(varchar(36), r.database_guid)) = @g"));
        assertTrue(s.contains("CONVERT(varchar(23), d.create_date, 126) = @c"));
        assertTrue(s.contains("'@g' = $guid; '@c' = $erstellt"), "Sollwerte aus der Testkonfiguration");
        assertFalse(s.contains("DROP DATABASE [$db]"), "kein erneut nach Namen aufgeloester DROP");
        assertTrue(s.contains("if ($geloescht -ne 1) { throw"), "Logins nur nach bestaetigtem DROP");
    }

    private static String powershell(Path skript) throws Exception {
        Process p = new ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
                skript.toString()).redirectErrorStream(true).start();
        p.getOutputStream().close();
        String aus = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS), "PowerShell beendet");
        assertTrue(p.exitValue() == 0, aus);
        return aus;
    }

    @Test
    void entfernungsskriptSyntaxUndSidParametertyp(@org.junit.jupiter.api.io.TempDir Path tmp) throws Exception {
        // ORD-SEC-02b.4 (W7): vollstaendiger Rueckgabepfad mit den Originalfunktionen Wert/NeuerBefehl und den
        // Originalzeilen des Skripts (SID lesen, Typpruefung, Typisierung, Zuordnungsabfrage mit @s). Die
        // Verbindung ist ein Ersatzobjekt: echte SqlCommand-Objekte, deren ExecuteScalar ersetzt ist - keine
        // Verbindung, keine Datenbank.
        Path ziel = WERKZEUGE.resolve("ORD-SEC-02b_Testdatenbank_entfernen_Admin.ps1").toAbsolutePath();
        String text = Files.readString(ziel, StandardCharsets.UTF_8);
        String[] zeilen = text.split("\r?\n");
        StringBuilder original = new StringBuilder();
        for (int i = 0; i < zeilen.length; i++) {
            if (zeilen[i].contains("$sidRoh = Wert $con")) {
                original.append(zeilen[i]).append('\n').append(zeilen[i + 1]).append('\n').append(zeilen[i + 2]).append('\n');
            }
            if (zeilen[i].contains("$zugeordnet = Wert $con")) {
                original.append(zeilen[i]).append('\n');
            }
        }
        assertTrue(original.toString().contains("[byte[]]$sid = $sidRoh") && original.toString().contains("$zugeordnet"),
                "Originalzeilen gefunden: " + original);
        Path pruef = tmp.resolve("pruefung.ps1");
        Files.writeString(pruef, String.join("\n",
                "$ErrorActionPreference = 'Stop'",
                "$fehler = $null; $tok = $null",
                "$ast = [System.Management.Automation.Language.Parser]::ParseFile('" + ziel + "', [ref]$tok, [ref]$fehler)",
                "'SYNTAXFEHLER=' + $fehler.Count",
                "foreach ($f in $ast.FindAll({ param($n) $n -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -in 'NeuerBefehl','Wert' }, $true)) { Invoke-Expression $f.Extent.Text }",
                "$global:aufrufe = New-Object System.Collections.ArrayList",
                "$con = New-Object psobject",
                "Add-Member -InputObject $con -MemberType ScriptMethod -Name CreateCommand -Value {",
                "  $c = New-Object System.Data.SqlClient.SqlCommand",
                "  Add-Member -InputObject $c -MemberType ScriptMethod -Name ExecuteScalar -Force -Value {",
                "    [void]$global:aufrufe.Add($this)",
                "    if ($this.CommandText -like '*SELECT sid*') { ,([byte[]](1,5,0,0,0,0,0,5,21)) } else { 1 } }",
                "  return $c }",
                "$db = 'QuellenDB_TMP_SEC02B'; $l = 'Ordinata_TMP_Lesen'; $anzahl = 1",
                original.toString(),
                "'SIDTYP=' + $sidRoh.GetType().Name + '/' + $sidRoh.Length",
                "'ZUGEORDNET=' + $zugeordnet",
                "$p = $global:aufrufe[1].Parameters['@s']",
                "'PARAM=' + $p.SqlDbType + '/' + $p.Size + '/' + $p.Value.GetType().Name + '/' + $p.Value.Length",
                "'SKALAR=' + (Wert $con 'SELECT 1').GetType().Name",
                "function WertOhneKomma { return [byte[]](1,2,3) }",
                "'GEGENPROBE=' + (WertOhneKomma).GetType().Name"), StandardCharsets.UTF_8);
        String aus = powershell(pruef);
        assertTrue(aus.contains("SYNTAXFEHLER=0"), aus);
        assertTrue(aus.contains("SIDTYP=Byte[]/9"), "Wert liefert die SID unaufgezaehlt als byte[]: " + aus);
        assertTrue(aus.contains("ZUGEORDNET=1"), aus);
        assertTrue(aus.contains("PARAM=VarBinary/85/Byte[]/9"), "SID als varbinary(85) uebergeben: " + aus);
        assertTrue(aus.contains("SKALAR=Int32"), "Skalare bleiben unveraendert: " + aus);
        assertTrue(aus.contains("GEGENPROBE=Object[]"), "ohne Komma wuerde aufgezaehlt: " + aus);
    }

    /** ORD-040.1a (B2): Sperre atomar wie im Programm, vor dem Skript uebernommen, nach der Verbindung freigegeben. */
    @Test
    void abschnittsmigrationHaeltDieInstanzsperreDesProgramms() throws Exception {
        String s = lies("ORD-040.1_Abschnitte_Admin.ps1");
        int zielPruefung = s.indexOf("throw 'Zielidentitaet weicht ab.");
        int oeffnen = s.indexOf("[IO.FileMode]::OpenOrCreate");
        int sperren = s.indexOf("$sperre.Lock(0, 1)");
        int abbruch = s.indexOf("throw \"Instanzsperre nicht uebernommen");
        int skript = s.indexOf("$befehl.ExecuteScalar()");
        int trennen = s.indexOf("$verbindung.Dispose()");
        int freigeben = s.indexOf("$sperre.Dispose()");
        assertTrue(zielPruefung > 0 && zielPruefung < oeffnen && oeffnen < sperren && sperren < abbruch
                && abbruch < skript && skript < trennen && trennen < freigeben);
        assertFalse(s.contains("Remove-Item") || s.contains("Test-Path"), "Sperrdatei weder geloescht noch vorab abgefragt");
        String programm = Files.readString(Path.of("src/main/java/de/kluecki/ordinata/security/Schreibjournal.java"));
        assertTrue(programm.contains("wurzel.resolve(schluessel + \".sperre\")") && programm.contains("tryLock(0, 1, false)"),
                "gleiche Datei und gleicher Bytebereich wie im Programm");
    }
}
