package com.emobility.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.CryptoException;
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
 * Thiết kế bảo mật thực tế trên chip (không lưu PUK trên thẻ):
 *  - Định danh thẻ 16 byte (UID) do Issuer chỉ định (P1=1) hoặc chip tự sinh ngẫu nhiên (P1=0).
 *  - Issuer Public Key (RSA-1024) nạp MỘT LẦN DUY NHẤT trong vòng đời thẻ (INS 0x07); WIPE không xóa khóa này.
 *  - "issuer-sig": mọi lệnh quản trị và mọi lệnh thay đổi giá trị (ISSUE, WIPE, UNBLOCK, SET_TIER, TOPUP,
 *    RENT, SWAP, RETURN, REDEEM) phải kèm chữ ký RSA-SHA1-PKCS1 128B của Issuer trên
 *        cardUid(16) | INS(1) | P1(1) | cmdData | nonce(16)
 *    với nonce lấy từ INS 0x06 (dùng một lần, nằm trong RAM). Riêng ISSUE dùng cardUid = 16 byte 0x00.
 *  - Cặp khóa RSA-1024 của thẻ sinh trên chip khi phát hành; chữ ký của thẻ được phân tách miền:
 *        INS 0x05 (xác thực thẻ) ký  0x41 'A' | cardUid(16) | challenge(16..32)
 *        Biên lai giao dịch      ký  0x54 'T' | biên lai chuẩn 41B
 *    => không đầu vào nào của 0x05 có thể tạo ra chữ ký hợp lệ cho biên lai.
 *    (RSA-SHA1: jCardSim 3.0.4 chưa hỗ trợ ALG_RSA_SHA_256_PKCS1.)
 *  - Thông tin cá nhân & ảnh đại diện LUÔN được mã hóa AES-128-CBC (IV ngẫu nhiên) bằng Master Key;
 *    chỉ ghi/đọc được sau CREATE_PIN + VERIFY_PIN. Không bao giờ có bản rõ dữ liệu cá nhân trong EEPROM.
 *  - Master Key (16B) sinh ngẫu nhiên khi tạo PIN, chỉ lưu dạng bọc bằng KEK = KDF(PIN, salt) (Iterated SHA-256);
 *    Master Key & KEK nằm trong khóa AES transient (CLEAR_ON_DESELECT), mọi bộ đệm bản rõ đều là RAM.
 *  - Chống xé (tear): trạng thái logic (độ dài/cờ) được lật trong transaction, sau đó mới xóa/ghi
 *    vật lý bộ đệm lớn bên ngoài transaction. Bộ đọc chỉ tin vào độ dài/cờ.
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

    // Byte phân tách miền chữ ký của thẻ (domain separation)
    public static final byte  DOMAIN_AUTH     = (byte) 0x41; // 'A' - INS 0x05 SIGN_CHALLENGE
    public static final byte  DOMAIN_TX       = (byte) 0x54; // 'T' - biên lai giao dịch (TOPUP/RETURN/REDEEM/SWAP)

    // Cấu hình mật mã AES-128 & KDF
    private static final short AES_BLOCK_LEN    = (short) 16;
    private static final short AES_KEY_LEN      = (short) 16;
    private static final short PIN_SALT_LEN     = (short) 8;
    private static final short KDF_ITERATIONS   = (short) 32;
    public static final short CHALLENGE_MIN     = (short) 16;
    public static final short CHALLENGE_MAX     = (short) 32;

    // Giới hạn độ dài trường thông tin (tính theo byte UTF-8)
    public static final short MAX_ID_LEN        = (short) 20;
    public static final short MAX_NAME_LEN      = (short) 64;
    public static final short MAX_DOB_LEN       = (short) 12;
    public static final short MAX_CCCD_LEN      = (short) 20;
    public static final short INFO_BUF_MAX      = (short) 128;
    private static final short INFO_ENC_MAX     = (short) 160;  // 16B IV + tối đa 144B ciphertext
    public static final short MAX_AVATAR_LEN    = (short) 8192;
    private static final short AVATAR_ENC_MAX   = (short) 8224; // 16B IV + tối đa 8208B ciphertext
    public static final short AVATAR_CHUNK      = (short) 192;  // bội số của 16 (khối AES)

    // Giới hạn & đơn giá nghiệp vụ Thuê/Trả xe điện trên chip
    public static final short MAX_VEH_LEN       = (short) 20;
    public static final short MAX_BAT_LEN       = (short) 20;
    public static final byte  RENTAL_IDLE       = (byte) 0;
    public static final byte  RENTAL_ACTIVE     = (byte) 1;
    public static final short BLOCK_SECONDS     = (short) 60;
    public static final short RATE_PER_BLOCK    = (short) 400;
    public static final byte  DISCOUNT_MONTHLY  = (byte) 20;
    public static final byte  DISCOUNT_VIP      = (byte) 40;
    public static final byte  MAX_SOC_PERCENT   = (byte) 100;

    // Cấu hình Ví điện tử, Eco-Points & Ký số giao dịch RSA-1024
    public static final byte  TX_TYPE_TOPUP         = (byte) 0x01;
    public static final byte  TX_TYPE_PAY_RENTAL    = (byte) 0x02;
    public static final byte  TX_TYPE_REDEEM_ECO    = (byte) 0x03;
    public static final byte  TX_TYPE_ECO_REWARD    = (byte) 0x04; // SWAP_BATTERY: amount = điểm, balanceAfter = tổng điểm
    public static final byte  ECO_MIN_SOC_PERCENT   = (byte) 15;
    public static final byte  ECO_MAX_SOC_PERCENT   = (byte) 50;
    public static final byte  SWAP_MAX_SOC_PERCENT  = (byte) 80;
    public static final short ECO_REWARD_POINTS     = (short) 10;
    public static final short ECO_POINT_VALUE_VND   = (short) 500;
    public static final short NONCE_LEN             = (short) 8;
    public static final short TX_RECEIPT_LEN        = (short) 41; // biên lai chuẩn (không gồm byte miền)
    public static final short TX_SIGN_PAYLOAD_LEN   = (short) 42; // DOMAIN_TX + biên lai 41B
    public static final short TX_LOG_CAPACITY       = (short) 5;
    public static final short TX_LOG_RECORD_LEN     = (short) 17;
    private static final short TX_LOG_BUF_LEN       = (short) 85; // 5 * 17B
    private static final byte[] MIN_RENT_BALANCE_U32 = { (byte) 0x00, (byte) 0x00, (byte) 0x27, (byte) 0x10 }; // 10,000 VND
    private static final byte[] MAX_WALLET_BALANCE_U32 = { (byte) 0x05, (byte) 0xF5, (byte) 0xE1, (byte) 0x00 }; // 100,000,000 VND
    private static final byte[] MAX_REDEEM_POINTS_U32  = { (byte) 0x00, (byte) 0x03, (byte) 0x0D, (byte) 0x40 }; // 200,000 pts = 100M VND
    private static final byte[] MAX_RENTAL_SECONDS_U32 = { (byte) 0x00, (byte) 0x27, (byte) 0x8D, (byte) 0x00 }; // 30 ngày = 2,592,000s
    // UID 16 byte 0x00: dùng trong payload chữ ký Issuer của ISSUE_CARD (host chưa biết UID khi P1=0)
    private static final byte[] ZERO_UID = new byte[16];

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
    private final RandomData random;
    private final byte[] cardUid;
    private boolean isIssued;
    private boolean hasPin;
    private boolean hasInfo;
    private byte cardTier;

    // Mật mã: RSA-1024 của thẻ (EEPROM) & AES-128 Master Key (chỉ lưu dạng bọc)
    private final KeyPair rsaKeyPair;
    private final Signature rsaSigner;
    private final MessageDigest sha256;
    private final Cipher aesEcbCipher;
    private final Cipher aesCbcCipher;
    private final byte[] pinSalt;
    private final byte[] wrappedMasterKey;
    private boolean hasMasterKey;

    // Vùng lưu trữ thông tin & ảnh: LUÔN là bản mã [16B IV][ciphertext AES-128-CBC + PKCS#7]
    private final byte[] infoBuf;
    private short infoLen;
    private final byte[] avatarBuf;
    private short avatarLen;        // tổng độ dài lưu trữ (IV + ciphertext), 0 = không có ảnh
    private short avatarPlainLen;   // độ dài bản rõ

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

    // ===== Bí mật phiên: CHỈ nằm trong RAM (transient CLEAR_ON_DESELECT) =====
    private final AESKey kekAesKey;           // TYPE_AES_TRANSIENT_DESELECT
    private final AESKey activeMasterKey;     // TYPE_AES_TRANSIENT_DESELECT
    private final byte[] adminNonce;          // 16B nonce Issuer dùng một lần
    private final byte[] adminNonceReady;     // 1B
    private final byte[] cryptoScratch;       // 48B: 0..31 digest SHA-256 / tạm, 32..47 Master Key
    private final byte[] masterKeyLoadedFlag; // 1B
    private final byte[] infoTempBuf;         // 160B: bản mã thông tin trước khi commit
    private final byte[] txSignBuf;           // 64B: payload ký (biên lai 42B / xác thực 49B)
    private final byte[] ramScratch;          // 32B: phép toán 32-bit, salt/khóa bọc tạm
    private final byte[] avatarChain;         // 16B: giá trị chuỗi CBC (khối bản mã cuối) khi tải ảnh lên
    private final short[] avatarUpState;      // [0] = offset ghi bản mã, [1] = số byte bản rõ đã nhận
    private final byte[] avatarUploadActive;  // 1B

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
        this.random = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        this.cardUid = new byte[CARD_UID_LEN];

        this.rsaKeyPair = new KeyPair(KeyPair.ALG_RSA, KeyBuilder.LENGTH_RSA_1024);
        this.rsaSigner = Signature.getInstance(Signature.ALG_RSA_SHA_PKCS1, false);
        this.sha256 = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        this.aesEcbCipher = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_ECB_NOPAD, false);
        this.aesCbcCipher = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
        this.pinSalt = new byte[PIN_SALT_LEN];
        this.wrappedMasterKey = new byte[AES_KEY_LEN];
        this.hasMasterKey = false;

        this.isIssued = false;
        this.hasPin = false;
        this.hasInfo = false;
        this.cardTier = (byte) 0;
        this.infoBuf = new byte[INFO_ENC_MAX];
        this.infoLen = (short) 0;
        this.avatarBuf = new byte[AVATAR_ENC_MAX];
        this.avatarLen = (short) 0;
        this.avatarPlainLen = (short) 0;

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

        // Bí mật phiên trong RAM
        this.kekAesKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT, KeyBuilder.LENGTH_AES_128, false);
        this.activeMasterKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT, KeyBuilder.LENGTH_AES_128, false);
        this.adminNonce = JCSystem.makeTransientByteArray(ADMIN_NONCE_LEN, JCSystem.CLEAR_ON_DESELECT);
        this.adminNonceReady = JCSystem.makeTransientByteArray((short) 1, JCSystem.CLEAR_ON_DESELECT);
        this.cryptoScratch = JCSystem.makeTransientByteArray((short) 48, JCSystem.CLEAR_ON_DESELECT);
        this.masterKeyLoadedFlag = JCSystem.makeTransientByteArray((short) 1, JCSystem.CLEAR_ON_DESELECT);
        this.infoTempBuf = JCSystem.makeTransientByteArray(INFO_ENC_MAX, JCSystem.CLEAR_ON_DESELECT);
        this.txSignBuf = JCSystem.makeTransientByteArray((short) 64, JCSystem.CLEAR_ON_DESELECT);
        this.ramScratch = JCSystem.makeTransientByteArray((short) 32, JCSystem.CLEAR_ON_DESELECT);
        this.avatarChain = JCSystem.makeTransientByteArray(AES_BLOCK_LEN, JCSystem.CLEAR_ON_DESELECT);
        this.avatarUpState = JCSystem.makeTransientShortArray((short) 2, JCSystem.CLEAR_ON_DESELECT);
        this.avatarUploadActive = JCSystem.makeTransientByteArray((short) 1, JCSystem.CLEAR_ON_DESELECT);
    }

    /**
     * Xóa toàn bộ bí mật phiên. Chỉ chạm vào RAM (khóa transient & mảng transient) — KHÔNG ghi EEPROM
     * (trừ cờ validated của OwnerPIN vốn nằm trong RAM theo đặc tả).
     */
    private void clearSessionSecrets() {
        userPin.reset();
        adminNonceReady[0] = (byte) 0;
        Util.arrayFillNonAtomic(adminNonce, (short) 0, ADMIN_NONCE_LEN, (byte) 0);
        activeMasterKey.clearKey();
        kekAesKey.clearKey();
        masterKeyLoadedFlag[0] = (byte) 0;
        Util.arrayFillNonAtomic(cryptoScratch, (short) 0, (short) cryptoScratch.length, (byte) 0);
        Util.arrayFillNonAtomic(infoTempBuf, (short) 0, INFO_ENC_MAX, (byte) 0);
        abortAvatarUpload();
    }

    private void abortAvatarUpload() {
        avatarUploadActive[0] = (byte) 0;
        avatarUpState[0] = (short) 0;
        avatarUpState[1] = (short) 0;
        Util.arrayFillNonAtomic(avatarChain, (short) 0, AES_BLOCK_LEN, (byte) 0);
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

    /** Bọc 16B Master Key bằng kekAesKey -> dest (RAM). */
    private void wrapMasterKey(byte[] mkBuf, short mkOff, byte[] dest, short destOff) {
        aesEcbCipher.init(kekAesKey, Cipher.MODE_ENCRYPT);
        aesEcbCipher.doFinal(mkBuf, mkOff, AES_KEY_LEN, dest, destOff);
        kekAesKey.clearKey();
    }

    /** Giải bọc wrappedMasterKey bằng kekAesKey -> ghi 16B Master Key vào dest (RAM). */
    private void unwrapMasterKey(byte[] dest, short destOff) {
        aesEcbCipher.init(kekAesKey, Cipher.MODE_DECRYPT);
        aesEcbCipher.doFinal(wrappedMasterKey, (short) 0, AES_KEY_LEN, dest, destOff);
        kekAesKey.clearKey();
    }

    /**
     * Mã hóa AES-128-CBC + PKCS#7: lưu [16B IV][ciphertext] vào outBuf (RAM). Trả về tổng độ dài.
     * plainBuf phải có thêm 16 byte trống sau plainLen để thêm padding.
     */
    private short encryptCbcPkcs7(byte[] plainBuf, short plainOff, short plainLen, byte[] outBuf) {
        short padLen = (short) (AES_BLOCK_LEN - (short) (plainLen % AES_BLOCK_LEN));
        short paddedLen = (short) (plainLen + padLen);
        Util.arrayFillNonAtomic(plainBuf, (short) (plainOff + plainLen), padLen, (byte) padLen);

        random.generateData(outBuf, (short) 0, AES_BLOCK_LEN);
        aesCbcCipher.init(activeMasterKey, Cipher.MODE_ENCRYPT, outBuf, (short) 0, AES_BLOCK_LEN);
        short encLen = aesCbcCipher.doFinal(plainBuf, plainOff, paddedLen, outBuf, AES_BLOCK_LEN);
        return (short) (AES_BLOCK_LEN + encLen);
    }

    /**
     * Giải mã AES-128-CBC ([16B IV][ciphertext], tổng inLen) vào outBuf[outOff..]. Gỡ PKCS#7, trả về độ dài bản rõ.
     */
    private short decryptCbcPkcs7(byte[] inBuf, short inLen, byte[] outBuf, short outOff) {
        if (inLen < (short) (AES_BLOCK_LEN * 2)) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        short cipherLen = (short) (inLen - AES_BLOCK_LEN);
        if ((short) (cipherLen % AES_BLOCK_LEN) != (short) 0) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        aesCbcCipher.init(activeMasterKey, Cipher.MODE_DECRYPT, inBuf, (short) 0, AES_BLOCK_LEN);
        short decLen = aesCbcCipher.doFinal(inBuf, AES_BLOCK_LEN, cipherLen, outBuf, outOff);
        short padLen = (short) (outBuf[(short) (outOff + decLen - 1)] & (short) 0x00FF);
        checkPadding(outBuf, outOff, decLen, padLen);
        return (short) (decLen - padLen);
    }

    /** Kiểm tra padding PKCS#7 ở cuối vùng giải mã [off, off+decLen). */
    private void checkPadding(byte[] b, short off, short decLen, short padLen) {
        if (padLen < (short) 1 || padLen > AES_BLOCK_LEN || padLen > decLen) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        short end = (short) (off + decLen);
        for (short i = (short) (end - padLen); i < end; i++) {
            if ((short) (b[i] & (short) 0x00FF) != padLen) {
                ISOException.throwIt(ISO7816.SW_DATA_INVALID);
            }
        }
    }

    // ==================== APDU & XÁC THỰC HELPERS ====================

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

    /** Lệnh có chữ ký Issuer: thiếu chỗ cho 128B chữ ký => 6982. Trả về độ dài cmdData (không gồm chữ ký). */
    private short signedDataLen(short lc) {
        if (lc <= RSA_SIG_LEN) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        return (short) (lc - RSA_SIG_LEN);
    }

    /** Phiên khách hàng: đã phát hành + đã có PIN (6985), PIN đã xác minh (6982). */
    private void requirePinSession() {
        if (!isIssued || !hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (!userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
    }

    /** Như requirePinSession và Master Key đã nạp trong RAM (cho dữ liệu cá nhân mã hóa). */
    private void requireUnlockedSession() {
        requirePinSession();
        if (!hasMasterKey || masterKeyLoadedFlag[0] != (byte) 1) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
    }

    /** Lệnh thay đổi giá trị của khách: phát hành + có PIN + PIN đã xác minh, nếu không => 6982. */
    private void requireUserAuthValueOp() {
        if (!isIssued || !hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
    }

    /**
     * Xác minh issuer-sig: RSA-SHA1-PKCS1 của Issuer trên  uid(16) | ins(1) | p1(1) | cmdData | nonce(16).
     * uid = cardUid, riêng ISSUE_CARD dùng 16 byte 0x00 (zeroUid = true) vì host chưa biết UID khi P1=0.
     * Nonce (INS 0x06) bị hủy ngay khi bắt đầu kiểm tra (dùng một lần, chống replay). Sai => 6982.
     */
    private void verifyIssuerSigOrThrow(
            byte ins, byte p1, boolean zeroUid,
            byte[] cmdDataBuf, short cmdDataOff, short cmdDataLen,
            byte[] sigBuf, short sigOff
    ) {
        if (!hasIssuerKey || adminNonceReady[0] != (byte) 1) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        adminNonceReady[0] = (byte) 0;
        boolean ok = false;
        try {
            rsaSigner.init(issuerPublicKey, Signature.MODE_VERIFY);
            rsaSigner.update(zeroUid ? ZERO_UID : cardUid, (short) 0, CARD_UID_LEN);
            txSignBuf[0] = ins;
            txSignBuf[1] = p1;
            rsaSigner.update(txSignBuf, (short) 0, (short) 2);
            if (cmdDataLen > (short) 0) {
                rsaSigner.update(cmdDataBuf, cmdDataOff, cmdDataLen);
            }
            ok = rsaSigner.verify(adminNonce, (short) 0, ADMIN_NONCE_LEN, sigBuf, sigOff, RSA_SIG_LEN);
        } catch (CryptoException e) {
            ok = false;
        }
        txSignBuf[0] = (byte) 0;
        txSignBuf[1] = (byte) 0;
        Util.arrayFillNonAtomic(adminNonce, (short) 0, ADMIN_NONCE_LEN, (byte) 0);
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

    /** Xóa vật lý (ngoài transaction) dữ liệu cá nhân & khóa bọc — chỉ gọi SAU khi cờ/độ dài đã về 0. */
    private void scrubPersonalBuffers() {
        Util.arrayFillNonAtomic(wrappedMasterKey, (short) 0, AES_KEY_LEN, (byte) 0);
        Util.arrayFillNonAtomic(pinSalt, (short) 0, PIN_SALT_LEN, (byte) 0);
        Util.arrayFillNonAtomic(infoBuf, (short) 0, INFO_ENC_MAX, (byte) 0);
        Util.arrayFillNonAtomic(avatarBuf, (short) 0, AVATAR_ENC_MAX, (byte) 0);
    }

    /** Xóa vật lý nhật ký giao dịch & trạng thái thuê — chỉ gọi SAU khi txLogCount/độ dài đã về 0. */
    private void scrubLogAndRentalBuffers() {
        Util.arrayFillNonAtomic(txLogBuf, (short) 0, TX_LOG_BUF_LEN, (byte) 0);
        Util.arrayFillNonAtomic(vehicleIdBuf, (short) 0, MAX_VEH_LEN, (byte) 0);
        Util.arrayFillNonAtomic(batterySerialBuf, (short) 0, MAX_BAT_LEN, (byte) 0);
    }

    /** Lật nguyên tử (phải gọi trong transaction) toàn bộ trạng thái logic của một thẻ về rỗng. */
    private void resetLogicalCardStateInTx() {
        userPin.resetAndUnblock();
        hasPin = false;
        hasMasterKey = false;
        hasInfo = false;
        infoLen = (short) 0;
        avatarLen = (short) 0;
        avatarPlainLen = (short) 0;
        UInt32Util.setZero(walletBalance, (short) 0);
        UInt32Util.setZero(txCounter, (short) 0);
        UInt32Util.setZero(ecoPoints, (short) 0);
        txLogHead = (byte) 0;
        txLogCount = (byte) 0;
        rentalStatus = RENTAL_IDLE;
        UInt32Util.setZero(checkoutTs, (short) 0);
        vehicleIdLen = (short) 0;
        batterySerialLen = (short) 0;
    }

    // ==================== COMMAND HANDLERS ====================

    // INS 0x01 (công khai): 24 byte trạng thái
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

    // INS 0x07: Nạp Issuer Public Key RSA-1024 — CHỈ MỘT LẦN trong vòng đời thẻ (khi sản xuất/cá thể hóa).
    // Input: [2B modLen][modulus (128B, hoặc 129B có 0x00 đầu)][2B expLen][exponent (1..4B)]
    private void handleSetIssuerKey(APDU apdu, byte[] buf) {
        if (hasIssuerKey || isIssued) {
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
        // Ghi khóa trước (không cần nguyên tử vì hasIssuerKey vẫn false), rồi bật cờ (ghi 1 trường = nguyên tử)
        issuerPublicKey.setModulus(buf, modOff, modLen);
        issuerPublicKey.setExponent(buf, expOff, expLen);
        hasIssuerKey = true;
    }

    // INS 0x06: Thẻ sinh 16B nonce ngẫu nhiên trong RAM (dùng một lần) cho mọi lệnh có issuer-sig.
    // Hoạt động khi đã có Issuer Key, kể cả trước khi phát hành (cần cho ISSUE_CARD).
    private void handleGetAdminChallenge(APDU apdu, byte[] buf) {
        if (!hasIssuerKey) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        random.generateData(adminNonce, (short) 0, ADMIN_NONCE_LEN);
        adminNonceReady[0] = (byte) 1;
        Util.arrayCopyNonAtomic(adminNonce, (short) 0, buf, (short) 0, ADMIN_NONCE_LEN);
        apdu.setOutgoingAndSend((short) 0, ADMIN_NONCE_LEN);
    }

    // INS 0x08: Xóa trắng thẻ [128B issuerSig trên cardUid|0x08|nonce]; chặn nếu đang thuê xe.
    // GIỮ NGUYÊN issuerPublicKey & hasIssuerKey (khóa Issuer không thể thay sau khi nạp).
    private void handleWipeCard(APDU apdu, byte[] buf) {
        if (!isIssued || rentalStatus != RENTAL_IDLE) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != RSA_SIG_LEN) {
            ISOException.throwIt(lc < RSA_SIG_LEN ? SW_AUTH_REQUIRED : ISO7816.SW_WRONG_LENGTH);
        }
        verifyIssuerSigOrThrow(INS_WIPE_CARD, buf[ISO7816.OFFSET_P1], false, buf, (short) 0, (short) 0, buf, ISO7816.OFFSET_CDATA);

        clearSessionSecrets();

        // (1) Lật trạng thái logic nguyên tử
        JCSystem.beginTransaction();
        Util.arrayCopy(ZERO_UID, (short) 0, cardUid, (short) 0, CARD_UID_LEN);
        resetLogicalCardStateInTx();
        cardTier = (byte) 0;
        isIssued = false;
        JCSystem.commitTransaction();

        // (2) Xóa vật lý ngoài transaction (không còn reachable)
        scrubPersonalBuffers();
        scrubLogAndRentalBuffers();
        rsaKeyPair.getPrivate().clearKey();
    }

    // INS 0x02: Phát hành thẻ (yêu cầu issuer-sig; KHÔNG mang dữ liệu cá nhân).
    //   P1 = 0x00: [1B tier][128B issuerSig]            -> chip tự sinh UID ngẫu nhiên
    //   P1 = 0x01: [1B tier][16B uid][128B issuerSig]   -> UID chỉ định
    // Chữ ký Issuer cho ISSUE luôn tính với cardUid = 16 byte 0x00 (quy tắc duy nhất cho cả P1=0 và P1=1):
    //   SHA1withRSA( 00*16 | 0x02 | tier [| uid] | nonce(16) )
    // R-APDU: [16B cardUid]
    private void handleIssueCard(APDU apdu, byte[] buf) {
        byte p1 = buf[ISO7816.OFFSET_P1];
        if ((p1 != (byte) 0x00 && p1 != (byte) 0x01) || buf[ISO7816.OFFSET_P2] != (byte) 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (isIssued || !hasIssuerKey) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        boolean explicitUid = (p1 == (byte) 0x01);

        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        short dataLen = signedDataLen(lc);
        short expected = explicitUid ? (short) (1 + CARD_UID_LEN) : (short) 1;
        if (dataLen != expected) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        verifyIssuerSigOrThrow(INS_ISSUE_CARD, p1, true, buf, off, dataLen, buf, (short) (off + dataLen));

        byte tier = buf[off];
        if (tier < (byte) 0 || tier > (byte) 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        // UID mới chuẩn bị trong RAM trước transaction
        if (explicitUid) {
            Util.arrayCopyNonAtomic(buf, (short) (off + 1), ramScratch, (short) 0, CARD_UID_LEN);
        } else {
            random.setSeed(buf, off, lc);
            random.generateData(ramScratch, (short) 0, CARD_UID_LEN);
        }

        // Sinh cặp khóa RSA-1024 ngay trên chip (Private Key giữ kín trên chip, mỗi lần phát hành một cặp)
        rsaKeyPair.genKeyPair();

        clearSessionSecrets();

        // (1) Lật trạng thái logic nguyên tử
        JCSystem.beginTransaction();
        Util.arrayCopy(ramScratch, (short) 0, cardUid, (short) 0, CARD_UID_LEN);
        resetLogicalCardStateInTx();
        cardTier = tier;
        isIssued = true;
        JCSystem.commitTransaction();

        Util.arrayFillNonAtomic(ramScratch, (short) 0, CARD_UID_LEN, (byte) 0);

        // (2) Xóa vật lý tàn dư của lần phát hành trước (không còn reachable)
        scrubPersonalBuffers();
        scrubLogAndRentalBuffers();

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

    // INS 0x05: Xác thực thẻ (Challenge-Response). Challenge 16..32B.
    // Thẻ ký RSA-SHA1( DOMAIN_AUTH(0x41) | cardUid(16) | challenge ) -> 128B. Không thể dùng làm chữ ký biên lai.
    private void handleSignChallenge(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc < CHALLENGE_MIN || lc > CHALLENGE_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        txSignBuf[0] = DOMAIN_AUTH;
        Util.arrayCopyNonAtomic(cardUid, (short) 0, txSignBuf, (short) 1, CARD_UID_LEN);
        Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, txSignBuf, (short) (1 + CARD_UID_LEN), lc);
        short msgLen = (short) (1 + CARD_UID_LEN + lc);
        rsaSigner.init(rsaKeyPair.getPrivate(), Signature.MODE_SIGN);
        short sigLen = rsaSigner.sign(txSignBuf, (short) 0, msgLen, buf, (short) 0);
        Util.arrayFillNonAtomic(txSignBuf, (short) 0, msgLen, (byte) 0);
        apdu.setOutgoingAndSend((short) 0, sigLen);
    }

    // INS 0x10: Khách hàng tự đăng ký PIN lần đầu (sau ISSUE hoặc sau UNBLOCK).
    // Sinh Master Key (RAM), bọc bằng KDF(PIN, salt) -> wrappedMasterKey. Thẻ chưa có dữ liệu cá nhân nào ở bước này.
    private void handleCreatePin(APDU apdu, byte[] buf) {
        if (!isIssued || hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        validateDigits(buf, ISO7816.OFFSET_CDATA, lc, PIN_MIN_LEN, PIN_MAX_LEN);

        // 1. Sinh salt (ramScratch[0..7]) & Master Key (cryptoScratch[32..47]) trong RAM
        random.generateData(ramScratch, (short) 0, PIN_SALT_LEN);
        random.generateData(cryptoScratch, (short) 32, AES_KEY_LEN);

        // 2. KEK_PIN = KDF(PIN, salt); bọc Master Key vào RAM (ramScratch[8..23])
        deriveKekFromPin(buf, ISO7816.OFFSET_CDATA, lc, ramScratch, (short) 0);
        wrapMasterKey(cryptoScratch, (short) 32, ramScratch, PIN_SALT_LEN);

        // 3. Commit nguyên tử (chỉ dữ liệu nhỏ)
        JCSystem.beginTransaction();
        Util.arrayCopy(ramScratch, (short) 0, pinSalt, (short) 0, PIN_SALT_LEN);
        Util.arrayCopy(ramScratch, PIN_SALT_LEN, wrappedMasterKey, (short) 0, AES_KEY_LEN);
        userPin.update(buf, ISO7816.OFFSET_CDATA, (byte) lc);
        // Dữ liệu (nếu còn sót) thuộc Master Key cũ -> không bao giờ đọc được nữa
        hasInfo = false;
        infoLen = (short) 0;
        avatarLen = (short) 0;
        avatarPlainLen = (short) 0;
        hasMasterKey = true;
        hasPin = true;
        JCSystem.commitTransaction();

        Util.arrayFillNonAtomic(ramScratch, (short) 0, (short) (PIN_SALT_LEN + AES_KEY_LEN), (byte) 0);
        // Xóa Master Key khỏi RAM (khách phải VERIFY_PIN để đăng nhập)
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

    // INS 0x11: Kiểm tra PIN -> KEK_PIN -> giải bọc Master Key vào khóa AES transient
    private void handleVerifyPin(APDU apdu, byte[] buf) {
        short lc = receiveFull(apdu, buf);
        checkPinOrThrow(buf, ISO7816.OFFSET_CDATA, lc);

        if (hasMasterKey) {
            deriveKekFromPin(buf, ISO7816.OFFSET_CDATA, lc, pinSalt, (short) 0);
            unwrapMasterKey(cryptoScratch, (short) 32);
            activeMasterKey.setKey(cryptoScratch, (short) 32);
            Util.arrayFillNonAtomic(cryptoScratch, (short) 32, AES_KEY_LEN, (byte) 0);
            masterKeyLoadedFlag[0] = (byte) 1;
        }
    }

    // INS 0x12: Đổi PIN [1B oldLen][oldPin][1B newLen][newPin]
    // Giải bọc Master Key bằng KDF(oldPin), bọc lại bằng KDF(newPin, salt mới) -> dữ liệu mã hóa giữ nguyên.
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

        // Giải bọc Master Key bằng oldPin -> cryptoScratch[32..47]
        deriveKekFromPin(buf, oldOff, oldLen, pinSalt, (short) 0);
        unwrapMasterKey(cryptoScratch, (short) 32);

        // Salt mới (ramScratch[0..7]) + khóa bọc mới (ramScratch[8..23]) chuẩn bị trong RAM
        random.generateData(ramScratch, (short) 0, PIN_SALT_LEN);
        deriveKekFromPin(buf, newOff, newLen, ramScratch, (short) 0);
        wrapMasterKey(cryptoScratch, (short) 32, ramScratch, PIN_SALT_LEN);

        JCSystem.beginTransaction();
        Util.arrayCopy(ramScratch, (short) 0, pinSalt, (short) 0, PIN_SALT_LEN);
        Util.arrayCopy(ramScratch, PIN_SALT_LEN, wrappedMasterKey, (short) 0, AES_KEY_LEN);
        userPin.update(buf, newOff, (byte) newLen);
        JCSystem.commitTransaction();

        Util.arrayFillNonAtomic(ramScratch, (short) 0, (short) (PIN_SALT_LEN + AES_KEY_LEN), (byte) 0);

        activeMasterKey.setKey(cryptoScratch, (short) 32);
        Util.arrayFillNonAtomic(cryptoScratch, (short) 32, AES_KEY_LEN, (byte) 0);
        masterKeyLoadedFlag[0] = (byte) 1;
        userPin.check(buf, newOff, (byte) newLen);
    }

    // INS 0x13: Mở khóa PIN bằng issuer-sig [128B trên cardUid|0x13|nonce] (không lưu PUK trên thẻ).
    // Hủy Master Key & dữ liệu cá nhân đã mã hóa (host đẩy lại từ CSDL sau CREATE_PIN + VERIFY_PIN).
    // Ví, điểm, nhật ký và trạng thái thuê được giữ nguyên.
    private void handleUnblockPin(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != RSA_SIG_LEN) {
            ISOException.throwIt(lc < RSA_SIG_LEN ? SW_AUTH_REQUIRED : ISO7816.SW_WRONG_LENGTH);
        }
        verifyIssuerSigOrThrow(INS_UNBLOCK_PIN, buf[ISO7816.OFFSET_P1], false, buf, (short) 0, (short) 0, buf, ISO7816.OFFSET_CDATA);

        clearSessionSecrets();

        JCSystem.beginTransaction();
        userPin.resetAndUnblock();
        hasPin = false;
        hasMasterKey = false;
        hasInfo = false;
        infoLen = (short) 0;
        avatarLen = (short) 0;
        avatarPlainLen = (short) 0;
        JCSystem.commitTransaction();

        scrubPersonalBuffers();
    }

    // INS 0x20: Ghi thông tin cá nhân (yêu cầu PIN đã xác minh) -> AES-128-CBC bằng Master Key
    // Input: [1B idLen][id][1B nameLen][name][1B dobLen][dob][1B cccdLen][cccd]  (≤128B)
    private void handleSetInfo(APDU apdu, byte[] buf) {
        requireUnlockedSession();
        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (parseInfoBlockLen(buf, off, lc) != lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        // Bản rõ chỉ ở APDU buffer (RAM); bản mã vào infoTempBuf (RAM) rồi commit nguyên tử
        short encLen = encryptCbcPkcs7(buf, off, lc, infoTempBuf);

        JCSystem.beginTransaction();
        Util.arrayCopy(infoTempBuf, (short) 0, infoBuf, (short) 0, encLen);
        infoLen = encLen;
        hasInfo = true;
        JCSystem.commitTransaction();

        Util.arrayFillNonAtomic(infoTempBuf, (short) 0, INFO_ENC_MAX, (byte) 0);
        Util.arrayFillNonAtomic(buf, off, (short) (lc + AES_BLOCK_LEN), (byte) 0);
    }

    // INS 0x21: Đọc [1B tier][thông tin bản rõ] (yêu cầu PIN đã xác minh). Chưa có thông tin -> 6A88.
    private void handleGetInfo(APDU apdu, byte[] buf) {
        requireUnlockedSession();
        if (!hasInfo || infoLen == (short) 0) {
            ISOException.throwIt(SW_DATA_NOT_FOUND);
        }
        buf[0] = cardTier;
        short plainLen = decryptCbcPkcs7(infoBuf, infoLen, buf, (short) 1);
        apdu.setOutgoingAndSend((short) 0, (short) (1 + plainLen));
    }

    // INS 0x22: Cập nhật hạng thẻ [1B newTier][128B issuerSig]
    private void handleSetTier(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        short dataLen = signedDataLen(lc);
        if (dataLen != (short) 1) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short off = ISO7816.OFFSET_CDATA;
        verifyIssuerSigOrThrow(INS_SET_TIER, buf[ISO7816.OFFSET_P1], false, buf, off, (short) 1, buf, (short) (off + 1));
        byte newTier = buf[off];
        if (newTier < (byte) 0 || newTier > (byte) 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        cardTier = newTier; // ghi 1 byte: nguyên tử
    }

    // INS 0x23: Tải ảnh đại diện lên theo luồng AES-128-CBC (yêu cầu PIN đã xác minh).
    //   P1 bit0 = start (sinh IV mới, xóa ảnh cũ về logic), P1 bit1 = finish (PKCS#7 + commit độ dài), P2 = 0.
    //   Mảnh không phải cuối: đúng AVATAR_CHUNK = 192B. Mảnh cuối: 0..192B. Tổng bản rõ ≤ 8192B (6A84).
    //   Lưu trữ: avatarBuf = [16B IV][C1..Cn]. Đứt giữa chừng => "không có ảnh" (avatarLen = 0).
    private void handleSetAvatar(APDU apdu, byte[] buf) {
        requireUnlockedSession();
        byte p1 = buf[ISO7816.OFFSET_P1];
        byte p2 = buf[ISO7816.OFFSET_P2];
        if ((p1 & (byte) 0xFC) != (byte) 0 || p2 != (byte) 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        boolean isStart = (p1 & (byte) 0x01) != (byte) 0;
        boolean isFinish = (p1 & (byte) 0x02) != (byte) 0;

        short lc = receiveFull(apdu, buf);
        if (!isStart && avatarUploadActive[0] != (byte) 1) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (lc > AVATAR_CHUNK || (!isFinish && lc != AVATAR_CHUNK)) {
            abortAvatarUpload();
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        if (isStart) {
            // (1) Ảnh cũ trở thành "không có ảnh" một cách nguyên tử
            JCSystem.beginTransaction();
            avatarLen = (short) 0;
            avatarPlainLen = (short) 0;
            JCSystem.commitTransaction();
            // IV ngẫu nhiên mới = 16 byte đầu của bản mã lưu trữ
            random.generateData(avatarChain, (short) 0, AES_BLOCK_LEN);
            Util.arrayCopyNonAtomic(avatarChain, (short) 0, avatarBuf, (short) 0, AES_BLOCK_LEN);
            avatarUpState[0] = AES_BLOCK_LEN;
            avatarUpState[1] = (short) 0;
            avatarUploadActive[0] = (byte) 1;
        }

        short ctOff = avatarUpState[0];
        short plainCount = avatarUpState[1];
        if (lc > (short) (MAX_AVATAR_LEN - plainCount)) {
            abortAvatarUpload();
            ISOException.throwIt(SW_FILE_FULL);
        }
        short dataOff = ISO7816.OFFSET_CDATA;

        if (!isFinish) {
            // (2) Ghi bản mã không nguyên tử (chưa reachable vì avatarLen = 0)
            aesCbcCipher.init(activeMasterKey, Cipher.MODE_ENCRYPT, avatarChain, (short) 0, AES_BLOCK_LEN);
            aesCbcCipher.doFinal(buf, dataOff, AVATAR_CHUNK, avatarBuf, ctOff);
            Util.arrayCopyNonAtomic(avatarBuf, (short) (ctOff + AVATAR_CHUNK - AES_BLOCK_LEN),
                    avatarChain, (short) 0, AES_BLOCK_LEN);
            avatarUpState[0] = (short) (ctOff + AVATAR_CHUNK);
            avatarUpState[1] = (short) (plainCount + AVATAR_CHUNK);
            Util.arrayFillNonAtomic(buf, dataOff, AVATAR_CHUNK, (byte) 0);
            return;
        }

        short totalPlain = (short) (plainCount + lc);
        if (totalPlain == (short) 0) {
            // Xóa ảnh: avatarLen đã = 0
            abortAvatarUpload();
            return;
        }
        // Mảnh cuối: PKCS#7 ngay trong APDU buffer rồi mã hóa nối chuỗi
        short padLen = (short) (AES_BLOCK_LEN - (short) (lc % AES_BLOCK_LEN));
        Util.arrayFillNonAtomic(buf, (short) (dataOff + lc), padLen, (byte) padLen);
        short encLen = (short) (lc + padLen);
        aesCbcCipher.init(activeMasterKey, Cipher.MODE_ENCRYPT, avatarChain, (short) 0, AES_BLOCK_LEN);
        aesCbcCipher.doFinal(buf, dataOff, encLen, avatarBuf, ctOff);
        Util.arrayFillNonAtomic(buf, dataOff, encLen, (byte) 0);

        // (3) Commit độ dài mới nguyên tử
        JCSystem.beginTransaction();
        avatarLen = (short) (ctOff + encLen);
        avatarPlainLen = totalPlain;
        JCSystem.commitTransaction();
        abortAvatarUpload();
    }

    // INS 0x24: Đọc ảnh (yêu cầu PIN đã xác minh).
    //   P1P2 = 0xFFFF -> [2B plainLen] (0 nếu không có ảnh).
    //   P1P2 = offset bản rõ (bội số của 192, sai -> 6A86) -> ≤192B bản rõ; offset ≥ plainLen -> 0 byte.
    //   Chỉ giải mã các khối cần thiết, chuỗi CBC = khối bản mã liền trước (hoặc IV).
    private void handleGetAvatar(APDU apdu, byte[] buf) {
        requireUnlockedSession();
        byte p1 = buf[ISO7816.OFFSET_P1];
        byte p2 = buf[ISO7816.OFFSET_P2];
        short plainLen = (avatarLen == (short) 0) ? (short) 0 : avatarPlainLen;
        if (p1 == (byte) 0xFF && p2 == (byte) 0xFF) {
            Util.setShort(buf, (short) 0, plainLen);
            apdu.setOutgoingAndSend((short) 0, (short) 2);
            return;
        }
        short offset = Util.makeShort(p1, p2);
        if (offset < (short) 0 || (short) (offset % AVATAR_CHUNK) != (short) 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (offset >= plainLen) {
            apdu.setOutgoingAndSend((short) 0, (short) 0);
            return;
        }
        short ctTotal = (short) (avatarLen - AES_BLOCK_LEN);
        short ctOff = (short) (AES_BLOCK_LEN + offset);
        short ctRemain = (short) (ctTotal - offset);
        short decLen = (ctRemain > AVATAR_CHUNK) ? AVATAR_CHUNK : ctRemain;
        short plainRemain = (short) (plainLen - offset);
        short outLen = (plainRemain > AVATAR_CHUNK) ? AVATAR_CHUNK : plainRemain;

        aesCbcCipher.init(activeMasterKey, Cipher.MODE_DECRYPT, avatarBuf, (short) (ctOff - AES_BLOCK_LEN), AES_BLOCK_LEN);
        aesCbcCipher.doFinal(avatarBuf, ctOff, decLen, buf, (short) 0);
        if (decLen == ctRemain) {
            // Mảnh chứa khối cuối: kiểm tra & bỏ padding PKCS#7
            checkPadding(buf, (short) 0, decLen, (short) (ctTotal - plainLen));
        }
        apdu.setOutgoingAndSend((short) 0, outLen);
    }

    // INS 0x30: Đọc trạng thái thuê xe trên chip
    private void handleGetRentalState(APDU apdu, byte[] buf) {
        requireUserAuthValueOp();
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

    // INS 0x31: Nhận xe điện (PIN + issuer-sig)
    // Input: [4B checkoutTs][1B vehLen][veh][1B batLen][bat][128B issuerSig]
    private void handleRentVehicle(APDU apdu, byte[] buf) {
        requireUserAuthValueOp();
        short lc = receiveFull(apdu, buf);
        short dataLen = signedDataLen(lc);
        short off = ISO7816.OFFSET_CDATA;
        short end = (short) (off + dataLen);
        if (dataLen < (short) 8) {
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

        verifyIssuerSigOrThrow(INS_RENT_VEHICLE, buf[ISO7816.OFFSET_P1], false, buf, off, dataLen, buf, end);

        // Kiểm tra nghiệp vụ chỉ sau khi chữ ký Issuer hợp lệ (máy trạm lạ không dò được trạng thái thẻ)
        if (rentalStatus != RENTAL_IDLE) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (UInt32Util.compare(walletBalance, (short) 0, MIN_RENT_BALANCE_U32, (short) 0) < (byte) 0) {
            ISOException.throwIt(SW_INSUFFICIENT_BALANCE);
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

    // INS 0x32: Đổi pin (PIN + issuer-sig, P1 = 0x00 cho phép thưởng / 0x01 tắt thưởng, P2 = 0x00).
    // Pin trả <= 80%; nếu P1 = 0x00 và 15% <= SoC <= 50% thưởng +10 Eco-Points. Mỗi lần đổi pin thành công
    // tăng txCounter, ghi 1 bản ghi nhật ký loại 0x04 (ECO_REWARD, amount = điểm thưởng, có thể 0,
    // balanceAfter = tổng Eco-Points) và ký biên lai miền TX như TOPUP/RETURN/REDEEM.
    // Input: [1B oldBatLen][oldBat][1B newBatLen][newBat][1B returnedSoc (0..100)][4B ts][8B serverNonce][128B issuerSig]
    // Output (140B): [4B earnedPoints][4B totalEcoPoints][4B txCounter][128B cardSig]
    //   cardSig ký 0x54 | uid16 | 0x04 | txCounter | earned | totalEcoPoints | ts | serverNonce
    private void handleSwapBattery(APDU apdu, byte[] buf) {
        requireUserAuthValueOp();
        byte p1 = buf[ISO7816.OFFSET_P1];
        if ((p1 != (byte) 0x00 && p1 != (byte) 0x01) || buf[ISO7816.OFFSET_P2] != (byte) 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        short lc = receiveFull(apdu, buf);
        short dataLen = signedDataLen(lc);
        short off = ISO7816.OFFSET_CDATA;
        short pos = off;
        short end = (short) (off + dataLen);
        if (dataLen < (short) (5 + 4 + NONCE_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        short oldLen = (short) (buf[pos++] & (short) 0x00FF);
        if (oldLen == (short) 0 || oldLen > MAX_BAT_LEN || (short) (pos + oldLen + 2) > end) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short oldOff = pos;
        pos = (short) (pos + oldLen);

        short newLen = (short) (buf[pos++] & (short) 0x00FF);
        if (newLen == (short) 0 || newLen > MAX_BAT_LEN || (short) (pos + newLen + 1 + 4 + NONCE_LEN) != end) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short newOff = pos;
        pos = (short) (pos + newLen);
        short socOff = pos;
        short tsOff = (short) (socOff + 1);
        short nonceOff = (short) (tsOff + 4);

        verifyIssuerSigOrThrow(INS_SWAP_BATTERY, p1, false, buf, off, dataLen, buf, end);

        if (rentalStatus != RENTAL_ACTIVE) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }

        short returnedSoc = (short) (buf[socOff] & (short) 0x00FF);
        if (returnedSoc > (short) MAX_SOC_PERCENT) {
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
        if (UInt32Util.addShort(ecoPoints, (short) 0, earned, ramScratch, (short) 4) != (byte) 0) {
            ISOException.throwIt(SW_WALLET_LIMIT_EXCEEDED);
        }
        // ramScratch[8..11] = nextTxCounter
        if (UInt32Util.addShort(txCounter, (short) 0, (short) 1, ramScratch, (short) 8) != (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        buildCanonicalTxPayload(
                TX_TYPE_ECO_REWARD,
                ramScratch, (short) 8,
                ramScratch, (short) 0,
                ramScratch, (short) 4,
                buf, tsOff,
                buf, nonceOff
        );

        JCSystem.beginTransaction();
        Util.arrayCopy(buf, newOff, batterySerialBuf, (short) 0, newLen);
        batterySerialLen = newLen;
        Util.arrayCopy(ramScratch, (short) 4, ecoPoints, (short) 0, (short) 4);
        Util.arrayCopy(ramScratch, (short) 8, txCounter, (short) 0, (short) 4);
        appendTxLogAtomic();
        JCSystem.commitTransaction();

        UInt32Util.copy(ramScratch, (short) 0, buf, (short) 0);
        UInt32Util.copy(ecoPoints, (short) 0, buf, (short) 4);
        UInt32Util.copy(txCounter, (short) 0, buf, (short) 8);
        short sigLen = signTxPayload(buf, (short) 12);
        apdu.setOutgoingAndSend((short) 0, (short) (12 + sigLen));
    }

    // INS 0x33: Trả xe (PIN + issuer-sig), trừ ví nguyên tử & ký biên lai miền TX.
    // Input (140B): [4B returnTs][8B serverNonce][128B issuerSig]
    // Output (158B): [4B dur][4B blocks][1B tier][1B disc%][4B gross][4B disc][4B final][4B newBalance][4B txCounter][128B cardSig]
    private void handleReturnVehicle(APDU apdu, byte[] buf) {
        requireUserAuthValueOp();
        short lc = receiveFull(apdu, buf);
        short dataLen = signedDataLen(lc);
        if (dataLen != (short) (4 + NONCE_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short retTsOff = ISO7816.OFFSET_CDATA;
        short nonceOff = (short) (retTsOff + 4);
        verifyIssuerSigOrThrow(INS_RETURN_VEHICLE, buf[ISO7816.OFFSET_P1], false, buf, retTsOff, dataLen, buf, (short) (retTsOff + dataLen));

        if (rentalStatus != RENTAL_ACTIVE) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }

        if (UInt32Util.compare(buf, retTsOff, checkoutTs, (short) 0) < (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        // ramScratch: 0 dur | 4 blocks | 8 gross | 12 disc | 16 final | 20 newBal (20..27 scratch mul) | 24 counter | 28 tmp
        UInt32Util.sub(buf, retTsOff, checkoutTs, (short) 0, ramScratch, (short) 0);
        // Từ chối thời lượng phi lý (> 30 ngày) thay vì để phép tính tràn
        if (UInt32Util.compare(ramScratch, (short) 0, MAX_RENTAL_SECONDS_U32, (short) 0) > (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        if (UInt32Util.isZero(ramScratch, (short) 0)) {
            UInt32Util.setShort(ramScratch, (short) 4, (short) 1);
        } else {
            if (UInt32Util.addShort(ramScratch, (short) 0, (short) (BLOCK_SECONDS - 1), ramScratch, (short) 28) != (byte) 0) {
                ISOException.throwIt(ISO7816.SW_WRONG_DATA);
            }
            UInt32Util.divShort(ramScratch, (short) 28, BLOCK_SECONDS, ramScratch, (short) 4);
        }

        if (UInt32Util.mulShort(ramScratch, (short) 4, RATE_PER_BLOCK, ramScratch, (short) 8, ramScratch, (short) 20) != (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        byte discountPct = (byte) 0;
        if (cardTier == (byte) 1) {
            discountPct = DISCOUNT_MONTHLY;
        } else if (cardTier == (byte) 2) {
            discountPct = DISCOUNT_VIP;
        }

        if (discountPct == (byte) 0) {
            UInt32Util.setZero(ramScratch, (short) 12);
        } else {
            if (UInt32Util.mulShort(ramScratch, (short) 8, (short) discountPct, ramScratch, (short) 28, ramScratch, (short) 20) != (byte) 0) {
                ISOException.throwIt(ISO7816.SW_WRONG_DATA);
            }
            UInt32Util.divShort(ramScratch, (short) 28, (short) 100, ramScratch, (short) 12);
        }

        UInt32Util.sub(ramScratch, (short) 8, ramScratch, (short) 12, ramScratch, (short) 16);

        // Chặn trả xe nếu ví không đủ thanh toán (không ghi EEPROM)
        if (UInt32Util.compare(walletBalance, (short) 0, ramScratch, (short) 16) < (byte) 0) {
            ISOException.throwIt(SW_INSUFFICIENT_BALANCE);
        }

        UInt32Util.sub(walletBalance, (short) 0, ramScratch, (short) 16, ramScratch, (short) 20);
        if (UInt32Util.addShort(txCounter, (short) 0, (short) 1, ramScratch, (short) 24) != (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        buildCanonicalTxPayload(
                TX_TYPE_PAY_RENTAL,
                ramScratch, (short) 24,
                ramScratch, (short) 16,
                ramScratch, (short) 20,
                buf, retTsOff,
                buf, nonceOff
        );

        JCSystem.beginTransaction();
        Util.arrayCopy(ramScratch, (short) 20, walletBalance, (short) 0, (short) 4);
        Util.arrayCopy(ramScratch, (short) 24, txCounter, (short) 0, (short) 4);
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

        short sigLen = signTxPayload(buf, pos);
        apdu.setOutgoingAndSend((short) 0, (short) (pos + sigLen));
    }

    // INS 0x40: [4B walletBalance][4B txCounter][4B ecoPoints] (yêu cầu PIN đã xác minh)
    private void handleGetBalance(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (!hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        UInt32Util.copy(walletBalance, (short) 0, buf, (short) 0);
        UInt32Util.copy(txCounter, (short) 0, buf, (short) 4);
        UInt32Util.copy(ecoPoints, (short) 0, buf, (short) 8);
        apdu.setOutgoingAndSend((short) 0, (short) 12);
    }

    // INS 0x41: Nạp tiền tại quầy (issuer-sig; thẻ ký biên lai miền TX)
    // Input (144B): [4B amount][4B timestamp][8B serverNonce][128B issuerSig]
    // Output (136B): [4B txCounter][4B newBalance][128B cardSig]
    private void handleTopUp(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        short dataLen = signedDataLen(lc);
        if (dataLen != (short) (4 + 4 + NONCE_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short amountOff = ISO7816.OFFSET_CDATA;
        short tsOff = (short) (amountOff + 4);
        short nonceOff = (short) (tsOff + 4);
        short sigOff = (short) (nonceOff + NONCE_LEN);

        verifyIssuerSigOrThrow(INS_TOPUP, buf[ISO7816.OFFSET_P1], false, buf, amountOff, dataLen, buf, sigOff);

        if (UInt32Util.isZero(buf, amountOff)) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        byte carry = UInt32Util.add(walletBalance, (short) 0, buf, amountOff, ramScratch, (short) 0);
        if (carry != (byte) 0 || UInt32Util.compare(ramScratch, (short) 0, MAX_WALLET_BALANCE_U32, (short) 0) > (byte) 0) {
            ISOException.throwIt(SW_WALLET_LIMIT_EXCEEDED);
        }
        if (UInt32Util.addShort(txCounter, (short) 0, (short) 1, ramScratch, (short) 4) != (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        buildCanonicalTxPayload(
                TX_TYPE_TOPUP,
                ramScratch, (short) 4,
                buf, amountOff,
                ramScratch, (short) 0,
                buf, tsOff,
                buf, nonceOff
        );

        JCSystem.beginTransaction();
        Util.arrayCopy(ramScratch, (short) 0, walletBalance, (short) 0, (short) 4);
        Util.arrayCopy(ramScratch, (short) 4, txCounter, (short) 0, (short) 4);
        appendTxLogAtomic();
        JCSystem.commitTransaction();

        UInt32Util.copy(txCounter, (short) 0, buf, (short) 0);
        UInt32Util.copy(walletBalance, (short) 0, buf, (short) 4);
        short sigLen = signTxPayload(buf, (short) 8);
        apdu.setOutgoingAndSend((short) 0, (short) (8 + sigLen));
    }

    // INS 0x42: Đổi Eco-Points sang tiền (PIN + issuer-sig; 1 điểm = 500 VND; ký biên lai miền TX)
    // Input (144B): [4B pointsToRedeem][4B timestamp][8B serverNonce][128B issuerSig]
    // Output (140B): [4B txCounter][4B newBalance][4B remainingPoints][128B cardSig]
    private void handleRedeemPoints(APDU apdu, byte[] buf) {
        requireUserAuthValueOp();
        short lc = receiveFull(apdu, buf);
        short dataLen = signedDataLen(lc);
        if (dataLen != (short) (4 + 4 + NONCE_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short ptsOff = ISO7816.OFFSET_CDATA;
        short tsOff = (short) (ptsOff + 4);
        short nonceOff = (short) (tsOff + 4);
        verifyIssuerSigOrThrow(INS_REDEEM_POINTS, buf[ISO7816.OFFSET_P1], false, buf, ptsOff, dataLen, buf, (short) (ptsOff + dataLen));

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
        if (UInt32Util.mulShort(buf, ptsOff, ECO_POINT_VALUE_VND, ramScratch, (short) 0, ramScratch, (short) 20) != (byte) 0) {
            ISOException.throwIt(SW_WALLET_LIMIT_EXCEEDED);
        }
        // ramScratch[4..7] = newBalance = walletBalance + creditedVnd
        byte carry = UInt32Util.add(walletBalance, (short) 0, ramScratch, (short) 0, ramScratch, (short) 4);
        if (carry != (byte) 0 || UInt32Util.compare(ramScratch, (short) 4, MAX_WALLET_BALANCE_U32, (short) 0) > (byte) 0) {
            ISOException.throwIt(SW_WALLET_LIMIT_EXCEEDED);
        }
        // ramScratch[8..11] = remainingPoints = ecoPoints - points
        UInt32Util.sub(ecoPoints, (short) 0, buf, ptsOff, ramScratch, (short) 8);
        // ramScratch[12..15] = nextTxCounter = txCounter + 1
        if (UInt32Util.addShort(txCounter, (short) 0, (short) 1, ramScratch, (short) 12) != (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        buildCanonicalTxPayload(
                TX_TYPE_REDEEM_ECO,
                ramScratch, (short) 12,
                ramScratch, (short) 0,
                ramScratch, (short) 4,
                buf, tsOff,
                buf, nonceOff
        );

        JCSystem.beginTransaction();
        Util.arrayCopy(ramScratch, (short) 4, walletBalance, (short) 0, (short) 4);
        Util.arrayCopy(ramScratch, (short) 8, ecoPoints, (short) 0, (short) 4);
        Util.arrayCopy(ramScratch, (short) 12, txCounter, (short) 0, (short) 4);
        appendTxLogAtomic();
        JCSystem.commitTransaction();

        UInt32Util.copy(txCounter, (short) 0, buf, (short) 0);
        UInt32Util.copy(walletBalance, (short) 0, buf, (short) 4);
        UInt32Util.copy(ecoPoints, (short) 0, buf, (short) 8);
        short sigLen = signTxPayload(buf, (short) 12);
        apdu.setOutgoingAndSend((short) 0, (short) (12 + sigLen));
    }

    /**
     * Dựng payload ký 42B trong RAM: DOMAIN_TX(0x54) | biên lai chuẩn 41B
     *   [16B cardUid][1B txType][4B txCounter][4B amount][4B newBalance][4B timestamp][8B serverNonce]
     */
    private void buildCanonicalTxPayload(
            byte txType,
            byte[] counterBuf, short counterOff,
            byte[] amountBuf, short amountOff,
            byte[] newBalBuf, short newBalOff,
            byte[] tsBuf, short tsOff,
            byte[] nonceBuf, short nonceOff
    ) {
        txSignBuf[0] = DOMAIN_TX;
        Util.arrayCopyNonAtomic(cardUid, (short) 0, txSignBuf, (short) 1, CARD_UID_LEN);
        txSignBuf[17] = txType;
        UInt32Util.copy(counterBuf, counterOff, txSignBuf, (short) 18);
        UInt32Util.copy(amountBuf, amountOff, txSignBuf, (short) 22);
        UInt32Util.copy(newBalBuf, newBalOff, txSignBuf, (short) 26);
        UInt32Util.copy(tsBuf, tsOff, txSignBuf, (short) 30);
        Util.arrayCopyNonAtomic(nonceBuf, nonceOff, txSignBuf, (short) 34, NONCE_LEN);
    }

    /** Ký payload 42B (miền TX) bằng Card Private Key -> out[outOff..]. Trả về độ dài chữ ký. */
    private short signTxPayload(byte[] out, short outOff) {
        rsaSigner.init(rsaKeyPair.getPrivate(), Signature.MODE_SIGN);
        short sigLen = rsaSigner.sign(txSignBuf, (short) 0, TX_SIGN_PAYLOAD_LEN, out, outOff);
        Util.arrayFillNonAtomic(txSignBuf, (short) 0, TX_SIGN_PAYLOAD_LEN, (byte) 0);
        return sigLen;
    }

    // Ghi 17B [txType|txCounter|amount|balanceAfter|timestamp] (txSignBuf[17..33]) vào ring buffer — gọi TRONG transaction
    private void appendTxLogAtomic() {
        short destOff = (short) (txLogHead * TX_LOG_RECORD_LEN);
        Util.arrayCopy(txSignBuf, (short) 17, txLogBuf, destOff, TX_LOG_RECORD_LEN);
        short nextHead = (short) (txLogHead + (short) 1);
        txLogHead = (nextHead >= TX_LOG_CAPACITY) ? (byte) 0 : (byte) nextHead;
        if (txLogCount < (byte) TX_LOG_CAPACITY) {
            txLogCount++;
        }
    }

    // INS 0x43: Đọc tối đa 5 giao dịch gần nhất (mới nhất trước): [1B count][count * 17B] (yêu cầu PIN đã xác minh)
    private void handleGetTxLogs(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (!hasPin || !userPin.isValidated()) {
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
