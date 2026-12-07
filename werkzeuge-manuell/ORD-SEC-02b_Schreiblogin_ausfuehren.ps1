<#
  ORD-SEC-02b - Schreibanmeldung Ordinata_Schreiben einrichten bzw. zuruecknehmen (Entscheidung E1)
  ===============================================================================================
  NUR durch den Auftraggeber, NUR nach eigener Vollsicherung (E9). Rechteaenderung am Produktivserver.

  Aufruf (PowerShell, als Windows-Administrator mit sysadmin):
    powershell -NoProfile -ExecutionPolicy Bypass -File ".\werkzeuge-manuell\ORD-SEC-02b_Schreiblogin_ausfuehren.ps1" -Modus Einrichten
    powershell -NoProfile -ExecutionPolicy Bypass -File ".\werkzeuge-manuell\ORD-SEC-02b_Schreiblogin_ausfuehren.ps1" -Modus Ruecknahme
  Optional: -Konfiguration <Pfad zu ordinata.properties>

  Sicherheit
  - Server, GUID und Erstellungszeitpunkt aus der Konfiguration; die SQL-Skripte pruefen sie vor jeder Aenderung.
  - Passwort (nur Einrichten): verdeckte, zweifache Eingabe; Uebergabe ausschliesslich als SQL-Parameter.
    Es wird nie angezeigt, protokolliert oder in eine Datei geschrieben.
  - Eigene Sitzung (Pooling=False), getippte Bestaetigung, keine Temp-Dateien.
  Danach: Zugangsdaten-Ordinata.ps1 -Aktion Speichern -Ziel Ordinata/QuellenDB/Ordinata_Schreiben -Benutzer Ordinata_Schreiben
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][ValidateSet('Einrichten', 'Ruecknahme')] [string]$Modus,
    [string]$Konfiguration
)
$ErrorActionPreference = 'Stop'
$ordinataOrdner = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
if (-not $Konfiguration) {
    if ($env:ORDINATA_KONFIGURATION) { $Konfiguration = $env:ORDINATA_KONFIGURATION }
    else { $Konfiguration = Join-Path $ordinataOrdner 'betrieb\config\ordinata.properties' }
}
if (-not (Test-Path -LiteralPath $Konfiguration)) { throw "Konfiguration nicht gefunden: $Konfiguration" }
$werte = @{}
foreach ($zeile in [IO.File]::ReadAllLines($Konfiguration)) {
    $z = $zeile.Trim()
    if ($z -eq '' -or $z.StartsWith('#') -or $z.StartsWith('!')) { continue }
    $pos = $z.IndexOfAny([char[]]@('=', ':'))
    if ($pos -lt 1) { continue }
    $werte[$z.Substring(0, $pos).Trim()] = [regex]::Replace($z.Substring($pos + 1).Trim(), '\\(.)', '$1')
}
function Pflicht([string]$s) {
    if (-not $werte.ContainsKey($s) -or [string]::IsNullOrWhiteSpace($werte[$s])) { throw "Schluessel fehlt: $s" }
    return $werte[$s]
}
$dbHost = Pflicht 'db.host'; $dbPort = Pflicht 'db.port'; $dbName = Pflicht 'db.name'
$servername = Pflicht 'db.servername'; $guid = Pflicht 'db.guid'; $erstellt = (Pflicht 'db.erstelltAm').Replace(' ', 'T')
$encrypt = (Pflicht 'db.verschluesselung').ToLowerInvariant(); $trust = (Pflicht 'db.serverzertifikatVertrauen').ToLowerInvariant()
if ($dbName -ne 'QuellenDB') { throw "db.name ist nicht QuellenDB." }
if ($dbPort -notmatch '^\d{1,5}$') { throw "db.port ungueltig." }
if ($guid -notmatch '^[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}$') { throw "db.guid ungueltig." }
if ($erstellt -notmatch '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,3})?$') { throw "db.erstelltAm ungueltig." }
if ($servername -match "['\[\];]" -or $dbHost -match "['\[\];,=]") { throw "db.servername oder db.host unzulaessig." }
if ($encrypt -notin @('true', 'false') -or $trust -notin @('true', 'false')) { throw "Verschluesselungsangaben ungueltig." }

$skript = Join-Path $PSScriptRoot ($(if ($Modus -eq 'Einrichten') { 'ORD-SEC-02b_Schreiblogin_einrichten_Admin.sql' } else { 'ORD-SEC-02b_Schreiblogin_Ruecknahme_Admin.sql' }))
$text = [IO.File]::ReadAllText($skript, [Text.Encoding]::UTF8)
$ersatz = [ordered]@{
    "N'<SERVERNAME_AUS_KONFIGURATION>'" = "N'$servername'"
    "'<DB_GUID_AUS_KONFIGURATION>'" = "'$guid'"
    "'<ERSTELLT_AM_AUS_KONFIGURATION yyyy-mm-ddThh:mi:ss.mmm>'" = "'$erstellt'"
}
foreach ($k in $ersatz.Keys) {
    if (([regex]::Matches($text, [regex]::Escape($k))).Count -ne 1) { throw "Platzhalter $k nicht genau einmal vorhanden. Skript veraendert?" }
    $text = $text.Replace($k, $ersatz[$k])
}

$bestaetigung = if ($Modus -eq 'Einrichten') { 'SCHREIBLOGIN EINRICHTEN' } else { 'SCHREIBLOGIN ENTFERNEN' }
Write-Host "ACHTUNG: $Modus von Ordinata_Schreiben auf $servername / $dbName (Rechteaenderung)."
Write-Host "Voraussetzung: aktuelle Vollsicherung durch den Auftraggeber liegt vor."
if ((Read-Host "Zur Ausfuehrung genau '$bestaetigung' eingeben") -cne $bestaetigung) { Write-Host 'Abgebrochen, nichts ausgefuehrt.'; return }

$pwPtr = [IntPtr]::Zero
$passwort = $null
if ($Modus -eq 'Einrichten') {
    $pw1 = Read-Host 'Neues Passwort fuer Ordinata_Schreiben' -AsSecureString
    $pw2 = Read-Host 'Passwort wiederholen' -AsSecureString
    $b1 = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($pw1)
    $b2 = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($pw2)
    try {
        $gleich = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b1) -ceq [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b2)
        if (-not $gleich) { Write-Host 'Eingaben stimmen nicht ueberein. Abgebrochen.'; return }
        $passwort = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b1)
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b1); [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b2)
    }
}

$verbindung = "Data Source=$dbHost,$dbPort;Initial Catalog=$dbName;Integrated Security=SSPI;Encrypt=$encrypt;" +
              "TrustServerCertificate=$trust;Pooling=False;Connect Timeout=15;Application Name=Ordinata-Admin-SEC02b"
$con = New-Object System.Data.SqlClient.SqlConnection $verbindung
try {
    $con.Open()
    $cmd = $con.CreateCommand()
    $cmd.CommandText = $text
    $cmd.CommandTimeout = 120
    if ($Modus -eq 'Einrichten') {
        $p = $cmd.Parameters.Add('@passwort', [Data.SqlDbType]::NVarChar, 128)
        $p.Value = $passwort
    }
    $leser = $cmd.ExecuteReader()
    try {
        do {
            while ($leser.Read()) {
                $teile = @(); for ($i = 0; $i -lt $leser.FieldCount; $i++) { $teile += ($leser.GetName($i) + '=' + $leser.GetValue($i)) }
                Write-Host ($teile -join ' | ')
            }
        } while ($leser.NextResult())
    } finally { $leser.Close() }
} finally {
    $con.Close()
    $passwort = $null
    [GC]::Collect()
}
