package com.regmd.crypto;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;

/**
 * Ephemeral X25519 ECDH key exchange + AES-256-GCM authenticated encryption
 * bound to a per-connection challenge nonce.
 */
public final class PacketCrypto {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;

    private PacketCrypto() {
    }

    public static byte[] randomChallenge() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    public static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("X25519");
            return kpg.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("X25519 key generation failed", e);
        }
    }

    public static SecretKey deriveSessionKey(PrivateKey localPrivateKey, byte[] remotePublicKeyBytes, byte[] challenge) {
        try {
            KeyFactory kf = KeyFactory.getInstance("X25519");
            PublicKey remotePublic = kf.generatePublic(new X509EncodedKeySpec(remotePublicKeyBytes));

            KeyAgreement agreement = KeyAgreement.getInstance("X25519");
            agreement.init(localPrivateKey);
            agreement.doPhase(remotePublic, true);
            byte[] sharedSecret = agreement.generateSecret();

            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            sha256.update(sharedSecret);
            sha256.update(challenge);
            byte[] aesKeyBytes = sha256.digest();
            return new SecretKeySpec(aesKeyBytes, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("Session key derivation failed", e);
        }
    }

    public static byte[] encrypt(SecretKey key, byte[] plaintext) {
        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext);

            byte[] out = new byte[GCM_IV_LENGTH + ciphertext.length];
            System.arraycopy(iv, 0, out, 0, GCM_IV_LENGTH);
            System.arraycopy(ciphertext, 0, out, GCM_IV_LENGTH, ciphertext.length);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("AES-GCM encryption failed", e);
        }
    }

    public static byte[] decrypt(SecretKey key, byte[] encrypted) {
        try {
            if (encrypted == null || encrypted.length <= GCM_IV_LENGTH) {
                throw new IllegalArgumentException("Invalid encrypted payload");
            }
            byte[] iv = new byte[GCM_IV_LENGTH];
            System.arraycopy(encrypted, 0, iv, 0, GCM_IV_LENGTH);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return cipher.doFinal(encrypted, GCM_IV_LENGTH, encrypted.length - GCM_IV_LENGTH);
        } catch (Exception e) {
            throw new IllegalStateException("AES-GCM decryption failed", e);
        }
    }
}
