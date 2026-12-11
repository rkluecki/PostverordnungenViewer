<#
  ORD-SEC-02b (E5) - Temporaere Testdatenbank QuellenDB_TMP_SEC02B fuer echte SQL-Server-Tests einrichten
  =====================================================================================================
  Fuer den Auftraggeber (Windows-Administrator mit sysadmin). QuellenDB wird NICHT beruehrt.

  Legt an:
  - Datenbank QuellenDB_TMP_SEC02B (Recovery SIMPLE) mit Schema aus ORD-SEC-02b_Testdatenbank_Schema.sql
    (synthetische Stammdaten, keine Produktivdaten)
  - SQL-Logins Ordinata_TMP_Lesen und Ordinata_TMP_Schreiben mit zufaelligen Passwoertern,
    Rechte wie in Produktion vorgesehen (Lesen: SELECT auf 13 Tabellen; Schreiben: zusaetzlich Schreibbedarf)
  - Diagramm-Attrappen (7 Objekte, EXECUTE fuer public) mit DENY EXECUTE fuer beide Test-Logins (wie Produktion)
  - Eintraege in der Windows-Anmeldeinformationsverwaltung (Passwoerter werden nie angezeigt)
  - Testkonfiguration <Ordinata>\betrieb\config\ordinata-tmp-sec02b.properties (Modus KORREKTUR) und
    Testordner <Ordinata>\betrieb\tmp-sec02b\
  Entfernen: ORD-SEC-02b_Testdatenbank_entfernen_Admin.ps1

  Aufruf:
    powershell -NoProfile -ExecutionPolicy Bypass -File ".\werkzeuge-manuell\ORD-SEC-02b_Testdatenbank_einrichten_Admin.ps1"
  Danach (Tests):
    mvnw.cmd -B test -Dordinata.test.ausgeschlossen= -Dgroups=tempTest "-Dordinata.testkonfiguration=<Ordinata>\betrieb\config\ordinata-tmp-sec02b.properties"
#>
[CmdletBinding()]
param([string]$Konfiguration)
$ErrorActionPreference = 'Stop'
$db = 'QuellenDB_TMP_SEC02B'
$loginLesen = 'Ordinata_TMP_Lesen'
$loginSchreiben = 'Ordinata_TMP_Schreiben'
$ordinataOrdner = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
if (-not $Konfiguration) {
    if ($env:ORDINATA_KONFIGURATION) { $Konfiguration = $env:ORDINATA_KONFIGURATION }
    else { $Konfiguration = Join-Path $ordinataOrdner 'betrieb\config\ordinata.properties' }
}
$werte = @{}
foreach ($zeile in [IO.File]::ReadAllLines($Konfiguration)) {
    $z = $zeile.Trim()
    if ($z -eq '' -or $z.StartsWith('#')) { continue }
    $pos = $z.IndexOfAny([char[]]@('=', ':')); if ($pos -lt 1) { continue }
    $werte[$z.Substring(0, $pos).Trim()] = [regex]::Replace($z.Substring($pos + 1).Trim(), '\\(.)', '$1')
}
$dbHost = $werte['db.host']; $dbPort = $werte['db.port']
$encrypt = $werte['db.verschluesselung']; $trust = $werte['db.serverzertifikatVertrauen']
if ($dbHost -match "['\[\];,=]" -or $dbPort -notmatch '^\d{1,5}$') { throw 'db.host/db.port ungueltig.' }
$zielKonfig = Join-Path $ordinataOrdner 'betrieb\config\ordinata-tmp-sec02b.properties'
$testOrdner = Join-Path $ordinataOrdner 'betrieb\tmp-sec02b'
if (Test-Path -LiteralPath $zielKonfig) { throw "Testkonfiguration existiert bereits: $zielKonfig (erst entfernen)." }

Add-Type -TypeDefinition @'
using System; using System.Runtime.InteropServices;
public static class OrdinataTmpCred {
  [StructLayout(LayoutKind.Sequential, CharSet=CharSet.Unicode)]
  struct CREDENTIAL { public int Flags; public int Type; public IntPtr TargetName; public IntPtr Comment; public long LastWritten;
    public int CredentialBlobSize; public IntPtr CredentialBlob; public int Persist; public int AttributeCount; public IntPtr Attributes;
    public IntPtr TargetAlias; public IntPtr UserName; }
  [DllImport("Advapi32.dll", EntryPoint="CredWriteW", CharSet=CharSet.Unicode, SetLastError=true)] static extern bool CredWrite(ref CREDENTIAL c, int f);
  public static bool Speichere(string ziel, string benutzer, string geheim) {
    CREDENTIAL c = new CREDENTIAL(); c.Type = 1; c.Persist = 2;
    c.TargetName = Marshal.StringToCoTaskMemUni(ziel); c.UserName = Marshal.StringToCoTaskMemUni(benutzer);
    c.CredentialBlob = Marshal.StringToCoTaskMemUni(geheim); c.CredentialBlobSize = geheim.Length * 2;
    try { return CredWrite(ref c, 0); }
    finally { Marshal.ZeroFreeCoTaskMemUnicode(c.CredentialBlob); Marshal.FreeCoTaskMem(c.TargetName); Marshal.FreeCoTaskMem(c.UserName); }
  }
}
'@

function Neues-Passwort {
    $zeichen = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789-_.+'
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    $bytes = New-Object byte[] 32; $rng.GetBytes($bytes)
    $s = -join ($bytes | ForEach-Object { $zeichen[$_ % $zeichen.Length] })
    return 'Aa1.' + $s   # erfuellt die Windows-Kennwortrichtlinie sicher
}
function Verbindung([string]$katalog) {
    $c = New-Object System.Data.SqlClient.SqlConnection ("Data Source=$dbHost,$dbPort;Initial Catalog=$katalog;Integrated Security=SSPI;" +
        "Encrypt=$encrypt;TrustServerCertificate=$trust;Pooling=False;Connect Timeout=15;Application Name=Ordinata-Admin-TMP-SEC02b")
    $c.Open(); return $c
}
function Ausfuehren($con, [string]$sql, [hashtable]$parameter = @{}) {
    $cmd = $con.CreateCommand(); $cmd.CommandText = $sql; $cmd.CommandTimeout = 120
    foreach ($k in $parameter.Keys) { [void]$cmd.Parameters.AddWithValue($k, $parameter[$k]) }
    return $cmd.ExecuteScalar()
}

Write-Host "Legt die TEMPORAERE Testdatenbank $db sowie die Logins $loginLesen / $loginSchreiben an (QuellenDB unberuehrt)."
if ((Read-Host "Genau 'TESTDATENBANK ANLEGEN' eingeben") -cne 'TESTDATENBANK ANLEGEN') { Write-Host 'Abgebrochen.'; return }

$master = Verbindung 'master'
try {
    if ((Ausfuehren $master "SELECT IS_SRVROLEMEMBER(N'sysadmin')") -ne 1) { throw 'sysadmin erforderlich.' }
    if ((Ausfuehren $master "SELECT COUNT(*) FROM sys.databases WHERE name = @n" @{ '@n' = $db }) -ne 0) { throw "$db existiert bereits." }
    if ((Ausfuehren $master "SELECT COUNT(*) FROM sys.server_principals WHERE name IN (@a, @b)" @{ '@a' = $loginLesen; '@b' = $loginSchreiben }) -ne 0) {
        throw 'Test-Logins existieren bereits.'
    }
    [void](Ausfuehren $master "CREATE DATABASE [$db]; ALTER DATABASE [$db] SET RECOVERY SIMPLE;")
    $pwLesen = Neues-Passwort; $pwSchreiben = Neues-Passwort
    foreach ($paar in @(@($loginLesen, $pwLesen), @($loginSchreiben, $pwSchreiben))) {
        [void](Ausfuehren $master ("DECLARE @s nvarchar(max) = N'CREATE LOGIN ' + QUOTENAME(@l) + N' WITH PASSWORD = ' + QUOTENAME(@p, '''') " +
            "+ N', DEFAULT_DATABASE = [$db], CHECK_POLICY = ON, CHECK_EXPIRATION = OFF'; EXEC (@s);") @{ '@l' = $paar[0]; '@p' = $paar[1] })
    }
} finally { $master.Close() }

$tmp = Verbindung $db
try {
    [void](Ausfuehren $tmp ([IO.File]::ReadAllText((Join-Path $PSScriptRoot 'ORD-SEC-02b_Testdatenbank_Schema.sql'), [Text.Encoding]::UTF8)))
    $tabellen = 'Heft', 'HeftEintrag', 'HeftEintragTyp', 'HilfeHinweis', 'HilfeSchritt', 'HilfeThema', 'Inhaltseinheit',
                'Inhaltstyp', 'OcrPruefentscheidung', 'OrdinataOcrKontrolle', 'Quelle', 'SeitenMapping', 'SeitenOCR', 'OcrSeitenbewertung', 'OcrSeitenHistorie'
    $schreiben = @{ Heft = 'INSERT, UPDATE, DELETE'; HeftEintrag = 'INSERT, UPDATE'; Inhaltseinheit = 'INSERT, UPDATE, DELETE';
                    Quelle = 'INSERT, DELETE'; SeitenMapping = 'INSERT, UPDATE, DELETE'; SeitenOCR = 'INSERT, UPDATE'; OcrSeitenbewertung = 'INSERT, UPDATE'; OcrSeitenHistorie = 'INSERT';
                    OcrPruefentscheidung = 'INSERT, UPDATE'; OrdinataOcrKontrolle = 'INSERT, UPDATE, DELETE';
                    HilfeThema = 'INSERT, DELETE'; HilfeSchritt = 'INSERT, UPDATE, DELETE'; HilfeHinweis = 'INSERT, UPDATE, DELETE' }
    $sql = "CREATE USER [$loginLesen] FOR LOGIN [$loginLesen]; CREATE USER [$loginSchreiben] FOR LOGIN [$loginSchreiben];"
    foreach ($t in $tabellen) { $sql += " GRANT SELECT ON OBJECT::dbo.[$t] TO [$loginLesen], [$loginSchreiben];" }
    $sql += " DENY UPDATE, DELETE ON OBJECT::dbo.OcrSeitenHistorie TO [$loginSchreiben];"
    $sql += " DENY DELETE ON OBJECT::dbo.OcrSeitenbewertung TO [$loginSchreiben];"
    foreach ($t in $schreiben.Keys) { $sql += " GRANT $($schreiben[$t]) ON OBJECT::dbo.[$t] TO [$loginSchreiben];" }
    [void](Ausfuehren $tmp $sql)
    # ORD-SEC-02b.1: Diagrammobjekte wie in Produktion (EXECUTE fuer public) und DENY fuer beide Test-Logins,
    # damit die effektiven Rechteprofile einschliesslich der Diagramm-DENYs am Server geprueft werden.
    foreach ($d in 'sp_helpdiagrams', 'sp_helpdiagramdefinition', 'sp_creatediagram', 'sp_renamediagram', 'sp_alterdiagram', 'sp_dropdiagram') {
        [void](Ausfuehren $tmp "EXEC (N'CREATE PROCEDURE dbo.[$d] AS BEGIN SET NOCOUNT ON; SELECT 0 AS Attrappe; END');")
    }
    [void](Ausfuehren $tmp "EXEC (N'CREATE FUNCTION dbo.fn_diagramobjects() RETURNS int AS BEGIN RETURN 0; END');")
    foreach ($d in 'sp_helpdiagrams', 'sp_helpdiagramdefinition', 'sp_creatediagram', 'sp_renamediagram', 'sp_alterdiagram', 'sp_dropdiagram', 'fn_diagramobjects') {
        [void](Ausfuehren $tmp "GRANT EXECUTE ON OBJECT::dbo.[$d] TO public; DENY EXECUTE ON OBJECT::dbo.[$d] TO [$loginLesen], [$loginSchreiben];")
    }
    $servername = Ausfuehren $tmp 'SELECT @@SERVERNAME'
    $guidTmp = Ausfuehren $tmp 'SELECT UPPER(CONVERT(varchar(36), database_guid)) FROM sys.database_recovery_status WHERE database_id = DB_ID()'
    $erstellt = Ausfuehren $tmp 'SELECT CONVERT(varchar(23), create_date, 126) FROM sys.databases WHERE database_id = DB_ID()'
} finally { $tmp.Close() }

$zielLesen = "Ordinata/$db/$loginLesen"; $zielSchreiben = "Ordinata/$db/$loginSchreiben"
if (-not [OrdinataTmpCred]::Speichere($zielLesen, $loginLesen, $pwLesen)) { throw "Anmeldeinformation $zielLesen nicht gespeichert." }
if (-not [OrdinataTmpCred]::Speichere($zielSchreiben, $loginSchreiben, $pwSchreiben)) { throw "Anmeldeinformation $zielSchreiben nicht gespeichert." }
$pwLesen = $null; $pwSchreiben = $null

foreach ($u in 'bilder', 'ocr', 'export', 'protokoll') { New-Item -ItemType Directory -Force -Path (Join-Path $testOrdner $u) | Out-Null }
$p = { param($x) ($x -replace '\\', '/') }
$bis = (Get-Date).AddDays(14).ToString('yyyy-MM-dd')
$inhalt = @(
    '# ORD-SEC-02b (E5) - Testkonfiguration fuer QuellenDB_TMP_SEC02B (automatisch erzeugt, nicht produktiv verwenden)'
    'ordinata.modus=KORREKTUR'
    "db.host=$dbHost", "db.port=$dbPort", "db.verschluesselung=$encrypt", "db.serverzertifikatVertrauen=$trust"
    ('db.servername=' + ($servername -replace '\\', '\\'))
    "db.name=$db", "db.login=$loginLesen", "db.guid=$guidTmp", "db.erstelltAm=$erstellt"
    'zugangsdaten.quelle=WINDOWS_ANMELDEINFORMATIONEN', "zugangsdaten.ziel=$zielLesen"
    "db.login.schreiben=$loginSchreiben", "zugangsdaten.ziel.schreiben=$zielSchreiben"
    'freigabe.einstiege=HEFT_ANLEGEN,HEFT_AENDERN,HEFT_LOESCHEN,HEFTEINTRAG_ANLEGEN,BAND_ANLEGEN,UNTERBAND_ANLEGEN,BAND_LOESCHEN,GRUNDMAPPING,MAPPING_ERWEITERN,MAPPING_SYNCHRONISIEREN,BILDINDEX_NEUAUFBAU,MAPPING_EINTRAG_LOESCHEN,LOGISCHE_SEITE_AENDERN,OCR_IMPORT,OCR_ORIGINAL_ERSETZEN,OCR_KORREKTUR_SPEICHERN'
    "freigabe.bis=$bis"
    ('pfad.bilder=' + (& $p (Join-Path $testOrdner 'bilder'))), ('pfad.ocr=' + (& $p (Join-Path $testOrdner 'ocr')))
    ('pfad.export=' + (& $p (Join-Path $testOrdner 'export'))), ('pfad.protokoll=' + (& $p (Join-Path $testOrdner 'protokoll')))
    'netz.erlaubt=false'
)
[IO.File]::WriteAllLines($zielKonfig, $inhalt, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "Fertig: $db, Logins und Anmeldeinformationen angelegt. Testkonfiguration: $zielKonfig"
