package pl.schoolalarm.mobile.session;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Private, authenticated ciphertext; the AES key never leaves Android Keystore. */
public final class SecureSessionStore {
    private static final String ALIAS = "school_alarm_session_v1";
    private static final String PREFERENCES = "school_alarm_credentials_v1";
    private static final int MAX_BYTES = 512 * 1024;

    private SecureSessionStore() { }

    public static synchronized String read(Context context, String name) {
        String encoded = preferences(context).getString(name, null);
        if (encoded == null) return null;
        try {
            String[] parts = encoded.split(":", -1);
            if (parts.length != 3 || !"v1".equals(parts[0]) || encoded.length() > MAX_BYTES * 2) {
                throw new IllegalArgumentException("Unsupported credential envelope");
            }
            byte[] iv = Base64.decode(parts[1], Base64.NO_WRAP);
            if (iv.length != 12) throw new IllegalArgumentException("Invalid credential envelope");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(Base64.decode(parts[2], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception failure) {
            // Never include ciphertext, plaintext, or platform exception messages in diagnostics.
            throw new IllegalStateException("Stored credentials could not be read");
        }
    }

    public static synchronized void write(Context context, String name, String value) {
        if (value == null) {
            remove(context, name);
            return;
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Credential envelope is too large");
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
            String encoded = "v1:" + Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(cipher.doFinal(bytes), Base64.NO_WRAP);
            if (!preferences(context).edit().putString(name, encoded).commit()) {
                throw new IllegalStateException("Credential storage failed");
            }
        } catch (Exception failure) {
            throw new IllegalStateException("Credentials could not be saved");
        }
    }

    public static synchronized void remove(Context context, String name) {
        if (!preferences(context).edit().remove(name).commit()) {
            throw new IllegalStateException("Credentials could not be removed");
        }
    }

    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(false)
                .build());
        return generator.generateKey();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
