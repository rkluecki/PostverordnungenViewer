<#
  ORD-SEC-01a.4 - Objekt- und Rechteerhebung in EINEM Lauf mit EINER Ergebnisdatei
  ===============================================================================
  Fuehrt ORD-SEC-01a1_Rechtereferenz_Admin.sql und ORD-SEC-01a4_Objekt_und_Rechteerhebung_Admin.sql
  nacheinander aus, jeweils unveraendert bis auf die drei Platzhalter, und schreibt alle Ergebnistabellen
  in eine Markdown-Datei.

  Sicherheit
  - 01a1/01a4 sind ausschliesslich lesend (E3-Modi siehe unten); alle Pruefungen (V, K, Z, Cookie, CATCH)
    bleiben unveraendert.
  - Jedes Skript laeuft in einer EIGENEN, neuen Sitzung (Pooling=False) als EIN Batch. Die Sitzung wird
    danach physisch geschlossen; ein Kontextwechsel kann sie nicht ueberdauern (entspricht "Fenster
    schliessen").
  - Zeitlimit je Skript 120 s (clientseitig). Abbruch -> Sitzung wird geschlossen, Lauf gilt als abgebrochen.
  - 01a4 laeuft nur, wenn 01a1 vollstaendig war und KONTEXT_WIEDERHERGESTELLT gemeldet hat.
  - Anmeldung: Windows-Anmeldung des ausfuehrenden Administrators (kein Passwort, keine Zugangsdaten).
  - Platzhalter werden nur im Arbeitsspeicher ersetzt; Skriptdateien bleiben unveraendert, keine Temp-Dateien.
  - Ausgabe: Servername, Host, GUID, Erstellungszeitpunkt, Rechnername und Administrator-Anmeldenamen werden
    geschwaerzt. Interne Pruefdaten - nicht versionieren, nicht weitergeben.

  Aufruf (PowerShell, als Windows-Administrator mit sysadmin bzw. IMPERSONATE):
    powershell -NoProfile -ExecutionPolicy Bypass -File ".\werkzeuge-manuell\ORD-SEC-01a4_Erhebung_ausfuehren.ps1"
  Optional: -Konfiguration <Pfad zu ordinata.properties>  -Ausgabe <Pfad .md>  -OhneRueckfrage

  Modus (Standard Erhebung):
    -Modus E3            fuehrt ORD-SEC-01a4_E3_Rechte_einengen_Admin.sql aus (RECHTEAENDERUNG, eine
                         Transaktion, ROLLBACK bei jeder Abweichung) und danach zur Kontrolle 01a1 und 01a4.
    -Modus E3Ruecknahme  fuehrt ORD-SEC-01a4_E3_Ruecknahme_Admin.sql aus und danach 01a1 und 01a4.
  Beide aendernden Modi verlangen eine getippte Bestaetigung; -OhneRueckfrage gilt dafuer nicht.
#>
[CmdletBinding()]
param(
    [ValidateSet('Erhebung', 'E3', 'E3Ruecknahme')]
    [string]$Modus = 'Erhebung',
    [string]$Konfiguration,
    [string]$Ausgabe,
    [switch]$OhneRueckfrage
)
$ErrorActionPreference = 'Stop'

$skripte = @(
    (Join-Path $PSScriptRoot 'ORD-SEC-01a1_Rechtereferenz_Admin.sql'),
    (Join-Path $PSScriptRoot 'ORD-SEC-01a4_Objekt_und_Rechteerhebung_Admin.sql')
)
$aenderung = $null
if ($Modus -eq 'E3') {
    $aenderung = Join-Path $PSScriptRoot 'ORD-SEC-01a4_E3_Rechte_einengen_Admin.sql'
    $bestaetigung = 'E3 AUSFUEHREN'
} elseif ($Modus -eq 'E3Ruecknahme') {
    $aenderung = Join-Path $PSScriptRoot 'ORD-SEC-01a4_E3_Ruecknahme_Admin.sql'
    $bestaetigung = 'RUECKNAHME AUSFUEHREN'
}
if ($aenderung) { $skripte = @($aenderung) + $skripte }
$ordinataOrdner = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path

# ---------- Konfiguration lesen (nur die benoetigten Schluessel) ----------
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
    $schluessel = $z.Substring(0, $pos).Trim()
    $wert = [regex]::Replace($z.Substring($pos + 1).Trim(), '\\(.)', '$1')   # Properties-Escapes: \\ -> \, \: -> :
    $werte[$schluessel] = $wert
}
function Pflicht([string]$s) {
    if (-not $werte.ContainsKey($s) -or [string]::IsNullOrWhiteSpace($werte[$s])) { throw "Schluessel fehlt in der Konfiguration: $s" }
    return $werte[$s]
}
$dbHost     = Pflicht 'db.host'
$dbPort     = Pflicht 'db.port'
$dbName     = Pflicht 'db.name'
$servername = Pflicht 'db.servername'
$guid       = Pflicht 'db.guid'
$erstellt   = (Pflicht 'db.erstelltAm').Replace(' ', 'T')
$encrypt    = Pflicht 'db.verschluesselung'
$trust      = Pflicht 'db.serverzertifikatVertrauen'

if ($dbName -ne 'QuellenDB') { throw "db.name ist nicht QuellenDB." }
if ($dbPort -notmatch '^\d{1,5}$') { throw "db.port ungueltig." }
if ($guid -notmatch '^[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}$') { throw "db.guid ungueltig." }
if ($erstellt -notmatch '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,3})?$') { throw "db.erstelltAm ungueltig." }
if ($servername -match "['\[\];]" -or $dbHost -match "['\[\];,=]") { throw "db.servername oder db.host enthaelt unzulaessige Zeichen." }
switch ($encrypt.ToLowerInvariant()) {
    'true'  { $encryptWert = 'True' }
    'false' { $encryptWert = 'False' }
    default { throw "db.verschluesselung='$encrypt' wird von diesem Werkzeug nicht unterstuetzt (nur true/false)." }
}
switch ($trust.ToLowerInvariant()) {
    'true'  { $trustWert = 'True' }
    'false' { $trustWert = 'False' }
    default { throw "db.serverzertifikatVertrauen muss true oder false sein." }
}

$verbindung = "Data Source=$dbHost,$dbPort;Initial Catalog=$dbName;Integrated Security=SSPI;" +
              "Encrypt=$encryptWert;TrustServerCertificate=$trustWert;Pooling=False;" +
              "Connect Timeout=15;Application Name=Ordinata-Admin-Erhebung-01a4"

if (-not $Ausgabe) {
    $ordner = Join-Path $ordinataOrdner 'betrieb\nachweise\ORD-SEC-01a4'
    $Ausgabe = Join-Path $ordner ($Modus + '_' + (Get-Date -Format 'yyyyMMdd_HHmmss') + '.md')
}
$ausgabeOrdner = Split-Path -Parent $Ausgabe
if (-not (Test-Path -LiteralPath $ausgabeOrdner)) { New-Item -ItemType Directory -Path $ausgabeOrdner | Out-Null }

if ($aenderung) {
    Write-Host "ACHTUNG: Modus $Modus aendert Rechte des Benutzers Ordinata_Pruefung in $dbName."
    $antwort = Read-Host "Zur Ausfuehrung genau '$bestaetigung' eingeben"
    if ($antwort -cne $bestaetigung) { Write-Host 'Abgebrochen, nichts ausgefuehrt.'; return }
} elseif (-not $OhneRueckfrage) {
    $antwort = Read-Host "Lesende Erhebung (01a1 + 01a4) gegen Datenbank $dbName starten? (j/n)"
    if ($antwort -ne 'j') { Write-Host 'Abgebrochen, nichts ausgefuehrt.'; return }
}

# ---------- Ausfuehrung ----------
function Fuehre-SkriptAus([string]$pfad) {
    $text = [IO.File]::ReadAllText($pfad, [Text.Encoding]::UTF8)
    $ersatz = [ordered]@{
        "N'<SERVERNAME_AUS_KONFIGURATION>'" = "N'$servername'"
        "'<DB_GUID_AUS_KONFIGURATION>'" = "'$guid'"
        "'<ERSTELLT_AM_AUS_KONFIGURATION yyyy-mm-ddThh:mi:ss.mmm>'" = "'$erstellt'"
    }
    foreach ($k in $ersatz.Keys) {
        $anzahl = ([regex]::Matches($text, [regex]::Escape($k))).Count
        if ($anzahl -ne 1) { throw "Platzhalter $k kommt in $(Split-Path -Leaf $pfad) $anzahl-mal vor (erwartet 1). Skript veraendert?" }
        $text = $text.Replace($k, $ersatz[$k])
    }
    $ergebnis = [pscustomobject]@{
        Skript  = Split-Path -Leaf $pfad
        Sha256  = (Get-FileHash -LiteralPath $pfad -Algorithm SHA256).Hash
        Tabellen = New-Object System.Collections.ArrayList
        Meldungen = New-Object System.Collections.ArrayList
        Abbruch = $null
        Dauer   = $null
    }
    $con = New-Object System.Data.SqlClient.SqlConnection $verbindung
    $meldungen = $ergebnis.Meldungen
    $con.add_InfoMessage({ param($s, $e) [void]$meldungen.Add($e.Message) }.GetNewClosure())
    $uhr = [Diagnostics.Stopwatch]::StartNew()
    try {
        $con.Open()
        $cmd = $con.CreateCommand()
        $cmd.CommandText = $text
        $cmd.CommandTimeout = 120
        $leser = $cmd.ExecuteReader()
        try {
            do {
                $spalten = @(); for ($i = 0; $i -lt $leser.FieldCount; $i++) { $spalten += $leser.GetName($i) }
                $zeilen = New-Object System.Collections.ArrayList
                while ($leser.Read()) {
                    $z = @(); for ($i = 0; $i -lt $leser.FieldCount; $i++) {
                        if ($leser.IsDBNull($i)) { $z += 'NULL' } else { $z += [string]$leser.GetValue($i) }
                    }
                    [void]$zeilen.Add($z)
                }
                if ($spalten.Count -gt 0) { [void]$ergebnis.Tabellen.Add([pscustomobject]@{ Spalten = $spalten; Zeilen = $zeilen }) }
            } while ($leser.NextResult())
        } finally { $leser.Close() }
    } catch {
        $ergebnis.Abbruch = $_.Exception.Message
    } finally {
        $uhr.Stop(); $ergebnis.Dauer = $uhr.Elapsed.TotalSeconds
        $con.Close(); $con.Dispose()   # Pooling=False: Sitzung wird physisch beendet
    }
    return $ergebnis
}

function Bewerte($e) {
    if ($e.Abbruch) { return 'ABGEBROCHEN' }
    $z = $e.Tabellen | Where-Object { $_.Zeilen.Count -gt 0 -and $_.Zeilen[0][0] -eq 'Z ABSCHLUSS' } | Select-Object -Last 1
    if (-not $z) { return 'ABGEBROCHEN (keine Zeile Z)' }
    $statusIndex = [array]::IndexOf($z.Spalten, 'Status')
    if ($z.Zeilen[0][$statusIndex] -ne 'KONTEXT_WIEDERHERGESTELLT') { return 'KONTEXT_NICHT_BESTAETIGT' }
    if ($e.Tabellen | Where-Object { $_.Zeilen.Count -gt 0 -and $_.Zeilen[0][0] -eq 'F Fehler' }) { return 'UNVOLLSTAENDIG (F Fehler)' }
    return 'VOLLSTAENDIG'
}

$laeufe = @()
foreach ($s in $skripte) {
    Write-Host "Fuehre aus: $(Split-Path -Leaf $s) ..."
    $l = Fuehre-SkriptAus $s
    $l | Add-Member -NotePropertyName Bewertung -NotePropertyValue (Bewerte $l)
    $laeufe += $l
    Write-Host "  -> $($l.Bewertung)"
    if ($l.Bewertung -ne 'VOLLSTAENDIG') { Write-Host '  Weitere Skripte werden nicht ausgefuehrt.'; break }
}

# ---------- Schwaerzung ----------
$geheim = New-Object System.Collections.Generic.List[string]
foreach ($w in @($servername, $dbHost, $guid, $erstellt, $erstellt.Replace('T', ' '), $env:COMPUTERNAME)) { if ($w) { $geheim.Add($w) } }
foreach ($l in $laeufe) { foreach ($t in $l.Tabellen) {
    foreach ($name in @('Ausgangskontext', 'AktuellerKontext', 'Ursprung', 'Ursprungsanmeldung')) {
        $idx = [array]::IndexOf($t.Spalten, $name)
        if ($idx -ge 0) { foreach ($z in $t.Zeilen) { $v = $z[$idx]; if ($v -and $v -ne 'NULL' -and $v -ne 'Ordinata_Pruefung') { $geheim.Add($v) } } }
    }
} }
$geheim = @($geheim | Select-Object -Unique | Sort-Object -Property Length -Descending)
function Schwaerze([string]$s) {
    foreach ($g in $geheim) { $s = [regex]::Replace($s, [regex]::Escape($g), '<GESCHWAERZT>', 'IgnoreCase') }
    return $s
}
function Zelle([string]$s) { return (Schwaerze $s).Replace('|', '\|').Replace("`r", ' ').Replace("`n", ' ') }

# ---------- Ausgabe ----------
$sb = New-Object Text.StringBuilder
[void]$sb.AppendLine("# ORD-SEC-01a4 - $Modus")
[void]$sb.AppendLine('')
[void]$sb.AppendLine("Zeitpunkt: $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') - Datenbank: $dbName - Interne Pruefdaten, nicht weitergeben.")
[void]$sb.AppendLine('')
[void]$sb.AppendLine('| Skript | SHA-256 | Dauer (s) | Ergebnis |')
[void]$sb.AppendLine('|---|---|---|---|')
foreach ($l in $laeufe) { [void]$sb.AppendLine("| $($l.Skript) | $($l.Sha256.Substring(0,16))... | $([math]::Round($l.Dauer,1)) | **$($l.Bewertung)** |") }
foreach ($l in $laeufe) {
    [void]$sb.AppendLine(''); [void]$sb.AppendLine("## $($l.Skript)")
    if ($l.Abbruch) { [void]$sb.AppendLine(''); [void]$sb.AppendLine("**Abbruch:** $(Zelle $l.Abbruch)") }
    foreach ($m in $l.Meldungen) { [void]$sb.AppendLine(''); [void]$sb.AppendLine("Meldung: $(Zelle $m)") }
    foreach ($t in $l.Tabellen) {
        $titel = if ($t.Zeilen.Count -gt 0 -and $t.Spalten[0] -eq 'Teil') { $t.Zeilen[0][0] } else { '(' + ($t.Spalten -join ', ') + ')' }
        [void]$sb.AppendLine(''); [void]$sb.AppendLine("### $(Zelle $titel)")
        if ($t.Zeilen.Count -eq 0) { [void]$sb.AppendLine(''); [void]$sb.AppendLine('_keine Zeilen_'); continue }
        $sp = @($t.Spalten | Select-Object -Skip ([int]($t.Spalten[0] -eq 'Teil')))
        $ab = [int]($t.Spalten[0] -eq 'Teil')
        [void]$sb.AppendLine('')
        [void]$sb.AppendLine('| ' + (($sp | ForEach-Object { Zelle $_ }) -join ' | ') + ' |')
        [void]$sb.AppendLine('|' + ('---|' * $sp.Count))
        foreach ($z in $t.Zeilen) {
            [void]$sb.AppendLine('| ' + ((@($z | Select-Object -Skip $ab) | ForEach-Object { Zelle $_ }) -join ' | ') + ' |')
        }
    }
}
[IO.File]::WriteAllText($Ausgabe, $sb.ToString(), (New-Object Text.UTF8Encoding $false))
Write-Host ''
Write-Host "Ergebnisdatei: $Ausgabe"
