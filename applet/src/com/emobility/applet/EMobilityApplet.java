package com.emobility.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;

/**
 * JavaCard E-Mobility Applet — Báo cáo Tiến độ Lần 1 (30/11/2026).
 *
 * Gồm đầy đủ các chức năng cốt lõi trên chip (1 file duy nhất, thuần byte/short):
 *  - INS 0x01 (GET_STATUS) : Kiểm tra trạng thái thẻ, số lần nhập PIN còn lại
 *  - INS 0x03 (LOGOUT)     : Đăng xuất phiên làm việc
 *  - INS 0x10 (CREATE_PIN) : Tạo mã PIN chủ thẻ ban đầu (4..8 chữ số, tối đa 3 lần sai)
 *  - INS 0x11 (VERIFY_PIN) : Kiểm tra mã PIN (tự động khóa thẻ sau 3 lần nhập sai -> SW=6983)
 *  - INS 0x12 (CHANGE_PIN) : Thay đổi mã PIN (yêu cầu nhập đúng PIN cũ)
 *  - INS 0x13 (UNBLOCK_PIN): Mở khóa thẻ bằng mã PUK Quản trị mặc định ("87654321")
 *  - INS 0x20 (SET_INFO)   : Lưu thông tin chủ thẻ (Hạng thẻ, Mã KH, Họ tên, Ngày sinh, CCCD) vào EEPROM
 *  - INS 0x21 (GET_INFO)   : Đọc thông tin chủ thẻ từ EEPROM
 */
public class EMobilityApplet extends Applet {
    public static final byte CLA = (byte) 0x80;

    // Bảng mã lệnh INS cho Báo cáo Lần 1
    public static final byte INS_GET_STATUS  = (byte) 0x01;
    public static final byte INS_LOGOUT      = (byte) 0x03;
    public static final byte INS_CREATE_PIN  = (byte) 0x10;
    public static final byte INS_VERIFY_PIN  = (byte) 0x11;
    public static final byte INS_CHANGE_PIN  = (byte) 0x12;
    public static final byte INS_UNBLOCK_PIN = (byte) 0x13;
    public static final byte INS_SET_INFO    = (byte) 0x20;
    public static final byte INS_GET_INFO    = (byte) 0x21;

    // Cấu hình giới hạn PIN & PUK
    public static final byte PIN_TRY_LIMIT = (byte) 3;
    public static final byte PIN_MIN_LEN   = (byte) 4;
    public static final byte PIN_MAX_LEN   = (byte) 8;
    public static final byte PUK_TRY_LIMIT = (byte) 5;
    public static final byte PUK_LEN       = (byte) 8;

    // Giới hạn độ dài trường thông tin (tính theo byte UTF-8)
    public static final short MAX_ID_LEN   = (short) 20;
    public static final short MAX_NAME_LEN = (short) 64;
    public static final short MAX_DOB_LEN  = (short) 12;
    public static final short MAX_CCCD_LEN = (short) 20;
    public static final short INFO_BUF_MAX = (short) 128;

    // Mã lỗi chuẩn ISO 7816-4
    public static final short SW_AUTH_REQUIRED            = (short) 0x6982;
    public static final short SW_PIN_LOCKED               = (short) 0x6983;
    public static final short SW_CONDITIONS_NOT_SATISFIED = (short) 0x6985;
    public static final short SW_FILE_FULL                = (short) 0x6A84;
    public static final short SW_DATA_NOT_FOUND           = (short) 0x6A88;

    // Mã PUK Quản trị mặc định: "87654321"
    private static final byte[] DEFAULT_ADMIN_PUK = {
        (byte) '8', (byte) '7', (byte) '6', (byte) '5',
        (byte) '4', (byte) '3', (byte) '2', (byte) '1'
    };

    // Dữ liệu bền vững lưu trong EEPROM của thẻ
    private final OwnerPIN userPin;
    private final OwnerPIN adminPuk;
    private boolean hasPin;
    private boolean hasInfo;
    private byte cardTier;
    private final byte[] infoBuf;
    private short infoLen;

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        EMobilityApplet applet = new EMobilityApplet();
        if (bLength > (byte) 0 && bArray[bOffset] > (byte) 0) {
            applet.register(bArray, (short) (bOffset + 1), bArray[bOffset]);
        } else {
            applet.register();
        }
    }

    protected EMobilityApplet() {
        this.userPin = new OwnerPIN(PIN_TRY_LIMIT, PIN_MAX_LEN);
        this.adminPuk = new OwnerPIN(PUK_TRY_LIMIT, PUK_LEN);
        this.adminPuk.update(DEFAULT_ADMIN_PUK, (short) 0, PUK_LEN);

        this.hasPin = false;
        this.hasInfo = false;
        this.cardTier = (byte) 0;
        this.infoBuf = new byte[INFO_BUF_MAX];
        this.infoLen = (short) 0;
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

    // INS 0x01: Trả về 5 byte trạng thái [hasPin, pinTries, isValidated, hasInfo, cardTier]
    private void handleGetStatus(APDU apdu, byte[] buf) {
        buf[0] = hasPin ? (byte) 1 : (byte) 0;
        buf[1] = hasPin ? userPin.getTriesRemaining() : PIN_TRY_LIMIT;
        buf[2] = (hasPin && userPin.isValidated()) ? (byte) 1 : (byte) 0;
        buf[3] = hasInfo ? (byte) 1 : (byte) 0;
        buf[4] = cardTier;
        apdu.setOutgoingAndSend((short) 0, (short) 5);
    }

    // INS 0x10: Tạo mã PIN lần đầu cho thẻ trắng
    private void handleCreatePin(APDU apdu, byte[] buf) {
        if (hasPin) {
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
        if (!hasPin) {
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
        checkPinOrThrow(buf, oldOff, oldLen);

        JCSystem.beginTransaction();
        userPin.update(buf, newOff, (byte) newLen);
        JCSystem.commitTransaction();

        userPin.check(buf, newOff, (byte) newLen);
    }

    // INS 0x13: Mở khóa thẻ bằng mã PUK Quản trị [1B pukLen][puk][1B newPinLen][newPin]
    private void handleUnblockPin(APDU apdu, byte[] buf) {
        if (!hasPin) {
            ISOException.throwIt(SW_CONDITIONS_NOT_SATISFIED);
        }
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
        short newLen = (short) (buf[(short) (pukOff + pukLen)] & (short) 0x00FF);
        short newOff = (short) (pukOff + pukLen + 1);
        if ((short) (2 + pukLen + newLen) != lc) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }

        if (adminPuk.getTriesRemaining() == (byte) 0) {
            ISOException.throwIt(SW_PIN_LOCKED);
        }
        validateDigits(buf, pukOff, pukLen, PUK_LEN, PUK_LEN);
        validateDigits(buf, newOff, newLen, PIN_MIN_LEN, PIN_MAX_LEN);

        if (!adminPuk.check(buf, pukOff, (byte) pukLen)) {
            byte rem = adminPuk.getTriesRemaining();
            if (rem == (byte) 0) {
                ISOException.throwIt(SW_PIN_LOCKED);
            }
            ISOException.throwIt((short) ((short) 0x63C0 | (short) (rem & (short) 0x000F)));
        }

        JCSystem.beginTransaction();
        userPin.update(buf, newOff, (byte) newLen);
        JCSystem.commitTransaction();

        adminPuk.reset();
        userPin.reset();
    }

    // INS 0x20: Lưu thông tin lên EEPROM [1B tier][1B idLen][id][1B nameLen][name][1B dobLen][dob][1B cccdLen][cccd]
    private void handleSetInfo(APDU apdu, byte[] buf) {
        if (!hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        short lc = receiveFull(apdu, buf);
        short off = ISO7816.OFFSET_CDATA;
        if (lc < (short) 5) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (lc > INFO_BUF_MAX) {
            ISOException.throwIt(SW_FILE_FULL);
        }

        short pos = off;
        short end = (short) (off + lc);

        byte tier = buf[pos++];
        if (tier < (byte) 0 || tier > (byte) 2) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }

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
        if (pos != end) ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);

        JCSystem.beginTransaction();
        Util.arrayCopy(buf, off, infoBuf, (short) 0, lc);
        infoLen = lc;
        cardTier = tier;
        hasInfo = true;
        JCSystem.commitTransaction();
    }

    // INS 0x21: Đọc thông tin chủ thẻ từ EEPROM
    private void handleGetInfo(APDU apdu, byte[] buf) {
        if (!hasPin || !userPin.isValidated()) {
            ISOException.throwIt(SW_AUTH_REQUIRED);
        }
        if (!hasInfo || infoLen == (short) 0) {
            ISOException.throwIt(SW_DATA_NOT_FOUND);
        }
        Util.arrayCopyNonAtomic(infoBuf, (short) 0, buf, (short) 0, infoLen);
        apdu.setOutgoingAndSend((short) 0, infoLen);
    }
}
