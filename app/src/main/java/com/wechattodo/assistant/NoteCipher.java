package com.wechattodo.assistant;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class NoteCipher {
    private final SecretKey key;
    private NoteCipher(SecretKey key) { this.key = key; }

    static synchronized NoteCipher open(String alias, boolean create) {
        try {
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            SecretKey key = (SecretKey) store.getKey(alias, null);
            if (key == null) {
                if (!create || store.containsAlias(alias)) throw new GeneralSecurityException("Missing note key");
                KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
                generator.init(new KeyGenParameterSpec.Builder(alias,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256).build());
                key = generator.generateKey();
            }
            return new NoteCipher(key);
        } catch (GeneralSecurityException | java.io.IOException error) {
            throw new IllegalStateException("Note key unavailable", error);
        }
    }

    private byte[] context(long id, String field) {
        return ("notes.v1/" + id + "/" + field).getBytes(StandardCharsets.UTF_8);
    }

    byte[] seal(long id, String field, String text) {
        return encrypt(id,field,text.getBytes(StandardCharsets.UTF_8));
    }

    byte[] encrypt(long id,String field,byte[] plain) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            cipher.updateAAD(context(id, field));
            byte[] iv = cipher.getIV();
            if (iv.length != 12) throw new GeneralSecurityException("Unexpected nonce length");
            byte[] data = cipher.doFinal(plain);
            return ByteBuffer.allocate(12 + data.length).put(iv).put(data).array();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Cannot encrypt note", error);
        }
    }

    String read(long id, String field, byte[] data) {
        return new String(decrypt(id,field,data),StandardCharsets.UTF_8);
    }

    byte[] decrypt(long id,String field,byte[] data) {
        if (data == null || data.length < 28) throw new IllegalStateException("Invalid note");
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, data, 0, 12));
            cipher.updateAAD(context(id, field));
            return cipher.doFinal(data, 12, data.length - 12);
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Cannot authenticate note", error);
        }
    }
}
