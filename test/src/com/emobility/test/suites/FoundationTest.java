package com.emobility.test.suites;

import com.emobility.applet.ApduConstants;
import com.emobility.applet.TransactionLog;
import com.emobility.applet.UInt32Util;
import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;

public class FoundationTest {
    public static void runAll(final TestContext ctx) {
        ctx.startSuite("FoundationTest");

        ctx.run("UInt32Util add and overflow detection", new Runnable() {
            @Override
            public void run() {
                byte[] a = TestContext.u32(49_990_000L);
                byte[] b = TestContext.u32(10_000L);
                byte[] out = new byte[4];
                ctx.assertTrue(UInt32Util.add(a, (short) 0, b, (short) 0, out, (short) 0), "add 50M should succeed");
                ctx.assertEquals(50_000_000L, TestContext.readU32(out, 0), "sum should be 50,000,000");

                byte[] max = TestContext.u32(0xFFFFFFFFL);
                byte[] one = TestContext.u32(1L);
                ctx.assertFalse(UInt32Util.add(max, (short) 0, one, (short) 0, out, (short) 0), "0xFFFFFFFF + 1 must overflow");
            }
        });

        ctx.run("UInt32Util sub and underflow detection", new Runnable() {
            @Override
            public void run() {
                byte[] a = TestContext.u32(50_000_000L);
                byte[] b = TestContext.u32(15_000L);
                byte[] out = new byte[4];
                ctx.assertTrue(UInt32Util.sub(a, (short) 0, b, (short) 0, out, (short) 0), "sub should succeed");
                ctx.assertEquals(49_985_000L, TestContext.readU32(out, 0), "diff should be 49,985,000");

                byte[] tenK = TestContext.u32(10_000L);
                byte[] tenK1 = TestContext.u32(10_001L);
                ctx.assertFalse(UInt32Util.sub(tenK, (short) 0, tenK1, (short) 0, out, (short) 0), "10000 - 10001 must underflow");
            }
        });

        ctx.run("UInt32Util 24h rental fee (>65535s) and VIP discount math", new Runnable() {
            @Override
            public void run() {
                byte[] dur24h = TestContext.u32(86_400L);
                byte[] blocks = new byte[4];
                short rem = UInt32Util.divShort(dur24h, (short) 0, ApduConstants.BLOCK_SECONDS, blocks, (short) 0);
                ctx.assertEquals(0, rem, "86400 % 900 == 0");
                ctx.assertEquals(96L, TestContext.readU32(blocks, 0), "24h = 96 blocks");

                byte[] gross = new byte[4];
                ctx.assertTrue(UInt32Util.mulShort(blocks, (short) 0, ApduConstants.RATE_PER_BLOCK_VND, gross, (short) 0), "gross mul");
                ctx.assertEquals(480_000L, TestContext.readU32(gross, 0), "gross fee 480,000 VND");

                byte[] scaled = new byte[4];
                byte[] vipFee = new byte[4];
                ctx.assertTrue(UInt32Util.mulShort(gross, (short) 0, (short) 60, scaled, (short) 0), "vip scale");
                UInt32Util.divShort(scaled, (short) 0, (short) 100, vipFee, (short) 0);
                ctx.assertEquals(288_000L, TestContext.readU32(vipFee, 0), "VIP 40% off = 288,000 VND");

                byte[] dur901 = TestContext.u32(901L);
                byte[] ceilBlocks = new byte[4];
                UInt32Util.ceilDivShort(dur901, (short) 0, ApduConstants.BLOCK_SECONDS, ceilBlocks, (short) 0);
                ctx.assertEquals(2L, TestContext.readU32(ceilBlocks, 0), "ceil(901/900) == 2 blocks");

                byte[] zero = TestContext.u32(0L);
                UInt32Util.ceilDivShort(zero, (short) 0, ApduConstants.BLOCK_SECONDS, ceilBlocks, (short) 0);
                ctx.assertEquals(0L, TestContext.readU32(ceilBlocks, 0), "ceil(0/900) == 0 (caller enforces min 1)");
            }
        });

        ctx.run("TransactionLog 5-slot ring buffer rotation newest-first", new Runnable() {
            @Override
            public void run() {
                new CardSimulator();
                TransactionLog log = new TransactionLog();
                for (int i = 1; i <= 7; i++) {
                    byte[] amt = TestContext.u32(i * 1000L);
                    byte[] bal = TestContext.u32(100_000L + i * 1000L);
                    byte[] ts = TestContext.u32(1_700_000_000L + i * 60L);
                    byte[] seq = new byte[4];
                    log.nextTxSeq(seq, (short) 0);
                    log.append(ApduConstants.TX_TOP_UP, amt, (short) 0, bal, (short) 0, ts, (short) 0);
                }

                byte[] out = new byte[128];
                short written = log.writeLogsNewestFirst(out, (short) 0);
                ctx.assertEquals(1 + 4 + 5 * 13, written, "log payload length");
                ctx.assertEquals(5, out[0] & 0xFF, "count capped at 5");
                ctx.assertEquals(7L, TestContext.readU32(out, 1), "txSeq == 7");

                for (int idx = 0; idx < 5; idx++) {
                    int entryOff = 5 + idx * 13;
                    long expectedAmt = (7 - idx) * 1000L;
                    ctx.assertEquals(ApduConstants.TX_TOP_UP, out[entryOff], "txType at slot " + idx);
                    ctx.assertEquals(expectedAmt, TestContext.readU32(out, entryOff + 1), "newest-first amt at " + idx);
                    ctx.assertEquals(100_000L + expectedAmt, TestContext.readU32(out, entryOff + 5), "balanceAfter at " + idx);
                }
            }
        });

        ctx.run("TransactionLog snapshot rollback restores exact state", new Runnable() {
            @Override
            public void run() {
                new CardSimulator();
                TransactionLog log = new TransactionLog();
                byte[] seq = new byte[4];
                log.nextTxSeq(seq, (short) 0);
                log.append(ApduConstants.TX_TOP_UP, TestContext.u32(50_000L), (short) 0,
                        TestContext.u32(50_000L), (short) 0, TestContext.u32(1_700_000_100L), (short) 0);

                byte[] before = new byte[128];
                short beforeLen = log.writeLogsNewestFirst(before, (short) 0);

                log.saveSnapshot();
                log.nextTxSeq(seq, (short) 0);
                log.append(ApduConstants.TX_RENTAL_PAY, TestContext.u32(10_000L), (short) 0,
                        TestContext.u32(40_000L), (short) 0, TestContext.u32(1_700_000_200L), (short) 0);
                log.restoreSnapshot();

                byte[] after = new byte[128];
                short afterLen = log.writeLogsNewestFirst(after, (short) 0);
                ctx.assertEquals(beforeLen, afterLen, "length restored after rollback");
                byte[] bSlice = java.util.Arrays.copyOf(before, beforeLen);
                byte[] aSlice = java.util.Arrays.copyOf(after, afterLen);
                ctx.assertArrayEquals(bSlice, aSlice, "exact ring buffer restored after rollback");
            }
        });
    }
}
