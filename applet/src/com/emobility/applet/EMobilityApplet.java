package com.emobility.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.MessageDigest;
import javacard.security.RSAPublicKey;
import javacard.security.RandomData;
import javacard.security.Signature;
import javacardx.crypto.Cipher;

/**
 * JavaCard E-Mobility Applet (Java Card 3.0.4 Classic).
 *
 * Bảo mật & Mật mã trên chip:
 *  - Định danh thẻ 16 byte có cấu trúc: <Đơn vị>-<YYMMDD>-<Thứ tự> (VD: ST01-261218-0001).
 *  - Cặp khóa bất đối xứng RSA-1024 tự sinh trên chip khi phát hành/ghi đè:
 *      + INS 0x04 (GET_PUBLIC_KEY)  : Xuất RSA Public Key lưu lên CSDL.
 *      + INS 0x05 (SIGN_CHALLENGE)  : Ký Challenge ngẫu nhiên bằng RSA-SHA1 (shortcut: jCardSim 3.0.4 chưa hỗ trợ ALG_RSA_SHA_256_PKCS1).
 *  - Mã hóa dữ liệu nhạy cảm (Thông tin cá nhân & Ảnh đại diện) bằng AES-128-CBC + IV ngẫu nhiên:
 *      + Master Key (16B) tự sinh ngẫu nhiên trong RAM khi tạo PIN, KHÔNG BAO GIỜ lưu bản rõ trong EEPROM.
 *      + Master Key chỉ được bọc (wrap) bằng KEK_PIN = KDF(PIN, pinSalt) (Iterated SHA-256).
 *      + PUK chỉ dùng để xác thực quyền quản trị (Mở khóa PIN, Đổi hạng, Ghi đè thẻ), KHÔNG giải mã được dữ liệu cũ.
 */
public class EMobilityApplet extends Applet {
    public static final byte CLA = (byte) 0x80;

    // Bảng mã lệnh INS
    public static final byte INS_GET_STATUS          = (byte) 0x01;
    public static final byte INS_ISSUE_CARD          = (byte) 0x02;
    public static final byte INS_LOGOUT              = (byte) 0x03;
    public static final byte INS_GET_PUBLIC_KEY      = (byte) 0x04;
    public static final byte INS_SIGN_CHALLENGE      = (byte) 0x05;
    public static final byte INS_GET_ADMIN_CHALLENGE = (byte) 0x06;
    public static final byte INS_SET_ISSUER_KEY      = (byte) 0x07;
    public static final byte INS_WIPE_CARD           = (byte) 0x08;
    public static final byte INS_CREATE_PIN       = (byte) 0x10;
    public static final byte INS_VERIFY_PIN       = (byte) 0x11;
    public static final byte INS_CHANGE_PIN       = (byte) 0x12;
    public static final byte INS_UNBLOCK_PIN      = (byte) 0x13;
    public static final byte INS_SET_INFO         = (byte) 0x20;
    public static final byte INS_GET_INFO         = (byte) 0x21;
    public static final byte INS_SET_TIER         = (byte) 0x22;
    public static final byte INS_SET_AVATAR       = (byte) 0x23;
    public static final byte INS_GET_AVATAR       = (byte) 0x24;
    public static final byte INS_GET_RENTAL_STATE = (byte) 0x30;
    public static final byte INS_RENT_VEHICLE     = (byte) 0x31;
    public static final byte INS_SWAP_BATTERY     = (byte) 0x32;
    public static final byte INS_RETURN_VEHICLE   = (byte) 0x33;
    public static final byte INS_GET_BALANCE      = (byte) 0x40;
    public static final byte INS_TOPUP            = (byte) 0x41;
    public static final byte INS_REDEEM_POINTS    = (byte) 0x42;
    public static final byte INS_GET_TX_LOGS      = (byte) 0x43;

    // Cấu hình giới hạn PIN, UID & xác thực Quản trị RSA-1024 (không lưu PUK trên thẻ)
    public static final byte  PIN_TRY_LIMIT   = (byte) 3;
    public static final byte  PIN_MIN_LEN     = (byte) 4;
    public static final byte  PIN_MAX_LEN     = (byte) 8;
    public static final short CARD_UID_LEN    = (short) 16;
    public static final short ADMIN_NONCE_LEN = (short) 16;
    public static final short RSA_SIG_LEN     = (short) 128;

    // Cấu hình mật mã AES-128 & KDF
    private static final short AES_BLOCK_LEN    = (short) 16;
    private static final short AES_KEY_LEN      = (short) 16;
    private static final short PIN_SALT_LEN     = (short) 8;
    private static final short KDF_ITERATIONS   = (short) 32;
    private static final short CHALLENGE_MIN    = (short) 16;
    private static final short CHALLENGE_MAX    = (short) 64;

    // Giới hạn độ dài trường thông tin (tính theo byte UTF-8)
    public static final short MAX_ID_LEN        = (short) 20;
    public static final short MAX_NAME_LEN      = (short) 64;
    public static final short MAX_DOB_LEN       = (short) 12;
    public static final short MAX_CCCD_LEN      = (short) 20;
    public static final short INFO_BUF_MAX      = (short) 128;
    private static final short INFO_ENC_MAX     = (short) 160;  // 16B IV + max 144B ciphertext
    public static final short MAX_AVATAR_LEN    = (short) 8192;
    private static final short AVATAR_ENC_MAX   = (short) 8224; // 16B IV + max 8208B ciphertext
    public static final short AVATAR_CHUNK_MAX  = (short) 200;

    // Giới hạn & đơn giá nghiệp vụ Thuê/Trả xe điện trên chip
    public static final short MAX_VEH_LEN       = (short) 20;
    public static final short MAX_BAT_LEN       = (short) 20;
    public static final byte  RENTAL_IDLE       = (byte) 0;
    public static final byte  RENTAL_ACTIVE     = (byte) 1;
    public static final short BLOCK_SECONDS     = (short) 60;
    public static final short RATE_PER_BLOCK    = (short) 400;
    public static final byte  DISCOUNT_MONTHLY  = (byte) 20;
    public static final byte  DISCOUNT_VIP      = (byte) 40;

    // Cấu hình Ví điện tử, Eco-Points & Ký số giao dịch RSA-1024
    public static final byte  TX_TYPE_TOPUP         = (byte) 0x01;
    public static final byte  TX_TYPE_PAY_RENTAL    = (byte) 0x02;
    public static final byte  TX_TYPE_REDEEM_ECO    = (byte) 0x03;
    public static final byte  ECO_MIN_SOC_PERCENT   = (byte) 15;
    public static final byte  ECO_MAX_SOC_PERCENT   = (byte) 50;
    public static final byte  SWAP_MAX_SOC_PERCENT  = (byte) 80;
    public static final short ECO_REWARD_POINTS     = (short) 10;
    public static final short ECO_POINT_VALUE_VND   = (short) 500;
    public static final short NONCE_LEN             = (short) 8;
    public static final short TX_SIGN_PAYLOAD_LEN   = (short) 41;
    public static final short TX_LOG_CAPACITY       = (short) 5;
    public static final short TX_LOG_RECORD_LEN     = (short) 17;
    private static final short TX_LOG_BUF_LEN       = (short) 85; // 5 * 17B
    private static final byte[] MIN_RENT_BALANCE_U32 = { (byte) 0x00, (byte) 0x00, (byte) 0x27, (byte) 0x10 }; // 10,000 VND
    private static final byte[] MAX_WALLET_BALANCE_U32 = { (byte) 0x05, (byte) 0xF5, (byte) 0xE1, (byte) 0x00 }; // 100,000,000 VND
    private static final byte[] MAX_REDEEM_POINTS_U32  = { (byte) 0x00, (byte) 0x03, (byte) 0x0D, (byte) 0x40 }; // 200,000 pts = 100M VND

    // Mã lỗi chuẩn ISO 7816-4
    public static final short SW_AUTH_REQUIRED            = (short) 0x6982;
    public static final short SW_PIN_LOCKED               = (short) 0x6983;
    public static final short SW_CONDITIONS_NOT_SATISFIED = (short) 0x6985;
    public static final short SW_INSUFFICIENT_BALANCE     = (short) 0x6988;
    public static final short SW_WALLET_LIMIT_EXCEEDED    = (short) 0x6989;
    public static final short SW_FILE_FULL                = (short) 0x6A84;
    public static final short SW_DATA_NOT_FOUND           = (short) 0x6A88;

    private static final class SessionPIN extends OwnerPIN {
        SessionPIN(byte tryLimit, byte maxPINSize) {
            super(tryLimit, maxPINSize);
        }

        void restoreValidated() {
            setValidatedFlag(true);
        }
    }

    // Dữ liệu bền vững lưu trong EEPROM của thẻ
    private final SessionPIN userPin;
    private final RSAPublicKey issuerPublicKey;
    private boolean hasIssuerKey;
    private final byte[] adminNonce;
    private final byte[] adminNonceReady;
    private final RandomData random;
    private final byte[] cardUid;
    private boolean isIssued;
    private boolean hasPin;
    private boolean hasInfo;
    private byte cardTier;

    // Mật mã AES-128 Master Key (bọc bằng KDF(PIN)) & RSA-1024
    private final KeyPair rsaKeyPair;
    private final Signature rsaSigner;
    private final MessageDigest sha256;
    private final Cipher aesEcbCipher;
    private final Cipher aesCbcCipher;
    private final AESKey kekAesKey;
    private final AESKey activeMasterKey;
    private final byte[] pinSalt;
    private final byte[] wrappedMasterKey;
    private boolean hasMasterKey;
    private final byte[] cryptoScratch; // 48B RAM: 0..31 SHA-256 digest / temp, 32..47 masterKey / IV temp
    private final byte[] masterKeyLoadedFlag; // 1B RAM flag

    // Vùng lưu trữ thông tin & ảnh (mã hóa AES-128-CBC sau khi có PIN)
    private final byte[] infoBuf;
    private short infoLen;
    private boolean infoEncrypted;
    private final byte[] infoTempBuf;

    private final byte[] avatarBuf;
    private final byte[] avatarTempBuf;
    private short avatarLen;
    private short avatarPlainLen;
    private boolean avatarEncrypted;
    private final short[] avatarWriteOffset;
    private final byte[] avatarDecryptedFlag;

    // Trạng thái thuê xe điện lưu bền vững trên EEPROM
    private byte rentalStatus;
    private final byte[] checkoutTs;
    private final byte[] vehicleIdBuf;
    private short vehicleIdLen;
    private final byte[] batterySerialBuf;
    private short batterySerialLen;

    // Ví điện tử, Eco-Points, Nhật ký xoay vòng 5 GD (EEPROM) & bộ đếm giao dịch
    private final byte[] walletBalance;
    private final byte[] txCounter;
    private final byte[] ecoPoints;
    private final byte[] txLogBuf;
    private byte txLogHead;
    private byte txLogCount;
    private final byte[] txSignBuf;

    // Bộ đệm tạm trong RAM cho phép toán 32-bit tính cước trên chip
    private final byte[] ramScratch;

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        EMobilityApplet applet = new EMobilityApplet();
        if (bLength > (byte) 0 && bArray[bOffset] > (byte) 0) {
            applet.register(bArray, (short) (bOffset + 1), bArray[bOffset]);
        } else {
            applet.register();
        }
    }

    protected EMobilityApplet() {
        this.userPin = new SessionPIN(PIN_TRY_LIMIT, PIN_MAX_LEN);
        this.issuerPublicKey = (RSAPublicKey) KeyBuilder.buildKey(KeyBuilder.TYPE_RSA_PUBLIC, KeyBuilder.LENGTH_RSA_1024, false);
        this.hasIssuerKey = false;
        this.adminNonce = JCSystem.makeTransientByteArray(ADMIN_NONCE_LEN, JCSystem.CLEAR_ON_DESELECT);
        this.adminNonceReady = JCSystem.makeTransientByteArray((short) 1, JCSystem.CLEAR_ON_DESELECT);
        this.random = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        this.cardUid = new byte[CARD_UID_LEN];

        this.rsaKeyPair = new KeyPair(KeyPair.ALG_RSA, KeyBuilder.LENGTH_RSA_1024);
        this.rsaSigner = Signature.getInstance(Signature.ALG_RSA_SHA_PKCS1, false);
        this.sha256 = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        this.aesEcbCipher = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_ECB_NOPAD, false);
        this.aesCbcCipher = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
        this.kekAesKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES, KeyBuilder.LENGTH_AES_128, false);
        this.activeMasterKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES, KeyBuilder.LENGTH_AES_128, false);
        this.pinSalt = new byte[PIN_SALT_LEN];
        this.wrappedMasterKey = new byte[AES_KEY_LEN];
        this.hasMasterKey = false;
        this.cryptoScratch = JCSystem.makeTransientByteArray((short) 48, JCSystem.CLEAR_ON_DESELECT);
        this.masterKeyLoadedFlag = JCSystem.makeTransientByteArray((short) 1, JCSystem.CLEAR_ON_DESELECT);

        this.isIssued = false;
        this.hasPin = false;
        this.hasInfo = false;
        this.cardTier = (byte) 0;
        this.infoBuf = new byte[INFO_ENC_MAX];
        this.infoTempBuf = new byte[INFO_ENC_MAX];
        this.infoLen = (short) 0;
        this.infoEncrypted = false;

        this.avatarBuf = new byte[AVATAR_ENC_MAX];
        this.avatarTempBuf = new byte[AVATAR_ENC_MAX];
        this.avatarLen = (short) 0;
        this.avatarPlainLen = (short) 0;
        this.avatarEncrypted = false;
        this.avatarWriteOffset = JCSystem.makeTransientShortArray((short) 1, JCSystem.CLEAR_ON_DESELECT);
        this.avatarDecryptedFlag = JCSystem.makeTransientByteArray((short) 1, JCSystem.CLEAR_ON_DESELECT);

        this.rentalStatus = RENTAL_IDLE;
        this.checkoutTs = new byte[4];
        this.vehicleIdBuf = new byte[MAX_VEH_LEN];
        this.vehicleIdLen = (short) 0;
        this.batterySerialBuf = new byte[MAX_BAT_LEN];
        this.batterySerialLen = (short) 0;
        this.walletBalance = new byte[4];
        this.txCounter = new byte[4];
        this.ecoPoints = new byte[4];
        this.txLogBuf = new byte[TX_LOG_BUF_LEN];
        this.txLogHead = (byte) 0;
        this.txLogCount = (byte) 0;
        this.txSignBuf = JCSystem.makeTransientByteArray((short) 64, JCSystem.CLEAR_ON_DESELECT);
        this.ramScratch = JCSystem.makeTransientByteArray((short) 32, JCSystem.CLEAR_ON_DESELECT);
    }

    private void clearSessionSecrets() {
        userPin.reset();
        adminNonceReady[0] = (byte) 0;
        Util.arrayFillNonAtomic(adminNonce, (short) 0, ADMIN_NONCE_LEN, (byte) 0);
        activeMasterKey.clearKey();
        kekAesKey.clearKey();
        masterKeyLoadedFlag[0] = (byte) 0;
        avatarDecryptedFlag[0] = (byte) 0;
        Util.arrayFillNonAtomic(cryptoScratch, (short) 0, (short) cryptoScratch.length, (byte) 0);
        Util.arrayFillNonAtomic(infoTempBuf, (short) 0, (short) infoTempBuf.length, (byte) 0);
        Util.arrayFillNonAtomic(avatarTempBuf, (short) 0, (short) avatarTempBuf.length, (byte) 0);
    }

    public void deselect() {
        clearSessionSecrets();
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            clearSessionSecrets();
            return;
        }

        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_CLA] != CLA) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }

        switch (buf[ISO7816.OFFSET_INS]) {
            case INS_GET_STATUS:
                handleGetStatus(apdu, buf);
                break;
            case INS_ISSUE_CARD:
                handleIssueCard(apdu, buf);
                break;
            case INS_LOGOUT:
                clearSessionSecrets();
                break;
            case INS_GET_PUBLIC_KEY:
                handleGetPublicKey(apdu, buf);
                break;
            case INS_SIGN_CHALLENGE:
                handleSignChallenge(apdu, buf);
                break;
            case INS_GET_ADMIN_CHALLENGE:
                handleGetAdminChallenge(apdu, buf);
                break;
            case INS_SET_ISSUER_KEY:
                handleSetIssuerKey(apdu, buf);
                break;
            case INS_WIPE_CARD:
                handleWipeCard(apdu, buf);
                break;
            case INS_CREATE_PIN:
                handleCreatePin(apdu, buf);
                break;
            case INS_VERIFY_PIN:
                handleVerifyPin(apdu, buf);
                break;
            case INS_CHANGE_PIN:
                handleChangePin(apdu, buf);
                break;
            case INS_UNBLOCK_PIN:
                handleUnblockPin(apdu, buf);
                break;
            case INS_SET_INFO:
                handleSetInfo(apdu, buf);
                break;
            case INS_GET_INFO:
                handleGetInfo(apdu, buf);
                break;
            case INS_SET_TIER:
                handleSetTier(apdu, buf);
                break;
            case INS_SET_AVATAR:
                handleSetAvatar(apdu, buf);
                break;
            case INS_GET_AVATAR:
                handleGetAvatar(apdu, buf);
                break;
            case INS_GET_RENTAL_STATE:
                handleGetRentalState(apdu, buf);
                break;
            case INS_RENT_VEHICLE:
                handleRentVehicle(apdu, buf);
                break;
            case INS_SWAP_BATTERY:
                handleSwapBattery(apdu, buf);
                break;
            case INS_RETURN_VEHICLE:
                handleReturnVehicle(apdu, buf);
                break;
            case INS_GET_BALANCE:
                handleGetBalance(apdu, buf);
                break;
            case INS_TOPUP:
                handleTopUp(apdu, buf);
                break;
            case INS_REDEEM_POINTS:
                handleRedeemPoints(apdu, buf);
                break;
            case INS_GET_TX_LOGS:
                handleGetTxLogs(apdu, buf);
                break;
            default:
                ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    // ==================== KDF & AES-128 HELPER ====================

    /**
     * Dẫn xuất khóa bảo vệ KEK_PIN (16B) từ mã PIN + salt (8B) bằng Iterated SHA-256 (32 vòng).
     * Kết quả được nạp trực tiếp vào kekAesKey (RAM).
     */
    private void deriveKekFromPin(byte[] pinBuf, short pinOff, short pinLen, byte[] saltBuf, short saltOff) {
        sha256.reset();
        sha256.update(pinBuf, pinOff, pinLen);
        sha256.doFinal(saltBuf, saltOff, PIN_SALT_LEN, cryptoScratch, (short) 0);

        for (short i = (short) 1; i < KDF_ITERATIONS; i++) {
            sha256.reset();
            sha256.update(cryptoScratch, (short) 0, (short) 32);
            sha256.doFinal(saltBuf, saltOff, PIN_SALT_LEN, cryptoScratch, (short) 0);
        }

        kekAesKey.setKey(cryptoScratch, (short) 0);
        Util.arrayFillNonAtomic(cryptoScratch, (short) 0, (short) 32, (byte) 0);
    }

    /**
     * Bọc 16B Master Key (tại mkOff trong cryptoScratch) bằng kekAesKey -> ghi ra dest[destOff..destOff+15].
     */
    private void wrapMasterKey(byte[] mkBuf, short mkOff, byte[] dest, short destOff) {
        aesEcbCipher.init(kekAesKey, Cipher.MODE_ENCRYPT);
        aesEcbCipher.doFinal(mkBuf, mkOff, AES_KEY_LEN, dest, destOff);
        kekAesKey.clearKey();
    }

    /**
     * Giải bọc wrappedMasterKey bằng kekAesKey -> ghi 16B Master Key vào dest[destOff..destOff+15].
     */
    private void unwrapMasterKey(byte[] dest, short destOff) {
        aesEcbCipher.init(kekAesKey, Cipher.MODE_DECRYPT);
        aesEcbCipher.doFinal(wrappedMasterKey, (short) 0, AES_KEY_LEN, dest, destOff);
        kekAesKey.clearKey();
    }

    /**
     * Mã hóa AES-128-CBC + PKCS#7 padding thủ công.
     * Lưu dạng [16B IV][ciphertext] vào outBuf[0..totalOutLen-1]. Trả về totalOutLen.
     * Lưu ý: plainBuf phải có thêm ít nhất 16 byte trống sau plainLen để thêm padding.
     */
    private short encryptCbcPkcs7(byte[] plainBuf, short plainLen, byte[] outBuf) {
        short padLen = (short) (AES_BLOCK_LEN - (short) (plainLen % AES_BLOCK_LEN));
        short paddedLen = (short) (plainLen + padLen);
        Util.arrayFillNonAtomic(plainBuf, plainLen, padLen, (byte) padLen);

        // Sinh 16B IV ngẫu nhiên ghi vào đầu outBuf
        random.generateData(outBuf, (short) 0, AES_BLOCK_LEN);

        aesCbcCipher.init(activeMasterKey, Cipher.MODE_ENCRYPT, outBuf, (short) 0, AES_BLOCK_LEN);
        short encLen = aesCbcCipher.doFinal(plainBuf, (short) 0, paddedLen, outBuf, AES_BLOCK_LEN);
        return (short) (AES_BLOCK_LEN + encLen);
    }

    /**
     * Giải mã AES-128-CBC từ inBuf ([16B IV][ciphertext], tổng inLen) vào outBuf.
     * Gỡ PKCS#7 padding và trả về độ dài plaintext.
     */
    private short decryptCbcPkcs7(byte[] inBuf, short inLen, byte[] outBuf) {
        if (inLen < (short) (AES_BLOCK_LEN * 2)) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        short cipherLen = (short) (inLen - AES_BLOCK_LEN);
        if ((short) (cipherLen % AES_BLOCK_LEN) != (short) 0) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }

        aesCbcCipher.init(activeMasterKey, Cipher.MODE_DECRYPT, inBuf, (short) 0, AES_BLOCK_LEN);
        short decLen = aesCbcCipher.doFinal(inBuf, AES_BLOCK_LEN, cipherLen, outBuf, (short) 0);
        if (decLen <= (short) 0) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }

        short padLen = (short) (outBuf[(short) (decLen - 1)] & (short) 0x00FF);
        if (padLen < (short) 1 || padLen > AES_BLOCK_LEN || padLen > decLen) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        short plainLen = (short) (decLen - padLen);
        for (short i = plainLen; i < decLen; i++) {
            if ((short) (outBuf[i] & (short) 0x00FF) != padLen) {
                ISOException.throwIt(ISO7816.SW_DATA_INVALID);
            }
        }
        return plainLen;
    }

    // ==================== APDU HELPERS ====================

    private short receiveFull(APDU apdu, byte[] buf) {
        short total = apdu.setIncomingAndReceive();
        short lc = apdu.getIncomingLength();
        while (total < lc) {
            short read = apdu.receiveBytes((short) (ISO7816.OFFSET_CDATA + total));
            if (read <= (short) 0) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            total = (short) (total + read);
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

    private void verifyIssuerSigOrThrow(
            byte ins,
            byte[] cmdDataBuf, short cmdDataOff, short cmdDataLen,
            byte[] sigBuf, short sigOff
    ) {
        if (!hasIssuerKey || adminNonceReady[0] != (byte) 1) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        adminNonceReady[0] = (byte) 0;
        short pos = (short) 0;
        Util.arrayCopyNonAtomic(cardUid, (short) 0, txSignBuf, pos, CARD_UID_LEN);
        pos = (short) (pos + CARD_UID_LEN);
        txSignBuf[pos++] = ins;
        if (cmdDataLen > (short) 0) {
            Util.arrayCopyNonAtomic(cmdDataBuf, cmdDataOff, txSignBuf, pos, cmdDataLen);
            pos = (short) (pos + cmdDataLen);
        }
        Util.arrayCopyNonAtomic(adminNonce, (short) 0, txSignBuf, pos, ADMIN_NONCE_LEN);
        pos = (short) (pos + ADMIN_NONCE_LEN);
        Util.arrayFillNonAtomic(adminNonce, (short) 0, ADMIN_NONCE_LEN, (byte) 0);

        rsaSigner.init(issuerPublicKey, Signature.MODE_VERIFY);
        boolean ok = rsaSigner.verify(txSignBuf, (short) 0, pos, sigBuf, sigOff, RSA_SIG_LEN);
        Util.arrayFillNonAtomic(txSignBuf, (short) 0, pos, (byte) 0);
        if (!ok) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
    }

    private short parseInfoBlockLen(byte[] buf, short off, short maxLen) {
        if (maxLen < (short) 4) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short pos = off;
        short end = (short) (off + maxLen);

        short idLen = (short) (buf[pos++] & (short) 0x00FF);
        if (idLen > MAX_ID_LEN) ISOException.throwIt(SW_FILE_FULL);
        pos = (short) (pos + idLen);
        if (pos >= end) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);

        short nameLen = (short) (buf[pos++] & (short) 0x00FF);
        if (nameLen > MAX_NAME_LEN) ISOException.throwIt(SW_FILE_FULL);
        pos = (short) (pos + nameLen);
        if (pos >= end) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);

        short dobLen = (short) (buf[pos++] & (short) 0x00FF);
        if (dobLen > MAX_DOB_LEN) ISOException.throwIt(SW_FILE_FULL);
        pos = (short) (pos + dobLen);
        if (pos >= end) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);

        short cccdLen = (short) (buf[pos++] & (short) 0x00FF);
        if (cccdLen > MAX_CCCD_LEN) ISOException.throwIt(SW_FILE_FULL);
        pos = (short) (pos + cccdLen);
        if (pos > end) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);

        short infoBytesLen = (short) (pos - off);
        if (infoBytesLen > INFO_BUF_MAX) {
            ISOException.throwIt(SW_FILE_FULL);
        }
        return infoBytesLen;
    }

    // ==================== COMMAND HANDLERS ====================

    // INS 0x01: Trả về 24 byte trạng thái:
    // [isIssued, hasPin, pinTries, isValidated, hasInfo, cardTier, rentalStatus, hasIssuerKey, 16B cardUid]
    private void handleGetStatus(APDU apdu, byte[] buf) {
        buf[0] = isIssued ? (byte) 1 : (byte) 0;
        buf[1] = hasPin ? (byte) 1 : (byte) 0;
        buf[2] = hasPin ? userPin.getTriesRemaining() : PIN_TRY_LIMIT;
        buf[3] = (isIssued && hasPin && userPin.isValidated() && masterKeyLoadedFlag[0] == (byte) 1) ? (byte) 1 : (byte) 0;
        buf[4] = hasInfo ? (byte) 1 : (byte) 0;
        buf[5] = cardTier;
        buf[6] = rentalStatus;
        buf[7] = hasIssuerKey ? (byte) 1 : (byte) 0;
        Util.arrayCopyNonAtomic(cardUid, (short) 0, buf, (short) 8, CARD_UID_LEN);
        apdu.setOutgoingAndSend((short) 0, (short) (8 + CARD_UID_LEN));
    }

    // INS 0x07: Nạp Khóa công khai RSA-1024 của Hệ thống phát hành (Issuer Public Key) khi thẻ còn trắng
    // Input: [2B modLen][modulus (128B)][2B expLen][exponent (1..4B)]
    private void handleSetIssuerKey(APDU apdu, byte[] buf) {
        if (isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (lc < (short) 133) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short modLen = Util.getShort(buf, off);
        short modOff = (short) (off + 2);
        if (modLen == (short) 129 && buf[modOff] == (byte) 0) {
            modOff++;
            modLen = (short) 128;
        }
        if (modLen != (short) 128) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short expLenOff = (short) (modOff + modLen);
        if ((short) (expLenOff + 2) > (short) (off + lc)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short expLen = Util.getShort(buf, expLenOff);
        short expOff = (short) (expLenOff + 2);
        if (expLen < (short) 1 || expLen > (short) 4 || (short) (expOff + expLen) != (short) (off + lc)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        JCSystem.beginTransaction();
        issuerPublicKey.setModulus(buf, modOff, modLen);
        issuerPublicKey.setExponent(buf, expOff, expLen);
        hasIssuerKey = true;
        JCSystem.commitTransaction();
    }

    // INS 0x06: Thẻ sinh 16B cardNonce ngẫu nhiên trong RAM để chống Replay Attack cho các lệnh Quản trị
    private void handleGetAdminChallenge(APDU apdu, byte[] buf) {
        if (!isIssued || !hasIssuerKey) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        random.generateData(adminNonce, (short) 0, ADMIN_NONCE_LEN);
        adminNonceReady[0] = (byte) 1;
        Util.arrayCopyNonAtomic(adminNonce, (short) 0, buf, (short) 0, ADMIN_NONCE_LEN);
        apdu.setOutgoingAndSend((short) 0, ADMIN_NONCE_LEN);
    }

    // INS 0x08: Xóa trắng thẻ cũ (yêu cầu chữ ký RSA của Issuer trên [cardUid | 0x08 | cardNonce], chặn nếu đang thuê xe)
    // Giữ nguyên issuerPublicKey để có thể phát hành lại ngay bằng INS_ISSUE_CARD.
    private void handleWipeCard(APDU apdu, byte[] buf) {
        if (!isIssued || rentalStatus != RENTAL_IDLE) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != RSA_SIG_LEN) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        verifyIssuerSigOrThrow(INS_WIPE_CARD, buf, (short) 0, (short) 0, buf, ISO7816.OFFSET_CDATA);

        clearSessionSecrets();

        JCSystem.beginTransaction();
        Util.arrayFillNonAtomic(cardUid, (short) 0, CARD_UID_LEN, (byte) 0);
        userPin.resetAndUnblock();
        Util.arrayFillNonAtomic(wrappedMasterKey, (short) 0, AES_KEY_LEN, (byte) 0);
        Util.arrayFillNonAtomic(pinSalt, (short) 0, PIN_SALT_LEN, (byte) 0);
        hasMasterKey = false;
        Util.arrayFillNonAtomic(infoBuf, (short) 0, INFO_ENC_MAX, (byte) 0);
        infoLen = (short) 0;
        infoEncrypted = false;
        hasInfo = false;
        Util.arrayFillNonAtomic(avatarBuf, (short) 0, AVATAR_ENC_MAX, (byte) 0);
        avatarLen = (short) 0;
        avatarPlainLen = (short) 0;
        avatarEncrypted = false;
        cardTier = (byte) 0;
        UInt32Util.setZero(walletBalance, (short) 0);
        UInt32Util.setZero(txCounter, (short) 0);
        UInt32Util.setZero(ecoPoints, (short) 0);
        Util.arrayFillNonAtomic(txLogBuf, (short) 0, TX_LOG_BUF_LEN, (byte) 0);
        txLogHead = (byte) 0;
        txLogCount = (byte) 0;
        isIssued = false;
        hasPin = false;
        JCSystem.commitTransaction();
    }

    // INS 0x02: Phát hành thẻ mới (không lưu PUK trên thẻ — yêu cầu đã nạp Issuer Public Key qua 0x07)
    // P1 = 0x00 (tự sinh UID) hoặc 0x01 (có 16B explicit cardUid ở cuối payload)
    // C-APDU: [1B tier][4 trường info]([16B cardUid] nếu P1=0x01)
    // R-APDU: [16B cardUid]
    private void handleIssueCard(APDU apdu, byte[] buf) {
        byte p1 = buf[ISO7816.OFFSET_P1];
        if (p1 != (byte) 0x00 && p1 != (byte) 0x01) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (isIssued || !hasIssuerKey) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        boolean explicitUid = (p1 == (byte) 0x01);

        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (lc < (short) 5) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        byte tier = buf[off];
        if (tier < (byte) 0 || tier > (byte) 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        short infoOff = (short) (off + 1);
        short infoRem = (short) (lc - (short) 1);
        short infoBytesLen = parseInfoBlockLen(buf, infoOff, infoRem);

        if (explicitUid) {
            if (infoRem != (short) (infoBytesLen + CARD_UID_LEN)) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
        } else {
            if (infoRem != infoBytesLen && infoRem != (short) (infoBytesLen + (short) 8)
                    && infoRem != (short) (infoBytesLen + CARD_UID_LEN)) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
        }

        // Sinh cặp khóa RSA-1024 ngay trên chip (Private Key giữ kín trên chip)
        rsaKeyPair.genKeyPair();

        clearSessionSecrets();

        JCSystem.beginTransaction();
        if (explicitUid) {
            Util.arrayCopy(buf, (short) (infoOff + infoBytesLen), cardUid, (short) 0, CARD_UID_LEN);
        } else {
            random.setSeed(buf, ISO7816.OFFSET_CDATA, lc);
            random.generateData(cardUid, (short) 0, CARD_UID_LEN);
        }
        userPin.resetAndUnblock();
        Util.arrayFillNonAtomic(wrappedMasterKey, (short) 0, AES_KEY_LEN, (byte) 0);
        Util.arrayFillNonAtomic(pinSalt, (short) 0, PIN_SALT_LEN, (byte) 0);
        hasMasterKey = false;

        Util.arrayFillNonAtomic(infoBuf, (short) 0, INFO_ENC_MAX, (byte) 0);
        Util.arrayCopy(buf, infoOff, infoBuf, (short) 0, infoBytesLen);
        infoLen = infoBytesLen;
        infoEncrypted = false;
        hasInfo = true;

        Util.arrayFillNonAtomic(avatarBuf, (short) 0, AVATAR_ENC_MAX, (byte) 0);
        avatarLen = (short) 0;
        avatarPlainLen = (short) 0;
        avatarEncrypted = false;

        cardTier = tier;
        UInt32Util.setZero(walletBalance, (short) 0);
        UInt32Util.setZero(txCounter, (short) 0);
        UInt32Util.setZero(ecoPoints, (short) 0);
        Util.arrayFillNonAtomic(txLogBuf, (short) 0, TX_LOG_BUF_LEN, (byte) 0);
        txLogHead = (byte) 0;
        txLogCount = (byte) 0;
        isIssued = true;
        hasPin = false;
        JCSystem.commitTransaction();

        Util.arrayCopyNonAtomic(cardUid, (short) 0, buf, (short) 0, CARD_UID_LEN);
        apdu.setOutgoingAndSend((short) 0, CARD_UID_LEN);
    }

    // INS 0x04: Xuất RSA-1024 Public Key [2B modLen][modulus][2B expLen][exponent]
    private void handleGetPublicKey(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        RSAPublicKey pub = (RSAPublicKey) rsaKeyPair.getPublic();
        short modLen = pub.getModulus(buf, (short) 2);
        Util.setShort(buf, (short) 0, modLen);
        short expOff = (short) (2 + modLen);
        short expLen = pub.getExponent(buf, (short) (expOff + 2));
        Util.setShort(buf, expOff, expLen);
        apdu.setOutgoingAndSend((short) 0, (short) (expOff + 2 + expLen));
    }

    // INS 0x05: Ký Challenge ngẫu nhiên bằng RSA-SHA1 (Challenge-Response Authentication)
    private void handleSignChallenge(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc < CHALLENGE_MIN || lc > CHALLENGE_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        rsaSigner.init(rsaKeyPair.getPrivate(), Signature.MODE_SIGN);
        short sigLen = rsaSigner.sign(buf, ISO7816.OFFSET_CDATA, lc, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, sigLen);
    }

    // INS 0x10: Khách hàng tự đăng ký mã PIN lần đầu (hoặc sau khi Admin mở khóa PUK)
    // Tự sinh Master Key (16B) trong RAM, bọc bằng KDF(PIN, salt) -> wrappedMasterKey (EEPROM),
    // và mã hóa ngay dữ liệu infoBuf / avatarBuf hiện có bằng AES-128-CBC(MasterKey).
    private void handleCreatePin(APDU apdu, byte[] buf) {
        if (!isIssued || hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        validateDigits(buf, ISO7816.OFFSET_CDATA, lc, PIN_MIN_LEN, PIN_MAX_LEN);

        // 1. Sinh 8B salt & 16B Master Key trong RAM (cryptoScratch[32..47])
        random.generateData(pinSalt, (short) 0, PIN_SALT_LEN);
        random.generateData(cryptoScratch, (short) 32, AES_KEY_LEN);

        // 2. Dẫn xuất KEK_PIN từ PIN + salt và bọc Master Key
        deriveKekFromPin(buf, ISO7816.OFFSET_CDATA, lc, pinSalt, (short) 0);
        activeMasterKey.setKey(cryptoScratch, (short) 32);

        // 3. Nếu infoBuf hoặc avatarBuf đang ở dạng tạm (chưa mã hóa sau ISSUE_CARD), mã hóa ngay bằng Master Key
        short newInfoEncLen = infoLen;
        boolean encryptInfoNow = hasInfo && infoLen > (short) 0 && !infoEncrypted;
        if (encryptInfoNow) {
            newInfoEncLen = encryptCbcPkcs7(infoBuf, infoLen, infoTempBuf);
        }

        short newAvatarEncLen = avatarLen;
        short savedAvatarPlainLen = avatarPlainLen;
        boolean encryptAvatarNow = avatarLen > (short) 0 && !avatarEncrypted;
        if (encryptAvatarNow) {
            savedAvatarPlainLen = avatarLen;
            newAvatarEncLen = encryptCbcPkcs7(avatarBuf, avatarLen, avatarTempBuf);
        }

        // 4. Commit nguyên tử vào EEPROM
        JCSystem.beginTransaction();
        wrapMasterKey(cryptoScratch, (short) 32, wrappedMasterKey, (short) 0);
        if (encryptInfoNow) {
            Util.arrayCopy(infoTempBuf, (short) 0, infoBuf, (short) 0, newInfoEncLen);
            infoLen = newInfoEncLen;
            infoEncrypted = true;
        }
        if (encryptAvatarNow) {
            Util.arrayCopy(avatarTempBuf, (short) 0, avatarBuf, (short) 0, newAvatarEncLen);
            avatarLen = newAvatarEncLen;
            avatarPlainLen = savedAvatarPlainLen;
            avatarEncrypted = true;
        }
        userPin.update(buf, ISO7816.OFFSET_CDATA, (byte) lc);
        hasMasterKey = true;
        hasPin = true;
        JCSystem.commitTransaction();

        // Xóa sạch Master Key khỏi RAM sau khi hoàn tất tạo PIN (khách phải VERIFY_PIN để đăng nhập)
        clearSessionSecrets();
    }

    private void checkPinOrThrow(byte[] buf, short off, short len) {
        if (!isIssued || !hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (userPin.getTriesRemaining() == (byte) 0) {
            clearSessionSecrets();
            ISOException.throwIt(SW_PIN_LOCKED);
        }
        validateDigits(buf, off, len, PIN_MIN_LEN, PIN_MAX_LEN);
        if (!userPin.check(buf, off, (byte) len)) {
            byte rem = userPin.getTriesRemaining();
            clearSessionSecrets();
            if (rem == (byte) 0) {
                ISOException.throwIt(SW_PIN_LOCKED);
            }
            ISOException.throwIt((short) ((short) 0x63C0 | (short) (rem & (short) 0x000F)));
        }
    }

    // INS 0x11: Kiểm tra mã PIN -> Dẫn xuất KEK_PIN -> Giải bọc wrappedMasterKey nạp vào RAM
    private void handleVerifyPin(APDU apdu, byte[] buf) {
        short lc = receiveFull(apdu, buf);
        checkPinOrThrow(buf, ISO7816.OFFSET_CDATA, lc);

        if (hasMasterKey) {
            deriveKekFromPin(buf, ISO7816.OFFSET_CDATA, lc, pinSalt, (short) 0);
            unwrapMasterKey(cryptoScratch, (short) 32);
            activeMasterKey.setKey(cryptoScratch, (short) 32);
            Util.arrayFillNonAtomic(cryptoScratch, (short) 32, AES_KEY_LEN, (byte) 0);
            masterKeyLoadedFlag[0] = (byte) 1;
            avatarDecryptedFlag[0] = (byte) 0;
        }
    }

    // INS 0x12: Thay đổi mã PIN [1B oldLen][oldPin][1B newLen][newPin]
    // Giải bọc Master Key bằng KDF(oldPin), sinh salt mới và bọc lại bằng KDF(newPin) -> giữ nguyên toàn bộ dữ liệu đã mã hóa.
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

        validateDigits(buf, newOff, newLen, PIN_MIN_LEN, PIN_MAX_LEN);
        if (!isIssued || !hasPin || !hasMasterKey) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (userPin.getTriesRemaining() == (byte) 0) {
            clearSessionSecrets();
            ISOException.throwIt(SW_PIN_LOCKED);
        }
        validateDigits(buf, oldOff, oldLen, PIN_MIN_LEN, PIN_MAX_LEN);
        if (oldLen == newLen && Util.arrayCompare(buf, oldOff, buf, newOff, oldLen) == (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        boolean wasAuthed = userPin.isValidated();
        if (!userPin.check(buf, oldOff, (byte) oldLen)) {
            byte rem = userPin.getTriesRemaining();
            if (rem == (byte) 0) {
                clearSessionSecrets();
                ISOException.throwIt(SW_PIN_LOCKED);
            }
            if (wasAuthed) {
                userPin.restoreValidated();
            } else {
                clearSessionSecrets();
            }
            ISOException.throwIt((short) ((short) 0x63C0 | (short) (rem & (short) 0x000F)));
        }

        // Giải bọc Master Key bằng oldPin -> nạp vào cryptoScratch[32..47]
        deriveKekFromPin(buf, oldOff, oldLen, pinSalt, (short) 0);
        unwrapMasterKey(cryptoScratch, (short) 32);

        // Sinh salt mới vào RAM tạm & bọc lại Master Key bằng newPin (chỉ ghi EEPROM trong transaction)
        random.generateData(ramScratch, (short) 0, PIN_SALT_LEN);
        deriveKekFromPin(buf, newOff, newLen, ramScratch, (short) 0);

        JCSystem.beginTransaction();
        Util.arrayCopy(ramScratch, (short) 0, pinSalt, (short) 0, PIN_SALT_LEN);
        wrapMasterKey(cryptoScratch, (short) 32, wrappedMasterKey, (short) 0);
        userPin.update(buf, newOff, (byte) newLen);
        JCSystem.commitTransaction();

        Util.arrayFillNonAtomic(ramScratch, (short) 0, PIN_SALT_LEN, (byte) 0);

        activeMasterKey.setKey(cryptoScratch, (short) 32);
        Util.arrayFillNonAtomic(cryptoScratch, (short) 32, AES_KEY_LEN, (byte) 0);
        masterKeyLoadedFlag[0] = (byte) 1;
        userPin.check(buf, newOff, (byte) newLen);
    }

    // INS 0x13: Quản trị viên mở khóa PIN bằng chữ ký RSA của Issuer [128B issuerSig] (không lưu PUK trên thẻ)
    // Xóa sạch wrappedMasterKey và bản mã cũ, khôi phục lượt thử PIN về 3/3 (hasPin = false) để khách đặt PIN mới.
    private void handleUnblockPin(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != RSA_SIG_LEN) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        verifyIssuerSigOrThrow(INS_UNBLOCK_PIN, buf, (short) 0, (short) 0, buf, ISO7816.OFFSET_CDATA);

        clearSessionSecrets();

        JCSystem.beginTransaction();
        userPin.resetAndUnblock();
        hasPin = false;
        hasMasterKey = false;
        Util.arrayFillNonAtomic(wrappedMasterKey, (short) 0, AES_KEY_LEN, (byte) 0);
        Util.arrayFillNonAtomic(pinSalt, (short) 0, PIN_SALT_LEN, (byte) 0);
        Util.arrayFillNonAtomic(infoBuf, (short) 0, INFO_ENC_MAX, (byte) 0);
        infoLen = (short) 0;
        infoEncrypted = false;
        hasInfo = false;
        Util.arrayFillNonAtomic(avatarBuf, (short) 0, AVATAR_ENC_MAX, (byte) 0);
        avatarLen = (short) 0;
        avatarPlainLen = (short) 0;
        avatarEncrypted = false;
        JCSystem.commitTransaction();
    }

    // INS 0x20: Khách hàng cập nhật thông tin cá nhân -> Mã hóa AES-128-CBC bằng Master Key
    private void handleSetInfo(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated() || masterKeyLoadedFlag[0] != (byte) 1) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (parseInfoBlockLen(buf, off, lc) != lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        // Copy plaintext sang buf[0..lc-1] rồi mã hóa sang infoTempBuf (2 buffer tách biệt)
        Util.arrayCopyNonAtomic(buf, off, buf, (short) 0, lc);
        short encLen = encryptCbcPkcs7(buf, lc, infoTempBuf);

        JCSystem.beginTransaction();
        Util.arrayCopy(infoTempBuf, (short) 0, infoBuf, (short) 0, encLen);
        infoLen = encLen;
        infoEncrypted = true;
        hasInfo = true;
        JCSystem.commitTransaction();

        Util.arrayFillNonAtomic(infoTempBuf, (short) 0, (short) infoTempBuf.length, (byte) 0);
    }

    // INS 0x21: Đọc hạng thẻ & giải mã thông tin chủ thẻ bằng Master Key trong RAM
    private void handleGetInfo(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated() || masterKeyLoadedFlag[0] != (byte) 1) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        if (!hasInfo || infoLen == (short) 0) {
            ISOException.throwIt(SW_DATA_NOT_FOUND);
        }
        buf[0] = cardTier;
        short plainLen;
        if (infoEncrypted) {
            plainLen = decryptCbcPkcs7(infoBuf, infoLen, infoTempBuf);
            Util.arrayCopyNonAtomic(infoTempBuf, (short) 0, buf, (short) 1, plainLen);
            Util.arrayFillNonAtomic(infoTempBuf, (short) 0, (short) infoTempBuf.length, (byte) 0);
        } else {
            plainLen = infoLen;
            Util.arrayCopyNonAtomic(infoBuf, (short) 0, buf, (short) 1, plainLen);
        }
        apdu.setOutgoingAndSend((short) 0, (short) (1 + plainLen));
    }

    // INS 0x22: Cập nhật hạng thẻ bằng chữ ký RSA của Issuer [1B newTier][128B issuerSig]
    private void handleSetTier(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != (short) (1 + RSA_SIG_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short off = ISO7816.OFFSET_CDATA;
        byte newTier = buf[off];
        if (newTier < (byte) 0 || newTier > (byte) 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        verifyIssuerSigOrThrow(INS_SET_TIER, buf, off, (short) 1, buf, (short) (off + 1));

        JCSystem.beginTransaction();
        cardTier = newTier;
        JCSystem.commitTransaction();
    }

    // INS 0x23: Ghi ảnh đại diện phân mảnh. Khi finish: nếu đã có PIN thì mã hóa AES-128-CBC bằng Master Key.
    private void handleSetAvatar(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (hasPin && (!userPin.isValidated() || masterKeyLoadedFlag[0] != (byte) 1)) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        byte p1 = buf[ISO7816.OFFSET_P1];
        byte p2 = buf[ISO7816.OFFSET_P2];
        if ((p1 & (byte) 0xFC) != (byte) 0 || p2 != (byte) 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }

        short lc = receiveFull(apdu, buf);
        if (lc > AVATAR_CHUNK_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        boolean isStart = (p1 & (byte) 0x01) != (byte) 0;
        boolean isFinish = (p1 & (byte) 0x02) != (byte) 0;
        short writeOff = isStart ? (short) 0 : avatarWriteOffset[0];

        if (lc > (short) (MAX_AVATAR_LEN - writeOff)) {
            ISOException.throwIt(SW_FILE_FULL);
        }

        if (lc > (short) 0) {
            Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, avatarTempBuf, writeOff, lc);
        }
        short newOff = (short) (writeOff + lc);
        avatarWriteOffset[0] = newOff;
        avatarDecryptedFlag[0] = (byte) 0;

        if (isFinish) {
            if (newOff == (short) 0) {
                JCSystem.beginTransaction();
                avatarLen = (short) 0;
                avatarPlainLen = (short) 0;
                avatarEncrypted = false;
                JCSystem.commitTransaction();
            } else if (hasPin) {
                JCSystem.beginTransaction();
                short encLen = encryptCbcPkcs7(avatarTempBuf, newOff, avatarBuf);
                avatarLen = encLen;
                avatarPlainLen = newOff;
                avatarEncrypted = true;
                JCSystem.commitTransaction();
                Util.arrayFillNonAtomic(avatarTempBuf, (short) 0, (short) avatarTempBuf.length, (byte) 0);
            } else {
                JCSystem.beginTransaction();
                Util.arrayCopy(avatarTempBuf, (short) 0, avatarBuf, (short) 0, newOff);
                avatarLen = newOff;
                avatarPlainLen = newOff;
                avatarEncrypted = false;
                JCSystem.commitTransaction();
            }
            avatarWriteOffset[0] = (short) 0;
        }
    }

    // INS 0x24: Đọc kích thước (P1=FF, P2=FF -> 2B) hoặc đọc từng mảnh 200B (giải mã AES-128-CBC nếu đã mã hóa)
    private void handleGetAvatar(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (avatarEncrypted && (!userPin.isValidated() || masterKeyLoadedFlag[0] != (byte) 1)) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }

        byte p1 = buf[ISO7816.OFFSET_P1];
        byte p2 = buf[ISO7816.OFFSET_P2];
        if (p1 == (byte) 0xFF && p2 == (byte) 0xFF) {
            short reportedLen = avatarEncrypted ? avatarPlainLen : avatarLen;
            Util.setShort(buf, (short) 0, reportedLen);
            apdu.setOutgoingAndSend((short) 0, (short) 2);
            return;
        }
        if ((p1 & (byte) 0x80) != (byte) 0) {
            apdu.setOutgoingAndSend((short) 0, (short) 0);
            return;
        }
        short offset = Util.makeShort(p1, p2);
        short totalLen = avatarEncrypted ? avatarPlainLen : avatarLen;
        if (offset >= totalLen) {
            apdu.setOutgoingAndSend((short) 0, (short) 0);
            return;
        }

        byte[] sourceBuf;
        if (avatarEncrypted) {
            if (avatarDecryptedFlag[0] != (byte) 1) {
                decryptCbcPkcs7(avatarBuf, avatarLen, avatarTempBuf);
                avatarDecryptedFlag[0] = (byte) 1;
            }
            sourceBuf = avatarTempBuf;
        } else {
            sourceBuf = avatarBuf;
        }

        short remaining = (short) (totalLen - offset);
        short toSend = remaining > AVATAR_CHUNK_MAX ? AVATAR_CHUNK_MAX : remaining;
        Util.arrayCopyNonAtomic(sourceBuf, offset, buf, (short) 0, toSend);
        apdu.setOutgoingAndSend((short) 0, toSend);
    }

    // INS 0x30: Đọc trạng thái thuê xe trên chip
    private void handleGetRentalState(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        short pos = (short) 0;
        buf[pos++] = rentalStatus;
        UInt32Util.copy(checkoutTs, (short) 0, buf, pos);
        pos = (short) (pos + 4);
        buf[pos++] = (byte) vehicleIdLen;
        if (vehicleIdLen > (short) 0) {
            Util.arrayCopyNonAtomic(vehicleIdBuf, (short) 0, buf, pos, vehicleIdLen);
            pos = (short) (pos + vehicleIdLen);
        }
        buf[pos++] = (byte) batterySerialLen;
        if (batterySerialLen > (short) 0) {
            Util.arrayCopyNonAtomic(batterySerialBuf, (short) 0, buf, pos, batterySerialLen);
            pos = (short) (pos + batterySerialLen);
        }
        apdu.setOutgoingAndSend((short) 0, pos);
    }

    // INS 0x31: Nhận xe điện
    private void handleRentVehicle(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        if (rentalStatus != RENTAL_IDLE) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (UInt32Util.compare(walletBalance, (short) 0, MIN_RENT_BALANCE_U32, (short) 0) < (byte) 0) {
            ISOException.throwIt(SW_INSUFFICIENT_BALANCE);
        }
        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        short end = (short) (off + lc);
        if (lc < (short) 8) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        short tsOff = off;
        short pos = (short) (off + 4);

        short vehLen = (short) (buf[pos++] & (short) 0x00FF);
        if (vehLen == (short) 0 || vehLen > MAX_VEH_LEN) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short vehOff = pos;
        pos = (short) (pos + vehLen);
        if (pos >= end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        short batLen = (short) (buf[pos++] & (short) 0x00FF);
        if (batLen == (short) 0 || batLen > MAX_BAT_LEN) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short batOff = pos;
        pos = (short) (pos + batLen);
        if (pos != end) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        JCSystem.beginTransaction();
        Util.arrayCopy(buf, tsOff, checkoutTs, (short) 0, (short) 4);
        Util.arrayCopy(buf, vehOff, vehicleIdBuf, (short) 0, vehLen);
        vehicleIdLen = vehLen;
        Util.arrayCopy(buf, batOff, batterySerialBuf, (short) 0, batLen);
        batterySerialLen = batLen;
        rentalStatus = RENTAL_ACTIVE;
        JCSystem.commitTransaction();
    }

    // INS 0x32: Đổi pin nhanh tại trạm (đối chiếu seri pin cũ, kiểm tra SoC >= 15% cộng +10 Eco-Points)
    // Input: [1B oldBatLen][oldBat][1B newBatLen][newBat][1B returnedSoc (0..100)]
    // Output (8B): [4B earnedPoints][4B totalEcoPoints]
    private void handleSwapBattery(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        if (rentalStatus != RENTAL_ACTIVE) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        short pos = ISO7816.OFFSET_CDATA;
        short end = (short) (pos + lc);
        if (lc < (short) 5) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        short oldLen = (short) (buf[pos++] & (short) 0x00FF);
        if (oldLen == (short) 0 || oldLen > MAX_BAT_LEN || (short) (pos + oldLen + 2) > end) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short oldOff = pos;
        pos = (short) (pos + oldLen);

        short newLen = (short) (buf[pos++] & (short) 0x00FF);
        if (newLen == (short) 0 || newLen > MAX_BAT_LEN || (short) (pos + newLen + 1) != end) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short newOff = pos;
        pos = (short) (pos + newLen);

        byte p1 = buf[ISO7816.OFFSET_P1];
        short returnedSoc = (short) (buf[pos] & (short) 0x00FF);
        if (returnedSoc > (short) 100) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        if (returnedSoc > (short) SWAP_MAX_SOC_PERCENT) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }

        // Đối chiếu mã seri pin cũ khớp với pin đang lưu trên chip
        if (oldLen != batterySerialLen
                || Util.arrayCompare(buf, oldOff, batterySerialBuf, (short) 0, oldLen) != (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        // Không cho phép đổi sang cùng mã pin cũ
        if (newLen == oldLen && Util.arrayCompare(buf, newOff, buf, oldOff, newLen) == (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        boolean eligibleSoc = (returnedSoc >= (short) ECO_MIN_SOC_PERCENT
                && returnedSoc <= (short) ECO_MAX_SOC_PERCENT);
        short earned = (p1 == (byte) 0 && eligibleSoc) ? ECO_REWARD_POINTS : (short) 0;
        UInt32Util.setShort(ramScratch, (short) 0, earned);
        if (earned > (short) 0) {
            UInt32Util.addShort(ecoPoints, (short) 0, earned, ramScratch, (short) 4);
        } else {
            UInt32Util.copy(ecoPoints, (short) 0, ramScratch, (short) 4);
        }

        JCSystem.beginTransaction();
        Util.arrayCopy(buf, newOff, batterySerialBuf, (short) 0, newLen);
        batterySerialLen = newLen;
        if (earned > (short) 0) {
            UInt32Util.copy(ramScratch, (short) 4, ecoPoints, (short) 0);
        }
        JCSystem.commitTransaction();

        UInt32Util.copy(ramScratch, (short) 0, buf, (short) 0);
        UInt32Util.copy(ecoPoints, (short) 0, buf, (short) 4);
        apdu.setOutgoingAndSend((short) 0, (short) 8);
    }

    // INS 0x33: Trả xe điện, trừ ví điện tử nguyên tử & ký số RSA-1024 biên lai thanh toán
    // Input (12B): [4B returnTs][8B serverNonce]
    // Output (158B): [22B receipt][4B newBalance][4B txCounter][128B rsaSignature]
    private void handleReturnVehicle(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        if (rentalStatus != RENTAL_ACTIVE) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != (short) (4 + NONCE_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        short retTsOff = ISO7816.OFFSET_CDATA;
        short nonceOff = (short) (retTsOff + 4);
        if (UInt32Util.compare(buf, retTsOff, checkoutTs, (short) 0) < (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        UInt32Util.sub(buf, retTsOff, checkoutTs, (short) 0, ramScratch, (short) 0);

        if (UInt32Util.isZero(ramScratch, (short) 0)) {
            UInt32Util.setShort(ramScratch, (short) 4, (short) 1);
        } else {
            UInt32Util.addShort(ramScratch, (short) 0, (short) (BLOCK_SECONDS - 1), ramScratch, (short) 28);
            UInt32Util.divShort(ramScratch, (short) 28, BLOCK_SECONDS, ramScratch, (short) 4);
        }

        UInt32Util.mulShort(ramScratch, (short) 4, RATE_PER_BLOCK, ramScratch, (short) 8, ramScratch, (short) 20);

        byte discountPct = (byte) 0;
        if (cardTier == (byte) 1) {
            discountPct = DISCOUNT_MONTHLY;
        } else if (cardTier == (byte) 2) {
            discountPct = DISCOUNT_VIP;
        }

        if (discountPct == (byte) 0) {
            UInt32Util.setZero(ramScratch, (short) 12);
        } else {
            UInt32Util.mulShort(ramScratch, (short) 8, (short) discountPct, ramScratch, (short) 28, ramScratch, (short) 20);
            UInt32Util.divShort(ramScratch, (short) 28, (short) 100, ramScratch, (short) 12);
        }

        UInt32Util.sub(ramScratch, (short) 8, ramScratch, (short) 12, ramScratch, (short) 16);

        // Chặn trả xe nếu ví không đủ thanh toán (không ghi EEPROM)
        if (UInt32Util.compare(walletBalance, (short) 0, ramScratch, (short) 16) < (byte) 0) {
            ISOException.throwIt(SW_INSUFFICIENT_BALANCE);
        }

        UInt32Util.sub(walletBalance, (short) 0, ramScratch, (short) 16, ramScratch, (short) 20);
        UInt32Util.addShort(txCounter, (short) 0, (short) 1, ramScratch, (short) 24);

        // Dựng gói chuẩn 41B vào RAM trước khi ghi đè APDU buffer
        buildCanonicalTxPayload(
                TX_TYPE_PAY_RENTAL,
                ramScratch, (short) 24,
                ramScratch, (short) 16,
                ramScratch, (short) 20,
                buf, retTsOff,
                buf, nonceOff
        );

        JCSystem.beginTransaction();
        UInt32Util.copy(ramScratch, (short) 20, walletBalance, (short) 0);
        UInt32Util.copy(ramScratch, (short) 24, txCounter, (short) 0);
        appendTxLogAtomic();
        rentalStatus = RENTAL_IDLE;
        UInt32Util.setZero(checkoutTs, (short) 0);
        vehicleIdLen = (short) 0;
        batterySerialLen = (short) 0;
        JCSystem.commitTransaction();

        short pos = (short) 0;
        UInt32Util.copy(ramScratch, (short) 0, buf, pos);  pos = (short) (pos + 4);
        UInt32Util.copy(ramScratch, (short) 4, buf, pos);  pos = (short) (pos + 4);
        buf[pos++] = cardTier;
        buf[pos++] = discountPct;
        UInt32Util.copy(ramScratch, (short) 8, buf, pos);  pos = (short) (pos + 4);
        UInt32Util.copy(ramScratch, (short) 12, buf, pos); pos = (short) (pos + 4);
        UInt32Util.copy(ramScratch, (short) 16, buf, pos); pos = (short) (pos + 4);
        UInt32Util.copy(walletBalance, (short) 0, buf, pos); pos = (short) (pos + 4);
        UInt32Util.copy(txCounter, (short) 0, buf, pos);     pos = (short) (pos + 4);

        rsaSigner.init(rsaKeyPair.getPrivate(), Signature.MODE_SIGN);
        short sigLen = rsaSigner.sign(txSignBuf, (short) 0, TX_SIGN_PAYLOAD_LEN, buf, pos);
        Util.arrayFillNonAtomic(txSignBuf, (short) 0, TX_SIGN_PAYLOAD_LEN, (byte) 0);
        apdu.setOutgoingAndSend((short) 0, (short) (pos + sigLen));
    }

    // INS 0x40: Đọc số dư ví, bộ đếm giao dịch & điểm Eco-Points [4B walletBalance][4B txCounter][4B ecoPoints]
    private void handleGetBalance(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        UInt32Util.copy(walletBalance, (short) 0, buf, (short) 0);
        UInt32Util.copy(txCounter, (short) 0, buf, (short) 4);
        UInt32Util.copy(ecoPoints, (short) 0, buf, (short) 8);
        apdu.setOutgoingAndSend((short) 0, (short) 12);
    }

    // INS 0x41: Quầy nhân viên nạp tiền vào ví (Xác thực 2 chiều RSA: Chip verify IssuerSig + Chip ký biên lai bằng Card Private Key)
    // Input (144B): [4B amount][4B timestamp][8B serverNonce][128B issuerSig]
    // Output (136B): [4B txCounter][4B newBalance][128B cardRsaSignature]
    private void handleTopUp(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != (short) (4 + 4 + NONCE_LEN + RSA_SIG_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short amountOff = ISO7816.OFFSET_CDATA;
        short tsOff = (short) (amountOff + 4);
        short nonceOff = (short) (tsOff + 4);
        short sigOff = (short) (nonceOff + NONCE_LEN);

        verifyIssuerSigOrThrow(INS_TOPUP, buf, amountOff, (short) (4 + 4 + NONCE_LEN), buf, sigOff);

        if (UInt32Util.isZero(buf, amountOff)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        byte carry = UInt32Util.add(walletBalance, (short) 0, buf, amountOff, ramScratch, (short) 0);
        if (carry != (byte) 0 || UInt32Util.compare(ramScratch, (short) 0, MAX_WALLET_BALANCE_U32, (short) 0) > (byte) 0) {
            ISOException.throwIt(SW_WALLET_LIMIT_EXCEEDED);
        }
        UInt32Util.addShort(txCounter, (short) 0, (short) 1, ramScratch, (short) 4);

        buildCanonicalTxPayload(
                TX_TYPE_TOPUP,
                ramScratch, (short) 4,
                buf, amountOff,
                ramScratch, (short) 0,
                buf, tsOff,
                buf, nonceOff
        );

        JCSystem.beginTransaction();
        UInt32Util.copy(ramScratch, (short) 0, walletBalance, (short) 0);
        UInt32Util.copy(ramScratch, (short) 4, txCounter, (short) 0);
        appendTxLogAtomic();
        JCSystem.commitTransaction();

        UInt32Util.copy(txCounter, (short) 0, buf, (short) 0);
        UInt32Util.copy(walletBalance, (short) 0, buf, (short) 4);
        rsaSigner.init(rsaKeyPair.getPrivate(), Signature.MODE_SIGN);
        short sigLen = rsaSigner.sign(txSignBuf, (short) 0, TX_SIGN_PAYLOAD_LEN, buf, (short) 8);
        Util.arrayFillNonAtomic(txSignBuf, (short) 0, TX_SIGN_PAYLOAD_LEN, (byte) 0);
        apdu.setOutgoingAndSend((short) 0, (short) (8 + sigLen));
    }

    // INS 0x42: Đổi Eco-Points sang tiền trong ví (1 điểm = 500 VND, Atomic Transaction + Ký số RSA-1024)
    // Input (16B): [4B pointsToRedeem][4B timestamp][8B serverNonce]
    // Output (140B): [4B txCounter][4B newBalance][4B remainingPoints][128B rsaSignature]
    private void handleRedeemPoints(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != (short) (4 + 4 + NONCE_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short ptsOff = ISO7816.OFFSET_CDATA;
        short tsOff = (short) (ptsOff + 4);
        short nonceOff = (short) (tsOff + 4);

        if (UInt32Util.isZero(buf, ptsOff)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        if (UInt32Util.compare(ecoPoints, (short) 0, buf, ptsOff) < (byte) 0) {
            ISOException.throwIt(SW_INSUFFICIENT_BALANCE);
        }
        if (UInt32Util.compare(buf, ptsOff, MAX_REDEEM_POINTS_U32, (short) 0) > (byte) 0) {
            ISOException.throwIt(SW_WALLET_LIMIT_EXCEEDED);
        }

        // ramScratch[0..3] = creditedVnd = points * 500
        UInt32Util.mulShort(buf, ptsOff, ECO_POINT_VALUE_VND, ramScratch, (short) 0, ramScratch, (short) 20);
        // ramScratch[4..7] = newBalance = walletBalance + creditedVnd
        byte carry = UInt32Util.add(walletBalance, (short) 0, ramScratch, (short) 0, ramScratch, (short) 4);
        if (carry != (byte) 0 || UInt32Util.compare(ramScratch, (short) 4, MAX_WALLET_BALANCE_U32, (short) 0) > (byte) 0) {
            ISOException.throwIt(SW_WALLET_LIMIT_EXCEEDED);
        }
        // ramScratch[8..11] = remainingPoints = ecoPoints - points
        UInt32Util.sub(ecoPoints, (short) 0, buf, ptsOff, ramScratch, (short) 8);
        // ramScratch[12..15] = nextTxCounter = txCounter + 1
        UInt32Util.addShort(txCounter, (short) 0, (short) 1, ramScratch, (short) 12);

        buildCanonicalTxPayload(
                TX_TYPE_REDEEM_ECO,
                ramScratch, (short) 12,
                ramScratch, (short) 0,
                ramScratch, (short) 4,
                buf, tsOff,
                buf, nonceOff
        );

        JCSystem.beginTransaction();
        UInt32Util.copy(ramScratch, (short) 4, walletBalance, (short) 0);
        UInt32Util.copy(ramScratch, (short) 8, ecoPoints, (short) 0);
        UInt32Util.copy(ramScratch, (short) 12, txCounter, (short) 0);
        appendTxLogAtomic();
        JCSystem.commitTransaction();

        UInt32Util.copy(txCounter, (short) 0, buf, (short) 0);
        UInt32Util.copy(walletBalance, (short) 0, buf, (short) 4);
        UInt32Util.copy(ecoPoints, (short) 0, buf, (short) 8);
        rsaSigner.init(rsaKeyPair.getPrivate(), Signature.MODE_SIGN);
        short sigLen = rsaSigner.sign(txSignBuf, (short) 0, TX_SIGN_PAYLOAD_LEN, buf, (short) 12);
        Util.arrayFillNonAtomic(txSignBuf, (short) 0, TX_SIGN_PAYLOAD_LEN, (byte) 0);
        apdu.setOutgoingAndSend((short) 0, (short) (12 + sigLen));
    }

    private void buildCanonicalTxPayload(
            byte txType,
            byte[] counterBuf, short counterOff,
            byte[] amountBuf, short amountOff,
            byte[] newBalBuf, short newBalOff,
            byte[] tsBuf, short tsOff,
            byte[] nonceBuf, short nonceOff
    ) {
        Util.arrayCopyNonAtomic(cardUid, (short) 0, txSignBuf, (short) 0, CARD_UID_LEN);
        txSignBuf[16] = txType;
        UInt32Util.copy(counterBuf, counterOff, txSignBuf, (short) 17);
        UInt32Util.copy(amountBuf, amountOff, txSignBuf, (short) 21);
        UInt32Util.copy(newBalBuf, newBalOff, txSignBuf, (short) 25);
        UInt32Util.copy(tsBuf, tsOff, txSignBuf, (short) 29);
        Util.arrayCopyNonAtomic(nonceBuf, nonceOff, txSignBuf, (short) 33, NONCE_LEN);
    }

    // Ghi 17B [txType(1B)|txCounter(4B)|amount(4B)|balanceAfter(4B)|timestamp(4B)] vào ring buffer EEPROM
    private void appendTxLogAtomic() {
        short destOff = (short) (txLogHead * TX_LOG_RECORD_LEN);
        Util.arrayCopy(txSignBuf, (short) 16, txLogBuf, destOff, TX_LOG_RECORD_LEN);
        short nextHead = (short) (txLogHead + (short) 1);
        txLogHead = (nextHead >= TX_LOG_CAPACITY) ? (byte) 0 : (byte) nextHead;
        if (txLogCount < (byte) TX_LOG_CAPACITY) {
            txLogCount++;
        }
    }

    // INS 0x43: Đọc tối đa 5 giao dịch gần nhất trên EEPROM (mới nhất trước): [1B count][count * 17B]
    private void handleGetTxLogs(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (hasPin && !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        short count = (short) (txLogCount & (short) 0x00FF);
        buf[0] = (byte) count;
        short outOff = (short) 1;
        for (short i = (short) 0; i < count; i++) {
            short slot = (short) ((short) (txLogHead - (short) 1) - i);
            if (slot < (short) 0) {
                slot = (short) (slot + TX_LOG_CAPACITY);
            }
            Util.arrayCopyNonAtomic(txLogBuf, (short) (slot * TX_LOG_RECORD_LEN), buf, outOff, TX_LOG_RECORD_LEN);
            outOff = (short) (outOff + TX_LOG_RECORD_LEN);
        }
        apdu.setOutgoingAndSend((short) 0, outOff);
    }
}
