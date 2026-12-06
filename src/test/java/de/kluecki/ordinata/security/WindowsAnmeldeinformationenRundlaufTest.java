package de.kluecki.ordinata.security;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Rundlauf: Ein temporaerer, nur fuer die Sitzung gueltiger generischer Eintrag mit
 * bekanntem DUMMY-Passwort wird wie von cmdkey (UTF-16LE ohne Endnull) angelegt,
 * ueber {@link WindowsAnmeldeinformationen} gelesen, verglichen und sofort geloescht.
 * Der produktive Eintrag wird nicht beruehrt.
 */
class WindowsAnmeldeinformationenRundlaufTest {

    interface CredSchreiben extends StdCallLibrary {
        CredSchreiben API = Native.load("Advapi32", CredSchreiben.class, W32APIOptions.UNICODE_OPTIONS);

        boolean CredWrite(Eintrag credential, int flags);

        boolean CredDelete(String targetName, int type, int flags);
    }

    @Structure.FieldOrder({"Flags", "Type", "TargetName", "Comment", "LastWrittenLow", "LastWrittenHigh",
            "CredentialBlobSize", "CredentialBlob", "Persist", "AttributeCount", "Attributes",
            "TargetAlias", "UserName"})
    public static class Eintrag extends Structure {
        public int Flags;
        public int Type;
        public Pointer TargetName;
        public Pointer Comment;
        public int LastWrittenLow;
        public int LastWrittenHigh;
        public int CredentialBlobSize;
        public Pointer CredentialBlob;
        public int Persist;
        public int AttributeCount;
        public Pointer Attributes;
        public Pointer TargetAlias;
        public Pointer UserName;
    }

    private static Memory breit(String s) {
        Memory m = new Memory((s.length() + 1L) * 2);
        m.setWideString(0, s);
        return m;
    }

    @ParameterizedTest
    @ValueSource(strings = {"Dummy-Pass1234", "Ae%^!&;{}=x y\"", "Umlaut-ÄÖÜß-€§"})
    void gespeichertesPasswortWirdBitgenauGelesen(String dummyPasswort) {
        Assumptions.assumeTrue(System.getProperty("os.name", "").toLowerCase().startsWith("windows"));
        String ziel = "Ordinata/SEC-01-Rundlauf/" + UUID.randomUUID();
        byte[] blob = dummyPasswort.getBytes(StandardCharsets.UTF_16LE);
        Memory blobSpeicher = new Memory(blob.length);
        blobSpeicher.write(0, blob, 0, blob.length);

        Eintrag e = new Eintrag();
        e.Type = WindowsAnmeldeinformationen.CRED_TYPE_GENERIC;
        e.TargetName = breit(ziel);
        e.UserName = breit("Rundlauf_Test");
        e.CredentialBlobSize = blob.length;
        e.CredentialBlob = blobSpeicher;
        e.Persist = 1; // CRED_PERSIST_SESSION: endet spaetestens mit der Abmeldung
        assertTrue(CredSchreiben.API.CredWrite(e, 0), "Temporaerer Testeintrag konnte nicht angelegt werden");
        try {
            Zugangsdaten z = new WindowsAnmeldeinformationen().lese(ziel);
            assertEquals("Rundlauf_Test", z.anmeldung());
            assertArrayEquals(dummyPasswort.toCharArray(), z.passwortKopie());
        } finally {
            assertTrue(CredSchreiben.API.CredDelete(ziel, WindowsAnmeldeinformationen.CRED_TYPE_GENERIC, 0),
                    "Temporaerer Testeintrag konnte nicht geloescht werden");
        }
    }
}
