package com.emobility.applet;

import javacard.framework.Util;

/**
 * Pure Java Card 3.0.4 Classic (byte/short only, zero int) unsigned 32-bit big-endian arithmetic.
 */
public final class UInt32Util {
    private UInt32Util() {
    }

    public static void zero(byte[] buf, short off) {
        buf[off] = (byte) 0;
        buf[(short) (off + 1)] = (byte) 0;
        buf[(short) (off + 2)] = (byte) 0;
        buf[(short) (off + 3)] = (byte) 0;
    }

    public static void copy(byte[] src, short sOff, byte[] dst, short dOff) {
        Util.arrayCopyNonAtomic(src, sOff, dst, dOff, (short) 4);
    }

    public static void setShort(byte[] buf, short off, short val) {
        buf[off] = (byte) 0;
        buf[(short) (off + 1)] = (byte) 0;
        buf[(short) (off + 2)] = (byte) ((val >>> 8) & (short) 0x00FF);
        buf[(short) (off + 3)] = (byte) (val & (short) 0x00FF);
    }

    public static boolean isZero(byte[] buf, short off) {
        return buf[off] == (byte) 0
                && buf[(short) (off + 1)] == (byte) 0
                && buf[(short) (off + 2)] == (byte) 0
                && buf[(short) (off + 3)] == (byte) 0;
    }

    public static byte compare(byte[] a, short aOff, byte[] b, short bOff) {
        for (short i = (short) 0; i < (short) 4; i++) {
            short av = (short) (a[(short) (aOff + i)] & (short) 0x00FF);
            short bv = (short) (b[(short) (bOff + i)] & (short) 0x00FF);
            if (av < bv) {
                return (byte) -1;
            }
            if (av > bv) {
                return (byte) 1;
            }
        }
        return (byte) 0;
    }

    public static boolean add(byte[] a, short aOff, byte[] b, short bOff, byte[] out, short oOff) {
        short carry = (short) 0;
        for (short i = (short) 3; i >= (short) 0; i--) {
            short av = (short) (a[(short) (aOff + i)] & (short) 0x00FF);
            short bv = (short) (b[(short) (bOff + i)] & (short) 0x00FF);
            short sum = (short) (av + bv + carry);
            out[(short) (oOff + i)] = (byte) (sum & (short) 0x00FF);
            carry = (short) ((sum >>> 8) & (short) 0x0001);
        }
        return carry == (short) 0;
    }

    public static boolean increment(byte[] a, short aOff) {
        short carry = (short) 1;
        for (short i = (short) 3; i >= (short) 0; i--) {
            short av = (short) (a[(short) (aOff + i)] & (short) 0x00FF);
            short sum = (short) (av + carry);
            a[(short) (aOff + i)] = (byte) (sum & (short) 0x00FF);
            carry = (short) ((sum >>> 8) & (short) 0x0001);
        }
        return carry == (short) 0;
    }

    public static boolean sub(byte[] a, short aOff, byte[] b, short bOff, byte[] out, short oOff) {
        if (compare(a, aOff, b, bOff) < (byte) 0) {
            return false;
        }
        short borrow = (short) 0;
        for (short i = (short) 3; i >= (short) 0; i--) {
            short av = (short) (a[(short) (aOff + i)] & (short) 0x00FF);
            short bv = (short) (b[(short) (bOff + i)] & (short) 0x00FF);
            short diff = (short) (av - bv - borrow);
            if (diff < (short) 0) {
                diff = (short) (diff + (short) 256);
                borrow = (short) 1;
            } else {
                borrow = (short) 0;
            }
            out[(short) (oOff + i)] = (byte) (diff & (short) 0x00FF);
        }
        return borrow == (short) 0;
    }

    private static boolean shiftLeftOne(byte[] buf, short off) {
        short carry = (short) 0;
        for (short i = (short) 3; i >= (short) 0; i--) {
            short v = (short) (buf[(short) (off + i)] & (short) 0x00FF);
            short nextCarry = (short) ((v >>> 7) & (short) 0x0001);
            buf[(short) (off + i)] = (byte) (((short) (v << 1) | carry) & (short) 0x00FF);
            carry = nextCarry;
        }
        return carry == (short) 0;
    }

    /**
     * Multiplies unsigned 32-bit a by non-negative short factor (0..32767).
     * Requires out buffer not to overlap a.
     */
    public static boolean mulShort(byte[] a, short aOff, short factor, byte[] out, short oOff) {
        if (factor < (short) 0) {
            return false;
        }
        zero(out, oOff);
        if (factor == (short) 0 || isZero(a, aOff)) {
            return true;
        }
        for (short bit = (short) 14; bit >= (short) 0; bit--) {
            if (!shiftLeftOne(out, oOff)) {
                return false;
            }
            if (((short) ((factor >>> bit) & (short) 0x0001)) != (short) 0) {
                if (!add(out, oOff, a, aOff, out, oOff)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Divides unsigned 32-bit a by positive short divisor (1..16383).
     * Safe for in-place (qOut == a). Returns remainder (0..divisor-1).
     */
    public static short divShort(byte[] a, short aOff, short divisor, byte[] qOut, short qOff) {
        short rem = (short) 0;
        for (short byteIdx = (short) 0; byteIdx < (short) 4; byteIdx++) {
            byte srcByte = a[(short) (aOff + byteIdx)];
            byte qByte = (byte) 0;
            for (short bit = (short) 7; bit >= (short) 0; bit--) {
                short bitVal = (short) ((srcByte >>> bit) & (short) 0x0001);
                rem = (short) ((short) (rem << 1) | bitVal);
                qByte = (byte) (qByte << 1);
                if (rem >= divisor) {
                    rem = (short) (rem - divisor);
                    qByte = (byte) (qByte | (byte) 1);
                }
            }
            qOut[(short) (qOff + byteIdx)] = qByte;
        }
        return rem;
    }

    public static void ceilDivShort(byte[] a, short aOff, short divisor, byte[] qOut, short qOff) {
        short rem = divShort(a, aOff, divisor, qOut, qOff);
        if (rem != (short) 0) {
            increment(qOut, qOff);
        }
    }
}
