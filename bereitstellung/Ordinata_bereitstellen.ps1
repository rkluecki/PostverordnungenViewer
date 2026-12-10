<#
  ORD-REST-05 - Ordinata als eigenstaendigen Programmordner bereitstellen.

  Quelle:  target\Postverordnungen-1.0-SNAPSHOT.jar (vorher: mvnw.cmd -B -o clean package)
           und genau die im JAR-Manifest (Class-Path) genannten Laufzeitbibliotheken aus dem
           lokalen Maven-Repository. Kein Internet, keine Installation, keine Aenderung an Java,
           Datenbank, Konfiguration oder Zugangsdaten.
  Ziel:    standardmaessig <Ordinata>\programm. Ein vorhandener Programmordner wird NICHT geloescht,
           sondern in programm_alt_<Zeitstempel> umbenannt; Aufraeumen entscheidet der Nutzer.

  Aufruf:  powershell -NoProfile -ExecutionPolicy Bypass -File Ordinata_bereitstellen.ps1 [-Ziel <Ordner>]
#>
param(
    [string]$Ziel = (Join-Path $PSScriptRoot '..\..\..\programm'),
    [string]$Repository = (Join-Path $env:USERPROFILE '.m2\repository')
)

$ErrorActionPreference = 'Stop'

$appDir = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$Ziel = [IO.Path]::GetFullPath($Ziel)
$jar = Join-Path $appDir 'target\Postverordnungen-1.0-SNAPSHOT.jar'
if (-not (Test-Path -LiteralPath $jar)) {
    throw "Das Programm-JAR fehlt: $jar`nBitte zuerst im Ordner $appDir ausfuehren: mvnw.cmd -B -o clean package"
}
if (-not (Test-Path -LiteralPath $Repository)) {
    throw "Lokales Maven-Repository nicht gefunden: $Repository"
}

# Manifest lesen (Fortsetzungszeilen beginnen mit einem Leerzeichen)
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($jar)
try {
    $leser = New-Object IO.StreamReader($zip.GetEntry('META-INF/MANIFEST.MF').Open())
    $manifest = $leser.ReadToEnd()
    $leser.Close()
} finally {
    $zip.Dispose()
}
$manifest = $manifest -replace "`r?`n ", ''
$classPath = ($manifest -split "`r?`n" | Where-Object { $_.StartsWith('Class-Path: ') } | Select-Object -First 1)
if (-not $classPath) { throw 'Das JAR-Manifest enthaelt keinen Class-Path (pom.xml, maven-jar-plugin pruefen).' }
$eintraege = $classPath.Substring(12).Split(' ', [StringSplitOptions]::RemoveEmptyEntries)

# In einen neuen Ordner aufbauen und erst zum Schluss an die Zielstelle setzen
$stempel = Get-Date -Format 'yyyyMMdd-HHmmss'
$neu = "$Ziel.neu-$stempel"
New-Item -ItemType Directory -Path $neu | Out-Null
New-Item -ItemType Directory -Path (Join-Path $neu 'lib') | Out-Null
New-Item -ItemType Directory -Path (Join-Path $neu 'javafx') | Out-Null

Copy-Item -LiteralPath $jar -Destination (Join-Path $neu 'Ordinata.jar')

$kopiert = @()
foreach ($eintrag in $eintraege) {
    if (-not $eintrag.StartsWith('lib/')) { throw "Unerwarteter Manifest-Eintrag: $eintrag" }
    $relativ = $eintrag.Substring(4)
    $quelle = Join-Path $Repository ($relativ -replace '/', '\')
    $datei = Split-Path $relativ -Leaf
    if ($relativ.StartsWith('org/openjfx/')) {
        # JavaFX laeuft als Modul; nur die Windows-Plattform-JARs, die plattformneutralen sind Platzhalter
        if (-not $datei.EndsWith('-win.jar')) { continue }
        $zielDatei = Join-Path $neu ('javafx\' + $datei)
    } else {
        $zielDatei = Join-Path $neu ('lib\' + ($relativ -replace '/', '\'))
    }
    if (-not (Test-Path -LiteralPath $quelle)) {
        throw "Bibliothek fehlt im lokalen Maven-Repository: $quelle`n(keine automatische Nachinstallation)"
    }
    New-Item -ItemType Directory -Path (Split-Path $zielDatei -Parent) -Force | Out-Null
    Copy-Item -LiteralPath $quelle -Destination $zielDatei
    $kopiert += $zielDatei
}
$javafx = @(Get-ChildItem -LiteralPath (Join-Path $neu 'javafx') -Filter '*-win.jar')
if ($javafx.Count -lt 5) { throw "Unvollstaendige JavaFX-Laufzeit ($($javafx.Count) Module)." }

Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'Ordinata_starten.bat') -Destination $neu
$jdkDatei = Join-Path $appDir 'konfiguration\jdk-pfad.lokal.txt'
if (Test-Path -LiteralPath $jdkDatei) {
    Copy-Item -LiteralPath $jdkDatei -Destination (Join-Path $neu 'jdk-pfad.lokal.txt')
}

# Nachweis der Bereitstellung
$zeilen = @("Ordinata - Bereitstellung $stempel", "Quelle: $jar", '', 'SHA-256  Datei')
foreach ($d in (Get-ChildItem -LiteralPath $neu -Recurse -File | Sort-Object FullName)) {
    $h = (Get-FileHash -LiteralPath $d.FullName -Algorithm SHA256).Hash
    $zeilen += "$h  $($d.FullName.Substring($neu.Length + 1))"
}
Set-Content -LiteralPath (Join-Path $neu 'BEREITSTELLUNG.txt') -Value $zeilen -Encoding UTF8

if (Test-Path -LiteralPath $Ziel) {
    $alt = "$($Ziel)_alt_$stempel"
    Rename-Item -LiteralPath $Ziel -NewName (Split-Path $alt -Leaf)
    Write-Host "Bisheriger Programmordner umbenannt: $alt"
}
Rename-Item -LiteralPath $neu -NewName (Split-Path $Ziel -Leaf)

Write-Host "Ordinata bereitgestellt: $Ziel"
Write-Host "  Programm:      Ordinata.jar"
Write-Host "  Bibliotheken:  $($kopiert.Count - $javafx.Count) in lib, $($javafx.Count) JavaFX-Module in javafx"
Write-Host "  Start:         $Ziel\Ordinata_starten.bat   (Pruefung ohne Start: Ordinata_starten.bat /pruefen)"
