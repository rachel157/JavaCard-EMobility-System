package com.emobility.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;
import javacard.security.RandomData;

/**
 * JavaCard E-Mobility Applet (Java Card 3.0.4 Classic).
 *
 * Luồng vòng đời thẻ:
 *  - INS 0x01 (GET_STATUS)      : Trạng thái thẻ (16B: isIssued, hasPin, pinTries, auth, hasInfo, tier, rental, pukTries, 8B cardUid)
 *  - INS 0x02 (ISSUE_CARD)      : Quản trị viên phát hành phôi trắng (gán PUK riêng 8 số, hạng thẻ, hồ sơ; sinh 8B cardUid)
 *  - INS 0x03 (LOGOUT)          : Đăng xuất phiên làm việc
 *  - INS 0x10 (CREATE_PIN)      : Khách hàng tự đăng ký mã PIN lần đầu (hoặc sau khi Admin mở khóa PUK)
 *  - INS 0x11 (VERIFY_PIN)      : Kiểm tra mã PIN (tự động khóa thẻ sau 3 lần nhập sai -> SW=6983)
 *  - INS 0x12 (CHANGE_PIN)      : Thay đổi mã PIN (yêu cầu nhập đúng PIN cũ)
 *  - INS 0x13 (UNBLOCK_PIN)     : Admin mở khóa thẻ bằng PUK riêng -> reset PIN về trạng thái chưa tạo để khách tự đặt lại
 *  - INS 0x20 (SET_INFO)        : Khách hàng cập nhật thông tin cơ bản (không thể tự đổi hạng thẻ)
 *  - INS 0x21 (GET_INFO)        : Đọc hạng thẻ & thông tin chủ thẻ từ EEPROM
 *  - INS 0x22 (SET_TIER)        : Admin đổi hạng thẻ (Thường/Vé tháng/VIP) bằng mã PUK của thẻ
 *  - INS 0x30 (GET_RENTAL_STATE): Đọc trạng thái thuê xe trên chip
 *  - INS 0x31 (RENT_VEHICLE)    : Nhận xe điện & ghi nguyên tử mã xe, seri pin, thời gian nhận vào EEPROM
 *  - INS 0x33 (RETURN_VEHICLE)  : Trả xe & tự tính cước + chiết khấu theo hạng thẻ trực tiếp trên chip (22B biên lai)
 */
public class EMobilityApplet extends Applet {
    public static final byte CLA = (byte) 0x80;

    // Bảng mã lệnh INS
    public static final byte INS_GET_STATUS       = (byte) 0x01;
    public static final byte INS_ISSUE_CARD       = (byte) 0x02;
    public static final byte INS_LOGOUT           = (byte) 0x03;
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
    public static final byte INS_RETURN_VEHICLE   = (byte) 0x33;

    // Cấu hình giới hạn PIN, PUK & UID
    public static final byte  PIN_TRY_LIMIT = (byte) 3;
    public static final byte  PIN_MIN_LEN   = (byte) 4;
    public static final byte  PIN_MAX_LEN   = (byte) 8;
    public static final byte  PUK_TRY_LIMIT = (byte) 5;
    public static final byte  PUK_LEN       = (byte) 8;
    public static final short CARD_UID_LEN  = (short) 8;

    // Giới hạn độ dài trường thông tin (tính theo byte UTF-8)
    public static final short MAX_ID_LEN   = (short) 20;
    public static final short MAX_NAME_LEN = (short) 64;
    public static final short MAX_DOB_LEN  = (short) 12;
    public static final short MAX_CCCD_LEN     = (short) 20;
    public static final short INFO_BUF_MAX     = (short) 128;
    public static final short MAX_AVATAR_LEN   = (short) 8192;
    public static final short AVATAR_CHUNK_MAX = (short) 200;

    // Giới hạn & đơn giá nghiệp vụ Thuê/Trả xe điện trên chip
    public static final short MAX_VEH_LEN       = (short) 20;
    public static final short MAX_BAT_LEN       = (short) 20;
    public static final byte  RENTAL_IDLE       = (byte) 0;
    public static final byte  RENTAL_ACTIVE     = (byte) 1;
    public static final short BLOCK_SECONDS     = (short) 60;    // 1 phút = 60 giây
    public static final short RATE_PER_BLOCK    = (short) 400;   // 400 VND / phút
    public static final byte  DISCOUNT_MONTHLY  = (byte) 20;     // Hạng Vé tháng: giảm 20%
    public static final byte  DISCOUNT_VIP      = (byte) 40;     // Hạng VIP: giảm 40%

    // Mã lỗi chuẩn ISO 7816-4
    public static final short SW_AUTH_REQUIRED            = (short) 0x6982;
    public static final short SW_PIN_LOCKED               = (short) 0x6983;
    public static final short SW_CONDITIONS_NOT_SATISFIED = (short) 0x6985;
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
    private final OwnerPIN adminPuk;
    private final RandomData random;
    private final byte[] cardUid;
    private boolean isIssued;
    private boolean hasPin;
    private boolean hasInfo;
    private byte cardTier;
    private final byte[] infoBuf;
    private short infoLen;
    private final byte[] avatarBuf;
    private final byte[] avatarTempBuf;
    private short avatarLen;
    private final short[] avatarWriteOffset;

    // Trạng thái thuê xe điện lưu bền vững trên EEPROM
    private byte rentalStatus;
    private final byte[] checkoutTs;
    private final byte[] vehicleIdBuf;
    private short vehicleIdLen;
    private final byte[] batterySerialBuf;
    private short batterySerialLen;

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
        this.adminPuk = new OwnerPIN(PUK_TRY_LIMIT, PUK_LEN);
        this.random = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        this.cardUid = new byte[CARD_UID_LEN];

        this.isIssued = false;
        this.hasPin = false;
        this.hasInfo = false;
        this.cardTier = (byte) 0;
        this.infoBuf = new byte[INFO_BUF_MAX];
        this.infoLen = (short) 0;
        this.avatarBuf = new byte[MAX_AVATAR_LEN];
        this.avatarTempBuf = new byte[MAX_AVATAR_LEN];
        this.avatarLen = (short) 0;
        this.avatarWriteOffset = JCSystem.makeTransientShortArray((short) 1, JCSystem.CLEAR_ON_DESELECT);

        this.rentalStatus = RENTAL_IDLE;
        this.checkoutTs = new byte[4];
        this.vehicleIdBuf = new byte[MAX_VEH_LEN];
        this.vehicleIdLen = (short) 0;
        this.batterySerialBuf = new byte[MAX_BAT_LEN];
        this.batterySerialLen = (short) 0;
        this.ramScratch = JCSystem.makeTransientByteArray((short) 32, JCSystem.CLEAR_ON_DESELECT);
    }

    public void deselect() {
        userPin.reset();
        adminPuk.reset();
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            userPin.reset();
            adminPuk.reset();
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
                userPin.reset();
                adminPuk.reset();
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
            case INS_RETURN_VEHICLE:
                handleReturnVehicle(apdu, buf);
                break;
            default:
                ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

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

    private void checkAdminPukOrThrow(byte[] buf, short off, short len) {
        if (adminPuk.getTriesRemaining() == (byte) 0) {
            ISOException.throwIt(SW_PIN_LOCKED);
        }
        validateDigits(buf, off, len, PUK_LEN, PUK_LEN);
        if (!adminPuk.check(buf, off, PUK_LEN)) {
            byte rem = adminPuk.getTriesRemaining();
            adminPuk.reset();
            if (rem == (byte) 0) {
                ISOException.throwIt(SW_PIN_LOCKED);
            }
            ISOException.throwIt((short) ((short) 0x63C0 | (short) (rem & (short) 0x000F)));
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

    // INS 0x01: Trả về 16 byte trạng thái:
    // [isIssued, hasPin, pinTries, isValidated, hasInfo, cardTier, rentalStatus, pukTries, 8B cardUid]
    private void handleGetStatus(APDU apdu, byte[] buf) {
        buf[0] = isIssued ? (byte) 1 : (byte) 0;
        buf[1] = hasPin ? (byte) 1 : (byte) 0;
        buf[2] = hasPin ? userPin.getTriesRemaining() : PIN_TRY_LIMIT;
        buf[3] = (isIssued && hasPin && userPin.isValidated()) ? (byte) 1 : (byte) 0;
        buf[4] = hasInfo ? (byte) 1 : (byte) 0;
        buf[5] = cardTier;
        buf[6] = rentalStatus;
        buf[7] = isIssued ? adminPuk.getTriesRemaining() : PUK_TRY_LIMIT;
        Util.arrayCopyNonAtomic(cardUid, (short) 0, buf, (short) 8, CARD_UID_LEN);
        apdu.setOutgoingAndSend((short) 0, (short) 16);
    }

    // INS 0x02: Quản trị viên phát hành phôi thẻ trắng (không đặt PIN hộ khách)
    // C-APDU: [1B pukLen(8)][8B puk][1B tier][4 trường info][tùy chọn 8B hostSeed]
    // R-APDU: [8B cardUid]
    private void handleIssueCard(APDU apdu, byte[] buf) {
        if (isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (lc < (short) (1 + PUK_LEN + 1 + 4)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short pukLen = (short) (buf[off] & (short) 0x00FF);
        if (pukLen != (short) PUK_LEN) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short pukOff = (short) (off + 1);
        validateDigits(buf, pukOff, pukLen, PUK_LEN, PUK_LEN);

        short tierOff = (short) (pukOff + PUK_LEN);
        byte tier = buf[tierOff];
        if (tier < (byte) 0 || tier > (byte) 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        short infoOff = (short) (tierOff + 1);
        short rem = (short) (lc - (short) (1 + PUK_LEN + 1));
        short infoBytesLen = parseInfoBlockLen(buf, infoOff, rem);
        if (rem != infoBytesLen && rem != (short) (infoBytesLen + (short) 8)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        byte p1 = buf[ISO7816.OFFSET_P1];
        if (p1 != (byte) 0x00 && p1 != (byte) 0x01) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (p1 == (byte) 0x01 && rem != (short) (infoBytesLen + CARD_UID_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        JCSystem.beginTransaction();
        if (p1 == (byte) 0x01) {
            Util.arrayCopy(buf, (short) (infoOff + infoBytesLen), cardUid, (short) 0, CARD_UID_LEN);
        } else {
            random.setSeed(buf, off, lc);
            random.generateData(cardUid, (short) 0, CARD_UID_LEN);
        }
        adminPuk.update(buf, pukOff, PUK_LEN);
        Util.arrayCopy(buf, infoOff, infoBuf, (short) 0, infoBytesLen);
        infoLen = infoBytesLen;
        cardTier = tier;
        hasInfo = true;
        isIssued = true;
        hasPin = false;
        JCSystem.commitTransaction();

        Util.arrayCopyNonAtomic(cardUid, (short) 0, buf, (short) 0, CARD_UID_LEN);
        apdu.setOutgoingAndSend((short) 0, CARD_UID_LEN);
    }

    // INS 0x10: Khách hàng tự đăng ký mã PIN lần đầu (hoặc sau khi Admin mở khóa PUK)
    private void handleCreatePin(APDU apdu, byte[] buf) {
        if (!isIssued || hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        validateDigits(buf, ISO7816.OFFSET_CDATA, lc, PIN_MIN_LEN, PIN_MAX_LEN);

        JCSystem.beginTransaction();
        userPin.update(buf, ISO7816.OFFSET_CDATA, (byte) lc);
        hasPin = true;
        JCSystem.commitTransaction();
    }

    private void checkPinOrThrow(byte[] buf, short off, short len) {
        if (!isIssued || !hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (userPin.getTriesRemaining() == (byte) 0) {
            userPin.reset();
            ISOException.throwIt(SW_PIN_LOCKED);
        }
        validateDigits(buf, off, len, PIN_MIN_LEN, PIN_MAX_LEN);
        if (!userPin.check(buf, off, (byte) len)) {
            byte rem = userPin.getTriesRemaining();
            userPin.reset();
            if (rem == (byte) 0) {
                ISOException.throwIt(SW_PIN_LOCKED);
            }
            ISOException.throwIt((short) ((short) 0x63C0 | (short) (rem & (short) 0x000F)));
        }
    }

    // INS 0x11: Kiểm tra mã PIN (sai 3 lần tự khóa trả SW=6983)
    private void handleVerifyPin(APDU apdu, byte[] buf) {
        short lc = receiveFull(apdu, buf);
        checkPinOrThrow(buf, ISO7816.OFFSET_CDATA, lc);
    }

    // INS 0x12: Thay đổi mã PIN [1B oldLen][oldPin][1B newLen][newPin]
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
        if (!isIssued || !hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (userPin.getTriesRemaining() == (byte) 0) {
            userPin.reset();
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
                userPin.reset();
                ISOException.throwIt(SW_PIN_LOCKED);
            }
            if (wasAuthed) {
                userPin.restoreValidated();
            } else {
                userPin.reset();
            }
            ISOException.throwIt((short) ((short) 0x63C0 | (short) (rem & (short) 0x000F)));
        }

        JCSystem.beginTransaction();
        userPin.update(buf, newOff, (byte) newLen);
        JCSystem.commitTransaction();

        userPin.check(buf, newOff, (byte) newLen);
    }

    // INS 0x13: Admin mở khóa thẻ bằng PUK riêng [8B puk]
    // Khôi phục lượt thử về 3/3 và đưa hasPin = false để khách tự đặt lại PIN mới
    private void handleUnblockPin(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != (short) PUK_LEN) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        checkAdminPukOrThrow(buf, ISO7816.OFFSET_CDATA, lc);

        JCSystem.beginTransaction();
        userPin.resetAndUnblock();
        hasPin = false;
        JCSystem.commitTransaction();

        adminPuk.reset();
    }

    // INS 0x20: Khách hàng cập nhật thông tin cá nhân (không được đổi cardTier)
    // C-APDU: [1B idLen][id][1B nameLen][name][1B dobLen][dob][1B cccdLen][cccd]
    private void handleSetInfo(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (parseInfoBlockLen(buf, off, lc) != lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        JCSystem.beginTransaction();
        Util.arrayCopy(buf, off, infoBuf, (short) 0, lc);
        infoLen = lc;
        hasInfo = true;
        JCSystem.commitTransaction();
    }

    // INS 0x21: Đọc hạng thẻ & thông tin chủ thẻ từ EEPROM
    // R-APDU: [1B cardTier][1B idLen][id][1B nameLen][name][1B dobLen][dob][1B cccdLen][cccd]
    private void handleGetInfo(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        if (!hasInfo || infoLen == (short) 0) {
            ISOException.throwIt(SW_DATA_NOT_FOUND);
        }
        buf[0] = cardTier;
        Util.arrayCopyNonAtomic(infoBuf, (short) 0, buf, (short) 1, infoLen);
        apdu.setOutgoingAndSend((short) 0, (short) (1 + infoLen));
    }

    // INS 0x22: Admin cập nhật hạng thẻ bằng PUK riêng [1B newTier][8B puk]
    private void handleSetTier(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != (short) (1 + PUK_LEN)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short off = ISO7816.OFFSET_CDATA;
        byte newTier = buf[off];
        if (newTier < (byte) 0 || newTier > (byte) 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        checkAdminPukOrThrow(buf, (short) (off + 1), (short) PUK_LEN);

        JCSystem.beginTransaction();
        cardTier = newTier;
        JCSystem.commitTransaction();

        adminPuk.reset();
    }

    // INS 0x23: Ghi ảnh đại diện phân mảnh vào vùng nhớ tạm, commit nguyên tử khi có cờ finish (bit 0x02)
    // P1: bit 0x01 = start (reset offset = 0), bit 0x02 = finish (commit nguyên tử). P1 = 0x03 & Lc = 0: xóa ảnh.
    // P2: 0x00
    private void handleSetAvatar(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        if (hasPin && !userPin.isValidated()) {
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

        if (isFinish) {
            JCSystem.beginTransaction();
            if (newOff > (short) 0) {
                Util.arrayCopy(avatarTempBuf, (short) 0, avatarBuf, (short) 0, newOff);
            }
            avatarLen = newOff;
            JCSystem.commitTransaction();
            avatarWriteOffset[0] = (short) 0;
        }
    }

    // INS 0x24: Đọc kích thước (P1=FF, P2=FF -> 2B big-endian) hoặc đọc từng mảnh 200B tại offset = (P1<<8)|P2
    private void handleGetAvatar(APDU apdu, byte[] buf) {
        if (!isIssued) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        byte p1 = buf[ISO7816.OFFSET_P1];
        byte p2 = buf[ISO7816.OFFSET_P2];
        if (p1 == (byte) 0xFF && p2 == (byte) 0xFF) {
            Util.setShort(buf, (short) 0, avatarLen);
            apdu.setOutgoingAndSend((short) 0, (short) 2);
            return;
        }
        if ((p1 & (byte) 0x80) != (byte) 0) {
            apdu.setOutgoingAndSend((short) 0, (short) 0);
            return;
        }
        short offset = Util.makeShort(p1, p2);
        if (offset >= avatarLen) {
            apdu.setOutgoingAndSend((short) 0, (short) 0);
            return;
        }
        short remaining = (short) (avatarLen - offset);
        short toSend = remaining > AVATAR_CHUNK_MAX ? AVATAR_CHUNK_MAX : remaining;
        Util.arrayCopyNonAtomic(avatarBuf, offset, buf, (short) 0, toSend);
        apdu.setOutgoingAndSend((short) 0, toSend);
    }

    // INS 0x30: Đọc trạng thái thuê xe trên chip
    // R-APDU: [1B status][4B checkoutTs][1B vehLen][vehId][1B batLen][batSerial]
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

    // INS 0x31: Nhận xe điện — ghi trực tiếp trạng thái thuê, mã xe, seri pin, thời gian nhận vào EEPROM
    // C-APDU: [4B checkoutTs][1B vehLen][vehId (1..20B)][1B batLen][batSerial (1..20B)]
    private void handleRentVehicle(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        if (rentalStatus != RENTAL_IDLE) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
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

    // INS 0x33: Trả xe điện & tự động tính cước + chiết khấu theo hạng thẻ trực tiếp trên chip
    // C-APDU: [4B returnTs]
    // R-APDU (22B): [4B durationSec][4B blocks][1B tier][1B discountPct][4B grossFee][4B discountAmt][4B finalFee]
    private void handleReturnVehicle(APDU apdu, byte[] buf) {
        if (!isIssued || !hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        if (rentalStatus != RENTAL_ACTIVE) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
        short lc = receiveFull(apdu, buf);
        if (lc != (short) 4) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        short retTsOff = ISO7816.OFFSET_CDATA;
        if (UInt32Util.compare(buf, retTsOff, checkoutTs, (short) 0) < (byte) 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

        // Layout ramScratch:
        // 0..3: durationSec | 4..7: blocks | 8..11: grossFee | 12..15: discountAmt
        // 16..19: finalFee  | 20..27: mulScratch (8B) | 28..31: temp32 (4B)
        UInt32Util.sub(buf, retTsOff, checkoutTs, (short) 0, ramScratch, (short) 0);

        if (UInt32Util.isZero(ramScratch, (short) 0)) {
            UInt32Util.setShort(ramScratch, (short) 4, (short) 1);
        } else {
            UInt32Util.addShort(ramScratch, (short) 0, (short) (BLOCK_SECONDS - 1), ramScratch, (short) 28);
            UInt32Util.divShort(ramScratch, (short) 28, BLOCK_SECONDS, ramScratch, (short) 4);
        }

        // grossFee = billedMinutes * 400
        UInt32Util.mulShort(ramScratch, (short) 4, RATE_PER_BLOCK, ramScratch, (short) 8, ramScratch, (short) 20);

        // Chiết khấu theo hạng thẻ: Thường 0%, Vé tháng 20%, VIP 40%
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

        // finalFee = grossFee - discountAmt
        UInt32Util.sub(ramScratch, (short) 8, ramScratch, (short) 12, ramScratch, (short) 16);

        // Xóa trạng thái thuê xe nguyên tử trên EEPROM
        JCSystem.beginTransaction();
        rentalStatus = RENTAL_IDLE;
        UInt32Util.setZero(checkoutTs, (short) 0);
        vehicleIdLen = (short) 0;
        batterySerialLen = (short) 0;
        JCSystem.commitTransaction();

        // Đóng gói biên lai 22 byte trả về Kiosk
        short pos = (short) 0;
        UInt32Util.copy(ramScratch, (short) 0, buf, pos);  pos = (short) (pos + 4); // durationSec
        UInt32Util.copy(ramScratch, (short) 4, buf, pos);  pos = (short) (pos + 4); // blocks
        buf[pos++] = cardTier;
        buf[pos++] = discountPct;
        UInt32Util.copy(ramScratch, (short) 8, buf, pos);  pos = (short) (pos + 4); // grossFee
        UInt32Util.copy(ramScratch, (short) 12, buf, pos); pos = (short) (pos + 4); // discountAmt
        UInt32Util.copy(ramScratch, (short) 16, buf, pos); pos = (short) (pos + 4); // finalFee
        apdu.setOutgoingAndSend((short) 0, pos);
    }
}
