package de.kluecki.ordinata.security;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Liest einen generischen Eintrag (CRED_TYPE_GENERIC) aus der Windows-
 * Anmeldeinformationsverwaltung ueber CredReadW/CredFree (Advapi32).
 *
 * <p>jna-platform 5.17.0 enthaelt keine Abbildung der Credential-API; die
 * Funktionen werden daher hier direkt ueber JNA-Kern angebunden. Der Eintrag
 * wird vom Auftraggeber z. B. mit
 * {@code cmdkey /generic:Ordinata/QuellenDB/Ordinata_Pruefung /user:Ordinata_Pruefung /pass}
 * angelegt (Passwortabfrage, nicht in der Kommandozeile).</p>
 */
public final class WindowsAnmeldeinformationen implements ZugangsdatenQuelle {

    static final int CRED_TYPE_GENERIC = 1;
    static final int ERROR_NOT_FOUND = 1168;

    interface CredApi extends StdCallLibrary {
        boolean CredRead(String targetName, int type, int flags, PointerByReference credential);

        void CredFree(Pointer buffer);
    }

    /** Abbildung von CREDENTIALW (wincred.h). */
    @Structure.FieldOrder({"Flags", "Type", "TargetName", "Comment", "LastWrittenLow", "LastWrittenHigh",
            "CredentialBlobSize", "CredentialBlob", "Persist", "AttributeCount", "Attributes",
            "TargetAlias", "UserName"})
    public static class Credential extends Structure {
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

        public Credential(Pointer p) {
            super(p);
            read();
        }
    }

    private static volatile CredApi api;

    private static CredApi api() {
        CredApi a = api;
        if (a == null) {
            synchronized (WindowsAnmeldeinformationen.class) {
                if (api == null) {
                    api = Native.load("Advapi32", CredApi.class, W32APIOptions.UNICODE_OPTIONS);
                }
                a = api;
            }
        }
        return a;
    }

    @Override
    public Zugangsdaten lese(String ziel) {
        if (!System.getProperty("os.name", "").toLowerCase().startsWith("windows")) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN,
                    "Die Windows-Anmeldeinformationsverwaltung ist nur unter Windows verfuegbar.");
        }
        PointerByReference ref = new PointerByReference();
        boolean ok;
        try {
            ok = api().CredRead(ziel, CRED_TYPE_GENERIC, 0, ref);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN,
                    "Zugriff auf die Windows-Anmeldeinformationsverwaltung nicht moeglich.", e);
        }
        if (!ok) {
            int fehler = Native.getLastError();
            if (fehler == ERROR_NOT_FOUND) {
                throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN,
                        "Kein Eintrag '" + ziel + "' in der Windows-Anmeldeinformationsverwaltung "
                                + "(generische Anmeldeinformation). Bitte vom Auftraggeber anlegen lassen.");
            }
            throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN,
                    "Eintrag '" + ziel + "' nicht lesbar (Windows-Fehler " + fehler + ").");
        }
        Pointer zeiger = ref.getValue();
        byte[] bytes = null;
        char[] passwort = null;
        try {
            Credential c = new Credential(zeiger);
            if (c.UserName == null) {
                throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN,
                        "Eintrag '" + ziel + "' enthaelt keinen Anmeldenamen.");
            }
            String anmeldung = c.UserName.getWideString(0);
            if (c.CredentialBlob == null || c.CredentialBlobSize <= 0 || c.CredentialBlobSize % 2 != 0) {
                throw new SicherheitsAusnahme(SicherheitsAusnahme.Art.ZUGANGSDATEN,
                        "Eintrag '" + ziel + "' enthaelt kein gueltiges Passwort.");
            }
            bytes = c.CredentialBlob.getByteArray(0, c.CredentialBlobSize);
            CharBuffer cb = StandardCharsets.UTF_16LE.decode(ByteBuffer.wrap(bytes));
            passwort = Arrays.copyOfRange(cb.array(), cb.position(), cb.limit());
            Arrays.fill(cb.array(), '\0');
            return new Zugangsdaten(anmeldung, passwort);
        } finally {
            if (bytes != null) {
                Arrays.fill(bytes, (byte) 0);
            }
            if (passwort != null) {
                Arrays.fill(passwort, '\0');
            }
            api().CredFree(zeiger);
        }
    }
}
