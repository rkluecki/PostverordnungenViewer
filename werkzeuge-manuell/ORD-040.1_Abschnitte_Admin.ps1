# ORD-040.1: Migration bzw. Ruecknahme der Abschnittsebene. Alle Ziele werden explizit uebergeben.
# Produktiv nur nach gesonderter Freigabe durch Ronald (-ProduktivFreigegeben), Datensicherung und Pruefung P19-P22.
# Alle Ordinata-Fenster vorher schliessen. ORD-040.1a (B2): Das Skript uebernimmt dieselbe Instanzsperre wie das Programm
# (Schreibjournal#sperreSetzen: <GUID>.sperre, exklusive Sperre auf Byte 0) und haelt sie bis nach dem Ende der Transaktion.
# Die Sperrdatei wird bei Bedarf atomar angelegt und nie geloescht; massgeblich ist die Sperre, nicht das Vorhandensein.
# Ohne erhoehte Rechte starten: Eine erhoeht angelegte Sperrdatei koennte das Programm spaeter nicht oeffnen.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Server,
    [Parameter(Mandatory)][ValidateSet('QuellenDB','QuellenDB_TMP_R06')][string]$Datenbank,
    [Parameter(Mandatory)][guid]$DatenbankGuid,
    [Parameter(Mandatory)][ValidateSet('Migration','Ruecknahme')][string]$Aktion,
    [switch]$ProduktivFreigegeben
)
$ErrorActionPreference = 'Stop'
$produktivGuid = [guid]'EDD25FC7-A58A-4D81-9B3F-33049090C499'
if (($Datenbank -ceq 'QuellenDB' -or $DatenbankGuid -eq $produktivGuid) -and -not $ProduktivFreigegeben) {
    throw 'Produktivziel: nur nach gesonderter Freigabe mit -ProduktivFreigegeben.'
}
$skript = if ($Aktion -eq 'Migration') { 'ORD-040.1_Abschnitte_Admin.sql' } else { 'ORD-040.1_Abschnitte_Ruecknahme_Admin.sql' }
$builder = New-Object System.Data.SqlClient.SqlConnectionStringBuilder
$builder['Data Source'] = $Server
$builder['Initial Catalog'] = $Datenbank
$builder['Integrated Security'] = $true
$builder['Encrypt'] = $true
$builder['TrustServerCertificate'] = $true
$builder['Pooling'] = $false
$konto = New-Object Security.Principal.WindowsPrincipal ([Security.Principal.WindowsIdentity]::GetCurrent())
if ($konto.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    throw 'Bitte ohne "Als Administrator" starten (Zugriff auf die Sperrdatei). Nichts wurde geaendert.'
}
if (-not $env:ProgramData) { throw 'Sperrordner nicht bestimmbar (ProgramData fehlt). Nichts wurde geaendert.' }
$sperrordner = Join-Path $env:ProgramData 'Ordinata\Schreibsperre'
$sperrdatei = Join-Path $sperrordner "$($DatenbankGuid.ToString('D').ToLowerInvariant()).sperre"
$sperre = $null
$verbindung = New-Object System.Data.SqlClient.SqlConnection $builder.ConnectionString
try {
    $verbindung.Open()
    # Ziel zuerst bestaetigen, damit fuer eine falsche GUID keine Sperrdatei entsteht (das SQL-Skript prueft erneut)
    $pruefung = $verbindung.CreateCommand()
    $pruefung.CommandText = 'SELECT CONVERT(varchar(36), database_guid) FROM sys.database_recovery_status WHERE database_id = DB_ID()'
    if ([string]$pruefung.ExecuteScalar() -ne $DatenbankGuid.ToString('D')) { throw 'Zielidentitaet weicht ab. Nichts wurde geaendert.' }
    $pruefung.Dispose()
    try {
        [void][IO.Directory]::CreateDirectory($sperrordner)
        $sperre = [IO.File]::Open($sperrdatei, [IO.FileMode]::OpenOrCreate, [IO.FileAccess]::Write, [IO.FileShare]::ReadWrite)
        $sperre.Lock(0, 1)
    } catch {
        throw "Instanzsperre nicht uebernommen: Eine schreibende Ordinata-Instanz ist geoeffnet oder die Sperrdatei ist nicht zugaenglich. Nichts wurde geaendert. ($($_.Exception.Message))"
    }
    $befehl = $verbindung.CreateCommand()
    try {
        $befehl.CommandText = [IO.File]::ReadAllText((Join-Path $PSScriptRoot $skript), [Text.Encoding]::UTF8)
        $befehl.CommandTimeout = 120
        [void]$befehl.Parameters.AddWithValue('@Server', $Server)
        [void]$befehl.Parameters.AddWithValue('@Ziel', $Datenbank)
        [void]$befehl.Parameters.AddWithValue('@Guid', $DatenbankGuid)
        $befehl.ExecuteScalar()
    } finally { $befehl.Dispose() }
} finally {
    $verbindung.Dispose()
    if ($sperre) { $sperre.Dispose() }
}
