# R06: Einrichtung. Rueckbau ueber das zugehoerige Entfernen-Skript.
[CmdletBinding()]
param([string]$Konfiguration, [switch]$Freigegeben)
$ErrorActionPreference = 'Stop'
$db = 'QuellenDB_TMP_R06'
$server = 'RONALD-PC\SQLEXPRESS'
$loginLesen = 'Ordinata_TMP_R06_Lesen'
$loginSchreiben = 'Ordinata_TMP_R06_Schreiben'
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
if ($dbHost -notmatch '^[A-Za-z0-9._:-]+$' -or $dbPort -notmatch '^[0-9]{1,5}$' -or
    $encrypt -notin @('true','false') -or $trust -notin @('true','false')) { throw 'Verbindungsparameter ungueltig.' }
$nachweis = Join-Path $ordinataOrdner 'betrieb\tmp-r06\ordinata-tmp-r06-rueckbau.json'
$lauf = [guid]::NewGuid().ToString('N')
$sids = @([guid]::NewGuid().ToString('N'), [guid]::NewGuid().ToString('N'))
$zielKonfig = Join-Path $ordinataOrdner 'betrieb\tmp-r06\ordinata-tmp-r06.properties'
$testOrdner = Join-Path $ordinataOrdner "betrieb\tmp-r06\lauf-$lauf"
if (Test-Path -LiteralPath $zielKonfig) { throw "Testkonfiguration existiert bereits: $zielKonfig (erst entfernen)." }
if (Test-Path -LiteralPath $testOrdner) { throw "Testordner existiert bereits: $testOrdner (Altbestand bitte pruefen)." }
$schemaDatei = Join-Path $PSScriptRoot 'ORD-R06.2b_Testdatenbank_Schema.sql'
$rechteDatei = Join-Path $PSScriptRoot 'ORD-R06.2b_Testdatenbank_Rechte.sql'
foreach ($d in $schemaDatei, $rechteDatei) { if (-not (Test-Path -LiteralPath $d)) { throw "Datei fehlt: $d" } }

Add-Type -TypeDefinition @'
using System; using System.Runtime.InteropServices;
public static class OrdinataTmpR06Cred {
  [StructLayout(LayoutKind.Sequential, CharSet=CharSet.Unicode)]
  struct CREDENTIAL { public int Flags; public int Type; public IntPtr TargetName; public IntPtr Comment; public long LastWritten;
    public int CredentialBlobSize; public IntPtr CredentialBlob; public int Persist; public int AttributeCount; public IntPtr Attributes;
    public IntPtr TargetAlias; public IntPtr UserName; }
  [DllImport("Advapi32.dll", EntryPoint="CredWriteW", CharSet=CharSet.Unicode, SetLastError=true)] static extern bool CredWrite(ref CREDENTIAL c, int f);
  [DllImport("Advapi32.dll", EntryPoint="CredReadW", CharSet=CharSet.Unicode, SetLastError=true)] static extern bool CredRead(string t, int type, int f, out IntPtr c);
  [DllImport("Advapi32.dll")] static extern void CredFree(IntPtr c);
  public static bool Existiert(string ziel) { IntPtr p; if (CredRead(ziel, 1, 0, out p)) { CredFree(p); return true; } return false; }
  public static bool Speichere(string ziel, string benutzer, string geheim) {
    CREDENTIAL c = new CREDENTIAL(); c.Type = 1; c.Persist = 2;
    c.TargetName = Marshal.StringToCoTaskMemUni(ziel); c.UserName = Marshal.StringToCoTaskMemUni(benutzer);
    c.CredentialBlob = Marshal.StringToCoTaskMemUni(geheim); c.CredentialBlobSize = geheim.Length * 2;
    try { return CredWrite(ref c, 0); }
    finally { Marshal.ZeroFreeCoTaskMemUnicode(c.CredentialBlob); Marshal.FreeCoTaskMem(c.TargetName); Marshal.FreeCoTaskMem(c.UserName); }
  }
}
'@
$zielLesen = "Ordinata/$db/$lauf/$loginLesen"; $zielSchreiben = "Ordinata/$db/$lauf/$loginSchreiben"
foreach ($ziel in $zielLesen, $zielSchreiben) { if ([OrdinataTmpR06Cred]::Existiert($ziel)) { throw "Anmeldeinformation $ziel existiert bereits (Altbestand bitte pruefen)." } }

function Neues-Passwort {
    $zeichen = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789-_.+'
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    $bytes = New-Object byte[] 32; try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    $s = -join ($bytes | ForEach-Object { $zeichen[$_ % $zeichen.Length] })
    return 'Aa1.' + $s   # erfuellt die Windows-Kennwortrichtlinie sicher
}
function Verbindung([string]$katalog) {
    $c = New-Object System.Data.SqlClient.SqlConnection ("Data Source=$dbHost,$dbPort;Initial Catalog=$katalog;Integrated Security=SSPI;" +
        "Encrypt=$encrypt;TrustServerCertificate=$trust;Pooling=False;Connect Timeout=15;Application Name=Ordinata-Admin-TMP-R06")
    $c.Open(); return $c
}
function Ausfuehren($con, [string]$sql, [hashtable]$parameter = @{}) {
    $cmd = $con.CreateCommand(); $cmd.CommandText = $sql; $cmd.CommandTimeout = 120
    foreach ($k in $parameter.Keys) { [void]$cmd.Parameters.AddWithValue($k, $parameter[$k]) }
    try { return $cmd.ExecuteScalar() } finally { $cmd.Dispose() }
}

Write-Host "Legt die TEMPORAERE Testdatenbank $db sowie die Logins $loginLesen / $loginSchreiben an (QuellenDB unberuehrt)."
if (!$Freigegeben) { throw 'Fuer die temporaere R06-Operation ist -Freigegeben erforderlich.' }

$master = Verbindung 'master'
try {
    if ((Ausfuehren $master "SELECT IS_SRVROLEMEMBER(N'sysadmin')") -ne 1) { throw 'sysadmin erforderlich.' }
    if ((Ausfuehren $master 'SELECT @@SERVERNAME') -cne $server) { throw 'Falsche SQL-Serverinstanz.' }
    if ((Ausfuehren $master "DECLARE @r int; EXEC @r = sys.sp_getapplock @Resource = N'Ordinata_TMP_R06', @LockMode = 'Exclusive', @LockOwner = 'Session', @LockTimeout = 0; SELECT @r;") -lt 0) { throw 'R06 wird bereits bearbeitet.' }
    foreach ($pfad in $nachweis, $zielKonfig, $testOrdner) {
        if (Test-Path -LiteralPath $pfad) { throw "R06-Bestand vorhanden: $pfad" }
    }
    if ((Ausfuehren $master "SELECT COUNT(*) FROM sys.databases WHERE name = @n" @{ '@n' = $db }) -ne 0) { throw "$db existiert bereits." }
    if ((Ausfuehren $master "SELECT COUNT(*) FROM sys.server_principals WHERE name IN (@a, @b)" @{ '@a' = $loginLesen; '@b' = $loginSchreiben }) -ne 0) {
        throw 'Test-Logins existieren bereits.'
    }
    # Vorpruefung Rechtebeschraenkung: guest darf in keiner Benutzerdatenbank CONNECT haben
    $mitGuest = @()
    $dbListe = Ausfuehren $master "SELECT (SELECT name FROM sys.databases WHERE database_id > 4 AND state = 0 FOR JSON PATH);"
    foreach ($eintrag in (ConvertFrom-Json -InputObject $dbListe)) {
        $andere = '[' + $eintrag.name.Replace(']', ']]') + ']'
        $q = "SELECT COUNT(*) FROM $andere.sys.database_permissions p JOIN $andere.sys.database_principals u " +
            "ON u.principal_id = p.grantee_principal_id WHERE u.name = N'guest' AND p.type = 'CO' AND p.state IN ('G','W')"
        if ((Ausfuehren $master $q) -ne 0) { $mitGuest += $eintrag.name }
    }
    if ($mitGuest.Count -gt 0) { throw "guest hat CONNECT in: $($mitGuest -join ', '). Neue Logins waeren dort zugriffsberechtigt. Abbruch ohne Aenderung." }
    if ((Ausfuehren $master "SELECT COUNT(*) FROM sys.databases WHERE database_id > 4 AND state <> 0") -ne 0) {
        throw 'Mindestens eine Benutzerdatenbank ist nicht ONLINE - Rechtebeschraenkung nicht pruefbar. Abbruch ohne Aenderung.'
    }
    # Marker und SIDs stehen fest, bevor ein SQL-Objekt entsteht.
    $zustand = @{ lauf = $lauf; lesen = $sids[0]; schreiben = $sids[1]; server = $server
        host = $dbHost; port = $dbPort; encrypt = $encrypt; trust = $trust
        windowsSid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value } | ConvertTo-Json
    $ablage = Split-Path $nachweis -Parent
    if (Test-Path -LiteralPath $ablage) { throw "R06-Testablage existiert bereits: $ablage" }
    New-Item -ItemType Directory -Path $ablage | Out-Null
    $stage = "$nachweis.$lauf"
    $daten = [Text.Encoding]::UTF8.GetBytes($zustand)
    $datei = [IO.File]::Open($stage, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write)
    try { $datei.Write($daten, 0, $daten.Length); $datei.Flush($true) } finally { $datei.Dispose() }
    [IO.File]::Move($stage, $nachweis)
    $create = @'
DECLARE @data nvarchar(4000) = CONVERT(nvarchar(4000), SERVERPROPERTY('InstanceDefaultDataPath')),
        @log nvarchar(4000) = CONVERT(nvarchar(4000), SERVERPROPERTY('InstanceDefaultLogPath'));
IF NULLIF(@data, N'') IS NULL OR NULLIF(@log, N'') IS NULL
    THROW 50421, 'Standardpfad fuer Daten oder Log fehlt.', 1;
DECLARE @m sysname = N'R06_' + @lauf;
DECLARE @sql nvarchar(max) = N'CREATE DATABASE [QuellenDB_TMP_R06] ON PRIMARY (NAME = '
    + QUOTENAME(@m + N'_data', CHAR(39)) + N', FILENAME = N' + CHAR(39)
    + REPLACE(@data + CASE WHEN RIGHT(@data, 1) = N'\' THEN N'' ELSE N'\' END + @m + N'.mdf', CHAR(39), REPLICATE(CHAR(39), 2))
    + CHAR(39) + N') LOG ON (NAME = ' + QUOTENAME(@m + N'_log', CHAR(39)) + N', FILENAME = N' + CHAR(39)
    + REPLACE(@log + CASE WHEN RIGHT(@log, 1) = N'\' THEN N'' ELSE N'\' END + @m + N'.ldf', CHAR(39), REPLICATE(CHAR(39), 2))
    + CHAR(39) + N') COLLATE Latin1_General_CI_AS;';
EXEC (@sql);
'@
    [void](Ausfuehren $master $create @{ '@lauf' = $lauf })
    $guidTmp = Ausfuehren $master "SELECT UPPER(CONVERT(varchar(36), r.database_guid)) FROM sys.database_recovery_status r JOIN sys.master_files f ON r.database_id = f.database_id WHERE r.database_id = DB_ID(@n) AND f.file_id = 1 AND f.name = @marker" @{ '@n' = $db; '@marker' = "R06_${lauf}_data" }
    if ($guidTmp -notmatch '^[0-9A-F]{8}(-[0-9A-F]{4}){3}-[0-9A-F]{12}$' -or
        $guidTmp -eq 'EDD25FC7-A58A-4D81-9B3F-33049090C499') { throw 'Test-GUID fehlt oder ist produktiv.' }
    foreach ($option in 'RECOVERY SIMPLE', 'COMPATIBILITY_LEVEL = 160', 'READ_COMMITTED_SNAPSHOT OFF', 'ALLOW_SNAPSHOT_ISOLATION OFF') {
        [void](Ausfuehren $master ("IF NOT EXISTS (SELECT 1 FROM sys.database_recovery_status r JOIN sys.master_files f " +
            "ON r.database_id = f.database_id WHERE r.database_id = DB_ID(@n) AND r.database_guid = TRY_CONVERT(uniqueidentifier, @g) " +
            "AND f.file_id = 1 AND f.name = @marker) THROW 50422, 'Testdatenbank hat sich geaendert.', 1; " +
            "ALTER DATABASE [$db] SET $option;") @{ '@n' = $db; '@g' = $guidTmp; '@marker' = "R06_${lauf}_data" })
    }
    $erstellt = Ausfuehren $master 'SELECT CONVERT(varchar(23), create_date, 126) FROM sys.databases WHERE database_id = DB_ID(@n)' @{ '@n' = $db }
    $pwLesen = Neues-Passwort; $pwSchreiben = Neues-Passwort
    foreach ($paar in @(@($loginLesen, $pwLesen, $sids[0]), @($loginSchreiben, $pwSchreiben, $sids[1]))) {
        [void](Ausfuehren $master ("DECLARE @s nvarchar(max) = N'CREATE LOGIN ' + QUOTENAME(@l) + N' WITH PASSWORD = ' + QUOTENAME(@p, '''') " +
            "+ N', SID = 0x' + @sid + N', DEFAULT_DATABASE = [$db], CHECK_POLICY = ON, CHECK_EXPIRATION = OFF'; EXEC (@s);") @{ '@l' = $paar[0]; '@p' = $paar[1]; '@sid' = $paar[2] })
    }
    foreach ($u in 'bilder', 'ocr', 'export', 'protokoll') { New-Item -ItemType Directory -Path (Join-Path $testOrdner $u) | Out-Null }
    $p = { param($x) ($x -replace '\\', '/') }
    $bis = (Get-Date).AddDays(14).ToString('yyyy-MM-dd')
    $inhalt = @(
        "# ORD-R06.2b Lauf $lauf"
        'ordinata.modus=KORREKTUR'
        "db.host=$dbHost", "db.port=$dbPort", "db.verschluesselung=$encrypt", "db.serverzertifikatVertrauen=$trust"
        ('db.servername=' + ($server -replace '\\', '\\'))
        "db.name=$db", "db.login=$loginLesen", "db.guid=$guidTmp", "db.erstelltAm=$erstellt"
        'zugangsdaten.quelle=WINDOWS_ANMELDEINFORMATIONEN', "zugangsdaten.ziel=$zielLesen"
        "db.login.schreiben=$loginSchreiben", "zugangsdaten.ziel.schreiben=$zielSchreiben"
        '# R3-Einstiege nur fuer die Testdatenbank, befristet'
        'freigabe.einstiege=OCR_IMPORT,OCR_KORREKTUR_SPEICHERN,OCR_ORIGINAL_ERSETZEN,OCR_PRUEFUNG_ABSCHLIESSEN,OCR_BEWERTUNG_SPEICHERN,OCR_FASSUNG_WIEDERHERSTELLEN'
        "freigabe.bis=$bis"
        ('pfad.bilder=' + (& $p (Join-Path $testOrdner 'bilder'))), ('pfad.ocr=' + (& $p (Join-Path $testOrdner 'ocr')))
        ('pfad.export=' + (& $p (Join-Path $testOrdner 'export'))), ('pfad.protokoll=' + (& $p (Join-Path $testOrdner 'protokoll')))
        'netz.erlaubt=false'
    )


    $tmp = Verbindung $db
    try {
        [void](Ausfuehren $tmp "EXEC sys.sp_set_session_context @key=N'OrdinataR06Guid', @value=@g, @read_only=1;" @{ '@g' = $guidTmp })
        $einstellung = Ausfuehren $tmp ("SELECT CONCAT(compatibility_level, '|', collation_name, '|', is_read_committed_snapshot_on, '|', snapshot_isolation_state) " +
            "FROM sys.databases WHERE database_id = DB_ID()")
        if ($einstellung -cne '160|Latin1_General_CI_AS|0|0') { throw "Datenbankeinstellungen weichen von QuellenDB ab: $einstellung" }
        [void](Ausfuehren $tmp ([IO.File]::ReadAllText($schemaDatei, [Text.Encoding]::UTF8)))
        [void](Ausfuehren $tmp "CREATE USER [$loginLesen] FOR LOGIN [$loginLesen]; CREATE USER [$loginSchreiben] FOR LOGIN [$loginSchreiben];")
        [void](Ausfuehren $tmp ([IO.File]::ReadAllText($rechteDatei, [Text.Encoding]::UTF8)))
    } finally { $tmp.Close() }


    # Nachweis Rechtebeschraenkung je Test-Login (Identitaetswechsel nur fuer die Pruefabfrage, danach REVERT)
    $isolation = @'
DECLARE @dbs TABLE (name sysname);
INSERT @dbs SELECT name FROM sys.databases WHERE database_id > 4 AND name <> N'QuellenDB_TMP_R06';
IF DB_ID(N'QuellenDB') IS NULL THROW 50423, 'Produktive QuellenDB fehlt.', 1;
DECLARE @prod int, @test int, @fremd int;
EXECUTE AS LOGIN = @l;
BEGIN TRY
    SELECT @prod = HAS_DBACCESS(N'QuellenDB'), @test = HAS_DBACCESS(N'QuellenDB_TMP_R06');
    SELECT @fremd = COUNT(*) FROM @dbs WHERE ISNULL(HAS_DBACCESS(name), -1) <> 0;
END TRY
BEGIN CATCH
    REVERT;
    THROW;
END CATCH;
REVERT;
SELECT CASE WHEN @prod = 0 AND @test = 1 AND @fremd = 0
    AND NOT EXISTS (SELECT 1 FROM sys.server_role_members m JOIN sys.server_principals p ON p.principal_id = m.member_principal_id WHERE p.name = @l)
    AND NOT EXISTS (SELECT 1 FROM sys.server_permissions sp JOIN sys.server_principals p ON p.principal_id = sp.grantee_principal_id
        WHERE p.name = @l AND NOT (sp.type = 'COSQ' AND sp.state = 'G'))
    THEN 1 ELSE 0 END;
'@
    foreach ($l in $loginLesen, $loginSchreiben) {
        if ((Ausfuehren $master $isolation @{ '@l' = $l }) -ne 1) {
            throw "Login-Isolation fuer $l nicht nachgewiesen. Bitte Rueckbau ausfuehren."
        }
        Write-Host "Rechte $l : HAS_DBACCESS fuer QuellenDB = 0, nur R06 zugreifbar unter den Benutzerdatenbanken."
    }

    if (-not [OrdinataTmpR06Cred]::Speichere($zielLesen, $loginLesen, $pwLesen)) { throw "Anmeldeinformation $zielLesen nicht gespeichert." }
    if (-not [OrdinataTmpR06Cred]::Speichere($zielSchreiben, $loginSchreiben, $pwSchreiben)) { throw "Anmeldeinformation $zielSchreiben nicht gespeichert." }
    $pwLesen = $null; $pwSchreiben = $null

    $konfigStage = "$zielKonfig.$lauf"
    [IO.File]::WriteAllLines($konfigStage, $inhalt, (New-Object System.Text.UTF8Encoding($false)))
    [IO.File]::Move($konfigStage, $zielKonfig)
} finally { $master.Close() }

Write-Host "Fertig: $db (GUID $guidTmp), Testkonfiguration: $zielKonfig"
