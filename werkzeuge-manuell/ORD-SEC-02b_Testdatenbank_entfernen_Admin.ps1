<#
  ORD-SEC-02b (E5) - Temporaere Testdatenbank QuellenDB_TMP_SEC02B vollstaendig entfernen
  =======================================================================================
  Entfernt die Datenbank QuellenDB_TMP_SEC02B, die Logins Ordinata_TMP_Lesen/_Schreiben, deren Eintraege
  in der Windows-Anmeldeinformationsverwaltung und die Testkonfiguration. QuellenDB wird nicht beruehrt.
  Der Ordner <Ordinata>\betrieb\tmp-sec02b (Testprotokolle und -journale als Nachweis) bleibt erhalten.

  ORD-SEC-02b.1 (W7) - Zielbindung vor jeder Aenderung:
  - Massgeblich ist die beim Einrichten erzeugte Testkonfiguration (ordinata-tmp-sec02b.properties):
    db.name muss genau QuellenDB_TMP_SEC02B sein; database_guid und create_date am Server muessen
    db.guid und db.erstelltAm entsprechen.
  - Jeder zu entfernende Login muss in der Testdatenbank als Benutzer mit derselben SID zugeordnet sein,
    QuellenDB_TMP_SEC02B als Standarddatenbank haben, nach der Testdatenbank angelegt worden sein und
    darf in keiner anderen Datenbank als Benutzer zugeordnet sein.
  - Bestehende Sitzungen auf der Testdatenbank oder unter den Test-Logins fuehren zum Abbruch
    (kein ROLLBACK IMMEDIATE, keine abgebrochenen fremden Sitzungen).

  Aufruf:
    powershell -NoProfile -ExecutionPolicy Bypass -File ".\werkzeuge-manuell\ORD-SEC-02b_Testdatenbank_entfernen_Admin.ps1"
#>
[CmdletBinding()]
param([string]$Testkonfiguration)
$ErrorActionPreference = 'Stop'
$db = 'QuellenDB_TMP_SEC02B'
$erwarteteLogins = 'Ordinata_TMP_Lesen', 'Ordinata_TMP_Schreiben'
$ordinataOrdner = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
if (-not $Testkonfiguration) { $Testkonfiguration = Join-Path $ordinataOrdner 'betrieb\config\ordinata-tmp-sec02b.properties' }
if (-not (Test-Path -LiteralPath $Testkonfiguration)) { throw "Testkonfiguration fehlt: $Testkonfiguration (ohne sie keine Zielbindung, keine Entfernung)." }
$werte = @{}
foreach ($zeile in [IO.File]::ReadAllLines($Testkonfiguration)) {
    $z = $zeile.Trim(); if ($z -eq '' -or $z.StartsWith('#')) { continue }
    $pos = $z.IndexOfAny([char[]]@('=', ':')); if ($pos -lt 1) { continue }
    $werte[$z.Substring(0, $pos).Trim()] = [regex]::Replace($z.Substring($pos + 1).Trim(), '\\(.)', '$1')
}
if ($werte['db.name'] -cne $db) { throw "Testkonfiguration zeigt nicht auf $db (db.name=$($werte['db.name']))." }
$logins = @($werte['db.login'], $werte['db.login.schreiben'])
if (Compare-Object ($logins | Sort-Object) ($erwarteteLogins | Sort-Object)) { throw "Unerwartete Logins in der Testkonfiguration: $($logins -join ', ')" }
$guid = $werte['db.guid']; $erstellt = $werte['db.erstelltAm']
if ($guid -notmatch '^[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}$' -or [string]::IsNullOrWhiteSpace($erstellt)) {
    throw 'db.guid/db.erstelltAm in der Testkonfiguration fehlen oder sind ungueltig.'
}
$dbHost = $werte['db.host']; $dbPort = $werte['db.port']
if ($dbHost -match "['\[\];,=]" -or $dbPort -notmatch '^\d{1,5}$') { throw 'db.host/db.port ungueltig.' }

Add-Type -TypeDefinition @'
using System; using System.Runtime.InteropServices;
public static class OrdinataTmpCredLoeschen {
  [DllImport("Advapi32.dll", EntryPoint="CredDeleteW", CharSet=CharSet.Unicode, SetLastError=true)] public static extern bool CredDelete(string t, int type, int f);
}
'@

function NeuerBefehl($con, [string]$sql, [hashtable]$parameter = @{}) {
    $cmd = $con.CreateCommand(); $cmd.CommandText = $sql; $cmd.CommandTimeout = 60
    foreach ($k in $parameter.Keys) {
        $v = $parameter[$k]
        if ($v -is [psobject]) { $v = $v.psobject.BaseObject }
        if ($v -is [byte[]]) {
            # ORD-SEC-02b.3b (W7): SID ausdruecklich als varbinary(85) (Laenge von sys.server_principals.sid)
            $p = $cmd.Parameters.Add($k, [Data.SqlDbType]::VarBinary, 85); $p.Value = $v
        } else {
            [void]$cmd.Parameters.AddWithValue($k, $v)
        }
    }
    return $cmd
}
function Wert($con, [string]$sql, [hashtable]$parameter = @{}) {
    # ORD-SEC-02b.4 (W7): unaerer Komma-Operator - ein byte[] (SID) wird nicht von der Pipeline aufgezaehlt
    return ,((NeuerBefehl $con $sql $parameter).ExecuteScalar())
}

$con = New-Object System.Data.SqlClient.SqlConnection ("Data Source=$dbHost,$dbPort;Initial Catalog=master;Integrated Security=SSPI;" +
    "Encrypt=$($werte['db.verschluesselung']);TrustServerCertificate=$($werte['db.serverzertifikatVertrauen']);Pooling=False;" +
    "Connect Timeout=15;Application Name=Ordinata-Admin-TMP-SEC02b")
$con.Open()
try {
    # ---- 1. Zielidentitaet der Datenbank
    if ((Wert $con "SELECT IS_SRVROLEMEMBER(N'sysadmin')") -ne 1) { throw 'sysadmin erforderlich.' }
    $dbId = Wert $con 'SELECT database_id FROM sys.databases WHERE name = @n' @{ '@n' = $db }
    if ($null -eq $dbId) { throw "$db existiert nicht - nichts zu entfernen." }
    $guidIst = Wert $con 'SELECT UPPER(CONVERT(varchar(36), database_guid)) FROM sys.database_recovery_status WHERE database_id = @i' @{ '@i' = $dbId }
    $erstelltIst = Wert $con 'SELECT CONVERT(varchar(23), create_date, 126) FROM sys.databases WHERE database_id = @i' @{ '@i' = $dbId }
    if ($guidIst -cne $guid) { throw "Zielidentitaet abweichend: database_guid $guidIst statt $guid. Abbruch ohne Aenderung." }
    if ($erstelltIst -cne $erstellt) { throw "Zielidentitaet abweichend: create_date $erstelltIst statt $erstellt. Abbruch ohne Aenderung." }

    # ---- 2. Login-Zuordnung. ORD-SEC-02b.2d (W7): Jede andere Datenbank muss pruefbar sein (ONLINE und
    #      zugreifbar); sonst Abbruch, weil eine SID-Zuordnung dort nicht ausgeschlossen werden kann.
    $nichtPruefbar = Wert $con "SELECT STRING_AGG(name COLLATE DATABASE_DEFAULT + N' (' + state_desc COLLATE DATABASE_DEFAULT + N')', N', ') FROM sys.databases WHERE database_id <> @i AND (state <> 0 OR HAS_DBACCESS(name) IS NULL OR HAS_DBACCESS(name) <> 1)" @{ '@i' = $dbId }
    if ($nichtPruefbar -isnot [DBNull] -and $nichtPruefbar) { throw "Nicht pruefbare Datenbank(en): $nichtPruefbar. Die SID-Zuordnung der Test-Logins kann dort nicht ausgeschlossen werden. Abbruch ohne Aenderung." }
    $geprueft = @{}   # Login -> SID (nur diese werden entfernt)
    foreach ($l in $logins) {
        $anzahl = Wert $con "SELECT COUNT(*) FROM sys.server_principals WHERE name = @l" @{ '@l' = $l }
        if ($anzahl -eq 0) { Write-Host "Login $l nicht vorhanden - wird nicht entfernt."; continue }
        $sidRoh = Wert $con "SELECT sid FROM sys.server_principals WHERE name = @l AND type = 'S'" @{ '@l' = $l }
        if ($anzahl -ne 1 -or $null -eq $sidRoh -or $sidRoh -is [DBNull] -or $sidRoh -isnot [byte[]] -or $sidRoh.Length -eq 0) { throw "Login $l ist kein eindeutig identifizierbarer SQL-Login. Abbruch ohne Aenderung." }
        [byte[]]$sid = $sidRoh   # ORD-SEC-02b.3b (W7): eindeutig als Byte-Array typisiert
        $standard = Wert $con 'SELECT default_database_name FROM sys.sql_logins WHERE name = @l' @{ '@l' = $l }
        if ($standard -cne $db) { throw "Login $l hat nicht $db als Standarddatenbank ($standard). Abbruch ohne Aenderung." }
        $juenger = Wert $con 'SELECT CASE WHEN p.create_date >= d.create_date THEN 1 ELSE 0 END FROM sys.server_principals AS p CROSS JOIN sys.databases AS d WHERE p.name = @l AND d.database_id = @i' @{ '@l' = $l; '@i' = $dbId }
        if ($juenger -ne 1) { throw "Login $l ist aelter als $db - nicht von der Einrichtung angelegt. Abbruch ohne Aenderung." }
        $zugeordnet = Wert $con "SELECT COUNT(*) FROM [$db].sys.database_principals WHERE sid = @s" @{ '@s' = $sid }
        if ($zugeordnet -ne 1) { throw "Login $l ist in $db nicht als Benutzer zugeordnet. Abbruch ohne Aenderung." }
        foreach ($andere in @(Wert $con "SELECT STRING_AGG(name, N'|') FROM sys.databases WHERE database_id <> @i AND state = 0" @{ '@i' = $dbId }) -split '\|') {
            if (-not $andere) { continue }
            $q = "SELECT COUNT(*) FROM " + ('[' + $andere.Replace(']', ']]') + ']') + ".sys.database_principals WHERE sid = @s"
            if ((Wert $con $q @{ '@s' = $sid }) -ne 0) { throw "Login $l ist auch in der Datenbank $andere zugeordnet. Abbruch ohne Aenderung." }
        }
        $geprueft[$l] = [byte[]]$sid
    }

    # ---- 3. Keine laufenden Sitzungen
    $sitzungen = Wert $con 'SELECT COUNT(*) FROM sys.dm_exec_sessions WHERE session_id <> @@SPID AND (database_id = @i OR login_name IN (@a, @b))' @{ '@i' = $dbId; '@a' = $logins[0]; '@b' = $logins[1] }
    if ($sitzungen -ne 0) { throw "$sitzungen Sitzung(en) auf $db bzw. unter den Test-Logins aktiv. Bitte beenden; es wird nichts abgebrochen." }

    Write-Host "Ziel bestaetigt: $db, GUID $guidIst, erstellt $erstelltIst; Logins $($logins -join ', ') nur dort zugeordnet."
    if ((Read-Host "Genau 'TESTDATENBANK ENTFERNEN' eingeben") -cne 'TESTDATENBANK ENTFERNEN') { Write-Host 'Abgebrochen, nichts geaendert.'; return }

    # ---- 4. Entfernen (ohne SINGLE_USER/ROLLBACK IMMEDIATE; scheitert bei neu hinzugekommener Sitzung)
    # ORD-SEC-02b.3b (W7): Nach der Bestaetigung wird die konkrete Identitaet (database_id, Name, GUID,
    # create_date) im selben Batch unmittelbar vor dem DROP erneut geprueft; geloescht wird der ueber die
    # database_id ermittelte Katalog, nicht ein erneut nach Namen aufgeloester. Fehlt oder weicht die
    # Identitaet ab (Umbenennung, Austausch, Neuanlage), bricht THROW vor jeder destruktiven Aktion ab.
    $dropSql = @'
DECLARE @name sysname = (SELECT d.name FROM sys.databases AS d
    JOIN sys.database_recovery_status AS r ON r.database_id = d.database_id
    WHERE d.database_id = @i AND d.name = @n
      AND UPPER(CONVERT(varchar(36), r.database_guid)) = @g
      AND CONVERT(varchar(23), d.create_date, 126) = @c);
IF @name IS NULL
    THROW 50321, N'Zielidentitaet nach der Bestaetigung fehlend oder abweichend. Nichts entfernt.', 1;
IF EXISTS (SELECT 1 FROM sys.dm_exec_sessions WHERE session_id <> @@SPID AND (database_id = @i OR login_name IN (@a, @b)))
    THROW 50322, N'Nach der Bestaetigung sind Sitzungen hinzugekommen. Nichts entfernt.', 1;
DECLARE @sql nvarchar(400) = N'DROP DATABASE ' + QUOTENAME(@name) + N';';
EXEC (@sql);
SELECT 1;
'@
    $geloescht = Wert $con $dropSql @{ '@i' = $dbId; '@n' = $db; '@g' = $guid; '@c' = $erstellt; '@a' = $logins[0]; '@b' = $logins[1] }
    if ($geloescht -ne 1) { throw "DROP DATABASE nicht bestaetigt - Logins werden nicht entfernt." }
    # ORD-SEC-02b.2d (W7): nur gepruefte Logins, und nur wenn Name UND SID noch dem Pruefstand entsprechen
    foreach ($l in $geprueft.Keys) {
        $entfernt = Wert $con ("IF EXISTS (SELECT 1 FROM sys.server_principals WHERE name = @l AND sid = @s AND type = 'S') " +
            "BEGIN DECLARE @sql nvarchar(300) = N'DROP LOGIN ' + QUOTENAME(@l) + N';'; EXEC (@sql); SELECT 1; END ELSE SELECT 0;") @{ '@l' = $l; '@s' = $geprueft[$l] }
        if ($entfernt -ne 1) { throw "Login $l entspricht nicht mehr dem geprueften Stand (Name/SID) - nicht entfernt." }
    }
} finally { $con.Close() }
foreach ($l in $geprueft.Keys) { [void][OrdinataTmpCredLoeschen]::CredDelete("Ordinata/$db/$l", 1, 0) }
Remove-Item -LiteralPath $Testkonfiguration
Write-Host "Entfernt: $db, Logins, Anmeldeinformationen, Testkonfiguration."
