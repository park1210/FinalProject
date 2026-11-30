package com.example.photoviewer;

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

/** Stores the DRF token encrypted with an Android Keystore AES-GCM key.
 * Does not store the player's password. API 23+ (this project minSdk=24).
 */
public final class GameAuthStore {
    private static final String PREFS = "game_secure_auth";
    private static final String KEY_ALIAS = "game_player_token_aes_v1";
    private static final String SERVER = "server";
    private static final String CIPHERTEXT = "encrypted_token";
    private static final String IV = "iv";
    private static final String DEFAULT_SERVER = "http://10.0.2.2:8000";

    private GameAuthStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String normalize(String url) {
        return url == null ? "" : url.trim().replaceAll("/+$", "");
    }

    public static String getServer(Context context) {
        return prefs(context).getString(SERVER, DEFAULT_SERVER);
    }

    public static void setServer(Context context, String server) {
        prefs(context).edit().putString(SERVER, normalize(server)).apply();
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null)).getSecretKey();
        }
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }

    public static void save(Context context, String server, String token) throws Exception {
        if (token == null || token.trim().isEmpty()) throw new IllegalArgumentException("Empty token");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] encrypted = cipher.doFinal(token.trim().getBytes(StandardCharsets.UTF_8));
        prefs(context).edit()
                .putString(SERVER, normalize(server))
                .putString(CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(IV, Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .commit();
    }

    /** Returns null on missing, mismatched server, or invalidated Keystore key. */
    public static String tokenFor(Context context, String server) {
        SharedPreferences p = prefs(context);
        if (!normalize(server).equals(normalize(p.getString(SERVER, "")))) return null;
        String ciphertext = p.getString(CIPHERTEXT, null);
        String iv = p.getString(IV, null);
        if (ciphertext == null || iv == null) return null;
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(),
                    new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            byte[] plain = cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            // An old backup or invalidated device key must never return stale credentials.
            clearToken(context);
            return null;
        }
    }

    public static void clearToken(Context context) {
        prefs(context).edit().remove(CIPHERTEXT).remove(IV).commit();
    }
}
