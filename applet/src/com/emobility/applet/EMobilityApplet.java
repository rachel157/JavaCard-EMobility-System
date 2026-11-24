package com.emobility.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;

/**
 * JavaCard 3.0.4 Classic Applet for E-Mobility Smart Card System.
 */
public class EMobilityApplet extends Applet {
    private final OwnerPIN userPin;
    private final OwnerPIN adminPuk;
    private final CryptoManager crypto;
    private final TransactionLog txLog;

    // Issuance & Identity
    private boolean isIssued;
    private final byte[] cardUid;
    private byte cardTier;

    // Profile & Avatar persistent placeholders (populated in Task 3)
    private final byte[] profileIv;
    private final byte[] profileCipherBuf;
    private short profileCipherLen;
    private boolean hasProfile;

    private final byte[] avatarIv;
    private final byte[] avatarCipherBuf;
    private short avatarPlainLen;
    private short avatarCipherLen;

    // Transient staging for chunked avatar upload
    private final byte[] stagingAvatarIv;
    private final byte[] stagingProfileIv;
    private final short[] uploadState; // [0]=inProgress, [1]=expectedPlain, [2]=plainWritten, [3]=cipherWritten, [4]=nextChunk

    // Mobility & Wallet persistent state (populated in Task 4)
    private byte rentalStatus;
    private final byte[] balance;
    private final byte[] ecoPoints;

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        EMobilityApplet applet = new EMobilityApplet();
        if (bLength > (byte) 0 && bArray[bOffset] > (byte) 0) {
            applet.register(bArray, (short) (bOffset + 1), bArray[bOffset]);
        } else {
            applet.register();
        }
    }

    protected EMobilityApplet() {
        this.userPin = new OwnerPIN(ApduConstants.PIN_TRY_LIMIT, ApduConstants.PIN_MAX_LEN);
        this.adminPuk = new OwnerPIN(ApduConstants.PUK_TRY_LIMIT, ApduConstants.PUK_LEN);
        this.crypto = new CryptoManager();
        this.txLog = new TransactionLog();

        this.isIssued = false;
        this.cardUid = new byte[ApduConstants.CARD_UID_LEN];
        this.cardTier = ApduConstants.TIER_STANDARD;

        this.profileIv = new byte[ApduConstants.AES_BLOCK_LEN];
        this.profileCipherBuf = new byte[ApduConstants.PROFILE_CIPHER_MAX_LEN];
        this.profileCipherLen = (short) 0;
        this.hasProfile = false;

        this.avatarIv = new byte[ApduConstants.AES_BLOCK_LEN];
        this.avatarCipherBuf = new byte[ApduConstants.AVATAR_MAX_CIPHER_LEN];
        this.avatarPlainLen = (short) 0;
        this.avatarCipherLen = (short) 0;

        this.stagingAvatarIv = JCSystem.makeTransientByteArray(ApduConstants.AES_BLOCK_LEN, JCSystem.CLEAR_ON_DESELECT);
        this.stagingProfileIv = JCSystem.makeTransientByteArray(ApduConstants.AES_BLOCK_LEN, JCSystem.CLEAR_ON_DESELECT);
        this.uploadState = JCSystem.makeTransientShortArray((short) 5, JCSystem.CLEAR_ON_DESELECT);

        this.rentalStatus = ApduConstants.RENTAL_IDLE;
        this.balance = new byte[4];
        this.ecoPoints = new byte[4];
    }

    public void deselect() {
        performLogout();
    }

    private void performLogout() {
        userPin.reset();
        adminPuk.reset();
        crypto.clearTransientMk();
        uploadState[0] = (short) 0;
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_CLA] != ApduConstants.CLA) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }

        byte ins = buf[ISO7816.OFFSET_INS];
        switch (ins) {
            case ApduConstants.INS_GET_CARD_STATUS:
                handleGetCardStatus(apdu, buf);
                break;
            case ApduConstants.INS_ISSUE_CARD:
                handleIssueCard(apdu, buf);
                break;
            case ApduConstants.INS_LOGOUT:
                performLogout();
                break;
            case ApduConstants.INS_GET_PUBLIC_KEY:
                handleGetPublicKey(apdu, buf);
                break;
            case ApduConstants.INS_GET_CRYPTO_PROOF:
                handleGetCryptoProof(apdu, buf);
                break;
            case ApduConstants.INS_VERIFY_PIN:
                handleVerifyPin(apdu, buf);
                break;
            case ApduConstants.INS_CHANGE_PIN:
                handleChangePin(apdu, buf);
                break;
            case ApduConstants.INS_VERIFY_PUK:
                handleVerifyPuk(apdu, buf);
                break;
            case ApduConstants.INS_UNBLOCK_PUK:
                handleUnblockPuk(apdu, buf);
                break;
            case ApduConstants.INS_SET_PROFILE:
                handleSetProfile(apdu, buf);
                break;
            case ApduConstants.INS_GET_PROFILE:
                handleGetProfile(apdu, buf);
                break;
            case ApduConstants.INS_SET_TIER:
                handleSetTier(buf);
                break;
            case ApduConstants.INS_AVATAR_UPLOAD_INIT:
                handleAvatarUploadInit(apdu, buf);
                break;
            case ApduConstants.INS_AVATAR_UPLOAD_CHUNK:
                handleAvatarUploadChunk(apdu, buf);
                break;
            case ApduConstants.INS_AVATAR_INFO:
                handleAvatarInfo(apdu, buf);
                break;
            case ApduConstants.INS_AVATAR_DOWNLOAD_CHUNK:
                handleAvatarDownloadChunk(apdu, buf);
                break;
            default:
                ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    private short receiveFull(APDU apdu, byte[] buf) {
        short total = apdu.setIncomingAndReceive();
        short lc = apdu.getIncomingLength();
        while (total < lc) {
            total = (short) (total + apdu.receiveBytes(total));
        }
        return total;
    }

    private void validateDigits(byte[] buf, short off, short len, byte minLen, byte maxLen) {
        if (len < (short) minLen || len > (short) maxLen) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        for (short i = (short) 0; i < len; i++) {
            byte c = buf[(short) (off + i)];
            if (c < (byte) '0' || c > (byte) '9') {
                ISOException.throwIt(ISO7816.SW_WRONG_DATA);
            }
        }
    }

    private void validateTier(byte tier) {
        if (tier != ApduConstants.TIER_STANDARD
                && tier != ApduConstants.TIER_MONTHLY
                && tier != ApduConstants.TIER_VIP) {
            ISOException.throwIt(ISO7816.SW_WRONG_P1P2);
        }
    }

    private void handleGetCardStatus(APDU apdu, byte[] buf) {
        short pos = (short) 0;
        buf[pos++] = isIssued ? (byte) 1 : (byte) 0;
        Util.arrayCopyNonAtomic(cardUid, (short) 0, buf, pos, ApduConstants.CARD_UID_LEN);
        pos = (short) (pos + ApduConstants.CARD_UID_LEN);
        buf[pos++] = isIssued ? userPin.getTriesRemaining() : ApduConstants.PIN_TRY_LIMIT;
        buf[pos++] = isIssued ? adminPuk.getTriesRemaining() : ApduConstants.PUK_TRY_LIMIT;

        byte flags = (byte) 0;
        if (isIssued && userPin.isValidated()) {
            flags = (byte) (flags | ApduConstants.AUTH_USER_PIN);
        }
        if (isIssued && adminPuk.isValidated()) {
            flags = (byte) (flags | ApduConstants.AUTH_ADMIN_PUK);
        }
        if (crypto.isMkUnlocked()) {
            flags = (byte) (flags | ApduConstants.AUTH_MK_UNLOCKED);
        }
        buf[pos++] = flags;
        buf[pos++] = cardTier;
        buf[pos++] = rentalStatus;
        UInt32Util.copy(balance, (short) 0, buf, pos);
        pos = (short) (pos + 4);
        UInt32Util.copy(ecoPoints, (short) 0, buf, pos);
        pos = (short) (pos + 4);
        txLog.getTxSeq(buf, pos);
        pos = (short) (pos + 4);
        buf[pos++] = hasProfile ? (byte) 1 : (byte) 0;
        Util.setShort(buf, pos, avatarPlainLen);
        pos = (short) (pos + 2);

        apdu.setOutgoingAndSend((short) 0, pos);
    }

    private void handleIssueCard(APDU apdu, byte[] buf) {
        if (isIssued) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        byte tier = buf[ISO7816.OFFSET_P1];
        validateTier(tier);

        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (lc < (short) 4) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short pinLen = (short) (buf[off] & (short) 0x00FF);
        short pinOff = (short) (off + 1);
        if ((short) (1 + pinLen + 1) > lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short pukLen = (short) (buf[(short) (pinOff + pinLen)] & (short) 0x00FF);
        short pukOff = (short) (pinOff + pinLen + 1);
        if ((short) (2 + pinLen + pukLen) != lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        validateDigits(buf, pinOff, pinLen, ApduConstants.PIN_MIN_LEN, ApduConstants.PIN_MAX_LEN);
        validateDigits(buf, pukOff, pukLen, ApduConstants.PUK_LEN, ApduConstants.PUK_LEN);

        // Generate keys & card UID, then commit card initialization atomically
        crypto.generateRandom(cardUid, (short) 0, ApduConstants.CARD_UID_LEN);
        crypto.initNewKeys(buf, pinOff, pinLen, buf, pukOff, pukLen);

        JCSystem.beginTransaction();
        try {
            userPin.update(buf, pinOff, (byte) pinLen);
            adminPuk.update(buf, pukOff, (byte) pukLen);
            cardTier = tier;
            isIssued = true;
            JCSystem.commitTransaction();
        } catch (RuntimeException e) {
            if (JCSystem.getTransactionDepth() != (byte) 0) {
                JCSystem.abortTransaction();
            }
            throw e;
        }

        // Authenticate admin session so issuance workflow can immediately upload profile/avatar
        adminPuk.check(buf, pukOff, (byte) pukLen);

        Util.arrayCopyNonAtomic(cardUid, (short) 0, buf, (short) 0, ApduConstants.CARD_UID_LEN);
        apdu.setOutgoingAndSend((short) 0, ApduConstants.CARD_UID_LEN);
    }

    private void handleGetPublicKey(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        byte p1 = buf[ISO7816.OFFSET_P1];
        short len = crypto.exportPublicKey(p1, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, len);
    }

    private void handleGetCryptoProof(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        crypto.copyWrappedMkByPin(buf, (short) 0);
        Util.arrayCopyNonAtomic(profileIv, (short) 0, buf, (short) 16, (short) 16);
        Util.arrayCopyNonAtomic(profileCipherBuf, (short) 0, buf, (short) 32, (short) 16);
        Util.arrayCopyNonAtomic(avatarIv, (short) 0, buf, (short) 48, (short) 16);
        Util.arrayCopyNonAtomic(avatarCipherBuf, (short) 0, buf, (short) 64, (short) 16);
        apdu.setOutgoingAndSend((short) 0, (short) 80);
    }

    private void checkPinOrThrow(byte[] buf, short off, short len) {
        if (!isIssued) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (userPin.getTriesRemaining() == (byte) 0) {
            ISOException.throwIt(ApduConstants.SW_PIN_LOCKED);
        }
        validateDigits(buf, off, len, ApduConstants.PIN_MIN_LEN, ApduConstants.PIN_MAX_LEN);
        if (!userPin.check(buf, off, (byte) len)) {
            byte rem = userPin.getTriesRemaining();
            if (rem == (byte) 0) {
                ISOException.throwIt(ApduConstants.SW_PIN_LOCKED);
            }
            ISOException.throwIt((short) ((short) 0x63C0 | (short) (rem & (short) 0x000F)));
        }
    }

    private void checkPukOrThrow(byte[] buf, short off, short len) {
        if (!isIssued) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (adminPuk.getTriesRemaining() == (byte) 0) {
            ISOException.throwIt(ApduConstants.SW_PIN_LOCKED);
        }
        validateDigits(buf, off, len, ApduConstants.PUK_LEN, ApduConstants.PUK_LEN);
        if (!adminPuk.check(buf, off, (byte) len)) {
            byte rem = adminPuk.getTriesRemaining();
            if (rem == (byte) 0) {
                ISOException.throwIt(ApduConstants.SW_PIN_LOCKED);
            }
            ISOException.throwIt((short) ((short) 0x63C0 | (short) (rem & (short) 0x000F)));
        }
    }

    private void handleVerifyPin(APDU apdu, byte[] buf) {
        short lc = receiveFull(apdu, buf);
        checkPinOrThrow(buf, ISO7816.OFFSET_CDATA, lc);
        adminPuk.reset();
        crypto.unwrapWithPin(buf, ISO7816.OFFSET_CDATA, lc);
    }

    private void handleVerifyPuk(APDU apdu, byte[] buf) {
        short lc = receiveFull(apdu, buf);
        checkPukOrThrow(buf, ISO7816.OFFSET_CDATA, lc);
        userPin.reset();
        crypto.unwrapWithPuk(buf, ISO7816.OFFSET_CDATA, lc);
    }

    private void handleChangePin(APDU apdu, byte[] buf) {
        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (lc < (short) 4) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short oldLen = (short) (buf[off] & (short) 0x00FF);
        short oldOff = (short) (off + 1);
        if ((short) (1 + oldLen + 1) > lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short newLen = (short) (buf[(short) (oldOff + oldLen)] & (short) 0x00FF);
        short newOff = (short) (oldOff + oldLen + 1);
        if ((short) (2 + oldLen + newLen) != lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        validateDigits(buf, newOff, newLen, ApduConstants.PIN_MIN_LEN, ApduConstants.PIN_MAX_LEN);
        checkPinOrThrow(buf, oldOff, oldLen);
        crypto.unwrapWithPin(buf, oldOff, oldLen);

        crypto.saveKeyWrapSnapshot();
        JCSystem.beginTransaction();
        try {
            userPin.update(buf, newOff, (byte) newLen);
            crypto.rewrapPinWithTransientMk(buf, newOff, newLen);
            JCSystem.commitTransaction();
        } catch (RuntimeException e) {
            if (JCSystem.getTransactionDepth() != (byte) 0) {
                JCSystem.abortTransaction();
            }
            crypto.restoreKeyWrapSnapshot();
            throw e;
        }
        // Re-validate session with new PIN so user stays logged in smoothly
        userPin.check(buf, newOff, (byte) newLen);
    }

    private void handleUnblockPuk(APDU apdu, byte[] buf) {
        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (lc < (short) 4) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short pukLen = (short) (buf[off] & (short) 0x00FF);
        short pukOff = (short) (off + 1);
        if ((short) (1 + pukLen + 1) > lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short newPinLen = (short) (buf[(short) (pukOff + pukLen)] & (short) 0x00FF);
        short newPinOff = (short) (pukOff + pukLen + 1);
        if ((short) (2 + pukLen + newPinLen) != lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        validateDigits(buf, newPinOff, newPinLen, ApduConstants.PIN_MIN_LEN, ApduConstants.PIN_MAX_LEN);
        checkPukOrThrow(buf, pukOff, pukLen);
        crypto.unwrapWithPuk(buf, pukOff, pukLen);

        crypto.saveKeyWrapSnapshot();
        JCSystem.beginTransaction();
        try {
            // OwnerPIN.update sets new PIN and resets tries remaining to max (unblocking card)
            userPin.update(buf, newPinOff, (byte) newPinLen);
            crypto.rewrapPinWithTransientMk(buf, newPinOff, newPinLen);
            JCSystem.commitTransaction();
        } catch (RuntimeException e) {
            if (JCSystem.getTransactionDepth() != (byte) 0) {
                JCSystem.abortTransaction();
            }
            crypto.restoreKeyWrapSnapshot();
            throw e;
        }
        performLogout();
    }

    private void handleSetTier(byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (!adminPuk.isValidated()) {
            ISOException.throwIt(ApduConstants.SW_AUTH_REQUIRED);
        }
        byte tier = buf[ISO7816.OFFSET_P1];
        validateTier(tier);
        cardTier = tier;
    }

    private void requireMkUnlocked() {
        if (!isIssued) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (!crypto.isMkUnlocked()) {
            ISOException.throwIt(ApduConstants.SW_AUTH_REQUIRED);
        }
    }

    private void handleSetProfile(APDU apdu, byte[] buf) {
        requireMkUnlocked();
        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (lc < (short) 4) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        // Validate 4 length-prefixed fields: [id<=20][name<=64][dob<=12][cccd<=20]
        short pos = off;
        short end = (short) (off + lc);

        short idLen = (short) (buf[pos++] & (short) 0x00FF);
        if (idLen > ApduConstants.MAX_CUSTOMER_ID_LEN) {
            ISOException.throwIt(ApduConstants.SW_FILE_FULL);
        }
        pos = (short) (pos + idLen);
        if (pos >= end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        short nameLen = (short) (buf[pos++] & (short) 0x00FF);
        if (nameLen > ApduConstants.MAX_FULL_NAME_LEN) {
            ISOException.throwIt(ApduConstants.SW_FILE_FULL);
        }
        pos = (short) (pos + nameLen);
        if (pos >= end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        short dobLen = (short) (buf[pos++] & (short) 0x00FF);
        if (dobLen > ApduConstants.MAX_DOB_LEN) {
            ISOException.throwIt(ApduConstants.SW_FILE_FULL);
        }
        pos = (short) (pos + dobLen);
        if (pos >= end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        short cccdLen = (short) (buf[pos++] & (short) 0x00FF);
        if (cccdLen > ApduConstants.MAX_ID_NUMBER_LEN) {
            ISOException.throwIt(ApduConstants.SW_FILE_FULL);
        }
        pos = (short) (pos + cccdLen);
        if (pos != end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        crypto.generateRandom(stagingProfileIv, (short) 0, ApduConstants.AES_BLOCK_LEN);
        JCSystem.beginTransaction();
        try {
            short encLen = crypto.encryptCbcPkcs7(
                    stagingProfileIv, (short) 0, buf, off, lc, profileCipherBuf, (short) 0);
            Util.arrayCopy(stagingProfileIv, (short) 0, profileIv, (short) 0, ApduConstants.AES_BLOCK_LEN);
            profileCipherLen = encLen;
            hasProfile = true;
            JCSystem.commitTransaction();
        } catch (RuntimeException e) {
            if (JCSystem.getTransactionDepth() != (byte) 0) {
                JCSystem.abortTransaction();
            }
            throw e;
        }
    }

    private void handleGetProfile(APDU apdu, byte[] buf) {
        requireMkUnlocked();
        if (!hasProfile || profileCipherLen == (short) 0) {
            ISOException.throwIt(ApduConstants.SW_REF_DATA_NOT_FOUND);
        }
        short plainLen = crypto.decryptCbcPkcs7(
                profileIv, (short) 0, profileCipherBuf, (short) 0, profileCipherLen, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, plainLen);
    }

    private void handleAvatarUploadInit(APDU apdu, byte[] buf) {
        requireMkUnlocked();
        short lc = receiveFull(apdu, buf);
        if (lc != (short) 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short totalPlain = Util.getShort(buf, ISO7816.OFFSET_CDATA);
        if (totalPlain < (short) 1 || totalPlain > ApduConstants.AVATAR_MAX_PLAIN_LEN) {
            ISOException.throwIt(ApduConstants.SW_FILE_FULL);
        }
        crypto.generateRandom(stagingAvatarIv, (short) 0, ApduConstants.AES_BLOCK_LEN);
        uploadState[0] = (short) 1;
        uploadState[1] = totalPlain;
        uploadState[2] = (short) 0;
        uploadState[3] = (short) 0;
        uploadState[4] = (short) 0;
    }

    private void handleAvatarUploadChunk(APDU apdu, byte[] buf) {
        requireMkUnlocked();
        if (uploadState[0] != (short) 1) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        short chunkIdx = (short) (buf[ISO7816.OFFSET_P1] & (short) 0x00FF);
        byte isLast = buf[ISO7816.OFFSET_P2];
        if (chunkIdx != uploadState[4]) {
            ISOException.throwIt(ApduConstants.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (isLast != (byte) 0 && isLast != (byte) 1) {
            ISOException.throwIt(ISO7816.SW_WRONG_P1P2);
        }

        short lc = receiveFull(apdu, buf);
        short cipherWritten = uploadState[3];
        byte[] ivArr = (chunkIdx == (short) 0) ? stagingAvatarIv : avatarCipherBuf;
        short ivOff = (chunkIdx == (short) 0) ? (short) 0 : (short) (cipherWritten - ApduConstants.AES_BLOCK_LEN);

        if (isLast == (byte) 0) {
            if (lc != ApduConstants.AVATAR_CHUNK_SIZE) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            if ((short) (cipherWritten + ApduConstants.AVATAR_CHUNK_SIZE) > ApduConstants.AVATAR_MAX_CIPHER_LEN) {
                ISOException.throwIt(ApduConstants.SW_FILE_FULL);
            }
            if ((short) (uploadState[2] + lc) >= uploadState[1]) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            if (chunkIdx == (short) 0) {
                avatarPlainLen = (short) 0;
                avatarCipherLen = (short) 0;
            }
            crypto.encryptCbcNoPad(ivArr, ivOff, buf, ISO7816.OFFSET_CDATA, lc, avatarCipherBuf, cipherWritten);
            uploadState[2] = (short) (uploadState[2] + lc);
            uploadState[3] = (short) (cipherWritten + lc);
            uploadState[4] = (short) (chunkIdx + 1);
        } else {
            if (lc < (short) 1 || lc > ApduConstants.AVATAR_CHUNK_SIZE) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            if ((short) (uploadState[2] + lc) != uploadState[1]) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            short padLen = (short) (ApduConstants.AES_BLOCK_LEN - (short) (lc % ApduConstants.AES_BLOCK_LEN));
            short paddedLen = (short) (lc + padLen);
            if ((short) (cipherWritten + paddedLen) > ApduConstants.AVATAR_MAX_CIPHER_LEN) {
                ISOException.throwIt(ApduConstants.SW_FILE_FULL);
            }
            if (chunkIdx == (short) 0) {
                avatarPlainLen = (short) 0;
                avatarCipherLen = (short) 0;
            }
            short encLen = crypto.encryptCbcPkcs7(
                    ivArr, ivOff, buf, ISO7816.OFFSET_CDATA, lc, avatarCipherBuf, cipherWritten);

            JCSystem.beginTransaction();
            try {
                Util.arrayCopy(stagingAvatarIv, (short) 0, avatarIv, (short) 0, ApduConstants.AES_BLOCK_LEN);
                avatarPlainLen = uploadState[1];
                avatarCipherLen = (short) (cipherWritten + encLen);
                uploadState[0] = (short) 0;
                JCSystem.commitTransaction();
            } catch (RuntimeException e) {
                if (JCSystem.getTransactionDepth() != (byte) 0) {
                    JCSystem.abortTransaction();
                }
                throw e;
            }
        }
    }

    private void handleAvatarInfo(APDU apdu, byte[] buf) {
        requireMkUnlocked();
        Util.setShort(buf, (short) 0, avatarPlainLen);
        Util.setShort(buf, (short) 2, avatarCipherLen);
        Util.setShort(buf, (short) 4, ApduConstants.AVATAR_CHUNK_SIZE);
        apdu.setOutgoingAndSend((short) 0, (short) 6);
    }

    private void handleAvatarDownloadChunk(APDU apdu, byte[] buf) {
        requireMkUnlocked();
        if (avatarPlainLen == (short) 0 || avatarCipherLen == (short) 0) {
            ISOException.throwIt(ApduConstants.SW_REF_DATA_NOT_FOUND);
        }
        short chunkIdx = (short) (buf[ISO7816.OFFSET_P1] & (short) 0x00FF);
        short numChunks = (short) ((short) (avatarPlainLen + (short) (ApduConstants.AVATAR_CHUNK_SIZE - 1))
                / ApduConstants.AVATAR_CHUNK_SIZE);
        if (chunkIdx >= numChunks) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }

        short cipherOff = (short) (chunkIdx * ApduConstants.AVATAR_CHUNK_SIZE);
        byte[] ivArr = (chunkIdx == (short) 0) ? avatarIv : avatarCipherBuf;
        short ivOff = (chunkIdx == (short) 0) ? (short) 0 : (short) (cipherOff - ApduConstants.AES_BLOCK_LEN);

        if (chunkIdx == (short) (numChunks - 1)) {
            short remCipher = (short) (avatarCipherLen - cipherOff);
            short plainLen = crypto.decryptCbcPkcs7(ivArr, ivOff, avatarCipherBuf, cipherOff, remCipher, buf, (short) 0);
            apdu.setOutgoingAndSend((short) 0, plainLen);
        } else {
            crypto.decryptCbcNoPad(ivArr, ivOff, avatarCipherBuf, cipherOff, ApduConstants.AVATAR_CHUNK_SIZE, buf, (short) 0);
            apdu.setOutgoingAndSend((short) 0, ApduConstants.AVATAR_CHUNK_SIZE);
        }
    }
}
