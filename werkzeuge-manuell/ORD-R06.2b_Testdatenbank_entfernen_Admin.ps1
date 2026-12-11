# R06: Wiederholbarer Rueckbau anhand des vor CREATE gespeicherten Laufnachweises.
[CmdletBinding()]
param([switch]$Freigegeben)
$ErrorActionPreference = 'Stop'
$db = 'QuellenDB_TMP_R06'
$server = 'RONALD-PC\SQLEXPRESS'
$logins = 'Ordinata_TMP_R06_Lesen', 'Ordinata_TMP_R06_Schreiben'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
$nachweis = Join-Path $root 'betrieb\tmp-r06\ordinata-tmp-r06-rueckbau.json'
$konfig = Join-Path $root 'betrieb\tmp-r06\ordinata-tmp-r06.properties'
if (-not (Test-Path -LiteralPath $nachweis)) {
    if (Test-Path -LiteralPath $konfig) { throw 'Testkonfiguration ohne Rueckbaunachweis. Keine Entfernung.' }
    Write-Host 'Kein Rueckbaunachweis vorhanden. Keine Entfernung.'
    return
}

function PruefeNachweis($stand) {
    if ($stand.server -cne $server -or $stand.host -notmatch '^[A-Za-z0-9._:-]+$' -or
        $stand.port -notmatch '^[0-9]{1,5}$' -or $stand.encrypt -notin @('true','false') -or
        $stand.trust -notin @('true','false') -or $stand.lesen -eq $stand.schreiben) {
        throw 'Rueckbaunachweis ungueltig.'
    }
    foreach ($kennung in $stand.lauf, $stand.lesen, $stand.schreiben) {
        if ($kennung -cnotmatch '^[0-9a-f]{32}$') { throw 'Laufkennung oder SID ungueltig.' }
    }
}

function Wert($con, [string]$sql, [hashtable]$parameter = @{}) {
    $cmd = $con.CreateCommand()
    try {
        $cmd.CommandText = $sql
        $cmd.CommandTimeout = 60
        foreach ($k in $parameter.Keys) { [void]$cmd.Parameters.AddWithValue($k, $parameter[$k]) }
        return $cmd.ExecuteScalar()
    } finally { $cmd.Dispose() }
}

# Dieselben Kriterien gelten bei der Vorpruefung und beim DROP.
$dbPruefung = @'
DECLARE @id int = DB_ID(N'QuellenDB_TMP_R06');
DECLARE @m sysname = N'R06_' + @lauf;
IF @id IS NOT NULL AND (
    NOT EXISTS (SELECT 1 FROM sys.master_files WHERE database_id = @id AND file_id = 1 AND name = @m + N'_data')
    OR NOT EXISTS (SELECT 1 FROM sys.master_files WHERE database_id = @id AND type = 1 AND name = @m + N'_log')
    OR EXISTS (SELECT 1 FROM sys.database_recovery_status WHERE database_id = @id AND database_guid = 'EDD25FC7-A58A-4D81-9B3F-33049090C499')
)
    THROW 50431, 'Testdatenbank gehoert nicht zum Rueckbaunachweis.', 1;
IF EXISTS (SELECT 1 FROM sys.master_files WHERE name IN (@m + N'_data', @m + N'_log') AND (@id IS NULL OR database_id <> @id))
    THROW 50432, 'Testdateimarker befindet sich in einer anders benannten Datenbank.', 1;
IF EXISTS (SELECT 1 FROM sys.dm_exec_sessions WHERE session_id <> @@SPID
    AND (database_id = @id OR login_name IN (N'Ordinata_TMP_R06_Lesen', N'Ordinata_TMP_R06_Schreiben')
        OR original_login_name IN (N'Ordinata_TMP_R06_Lesen', N'Ordinata_TMP_R06_Schreiben')))
    THROW 50433, 'R06-Sitzung aktiv. Keine Sitzung wird abgebrochen.', 1;
'@

$loginPruefung = @'
DECLARE @s varbinary(85) = CONVERT(varbinary(85), @hex, 2);
IF EXISTS (SELECT 1 FROM sys.server_principals WHERE name = @l AND (sid <> @s OR type <> 'S' OR default_database_name <> N'QuellenDB_TMP_R06'))
    OR EXISTS (SELECT 1 FROM sys.server_principals WHERE sid = @s AND name <> @l)
    THROW 50434, 'Loginname, SID oder Standarddatenbank weicht ab.', 1;
'@

function PruefeFremdzuordnung($con, [string]$sid) {
    $json = Wert $con "SELECT (SELECT name FROM sys.databases WHERE name <> N'QuellenDB_TMP_R06' FOR JSON PATH);"
    foreach ($d in (ConvertFrom-Json -InputObject $json)) {
        $name = $d.name
        if ((Wert $con 'SELECT HAS_DBACCESS(@n);' @{ '@n' = $name }) -ne 1) {
            throw "Datenbank nicht pruefbar: $name."
        }
        $quoted = '[' + $name.Replace(']', ']]') + ']'
        $count = Wert $con "SELECT COUNT(*) FROM $quoted.sys.database_principals WHERE sid = CONVERT(varbinary(85), @hex, 2);" @{ '@hex' = $sid }
        if ($count -ne 0) { throw "Test-SID in fremder Datenbank zugeordnet: $name." }
    }
}

function EntferneSqlBestand($con, $stand) {
    $dbParam = @{ '@lauf' = $stand.lauf }
    $sidListe = @($stand.lesen, $stand.schreiben)
    [void](Wert $con ($dbPruefung + [char]10 + 'SELECT @id;') $dbParam)
    for ($i = 0; $i -lt $logins.Count; $i++) {
        $p = @{ '@l' = $logins[$i]; '@hex' = $sidListe[$i] }
        $existiert = Wert $con ($loginPruefung + [char]10 + 'SELECT COUNT(*) FROM sys.server_principals WHERE name = @l;') $p
        if ($existiert -eq 1) { PruefeFremdzuordnung $con $sidListe[$i] }
    }

    [void](Wert $con ($dbPruefung + [char]10 + "IF @id IS NOT NULL EXEC (N'DROP DATABASE [QuellenDB_TMP_R06]');") $dbParam)
    for ($i = 0; $i -lt $logins.Count; $i++) {
        $p = @{ '@l' = $logins[$i]; '@hex' = $sidListe[$i] }
        $existiert = Wert $con ($loginPruefung + [char]10 + 'SELECT COUNT(*) FROM sys.server_principals WHERE name = @l;') $p
        if ($existiert -eq 0) { continue }
        PruefeFremdzuordnung $con $sidListe[$i]
        $dropLogin = @'

IF EXISTS (SELECT 1 FROM sys.dm_exec_sessions WHERE login_name = @l OR original_login_name = @l)
    THROW 50435, 'Test-Login hat eine aktive Sitzung.', 1;
IF EXISTS (SELECT 1 FROM sys.server_principals WHERE name = @l AND sid = @s)
BEGIN
    DECLARE @sql nvarchar(300) = N'DROP LOGIN ' + QUOTENAME(@l);
    EXEC (@sql);
END;
'@
        [void](Wert $con ($loginPruefung + [char]10 + $dropLogin) $p)
    }
}

$roh = [IO.File]::ReadAllText($nachweis)
$stand = ConvertFrom-Json $roh
PruefeNachweis $stand
if ($stand.windowsSid -cne [Security.Principal.WindowsIdentity]::GetCurrent().User.Value) {
    throw 'Rueckbau unter demselben Windows-Konto wie die Einrichtung ausfuehren.'
}
if (!$Freigegeben) { throw 'Fuer die temporaere R06-Operation ist -Freigegeben erforderlich.' }

Add-Type -TypeDefinition @'
using System.Runtime.InteropServices;
public static class OrdinataTmpR06CredLoeschen {
  [DllImport("Advapi32.dll", EntryPoint="CredDeleteW", CharSet=CharSet.Unicode, SetLastError=true)]
  static extern bool CredDelete(string target, int type, int flags);
  [DllImport("Advapi32.dll", EntryPoint="CredReadW", CharSet=CharSet.Unicode, SetLastError=true)]
  static extern bool CredRead(string target, int type, int flags, out System.IntPtr credential);
  [DllImport("Advapi32.dll")] static extern void CredFree(System.IntPtr credential);
  public static int PruefeFehlen(string target) {
    System.IntPtr credential;
    if (!CredRead(target, 1, 0, out credential)) return Marshal.GetLastWin32Error();
    CredFree(credential);
    return 0;
  }
  public static int Entferne(string target) {
    return CredDelete(target, 1, 0) ? 0 : Marshal.GetLastWin32Error();
  }
}
'@
$con = New-Object System.Data.SqlClient.SqlConnection (
    "Data Source=$($stand.host),$($stand.port);Initial Catalog=master;Integrated Security=SSPI;" +
    "Encrypt=$($stand.encrypt);TrustServerCertificate=$($stand.trust);Pooling=False;Connect Timeout=15")
$con.Open()
try {
    if ((Wert $con 'SELECT @@SERVERNAME') -cne $server -or
        (Wert $con "SELECT IS_SRVROLEMEMBER(N'sysadmin')") -ne 1) { throw 'Falsche Instanz oder sysadmin fehlt.' }
    if ((Wert $con "DECLARE @r int; EXEC @r = sys.sp_getapplock @Resource = N'Ordinata_TMP_R06', @LockMode = 'Exclusive', @LockOwner = 'Session', @LockTimeout = 0; SELECT @r;") -lt 0) { throw 'R06 wird bereits bearbeitet.' }
    if (-not (Test-Path -LiteralPath $nachweis)) { Write-Host 'Rueckbau bereits abgeschlossen.'; return }
    if ([IO.File]::ReadAllText($nachweis) -cne $roh) { throw 'Rueckbaunachweis hat sich geaendert.' }
    if ((Test-Path -LiteralPath $konfig) -and (Get-Content -LiteralPath $konfig -TotalCount 1) -cne "# ORD-R06.2b Lauf $($stand.lauf)") {
        throw 'Testkonfiguration gehoert nicht zum Rueckbaunachweis.'
    }
    # Der GUID-bezogene Journaleintrag darf nur bei nachweislich eigenem Testordner entfallen.
    $bindung = $null
    $sperrdatei = $null
    if (Test-Path -LiteralPath $konfig) {
        $guidZeile = @(Select-String -LiteralPath $konfig -Pattern '^db\.guid=([0-9A-Fa-f-]{36})$')
        if ($guidZeile.Count -ne 1) { throw 'GUID der Testkonfiguration fehlt.' }
        $guid = [guid]$guidZeile[0].Matches[0].Groups[1].Value
        $sqlGuid = Wert $con "SELECT database_guid FROM sys.database_recovery_status WHERE database_id = DB_ID(N'QuellenDB_TMP_R06');"
        if ($null -ne $sqlGuid -and $sqlGuid -ne $guid) { throw 'Test-GUID stimmt mit der Instanz nicht ueberein.' }
        $sperrordner = Join-Path $env:ProgramData 'Ordinata\Schreibsperre'
        $bindung = Join-Path $sperrordner ("$guid.journalordner".ToLowerInvariant())
        $sperrdatei = Join-Path $sperrordner ("$guid.sperre".ToLowerInvariant())
        $erwartetesJournal = Join-Path $root "betrieb\tmp-r06\lauf-$($stand.lauf)\protokoll"
        if (Test-Path -LiteralPath $bindung) {
            if ([IO.File]::ReadAllText($bindung).Trim() -ine $erwartetesJournal) {
                throw 'GUID-Bindung verweist nicht auf das Journal dieses Testlaufs.'
            }
        } elseif (Test-Path -LiteralPath $sperrdatei) {
            throw 'Sperrdatei ohne nachweisliche Journalbindung. Keine Entfernung.'
        }
    }
    EntferneSqlBestand $con $stand
    $rest = Wert $con "SELECT IIF(DB_ID(N'QuellenDB_TMP_R06') IS NULL AND NOT EXISTS
        (SELECT 1 FROM sys.server_principals WHERE name IN (N'Ordinata_TMP_R06_Lesen', N'Ordinata_TMP_R06_Schreiben')), 0, 1);"
    if ($rest -ne 0) { throw 'SQL-Objekte nach Rueckbau noch vorhanden.' }
    foreach ($l in $logins) {
        $ziel = "Ordinata/$db/$($stand.lauf)/$l"
        $fehler = [OrdinataTmpR06CredLoeschen]::Entferne($ziel)
        if ($fehler -notin 0,1168 -or [OrdinataTmpR06CredLoeschen]::PruefeFehlen($ziel) -ne 1168) {
            throw "Anmeldeinformation nicht nachweislich entfernt: $l (Win32 $fehler)."
        }
    }
    foreach ($pfad in $sperrdatei, $bindung) {
        if ($pfad -and (Test-Path -LiteralPath $pfad)) { Remove-Item -LiteralPath $pfad }
    }
    foreach ($pfad in $konfig, "$konfig.$($stand.lauf)") {
        if (Test-Path -LiteralPath $pfad) { Remove-Item -LiteralPath $pfad }
    }
    Remove-Item -LiteralPath $nachweis
    Write-Host 'R06 zurueckgebaut. Lesende Kontrolle: Datenbank und beide Logins fehlen. Testprotokolle bleiben erhalten.'
} finally { $con.Close() }
