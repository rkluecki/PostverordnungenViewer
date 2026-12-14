<#
  ORD-REST-05 - Ordinata als eigenstaendigen Programmordner bereitstellen.

  Quelle:  target\Postverordnungen-<Version>.jar (Produktivbuild: mvnw.cmd -B -o -Pgesamtfreigabe package)
           und genau die im JAR-Manifest (Class-Path) genannten Laufzeitbibliotheken aus dem
           lokalen Maven-Repository. Kein Internet, keine Installation, keine Aenderung an Java,
           Datenbank, Konfiguration oder Zugangsdaten.
  Ziel:    standardmaessig <Ordinata>\programm. Ein vorhandener Programmordner wird NICHT geloescht,
           sondern in programm_alt_<Zeitstempel> umbenannt; Aufraeumen entscheidet der Nutzer.

  Aufruf:  Ordinata_bereitstellen.ps1 -SqlServer <Instanz> -Datenbank <Name> -DatenbankGuid <GUID> [-NurPruefen]
  R06-Zwischenstaende nur mit -Testbereitstellung und -Ziel target\r06-test-programm.
#>
param(
    [string]$Ziel = (Join-Path $PSScriptRoot '..\..\..\programm'),
    [string]$Repository = (Join-Path $env:USERPROFILE '.m2\repository'),
    [string]$SqlServer,
    [string]$Datenbank,
    [guid]$DatenbankGuid,
    [switch]$Testbereitstellung,
    [switch]$NurPruefen
)

$ErrorActionPreference = 'Stop'

$appDir = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$Ziel = [IO.Path]::GetFullPath($Ziel)
[xml]$pom = [IO.File]::ReadAllText((Join-Path $appDir 'pom.xml'))
$jar = Join-Path $appDir "target\$($pom.project.artifactId)-$($pom.project.version).jar"
if (-not (Test-Path -LiteralPath $jar)) {
    throw "Das Programm-JAR fehlt: $jar`nBitte zuerst im Ordner $appDir ausfuehren: mvnw.cmd -B -o clean package"
}
foreach ($pdf in 'Ordinata_Benutzerhandbuch.pdf', 'Ordinata_Technisches_Handbuch.pdf') {
    if (-not (Test-Path -LiteralPath (Join-Path $appDir "handbuch\$pdf") -PathType Leaf)) {
        throw "Handbuch fehlt: $(Join-Path $appDir "handbuch\$pdf")"
    }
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
    $hatR06 = $null -ne $zip.GetEntry('de/kluecki/db/repository/OcrArbeitsstandRepository.class')
    $leser.Close()
} finally {
    $zip.Dispose()
}
$manifest = $manifest -replace "`r?`n ", ''
$classPath = ($manifest -split "`r?`n" | Where-Object { $_.StartsWith('Class-Path: ') } | Select-Object -First 1)
if (-not $classPath) { throw 'Das JAR-Manifest enthaelt keinen Class-Path (pom.xml, maven-jar-plugin pruefen).' }
$eintraege = $classPath.Substring(12).Split(' ', [StringSplitOptions]::RemoveEmptyEntries)

$schema = if ($hatR06) { 'R06' } else { 'R05' }
if ($hatR06 -and $manifest -cnotmatch '(?m)^Ordinata-Schema: R06\r?$') {
    throw 'R06-Klassen ohne passendes Schema im Manifest.'
}
if (!$Testbereitstellung -and $hatR06 -and $manifest -cnotmatch '(?m)^Ordinata-Freigabe: Gesamtfreigabe\r?$') {
    throw 'R06-Zwischenstand: regulaere Bereitstellung gesperrt. Der R05-Programmordner bleibt in Betrieb.'
}
if ($Testbereitstellung) {
    $testZiel = Join-Path $appDir 'target\r06-test-programm'
    if ($Ziel -ine $testZiel -or $Datenbank -cne 'QuellenDB_TMP_R06') {
        throw 'Testbereitstellung verlangt target\r06-test-programm und QuellenDB_TMP_R06.'
    }
    foreach ($pfad in $appDir, (Join-Path $appDir 'target'), $Ziel) {
        if ((Test-Path -LiteralPath $pfad) -and ((Get-Item -LiteralPath $pfad -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw "Testablage verweist auf einen anderen Pfad: $pfad"
        }
    }
} elseif ($Datenbank -cne 'QuellenDB') {
    throw 'Regulaere Bereitstellung verlangt das explizite Ziel QuellenDB.'
}
if ([string]::IsNullOrWhiteSpace($SqlServer) -or $DatenbankGuid -eq [guid]::Empty) {
    throw 'SQL-Instanz und Datenbank-GUID muessen explizit angegeben werden.'
}
$builder = New-Object System.Data.SqlClient.SqlConnectionStringBuilder
$builder['Data Source'] = $SqlServer
$builder['Initial Catalog'] = $Datenbank
$builder['Integrated Security'] = $true
$builder['Encrypt'] = $true
$builder['TrustServerCertificate'] = $true
$builder['Pooling'] = $false
$verbindung = New-Object System.Data.SqlClient.SqlConnection $builder.ConnectionString
try {
    $verbindung.Open()
    $abfrage = $verbindung.CreateCommand()
    try {
        $abfrage.CommandText = @"
IF DB_NAME() COLLATE Latin1_General_100_BIN2 <> @Ziel
   OR CONVERT(sysname, SERVERPROPERTY('ServerName')) COLLATE Latin1_General_100_BIN2 <> @Server
   OR NOT EXISTS (SELECT 1 FROM sys.database_recovery_status WHERE database_id = DB_ID() AND database_guid = @Guid)
   OR ISNULL(HAS_PERMS_BY_NAME(DB_NAME(), 'DATABASE', 'VIEW DEFINITION'), 0) <> 1
    THROW 50635, N'Schema-Zielidentität oder Metadatenrechte unzureichend.', 1;
DECLARE @bewertung int = OBJECT_ID(N'dbo.OcrSeitenbewertung', N'U'),
        @historie int = OBJECT_ID(N'dbo.OcrSeitenHistorie', N'U');
IF OBJECT_ID(N'dbo.UQ_SeitenOCR_MappingID') IS NULL OR OBJECT_ID(N'dbo.FK_SeitenOCR_Mapping') IS NULL
    SELECT N'Unbekannt';
ELSE IF OBJECT_ID(N'dbo.OcrSeitenbewertung') IS NULL AND OBJECT_ID(N'dbo.OcrSeitenHistorie') IS NULL
    SELECT N'R05';
ELSE IF @bewertung IS NOT NULL AND @historie IS NOT NULL
    AND EXISTS (SELECT 1 FROM sys.extended_properties WHERE class = 1 AND minor_id = 0 AND major_id = @historie
                AND name = N'OrdinataSchema' AND CONVERT(nvarchar(16), value) = N'R06')
    AND (SELECT COUNT(*) FROM sys.check_constraints WHERE parent_object_id IN (@bewertung, @historie)
         AND is_disabled = 0 AND is_not_trusted = 0) = 5
    AND (SELECT COUNT(*) FROM sys.foreign_keys WHERE parent_object_id IN (@bewertung, @historie)
         AND is_disabled = 0 AND is_not_trusted = 0) = 3
    SELECT N'R06';
ELSE SELECT N'Unbekannt';
"@
        [void]$abfrage.Parameters.AddWithValue('@Ziel', $Datenbank)
        [void]$abfrage.Parameters.AddWithValue('@Server', $SqlServer)
        [void]$abfrage.Parameters.AddWithValue('@Guid', $DatenbankGuid)
        $schemaDb = $abfrage.ExecuteScalar()
    } finally { $abfrage.Dispose() }
} finally { $verbindung.Dispose() }
if ($schemaDb -cne $schema) { throw "Inkompatibel: Programm erwartet $schema, Datenbank hat $schemaDb." }
if ($NurPruefen) { Write-Output "Kompatibel: Programm $schema und $Datenbank."; return }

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
if ($Testbereitstellung) {
    $launcher = Join-Path $neu 'Ordinata_starten.bat'
    $starttext = [IO.File]::ReadAllText($launcher)
    $regel = 'if not defined ORDINATA_KONFIGURATION set "ORDINATA_KONFIGURATION=%PROG_DIR%..\betrieb\config\ordinata.properties"'
    if (!$starttext.Contains($regel)) { throw 'Testziel kann nicht an seine feste Konfiguration gebunden werden.' }
    $starttext = $starttext.Replace($regel,
        'set "ORDINATA_KONFIGURATION=%PROG_DIR%..\..\..\..\betrieb\tmp-r06\ordinata-tmp-r06.properties"')
    [IO.File]::WriteAllText($launcher, $starttext, [Text.UTF8Encoding]::new($false))
}
# ORD-R11: PDF-Handbuecher aus app\Postverordnungen\handbuch nach <programm>\Handbuecher (Hilfemenue).
New-Item -ItemType Directory -Path (Join-Path $neu 'Handbuecher') | Out-Null
foreach ($pdf in 'Ordinata_Benutzerhandbuch.pdf', 'Ordinata_Technisches_Handbuch.pdf') {
    $quellePdf = Join-Path $appDir "handbuch\$pdf"
    if (-not (Test-Path -LiteralPath $quellePdf -PathType Leaf)) {
        throw "Handbuch fehlt: $quellePdf`nDie Bereitstellung wird ohne Aenderung abgebrochen."
    }
    Copy-Item -LiteralPath $quellePdf -Destination (Join-Path $neu "Handbuecher\$pdf")
}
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
