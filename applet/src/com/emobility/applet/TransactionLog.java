package com.emobility.applet;

import javacard.framework.JCSystem;
import javacard.framework.Util;

/**
 * On-Card 5-slot EEPROM ring buffer storing recent transactions with transient rollback snapshot.
 * Each entry is 13 bytes: [1B txType][4B amount][4B balanceAfter][4B timestamp].
 */
public final class TransactionLog {
    private static final short RING_BYTES = (short) (ApduConstants.TX_LOG_CAPACITY * ApduConstants.TX_LOG_ENTRY_SIZE);
    private static final short SNAP_SIZE = (short) (RING_BYTES + (short) 6);

    private final byte[] entries;
    private final byte[] txSeq;
    private byte head;
    private byte count;
    private final byte[] snapshot;

    public TransactionLog() {
        this.entries = new byte[RING_BYTES];
        this.txSeq = new byte[4];
        this.head = (byte) 0;
        this.count = (byte) 0;
        this.snapshot = JCSystem.makeTransientByteArray(SNAP_SIZE, JCSystem.CLEAR_ON_DESELECT);
    }

    public void saveSnapshot() {
        Util.arrayCopyNonAtomic(entries, (short) 0, snapshot, (short) 0, RING_BYTES);
        Util.arrayCopyNonAtomic(txSeq, (short) 0, snapshot, RING_BYTES, (short) 4);
        snapshot[(short) (RING_BYTES + 4)] = head;
        snapshot[(short) (RING_BYTES + 5)] = count;
    }

    public void restoreSnapshot() {
        Util.arrayCopyNonAtomic(snapshot, (short) 0, entries, (short) 0, RING_BYTES);
        Util.arrayCopyNonAtomic(snapshot, RING_BYTES, txSeq, (short) 0, (short) 4);
        head = snapshot[(short) (RING_BYTES + 4)];
        count = snapshot[(short) (RING_BYTES + 5)];
    }

    public void getTxSeq(byte[] dst, short off) {
        UInt32Util.copy(txSeq, (short) 0, dst, off);
    }

    public void nextTxSeq(byte[] dst, short off) {
        UInt32Util.increment(txSeq, (short) 0);
        UInt32Util.copy(txSeq, (short) 0, dst, off);
    }

    public void append(byte txType, byte[] amt4, short amtOff, byte[] bal4, short balOff, byte[] ts4, short tsOff) {
        short slotOff = (short) ((short) (head & (short) 0x00FF) * ApduConstants.TX_LOG_ENTRY_SIZE);
        entries[slotOff] = txType;
        Util.arrayCopy(amt4, amtOff, entries, (short) (slotOff + 1), (short) 4);
        Util.arrayCopy(bal4, balOff, entries, (short) (slotOff + 5), (short) 4);
        Util.arrayCopy(ts4, tsOff, entries, (short) (slotOff + 9), (short) 4);

        head = (byte) ((short) ((short) (head + 1) % ApduConstants.TX_LOG_CAPACITY));
        if (count < ApduConstants.TX_LOG_CAPACITY) {
            count = (byte) (count + 1);
        }
    }

    public short writeLogsNewestFirst(byte[] dst, short off) {
        short pos = off;
        dst[pos++] = count;
        UInt32Util.copy(txSeq, (short) 0, dst, pos);
        pos = (short) (pos + 4);

        short c = (short) (count & (short) 0x00FF);
        short idx = (short) (head & (short) 0x00FF);
        for (short i = (short) 0; i < c; i++) {
            idx = (short) (idx - 1);
            if (idx < (short) 0) {
                idx = (short) (ApduConstants.TX_LOG_CAPACITY - 1);
            }
            short srcOff = (short) (idx * ApduConstants.TX_LOG_ENTRY_SIZE);
            Util.arrayCopyNonAtomic(entries, srcOff, dst, pos, ApduConstants.TX_LOG_ENTRY_SIZE);
            pos = (short) (pos + ApduConstants.TX_LOG_ENTRY_SIZE);
        }
        return (short) (pos - off);
    }
}
