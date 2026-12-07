<#
  ORD-SEC-02b - Wiederanlaufschutz: offene Vorgaenge im Schreibjournal pruefen und einzeln aufheben
  ===================================================================================================
  NUR durch den Auftraggeber. ORD-SEC-02b.2b: Das Skript setzt dieselbe exklusive Sperre wie eine
  schreibende Ordinata-Instanz (%ProgramData%\Ordinata\Schreibsperre\<db.guid>.sperre, unabhaengig vom
  Protokollordner) und prueft dieselbe Journalbindung (<db.guid>.journalordner; Abweichung: Exitcode 3).
  Abgebrochene Zeilen werden vor dem Anhaengen mit " | ABGEBROCHEN" versiegelt. Laeuft Ordinata schreibend
  oder eine zweite Aufhebung, bricht das Skript ohne Aenderung ab. Solange das Skript laeuft, kann
  keine Ordinata-Instanz schreibend starten (sie startet dann mit gesperrten Schreibeinstiegen).

  Ordinata sperrt alle Schreibvorgaenge, solange das Schreibjournal einen Vorgang enthaelt, der
  nicht eindeutig abgeschlossen ist (BEGINN ohne COMMIT/ROLLBACK, UNKLAR, INKONSISTENZ oder eine
  unlesbare bzw. unvollstaendige Zeile). Vor dem Aufheben ist in der Datenbank bzw. im Bildbestand
  festzustellen, ob und wie weit die Aenderung ausgefuehrt wurde (VORHER- und DETAIL-Zeilen des
  Vorgangs werden angezeigt). Jeder Vorgang wird einzeln bestaetigt und begruendet. Es gibt keine
  automatische Ruecknahme und keine Wiederholung.

  Aufruf:
    powershell -NoProfile -ExecutionPolicy Bypass -File ".\werkzeuge-manuell\ORD-SEC-02b_Schreibsperre_aufheben.ps1"
  Optional: -Konfiguration <Pfad zu ordinata.properties>  -NurAnzeigen

  Wirkung: haengt je aufgehobenem Vorgang eine Zeile "AUFGEHOBEN" (Format wie Ordinata, mit Endfeld
  ENDE) mit Begruendung und Windows-Benutzer an die heutige Journaldatei an. Bestehende Zeilen werden
  nie geaendert oder geloescht.
#>
[CmdletBinding()]
param(
    [string]$Konfiguration,
    [switch]$NurAnzeigen
)
$ErrorActionPreference = 'Stop'
$ordinataOrdner = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
if (-not $Konfiguration) {
    if ($env:ORDINATA_KONFIGURATION) { $Konfiguration = $env:ORDINATA_KONFIGURATION }
    else { $Konfiguration = Join-Path $ordinataOrdner 'betrieb\config\ordinata.properties' }
}
$protokoll = $null; $guid = $null
foreach ($zeile in [IO.File]::ReadAllLines($Konfiguration)) {
    $z = $zeile.Trim()
    if ($z.StartsWith('#') -or $z.IndexOfAny([char[]]@('=', ':')) -lt 0) { continue }
    $schluessel = $z.Substring(0, $z.IndexOfAny([char[]]@('=', ':'))).Trim()
    $wert = [regex]::Replace($z.Substring($z.IndexOfAny([char[]]@('=', ':')) + 1).Trim(), '\\(.)', '$1')
    if ($schluessel -ceq 'pfad.protokoll') { $protokoll = $wert }
    if ($schluessel -ceq 'db.guid') { $guid = $wert }
}
if (-not $protokoll -or -not (Test-Path -LiteralPath $protokoll -PathType Container)) { throw "pfad.protokoll nicht gefunden: $protokoll" }
if (-not $guid -or $guid -notmatch '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$') { throw "db.guid fehlt oder ist ungueltig." }
$guid = $guid.ToLowerInvariant()
$protokoll = [IO.Path]::GetFullPath($protokoll).TrimEnd('\')

# ---- ORD-SEC-02b.2b: Instanzsperre je Datenbank-GUID, unabhaengig vom Protokollordner
#      (gleiche Datei, gleicher Bereich und gleiche Journalbindung wie de.kluecki.ordinata.security.Schreibjournal)
if (-not $env:ProgramData) { throw "Zentraler Sperrordner nicht bestimmbar (ProgramData fehlt)." }
$zentral = Join-Path $env:ProgramData 'Ordinata\Schreibsperre'
[IO.Directory]::CreateDirectory($zentral) | Out-Null
$sperrPfad = Join-Path $zentral "$guid.sperre"
$sperrStrom = $null
try {
    $sperrStrom = [IO.File]::Open($sperrPfad, [IO.FileMode]::OpenOrCreate, [IO.FileAccess]::ReadWrite, [IO.FileShare]::ReadWrite)
    $sperrStrom.Lock(0, 1)
} catch {
    if ($sperrStrom) { $sperrStrom.Dispose() }
    Write-Host "Abbruch: Das Schreibjournal dieser Datenbank ist gesperrt (Ordinata laeuft schreibend oder eine andere Aufhebung ist aktiv)."
    Write-Host "Ordinata beenden und erneut versuchen. Es wurde nichts geaendert."
    exit 2
}

try {
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    # ORD-SEC-02b.3a: Bindung in beiden Richtungen, gleiche Reihenfolge wie Schreibjournal.sperreSetzen:
    # (1) Datenbank -> Ordner pruefen, (2) keine andere GUID zentral an diesen Ordner gebunden (ORD-SEC-02b.4: vor
    # dem Anlegen der Kennung), (3) Ordner -> genau eine GUID (atomar exklusiv angelegt), (4) erst dann zentrale Bindung.
    $bindung = Join-Path $zentral "$guid.journalordner"
    if (Test-Path -LiteralPath $bindung) {
        $gebunden = ([IO.File]::ReadAllText($bindung, $utf8)).Trim()
        if (-not [string]::Equals($gebunden, $protokoll, [StringComparison]::OrdinalIgnoreCase)) {
            Write-Host "Abbruch: Das Schreibjournal dieser Datenbank ist an $gebunden gebunden; konfiguriert ist $protokoll."
            Write-Host "Es wurde nichts geaendert."
            exit 3
        }
    }
    foreach ($andere in [IO.Directory]::GetFiles($zentral, '*.journalordner')) {
        if ([IO.Path]::GetFileName($andere) -ieq "$guid.journalordner") { continue }
        if ([string]::Equals(([IO.File]::ReadAllText($andere, $utf8)).Trim(), $protokoll, [StringComparison]::OrdinalIgnoreCase)) {
            Write-Host "Abbruch: Der Journalordner $protokoll ist zusaetzlich an eine andere Datenbank gebunden ($([IO.Path]::GetFileName($andere)))."
            Write-Host "Es wurde nichts geaendert."
            exit 3
        }
    }
    $kennung = Join-Path $protokoll 'schreibjournal.guid'
    try {
        $ks = [IO.File]::Open($kennung, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
        try { $b = $utf8.GetBytes($guid + "`n"); $ks.Write($b, 0, $b.Length); $ks.Flush($true) } finally { $ks.Dispose() }
    } catch [IO.IOException] {
        if (-not (Test-Path -LiteralPath $kennung)) { throw }   # nur "existiert bereits" ist erwartet
    }
    $ordnerGuid = ([IO.File]::ReadAllText($kennung, $utf8)).Trim()
    if (-not [string]::Equals($ordnerGuid, $guid, [StringComparison]::OrdinalIgnoreCase)) {
        $anzeige = if ($ordnerGuid) { $ordnerGuid } else { 'Zuordnung unvollstaendig' }
        Write-Host "Abbruch: Der Journalordner $protokoll ist einer anderen Datenbank zugeordnet ($anzeige)."
        Write-Host "Es wurde nichts geaendert."
        exit 3
    }
    if (-not (Test-Path -LiteralPath $bindung)) { [IO.File]::WriteAllText($bindung, $protokoll + "`n", $utf8) }

    # ---- Strenger Zeitstempel: gleiches Muster wie Schreibjournal.ZEITPUNKT_MUSTER, dazu dieselbe
    #      Kalender- und Bereichspruefung wie java.time.OffsetDateTime.parse
    $zeitMuster = '^([0-9]{4})-([0-9]{2})-([0-9]{2})T([0-9]{2}):([0-9]{2})(?::([0-9]{2})(?:\.[0-9]{1,9})?)?(?:Z|[+-]([0-9]{2}):([0-9]{2}))$'
    function Test-Zeitpunkt([string]$s) {
        $m = [regex]::Match($s, $zeitMuster)
        if (-not $m.Success) { return $false }
        $j = [int]$m.Groups[1].Value; $mo = [int]$m.Groups[2].Value; $t = [int]$m.Groups[3].Value
        if ($mo -lt 1 -or $mo -gt 12) { return $false }
        $schalt = (($j % 4 -eq 0) -and ($j % 100 -ne 0)) -or ($j % 400 -eq 0)
        $tage = @(31, $(if ($schalt) { 29 } else { 28 }), 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)[$mo - 1]
        if ($t -lt 1 -or $t -gt $tage) { return $false }
        if ([int]$m.Groups[4].Value -gt 23 -or [int]$m.Groups[5].Value -gt 59) { return $false }
        if ($m.Groups[6].Success -and [int]$m.Groups[6].Value -gt 59) { return $false }
        if ($m.Groups[7].Success) {
            $oh = [int]$m.Groups[7].Value; $om = [int]$m.Groups[8].Value
            if ($om -gt 59 -or ($oh * 60 + $om) -gt 18 * 60) { return $false }
        }
        return $true
    }

    # ---- Strenge Auswertung wie Schreibjournal.formatFehler / verarbeiteDatei
    $typen = @('BEGINN', 'VORHER', 'DETAIL', 'COMMIT', 'ROLLBACK', 'UNKLAR', 'INKONSISTENZ', 'AUFGEHOBEN')
    $idMuster = '^[A-Za-z0-9][A-Za-z0-9:._-]{0,159}$'
    $sperrend = [ordered]@{}
    $nachweise = @{}
    function Merke([string]$id, [string]$text) {
        if (-not $nachweise.ContainsKey($id)) { $nachweise[$id] = New-Object System.Collections.Generic.List[string] }
        $nachweise[$id].Add($text)
    }
    foreach ($datei in (Get-ChildItem -LiteralPath $protokoll -Filter 'schreibjournal-*.log' | Sort-Object Name)) {
        $inhalt = [IO.File]::ReadAllText($datei.FullName, $utf8)
        $nr = 0; $start = 0
        while ($start -lt $inhalt.Length) {
            $nr++
            $lf = $inhalt.IndexOf("`n", $start)
            if ($lf -lt 0) {
                $id = "UNLESBAR:$($datei.Name):$nr"; $sperrend[$id] = 'unvollstaendige letzte Zeile ohne Zeilenabschluss'
                Merke $id $inhalt.Substring($start); break
            }
            $zeile = $inhalt.Substring($start, $lf - $start).TrimEnd("`r")
            $start = $lf + 1
            if ($zeile.Length -eq 0) { continue }
            $teile = $zeile -split ' \| '
            $fehler = $null
            if ($teile.Length -ne 5) { $fehler = "Feldanzahl $($teile.Length) statt 5" }
            elseif ($teile[4] -cne 'ENDE') { $fehler = 'Endfeld ENDE fehlt' }
            elseif (-not (Test-Zeitpunkt $teile[0])) { $fehler = 'Zeitpunkt unlesbar' }
            elseif ($typen -cnotcontains $teile[1]) { $fehler = "unbekannter Eintragstyp '$($teile[1])'" }
            elseif ($teile[2] -cnotmatch $idMuster) { $fehler = 'unzulaessige Vorgangskennung' }
            if ($fehler) {
                $id = "UNLESBAR:$($datei.Name):$nr"; $sperrend[$id] = "unlesbare Zeile ($fehler)"; Merke $id $zeile; continue
            }
            $typ = $teile[1]; $id = $teile[2]
            Merke $id ("{0} {1}: {2}" -f $teile[0], $typ, $teile[3])
            switch ($typ) {
                'BEGINN'       { $sperrend[$id] = "BEGINN ohne Abschluss ($($datei.Name))" }
                'UNKLAR'       { $sperrend[$id] = "Transaktionsausgang unklar ($($datei.Name))" }
                'INKONSISTENZ' { $sperrend[$id] = "unvollstaendige Ausgleichsoperation ($($datei.Name))" }
                { $_ -in 'COMMIT', 'ROLLBACK' } { if ($sperrend.Contains($id) -and $sperrend[$id].StartsWith('BEGINN')) { $sperrend.Remove($id) } }
                'AUFGEHOBEN'   { if ($sperrend.Contains($id)) { $sperrend.Remove($id) } }
            }
        }
    }

    if ($sperrend.Count -eq 0) { Write-Host 'Keine offenen Vorgaenge. Das Schreibjournal sperrt nicht.'; return }
    Write-Host "Offene bzw. sperrende Vorgaenge im Schreibjournal ($protokoll): $($sperrend.Count)"
    foreach ($id in $sperrend.Keys) { Write-Host ("- {0}: {1}" -f $id, $sperrend[$id]) }
    if ($NurAnzeigen) { return }

    $ziel = Join-Path $protokoll ('schreibjournal-' + (Get-Date -Format 'yyyy-MM-dd') + '.log')
    $aufgehoben = 0
    foreach ($id in @($sperrend.Keys)) {
        Write-Host ''
        Write-Host ("==== Vorgang {0}: {1}" -f $id, $sperrend[$id])
        if ($nachweise.ContainsKey($id)) { foreach ($n in $nachweise[$id]) { Write-Host ("    {0}" -f $n) } }
        Write-Host 'Vor dem Aufheben in Datenbank bzw. Bildbestand pruefen, ob und wie weit dieser Vorgang ausgefuehrt wurde.'
        $bestaetigung = Read-Host "Zum Aufheben genau die Vorgangskennung eingeben (leer = ueberspringen)"
        if ($bestaetigung -cne $id) { Write-Host 'Uebersprungen, nichts geaendert.'; continue }
        $begruendung = Read-Host 'Begruendung fuer diesen Vorgang (Pruefergebnis)'
        if ([string]::IsNullOrWhiteSpace($begruendung)) { Write-Host 'Ohne Begruendung keine Aufhebung; uebersprungen.'; continue }
        $begruendung = ($begruendung + " (durch " + $env:USERNAME + ")").Replace('\', '\\').Replace("`r", '\r').Replace("`n", '\n').Replace('|', '\p')
        $vorspann = ''
        if ((Test-Path -LiteralPath $ziel) -and (Get-Item -LiteralPath $ziel).Length -gt 0) {
            $fs = [IO.File]::Open($ziel, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::ReadWrite)
            try { $fs.Seek(-1, [IO.SeekOrigin]::End) | Out-Null; if ($fs.ReadByte() -ne 10) { $vorspann = ' | ABGEBROCHEN' + [Environment]::NewLine } } finally { $fs.Dispose() }
        }
        $eintrag = $vorspann + (Get-Date).ToString("yyyy-MM-dd'T'HH:mm:ss.fffzzz") + " | AUFGEHOBEN | $id | " + $begruendung + " | ENDE" + [Environment]::NewLine
        [IO.File]::AppendAllText($ziel, $eintrag, $utf8)
        $aufgehoben++
        Write-Host "Vorgang $id aufgehoben."
    }
    Write-Host ''
    Write-Host "$aufgehoben von $($sperrend.Count) Vorgang/Vorgaengen aufgehoben ($ziel)."
} finally {
    try { $sperrStrom.Unlock(0, 1) } catch { }
    $sperrStrom.Dispose()
}
