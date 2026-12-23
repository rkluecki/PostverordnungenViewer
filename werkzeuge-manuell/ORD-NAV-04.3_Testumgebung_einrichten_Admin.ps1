<#
  ORD-NAV-04.3 - Temporaere Schreibtestumgebung fuer die Abnahme des Navigationskonzepts (Ordinata 1.0.1)
  =======================================================================================================
  NUR NACH AUSDRUECKLICHER FREIGABE durch Ronald, ausgefuehrt von Ronald als Windows-Administrator (sysadmin).
  QuellenDB wird nicht beruehrt. Produktive Logins, Rechte und Konfiguration werden nicht veraendert.

  Wiederverwendung (unveraendert): ORD-R06.2b_Testdatenbank_einrichten_Admin.ps1 mit Schema- und Rechteskript
  (zweimal erprobt: ORD-R06.2b, ORD-R06.5b). Es legt an:
    - Datenbank QuellenDB_TMP_R06 (eigene GUID, Recovery SIMPLE) auf RONALD-PC\SQLEXPRESS
    - SQL-Logins Ordinata_TMP_R06_Lesen / Ordinata_TMP_R06_Schreiben (Zufallspasswoerter, nur Testdatenbank;
      HAS_DBACCESS(QuellenDB) = 0 wird vom Skript nachgewiesen, sonst Abbruch)
    - zwei Eintraege in der Windows-Anmeldeinformationsverwaltung (Passwoerter werden nie angezeigt)
    - betrieb\tmp-r06\ordinata-tmp-r06.properties (Modus KORREKTUR, freigabe.bis = heute + 14 Tage) und Testordner
  Dieses Skript ergaenzt danach ausschliesslich:
    1. freigabe.einstiege in der Testkonfiguration: Heft/Hefteintrag/Inhalt anlegen und aendern
       (-MitHeftLoeschen zusaetzlich HEFT_LOESCHEN, R3, nur in der Testdatenbank)
    2. synthetische NAV-Daten (ORD-NAV-04.3_Testdaten.sql) in QuellenDB_TMP_R06
    3. 120 erzeugte Testbilder (Seitenzahl gross aufgedruckt) im Testordner
    4. Startdatei Schreibabnahme_starten.bat (Programmkopie abnahme\ORD-NAV-04.2, Testkonfiguration)
  Rueckbau: ORD-R06.2b_Testdatenbank_entfernen_Admin.ps1 -Freigegeben (unveraendert; Testprotokolle bleiben).

  Aufruf (PowerShell als Administrator):
    powershell -NoProfile -ExecutionPolicy Bypass -File ".\werkzeuge-manuell\ORD-NAV-04.3_Testumgebung_einrichten_Admin.ps1" -Freigegeben
#>
[CmdletBinding()]
param([string]$Konfiguration, [switch]$Freigegeben, [switch]$MitHeftLoeschen)
$ErrorActionPreference = 'Stop'
if (!$Freigegeben) { throw 'Fuer die temporaere NAV-04.3-Testumgebung ist -Freigegeben erforderlich.' }
$db = 'QuellenDB_TMP_R06'
$ordinata = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
$einrichtung = Join-Path $PSScriptRoot 'ORD-R06.2b_Testdatenbank_einrichten_Admin.ps1'
$datenDatei = Join-Path $PSScriptRoot 'ORD-NAV-04.3_Testdaten.sql'
$programm = Join-Path $ordinata 'abnahme\ORD-NAV-04.2\programm\Ordinata_starten.bat'
$cfg = Join-Path $ordinata 'betrieb\tmp-r06\ordinata-tmp-r06.properties'
foreach ($d in $einrichtung, $datenDatei, $programm) { if (-not (Test-Path -LiteralPath $d)) { throw "Datei fehlt: $d" } }

# 1. Vorhandenes, erprobtes Einrichtungsverfahren (bricht bei jedem Altbestand ohne Aenderung ab)
if ($Konfiguration) { & $einrichtung -Konfiguration $Konfiguration -Freigegeben } else { & $einrichtung -Freigegeben }
if (-not (Test-Path -LiteralPath $cfg)) { throw "Testkonfiguration wurde nicht angelegt: $cfg" }

$zeilen = [IO.File]::ReadAllLines($cfg)
if ($zeilen[0] -cnotmatch '^# ORD-R06\.2b Lauf ([0-9a-f]{32})$') { throw 'Testkonfiguration hat keine R06-Laufkennung.' }
$lauf = $Matches[1]
$testOrdner = Join-Path $ordinata "betrieb\tmp-r06\lauf-$lauf"
$werte = @{}
foreach ($z in $zeilen) { if ($z -match '^([a-z.]+)=(.*)$') { $werte[$Matches[1]] = $Matches[2] } }
if ($werte['db.name'] -cne $db -or $werte['ordinata.modus'] -cne 'KORREKTUR') { throw 'Testkonfiguration unerwartet.' }
$guid = $werte['db.guid']
if ($guid -notmatch '^[0-9A-F]{8}(-[0-9A-F]{4}){3}-[0-9A-F]{12}$' -or $guid -eq 'EDD25FC7-A58A-4D81-9B3F-33049090C499') { throw 'Test-GUID ungueltig oder produktiv.' }

# 2. Freigabeliste der Testkonfiguration (erste Zeile bleibt fuer den Rueckbau unveraendert)
$einstiege = 'HEFT_ANLEGEN,HEFT_AENDERN,HEFTEINTRAG_ANLEGEN,HEFTEINTRAG_AENDERN,INHALT_ANLEGEN,INHALT_AENDERN'
if ($MitHeftLoeschen) { $einstiege += ',HEFT_LOESCHEN' }
$neu = foreach ($z in $zeilen) {
    if ($z.StartsWith('freigabe.einstiege=')) { "freigabe.einstiege=$einstiege" }
    elseif ($z.StartsWith('# R3-Einstiege')) { '# ORD-NAV-04.3: Erfassungseinstiege nur fuer die Testdatenbank, befristet' }
    else { $z }
}
$stage = "$cfg.nav043"
[IO.File]::WriteAllLines($stage, [string[]]$neu, (New-Object System.Text.UTF8Encoding($false)))
[IO.File]::Copy($stage, $cfg, $true)
Remove-Item -LiteralPath $stage

# 3. Synthetische Daten im gebundenen Testziel
$con = New-Object System.Data.SqlClient.SqlConnection ("Data Source=$($werte['db.host']),$($werte['db.port']);" +
    "Initial Catalog=$db;Integrated Security=SSPI;Encrypt=$($werte['db.verschluesselung']);" +
    "TrustServerCertificate=$($werte['db.serverzertifikatVertrauen']);Pooling=False;Connect Timeout=15;Application Name=Ordinata-Admin-NAV043")
$con.Open()
try {
    $cmd = $con.CreateCommand()
    $cmd.CommandText = [IO.File]::ReadAllText($datenDatei, [Text.Encoding]::UTF8)
    $cmd.CommandTimeout = 120
    [void]$cmd.Parameters.Add('@Guid', [Data.SqlDbType]::UniqueIdentifier)
    $cmd.Parameters['@Guid'].Value = [guid]$guid
    $anzahl = $cmd.ExecuteScalar()
    if ($anzahl -ne 8) { throw "NAV-Testdaten unvollstaendig ($anzahl Hefte)." }
} finally { $con.Close() }

# 4. Testbilder (Seitenzahl gross), Ordner <bilder>\NAV-Testgebiet\<Jahr>
Add-Type -AssemblyName System.Drawing
$bilder = Join-Path $testOrdner 'bilder\NAV-Testgebiet'
$schrift = New-Object System.Drawing.Font('Segoe UI', 72, [System.Drawing.FontStyle]::Bold)
$klein = New-Object System.Drawing.Font('Segoe UI', 22)
try {
    foreach ($jahr in 1844..1847) {
        $ordner = Join-Path $bilder $jahr
        New-Item -ItemType Directory -Path $ordner | Out-Null
        foreach ($n in 1..30) {
            $bmp = New-Object System.Drawing.Bitmap 620, 877
            $g = [System.Drawing.Graphics]::FromImage($bmp)
            try {
                $g.Clear([System.Drawing.Color]::FromArgb(244, 239, 227))
                $g.DrawString("NAV-Testgebiet $jahr", $klein, [System.Drawing.Brushes]::DarkGreen, 40, 40)
                $g.DrawString("Seite $n", $schrift, [System.Drawing.Brushes]::Black, 60, 360)
                $bmp.Save((Join-Path $ordner ('nav-{0}-{1:00}.jpg' -f $jahr, $n)), [System.Drawing.Imaging.ImageFormat]::Jpeg)
            } finally { $g.Dispose(); $bmp.Dispose() }
        }
    }
} finally { $schrift.Dispose(); $klein.Dispose() }

# 5. Startdatei fuer die praktische Schreibabnahme
$start = @"
@echo off
rem ORD-NAV-04.3 Schreibabnahme: Ordinata (Kandidat 1.0.1) gegen die TEMPORAERE Testdatenbank $db (Modus KORREKTUR)
set "ORDINATA_KONFIGURATION=$cfg"
call "$programm" %*
"@
[IO.File]::WriteAllText((Join-Path $testOrdner 'Schreibabnahme_starten.bat'), $start.Replace("`n", "`r`n"), (New-Object System.Text.ASCIIEncoding))

Write-Host "Fertig. Testdatenbank $db (GUID $guid) mit NAV-Testdaten, Testordner $testOrdner"
Write-Host "Praktische Abnahme:   `"$testOrdner\Schreibabnahme_starten.bat`""
Write-Host "SQL-Server-Test:      mvnw.cmd -B -o test -Ptemptest -Dtest=Nav04SqlServerTest `"-Dordinata.testkonfiguration=$cfg`""
Write-Host "Rueckbau:             werkzeuge-manuell\ORD-R06.2b_Testdatenbank_entfernen_Admin.ps1 -Freigegeben"
