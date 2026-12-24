package com.emobility.applet;

/**
 * Tiện ích số nguyên không dấu 32-bit (byte[4] Big-Endian) thuần byte/short
 * cho Java Card 3.0.4 Classic (không dùng int/long, không cấp phát bộ nhớ động).
 *
 * Dùng để xử lý Unix timestamp (giây) và tiền tệ VND (tối đa ~4 tỷ) ngay trên chip.
 * Các phép cộng/nhân đều báo tràn (giá trị trả về != 0) thay vì âm thầm quay vòng.
 */
public final class UInt32Util {
    private UInt32Util() {}

    public static void setZero(byte[] dst, short off) {
        dst[off] = (byte) 0;
        dst[(short) (off + 1)] = (byte) 0;
        dst[(short) (off + 2)] = (byte) 0;
        dst[(short) (off + 3)] = (byte) 0;
    }

    public static void setShort(byte[] dst, short off, short val) {
        dst[off] = (byte) 0;
        dst[(short) (off + 1)] = (byte) 0;
        dst[(short) (off + 2)] = (byte) ((val >>> 8) & 0x00FF);
        dst[(short) (off + 3)] = (byte) (val & 0x00FF);
    }

    public static boolean isZero(byte[] a, short off) {
        return a[off] == (byte) 0
                && a[(short) (off + 1)] == (byte) 0
                && a[(short) (off + 2)] == (byte) 0
                && a[(short) (off + 3)] == (byte) 0;
    }

    public static void copy(byte[] src, short srcOff, byte[] dst, short dstOff) {
        dst[dstOff] = src[srcOff];
        dst[(short) (dstOff + 1)] = src[(short) (srcOff + 1)];
        dst[(short) (dstOff + 2)] = src[(short) (srcOff + 2)];
        dst[(short) (dstOff + 3)] = src[(short) (srcOff + 3)];
    }

    /** So sánh 2 số uint32: trả về -1 nếu a < b, 0 nếu a == b, 1 nếu a > b. */
    public static byte compare(byte[] a, short aOff, byte[] b, short bOff) {
        for (short i = (short) 0; i < (short) 4; i++) {
            short av = (short) (a[(short) (aOff + i)] & (short) 0x00FF);
            short bv = (short) (b[(short) (bOff + i)] & (short) 0x00FF);
            if (av < bv) return (byte) -1;
            if (av > bv) return (byte) 1;
        }
        return (byte) 0;
    }

    /** out = a + b (uint32). Trả về carry (1 = tràn, out không hợp lệ; người gọi phải kiểm tra). */
    public static byte add(byte[] a, short aOff, byte[] b, short bOff, byte[] out, short outOff) {
        short carry = (short) 0;
        for (short i = (short) 3; i >= (short) 0; i--) {
            short sum = (short) ((a[(short) (aOff + i)] & (short) 0x00FF)
                    + (b[(short) (bOff + i)] & (short) 0x00FF)
                    + carry);
            out[(short) (outOff + i)] = (byte) (sum & (short) 0x00FF);
            carry = (short) ((sum >>> 8) & (short) 0x0001);
        }
        return (byte) carry;
    }

    /** out = a + val (0 <= val <= 32767). Trả về 1 nếu tràn uint32 (người gọi phải kiểm tra). */
    public static byte addShort(byte[] a, short aOff, short val, byte[] out, short outOff) {
        short carry = val;
        for (short i = (short) 3; i >= (short) 0; i--) {
            short sum = (short) ((a[(short) (aOff + i)] & (short) 0x00FF) + (carry & (short) 0x00FF));
            out[(short) (outOff + i)] = (byte) (sum & (short) 0x00FF);
            carry = (short) (((carry >>> 8) & (short) 0x00FF) + ((sum >>> 8) & (short) 0x00FF));
        }
        return (byte) (carry != (short) 0 ? 1 : 0);
    }

    /** out = a - b (uint32, yêu cầu a >= b). Trả về borrow (0 hoặc 1). */
    public static byte sub(byte[] a, short aOff, byte[] b, short bOff, byte[] out, short outOff) {
        short borrow = (short) 0;
        for (short i = (short) 3; i >= (short) 0; i--) {
            short diff = (short) ((a[(short) (aOff + i)] & (short) 0x00FF)
                    - (b[(short) (bOff + i)] & (short) 0x00FF)
                    - borrow);
            if (diff < (short) 0) {
                diff = (short) (diff + (short) 256);
                borrow = (short) 1;
            } else {
                borrow = (short) 0;
            }
            out[(short) (outOff + i)] = (byte) (diff & (short) 0x00FF);
        }
        return (byte) borrow;
    }

    /** Dịch trái 1 bit: a <<= 1. Trả về bit bị đẩy ra ngoài (1 = tràn). */
    private static byte shiftLeft1(byte[] a, short off) {
        short carry = (short) 0;
        for (short i = (short) 3; i >= (short) 0; i--) {
            short v = (short) (((a[(short) (off + i)] & (short) 0x00FF) << 1) | carry);
            a[(short) (off + i)] = (byte) (v & (short) 0x00FF);
            carry = (short) ((v >>> 8) & (short) 0x0001);
        }
        return (byte) carry;
    }

    /**
     * out = a * factor (0 <= factor <= 32767) bằng phép dịch-cộng nhị phân (không tràn short).
     * Yêu cầu scratch có tối thiểu 8 byte kể từ scratchOff (không trùng vùng nhớ với out).
     * Trả về 1 nếu kết quả vượt quá uint32 (khi đó out KHÔNG hợp lệ, người gọi phải từ chối), 0 nếu hợp lệ.
     */
    public static byte mulShort(byte[] a, short aOff, short factor, byte[] out, short outOff,
                                byte[] scratch, short scratchOff) {
        short accOff = scratchOff;
        short baseOff = (short) (scratchOff + 4);
        setZero(scratch, accOff);
        copy(a, aOff, scratch, baseOff);

        byte overflow = (byte) 0;
        short f = factor;
        if (f < (short) 0) {
            overflow = (byte) 1;
            f = (short) 0;
        }
        while (f > (short) 0) {
            if ((f & (short) 1) != (short) 0) {
                if (add(scratch, accOff, scratch, baseOff, scratch, accOff) != (byte) 0) {
                    overflow = (byte) 1;
                }
            }
            f = (short) (f >>> 1);
            // Chỉ cần dịch base khi còn bit của factor; bit bị đẩy ra khi còn bit => tràn
            if (f > (short) 0 && shiftLeft1(scratch, baseOff) != (byte) 0) {
                overflow = (byte) 1;
            }
        }
        copy(scratch, accOff, out, outOff);
        return overflow;
    }

    /**
     * out = a / divisor (1 <= divisor <= 16383) bằng phép chia nhị phân từng bit.
     * Trả về phần dư (0 .. divisor - 1). Không bao giờ tràn short.
     */
    public static short divShort(byte[] a, short aOff, short divisor, byte[] out, short outOff) {
        short rem = (short) 0;
        for (short byteIdx = (short) 0; byteIdx < (short) 4; byteIdx++) {
            short cur = (short) (a[(short) (aOff + byteIdx)] & (short) 0x00FF);
            short qByte = (short) 0;
            for (short bit = (short) 7; bit >= (short) 0; bit--) {
                short bitVal = (short) ((cur >>> bit) & (short) 1);
                rem = (short) ((rem << 1) | bitVal);
                qByte = (short) (qByte << 1);
                if (rem >= divisor) {
                    rem = (short) (rem - divisor);
                    qByte = (short) (qByte | (short) 1);
                }
            }
            out[(short) (outOff + byteIdx)] = (byte) (qByte & (short) 0x00FF);
        }
        return rem;
    }
}
