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

    // Bảng mã lệnh INS
    public static final byte INS_GET_STATUS       = (byte) 0x01;
    public static final byte INS_LOGOUT           = (byte) 0x03;
    public static final byte INS_CREATE_PIN       = (byte) 0x10;
    public static final byte INS_VERIFY_PIN       = (byte) 0x11;
    public static final byte INS_CHANGE_PIN       = (byte) 0x12;
    public static final byte INS_UNBLOCK_PIN      = (byte) 0x13;
    public static final byte INS_SET_INFO         = (byte) 0x20;
    public static final byte INS_GET_INFO         = (byte) 0x21;
    public static final byte INS_GET_RENTAL_STATE = (byte) 0x30;
    public static final byte INS_RENT_VEHICLE     = (byte) 0x31;
    public static final byte INS_RETURN_VEHICLE   = (byte) 0x33;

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

    // Giới hạn & đơn giá nghiệp vụ Thuê/Trả xe điện trên chip
    public static final short MAX_VEH_LEN       = (short) 20;
    public static final short MAX_BAT_LEN       = (short) 20;
    public static final byte  RENTAL_IDLE       = (byte) 0;
    public static final byte  RENTAL_ACTIVE     = (byte) 1;
    public static final short BLOCK_SECONDS     = (short) 900;   // 15 phút = 900 giây
    public static final short RATE_PER_BLOCK    = (short) 5000;  // 5.000 VND / block 15 phút
    public static final byte  DISCOUNT_MONTHLY  = (byte) 20;     // Hạng Vé tháng: giảm 20%
    public static final byte  DISCOUNT_VIP      = (byte) 40;     // Hạng VIP: giảm 40%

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
        this.userPin = new OwnerPIN(PIN_TRY_LIMIT, PIN_MAX_LEN);
        this.adminPuk = new OwnerPIN(PUK_TRY_LIMIT, PUK_LEN);
        this.adminPuk.update(DEFAULT_ADMIN_PUK, (short) 0, PUK_LEN);

        this.hasPin = false;
        this.hasInfo = false;
        this.cardTier = (byte) 0;
        this.infoBuf = new byte[INFO_BUF_MAX];
        this.infoLen = (short) 0;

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

    // INS 0x01: Trả về 6 byte trạng thái [hasPin, pinTries, isValidated, hasInfo, cardTier, rentalStatus]
    private void handleGetStatus(APDU apdu, byte[] buf) {
        buf[0] = hasPin ? (byte) 1 : (byte) 0;
        buf[1] = hasPin ? userPin.getTriesRemaining() : PIN_TRY_LIMIT;
        buf[2] = (hasPin && userPin.isValidated()) ? (byte) 1 : (byte) 0;
        buf[3] = hasInfo ? (byte) 1 : (byte) 0;
        buf[4] = cardTier;
        buf[5] = rentalStatus;
        apdu.setOutgoingAndSend((short) 0, (short) 6);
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

    // INS 0x30: Đọc trạng thái thuê xe trên chip
    // R-APDU: [1B status][4B checkoutTs][1B vehLen][vehId][1B batLen][batSerial]
    private void handleGetRentalState(APDU apdu, byte[] buf) {
        if (!hasPin || !userPin.isValidated()) {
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
        if (!hasPin || !userPin.isValidated()) {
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
        if (!hasPin || !userPin.isValidated()) {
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

        // grossFee = blocks * 5000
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
