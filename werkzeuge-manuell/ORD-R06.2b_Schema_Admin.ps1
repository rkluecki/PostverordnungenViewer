# Saemtliche Ziele und Benutzer werden explizit uebergeben; die SQL-Bindung erfolgt ohne Textsubstitution.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Server,
    [Parameter(Mandatory)][string]$Datenbank,
    [Parameter(Mandatory)][guid]$DatenbankGuid,
    [Parameter(Mandatory)][string]$Lesen,
    [Parameter(Mandatory)][string]$Schreiben,
    [Parameter(Mandatory)][ValidateSet('Erweitern','RuecknahmeVorNutzung')][string]$Aktion
)
$ErrorActionPreference = 'Stop'
if ($Datenbank -cnotin @('QuellenDB','QuellenDB_TMP_R06')) { throw 'Unzulaessige Datenbank.' }
$skript = if ($Aktion -eq 'Erweitern') {
    'ORD-R06.2_OcrArbeitsdaten_Admin.sql'
} else {
    'ORD-R06.2b_OcrArbeitsdaten_Ruecknahme_Admin.sql'
}
$builder = New-Object System.Data.SqlClient.SqlConnectionStringBuilder
$builder['Data Source'] = $Server
$builder['Initial Catalog'] = $Datenbank
$builder['Integrated Security'] = $true
$builder['Encrypt'] = $true
$builder['TrustServerCertificate'] = $true
$builder['Pooling'] = $false
$verbindung = New-Object System.Data.SqlClient.SqlConnection $builder.ConnectionString
try {
    $verbindung.Open()
    $befehl = $verbindung.CreateCommand()
    try {
        $befehl.CommandText = [IO.File]::ReadAllText((Join-Path $PSScriptRoot $skript))
        $befehl.CommandTimeout = 60
        [void]$befehl.Parameters.AddWithValue('@Server', $Server)
        [void]$befehl.Parameters.AddWithValue('@Ziel', $Datenbank)
        [void]$befehl.Parameters.AddWithValue('@Guid', $DatenbankGuid)
        [void]$befehl.Parameters.AddWithValue('@Lesen', $Lesen)
        [void]$befehl.Parameters.AddWithValue('@Schreiben', $Schreiben)
        $befehl.ExecuteScalar()
    } finally { $befehl.Dispose() }
} finally { $verbindung.Dispose() }
