package com.emobility.applet;

import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.MessageDigest;
import javacard.security.RSAPrivateCrtKey;
import javacard.security.RSAPublicKey;
import javacard.security.RandomData;
import javacard.security.Signature;
import javacardx.crypto.Cipher;

/**
 * On-Card cryptographic services for Java Card 3.0.4 Classic:
 * - SHA-256 KEK derivation from PIN/PUK + 16-byte random salt
 * - AES-128 Key Wrapping of random 16-byte Master Key (MK)
 * - Transient RAM-only MK (TYPE_AES_TRANSIENT_DESELECT)
 * - AES-128-CBC + on-card PKCS#7 padding for profile and chunked avatar
 * - RSA-1024 CRT key pair + ALG_RSA_SHA_PKCS1 transaction receipt signing
 */
public final class CryptoManager {
    private static final short WRAP_SNAP_LEN = (short) 48; // 16 salt + 16 iv + 16 wrapped

    private final MessageDigest sha256;
    private final Cipher aesCbc;
    private final RandomData rng;
    private final Signature rsaSigner;
    private final KeyPair rsaKeyPair;

    private final AESKey transientMk;
    private final AESKey transientKek;

    // Persistent wrapped Master Key blobs (plaintext MK is NEVER stored in EEPROM)
    private final byte[] pinSalt;
    private final byte[] pinIv;
    private final byte[] wrappedMkByPin;

    private final byte[] pukSalt;
    private final byte[] pukIv;
    private final byte[] wrappedMkByPuk;

    // Transient work buffers (cleared automatically on deselect)
    private final byte[] digestBuf;
    private final byte[] mkScratch;
    private final byte[] padScratch;
    private final byte[] wrapSnap;

    public CryptoManager() {
        this.sha256 = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        this.aesCbc = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
        this.rng = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        this.rsaSigner = Signature.getInstance(Signature.ALG_RSA_SHA_PKCS1, false);
        this.rsaKeyPair = new KeyPair(KeyPair.ALG_RSA_CRT, KeyBuilder.LENGTH_RSA_1024);

        this.transientMk = (AESKey) KeyBuilder.buildKey(
                KeyBuilder.TYPE_AES_TRANSIENT_DESELECT, KeyBuilder.LENGTH_AES_128, false);
        this.transientKek = (AESKey) KeyBuilder.buildKey(
                KeyBuilder.TYPE_AES_TRANSIENT_DESELECT, KeyBuilder.LENGTH_AES_128, false);

        this.pinSalt = new byte[ApduConstants.AES_KEY_LEN];
        this.pinIv = new byte[ApduConstants.AES_BLOCK_LEN];
        this.wrappedMkByPin = new byte[ApduConstants.AES_KEY_LEN];

        this.pukSalt = new byte[ApduConstants.AES_KEY_LEN];
        this.pukIv = new byte[ApduConstants.AES_BLOCK_LEN];
        this.wrappedMkByPuk = new byte[ApduConstants.AES_KEY_LEN];

        this.digestBuf = JCSystem.makeTransientByteArray((short) 32, JCSystem.CLEAR_ON_DESELECT);
        this.mkScratch = JCSystem.makeTransientByteArray(ApduConstants.AES_KEY_LEN, JCSystem.CLEAR_ON_DESELECT);
        this.padScratch = JCSystem.makeTransientByteArray((short) 224, JCSystem.CLEAR_ON_DESELECT);
        this.wrapSnap = JCSystem.makeTransientByteArray(WRAP_SNAP_LEN, JCSystem.CLEAR_ON_DESELECT);
    }

    public void generateRandom(byte[] out, short off, short len) {
        rng.generateData(out, off, len);
    }

    private void deriveKek(byte[] secret, short sOff, short sLen, byte[] salt, short saltOff) {
        sha256.reset();
        sha256.update(secret, sOff, sLen);
        sha256.doFinal(salt, saltOff, ApduConstants.AES_KEY_LEN, digestBuf, (short) 0);
        transientKek.setKey(digestBuf, (short) 0);
        Util.arrayFillNonAtomic(digestBuf, (short) 0, (short) 32, (byte) 0);
    }

    /**
     * Initializes random Master Key, wraps it under both PIN and PUK, and generates RSA-1024 keypair.
     * Leaves transientMk unlocked for immediate post-issuance profile/avatar setup during issuance session.
     */
    public void initNewKeys(byte[] pin, short pinOff, short pinLen, byte[] puk, short pukOff, short pukLen) {
        rng.generateData(mkScratch, (short) 0, ApduConstants.AES_KEY_LEN);
        rng.generateData(pinSalt, (short) 0, ApduConstants.AES_KEY_LEN);
        rng.generateData(pinIv, (short) 0, ApduConstants.AES_BLOCK_LEN);
        rng.generateData(pukSalt, (short) 0, ApduConstants.AES_KEY_LEN);
        rng.generateData(pukIv, (short) 0, ApduConstants.AES_BLOCK_LEN);

        // Wrap MK by PIN
        deriveKek(pin, pinOff, pinLen, pinSalt, (short) 0);
        aesCbc.init(transientKek, Cipher.MODE_ENCRYPT, pinIv, (short) 0, ApduConstants.AES_BLOCK_LEN);
        aesCbc.doFinal(mkScratch, (short) 0, ApduConstants.AES_KEY_LEN, wrappedMkByPin, (short) 0);
        transientKek.clearKey();

        // Wrap MK by PUK
        deriveKek(puk, pukOff, pukLen, pukSalt, (short) 0);
        aesCbc.init(transientKek, Cipher.MODE_ENCRYPT, pukIv, (short) 0, ApduConstants.AES_BLOCK_LEN);
        aesCbc.doFinal(mkScratch, (short) 0, ApduConstants.AES_KEY_LEN, wrappedMkByPuk, (short) 0);
        transientKek.clearKey();

        // Load MK into transient RAM and scrub raw scratch bytes
        transientMk.setKey(mkScratch, (short) 0);
        Util.arrayFillNonAtomic(mkScratch, (short) 0, ApduConstants.AES_KEY_LEN, (byte) 0);

        // Generate RSA-1024 CRT key pair on chip
        rsaKeyPair.genKeyPair();
    }

    public void unwrapWithPin(byte[] pin, short pinOff, short pinLen) {
        deriveKek(pin, pinOff, pinLen, pinSalt, (short) 0);
        aesCbc.init(transientKek, Cipher.MODE_DECRYPT, pinIv, (short) 0, ApduConstants.AES_BLOCK_LEN);
        aesCbc.doFinal(wrappedMkByPin, (short) 0, ApduConstants.AES_KEY_LEN, mkScratch, (short) 0);
        transientKek.clearKey();
        transientMk.setKey(mkScratch, (short) 0);
        Util.arrayFillNonAtomic(mkScratch, (short) 0, ApduConstants.AES_KEY_LEN, (byte) 0);
    }

    public void unwrapWithPuk(byte[] puk, short pukOff, short pukLen) {
        deriveKek(puk, pukOff, pukLen, pukSalt, (short) 0);
        aesCbc.init(transientKek, Cipher.MODE_DECRYPT, pukIv, (short) 0, ApduConstants.AES_BLOCK_LEN);
        aesCbc.doFinal(wrappedMkByPuk, (short) 0, ApduConstants.AES_KEY_LEN, mkScratch, (short) 0);
        transientKek.clearKey();
        transientMk.setKey(mkScratch, (short) 0);
        Util.arrayFillNonAtomic(mkScratch, (short) 0, ApduConstants.AES_KEY_LEN, (byte) 0);
    }

    public void saveKeyWrapSnapshot() {
        Util.arrayCopyNonAtomic(pinSalt, (short) 0, wrapSnap, (short) 0, (short) 16);
        Util.arrayCopyNonAtomic(pinIv, (short) 0, wrapSnap, (short) 16, (short) 16);
        Util.arrayCopyNonAtomic(wrappedMkByPin, (short) 0, wrapSnap, (short) 32, (short) 16);
    }

    public void restoreKeyWrapSnapshot() {
        Util.arrayCopyNonAtomic(wrapSnap, (short) 0, pinSalt, (short) 0, (short) 16);
        Util.arrayCopyNonAtomic(wrapSnap, (short) 16, pinIv, (short) 0, (short) 16);
        Util.arrayCopyNonAtomic(wrapSnap, (short) 32, wrappedMkByPin, (short) 0, (short) 16);
    }

    /**
     * Re-wraps the already-unlocked transient MK under a new PIN using fresh random salt and IV.
     * Caller wraps this inside an atomic transaction.
     */
    public void rewrapPinWithTransientMk(byte[] newPin, short off, short len) {
        if (!transientMk.isInitialized()) {
            ISOException.throwIt(ApduConstants.SW_AUTH_REQUIRED);
        }
        transientMk.getKey(mkScratch, (short) 0);
        rng.generateData(pinSalt, (short) 0, ApduConstants.AES_KEY_LEN);
        rng.generateData(pinIv, (short) 0, ApduConstants.AES_BLOCK_LEN);

        deriveKek(newPin, off, len, pinSalt, (short) 0);
        aesCbc.init(transientKek, Cipher.MODE_ENCRYPT, pinIv, (short) 0, ApduConstants.AES_BLOCK_LEN);
        aesCbc.doFinal(mkScratch, (short) 0, ApduConstants.AES_KEY_LEN, wrappedMkByPin, (short) 0);

        transientKek.clearKey();
        Util.arrayFillNonAtomic(mkScratch, (short) 0, ApduConstants.AES_KEY_LEN, (byte) 0);
    }

    public boolean isMkUnlocked() {
        return transientMk.isInitialized();
    }

    public void clearTransientMk() {
        if (transientMk.isInitialized()) {
            transientMk.clearKey();
        }
        if (transientKek.isInitialized()) {
            transientKek.clearKey();
        }
        Util.arrayFillNonAtomic(mkScratch, (short) 0, ApduConstants.AES_KEY_LEN, (byte) 0);
    }

    public short encryptCbcPkcs7(byte[] iv16, short ivOff, byte[] plain, short pOff, short pLen, byte[] out, short oOff) {
        if (!transientMk.isInitialized()) {
            ISOException.throwIt(ApduConstants.SW_AUTH_REQUIRED);
        }
        short padLen = (short) (ApduConstants.AES_BLOCK_LEN - (short) (pLen % ApduConstants.AES_BLOCK_LEN));
        short totalLen = (short) (pLen + padLen);
        if (totalLen > (short) padScratch.length) {
            ISOException.throwIt(ApduConstants.SW_FILE_FULL);
        }
        Util.arrayCopyNonAtomic(plain, pOff, padScratch, (short) 0, pLen);
        Util.arrayFillNonAtomic(padScratch, pLen, padLen, (byte) padLen);

        aesCbc.init(transientMk, Cipher.MODE_ENCRYPT, iv16, ivOff, ApduConstants.AES_BLOCK_LEN);
        short encLen = aesCbc.doFinal(padScratch, (short) 0, totalLen, out, oOff);
        Util.arrayFillNonAtomic(padScratch, (short) 0, totalLen, (byte) 0);
        return encLen;
    }

    public short decryptCbcPkcs7(byte[] iv16, short ivOff, byte[] cipher, short cOff, short cLen, byte[] out, short oOff) {
        if (!transientMk.isInitialized()) {
            ISOException.throwIt(ApduConstants.SW_AUTH_REQUIRED);
        }
        if (cLen == (short) 0 || (short) (cLen % ApduConstants.AES_BLOCK_LEN) != (short) 0 || cLen > (short) padScratch.length) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        aesCbc.init(transientMk, Cipher.MODE_DECRYPT, iv16, ivOff, ApduConstants.AES_BLOCK_LEN);
        short decLen = aesCbc.doFinal(cipher, cOff, cLen, padScratch, (short) 0);

        short padVal = (short) (padScratch[(short) (decLen - 1)] & (short) 0x00FF);
        if (padVal < (short) 1 || padVal > ApduConstants.AES_BLOCK_LEN || padVal > decLen) {
            Util.arrayFillNonAtomic(padScratch, (short) 0, decLen, (byte) 0);
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        for (short i = (short) (decLen - padVal); i < decLen; i++) {
            if ((short) (padScratch[i] & (short) 0x00FF) != padVal) {
                Util.arrayFillNonAtomic(padScratch, (short) 0, decLen, (byte) 0);
                ISOException.throwIt(ISO7816.SW_DATA_INVALID);
            }
        }
        short plainLen = (short) (decLen - padVal);
        Util.arrayCopyNonAtomic(padScratch, (short) 0, out, oOff, plainLen);
        Util.arrayFillNonAtomic(padScratch, (short) 0, decLen, (byte) 0);
        return plainLen;
    }

    public void encryptCbcNoPad(byte[] iv16, short ivOff, byte[] in, short inOff, short len, byte[] out, short outOff) {
        if (!transientMk.isInitialized()) {
            ISOException.throwIt(ApduConstants.SW_AUTH_REQUIRED);
        }
        aesCbc.init(transientMk, Cipher.MODE_ENCRYPT, iv16, ivOff, ApduConstants.AES_BLOCK_LEN);
        aesCbc.doFinal(in, inOff, len, out, outOff);
    }

    public void decryptCbcNoPad(byte[] iv16, short ivOff, byte[] in, short inOff, short len, byte[] out, short outOff) {
        if (!transientMk.isInitialized()) {
            ISOException.throwIt(ApduConstants.SW_AUTH_REQUIRED);
        }
        aesCbc.init(transientMk, Cipher.MODE_DECRYPT, iv16, ivOff, ApduConstants.AES_BLOCK_LEN);
        aesCbc.doFinal(in, inOff, len, out, outOff);
    }

    public short exportPublicKey(byte p1, byte[] out, short off) {
        RSAPublicKey pub = (RSAPublicKey) rsaKeyPair.getPublic();
        if (!pub.isInitialized()) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (p1 == (byte) 0x00) {
            return pub.getModulus(out, off);
        } else if (p1 == (byte) 0x01) {
            return pub.getExponent(out, off);
        }
        ISOException.throwIt(ISO7816.SW_WRONG_P1P2);
        return (short) 0;
    }

    public short signReceipt(byte[] msg, short mOff, short mLen, byte[] sigOut, short sOff) {
        RSAPrivateCrtKey priv = (RSAPrivateCrtKey) rsaKeyPair.getPrivate();
        if (!priv.isInitialized()) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        rsaSigner.init(priv, Signature.MODE_SIGN);
        return rsaSigner.sign(msg, mOff, mLen, sigOut, sOff);
    }

    public void copyWrappedMkByPin(byte[] out, short off) {
        Util.arrayCopyNonAtomic(wrappedMkByPin, (short) 0, out, off, ApduConstants.AES_KEY_LEN);
    }
}
