<#
  Ordinata – Zugangsdaten in der Windows-Anmeldeinformationsverwaltung pruefen bzw. neu speichern
  (ORD-SEC-01, Fehleranalyse 18456)

  Aufruf (PowerShell, als normaler Benutzer):
    powershell -ExecutionPolicy Bypass -File Zugangsdaten-Ordinata.ps1 -Aktion Pruefen
    powershell -ExecutionPolicy Bypass -File Zugangsdaten-Ordinata.ps1 -Aktion Speichern

  - Das Passwort wird verdeckt abgefragt und nie angezeigt, protokolliert oder in eine Datei geschrieben.
  - Pruefen: vergleicht die Eingabe mit dem gespeicherten Eintrag und meldet nur "identisch" bzw.
    "abweichend" (Laengen, erste abweichende Stelle).
  - Speichern: legt den generischen Eintrag neu an (zweifache Eingabe). Kein Shell-Umdeuten von
    Sonderzeichen wie ^ % ! & $ ` (Problem bei cmdkey /pass:WERT in der Kommandozeile).
#>
param(
    [ValidateSet('Pruefen', 'Speichern')] [string] $Aktion = 'Pruefen',
    [string] $Ziel = 'Ordinata/QuellenDB/Ordinata_Pruefung',
    [string] $Benutzer = 'Ordinata_Pruefung'
)

Add-Type -TypeDefinition @'
using System; using System.Runtime.InteropServices;
public static class OrdinataCred {
  [StructLayout(LayoutKind.Sequential, CharSet=CharSet.Unicode)]
  struct CREDENTIAL { public int Flags; public int Type; public IntPtr TargetName; public IntPtr Comment; public long LastWritten;
    public int CredentialBlobSize; public IntPtr CredentialBlob; public int Persist; public int AttributeCount; public IntPtr Attributes;
    public IntPtr TargetAlias; public IntPtr UserName; }
  [DllImport("Advapi32.dll", EntryPoint="CredReadW", CharSet=CharSet.Unicode, SetLastError=true)] static extern bool CredRead(string t, int type, int f, out IntPtr c);
  [DllImport("Advapi32.dll", EntryPoint="CredWriteW", CharSet=CharSet.Unicode, SetLastError=true)] static extern bool CredWrite(ref CREDENTIAL c, int f);
  [DllImport("Advapi32.dll")] static extern void CredFree(IntPtr c);

  public static string Vergleiche(string ziel, IntPtr eingabe, int eingabeLaenge) {
    IntPtr p; if (!CredRead(ziel, 1, 0, out p)) return "Kein Eintrag '" + ziel + "' gefunden (Fehler " + Marshal.GetLastWin32Error() + ").";
    try {
      CREDENTIAL c = (CREDENTIAL)Marshal.PtrToStructure(p, typeof(CREDENTIAL));
      int gespeichert = c.CredentialBlobSize / 2; int n = Math.Min(gespeichert, eingabeLaenge); int erste = -1;
      for (int i = 0; i < n; i++) { if (Marshal.ReadInt16(c.CredentialBlob, i * 2) != Marshal.ReadInt16(eingabe, i * 2)) { erste = i + 1; break; } }
      string benutzer = Marshal.PtrToStringUni(c.UserName);
      if (erste < 0 && gespeichert == eingabeLaenge) return "IDENTISCH. Gespeicherter Benutzer: " + benutzer + ".";
      if (erste < 0) erste = n + 1;
      return "ABWEICHEND. Laenge gespeichert: " + gespeichert + ", Laenge Eingabe: " + eingabeLaenge + ", erste abweichende Stelle: " + erste + ". Benutzer: " + benutzer + ".";
    } finally { CredFree(p); }
  }

  public static string Speichere(string ziel, string benutzer, IntPtr eingabe, int eingabeLaenge) {
    CREDENTIAL c = new CREDENTIAL(); c.Type = 1; c.Persist = 2; // CRED_PERSIST_LOCAL_MACHINE
    c.TargetName = Marshal.StringToCoTaskMemUni(ziel); c.UserName = Marshal.StringToCoTaskMemUni(benutzer);
    c.CredentialBlobSize = eingabeLaenge * 2; c.CredentialBlob = eingabe;
    try { return CredWrite(ref c, 0) ? "Eintrag '" + ziel + "' gespeichert." : "Speichern fehlgeschlagen (Fehler " + Marshal.GetLastWin32Error() + ")."; }
    finally { Marshal.FreeCoTaskMem(c.TargetName); Marshal.FreeCoTaskMem(c.UserName); }
  }
}
'@

function Use-Unicode([Security.SecureString] $s, [scriptblock] $aktion) {
    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToGlobalAllocUnicode($s)
    try { & $aktion $ptr $s.Length } finally { [Runtime.InteropServices.Marshal]::ZeroFreeGlobalAllocUnicode($ptr) }
}

if ($Aktion -eq 'Pruefen') {
    $s = Read-Host "Passwort fuer $Benutzer (verdeckt)" -AsSecureString
    Use-Unicode $s { param($p, $n) [OrdinataCred]::Vergleiche($Ziel, $p, $n) }
} else {
    $s1 = Read-Host "Neues Passwort fuer $Benutzer (verdeckt)" -AsSecureString
    $s2 = Read-Host 'Wiederholung (verdeckt)' -AsSecureString
    $gleich = Use-Unicode $s1 { param($p1, $n1)
        Use-Unicode $s2 { param($p2, $n2)
            if ($n1 -ne $n2) { return $false }
            for ($i = 0; $i -lt $n1; $i++) { if ([Runtime.InteropServices.Marshal]::ReadInt16($p1, $i * 2) -ne [Runtime.InteropServices.Marshal]::ReadInt16($p2, $i * 2)) { return $false } }
            return $true } }
    if (-not $gleich) { Write-Host 'Eingaben stimmen nicht ueberein. Nichts gespeichert.'; exit 1 }
    Use-Unicode $s1 { param($p, $n) [OrdinataCred]::Speichere($Ziel, $Benutzer, $p, $n) }
}
