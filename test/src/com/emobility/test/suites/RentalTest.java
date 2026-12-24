package com.emobility.test.suites;

import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

import static com.emobility.test.suites.Milestone1AppletTest.ISSUER_KP;
import static com.emobility.test.suites.Milestone1AppletTest.cmd;
import static com.emobility.test.suites.Milestone1AppletTest.pin;
import static com.emobility.test.suites.Milestone1AppletTest.signed;

public class RentalTest {
    public static final byte DOMAIN_TX = 0x54;

    public static byte[] u32(long v) {
        return new byte[] {
            (byte) ((v >>> 24) & 0xFF),
            (byte) ((v >>> 16) & 0xFF),
            (byte) ((v >>> 8) & 0xFF),
            (byte) (v & 0xFF)
        };
    }

    public static long readU32(byte[] d, int off) {
        return ((long) (d[off] & 0xFF) << 24)
                | ((long) (d[off + 1] & 0xFF) << 16)
                | ((long) (d[off + 2] & 0xFF) << 8)
                | ((long) (d[off + 3] & 0xFF));
    }

    // ---- cmdData (không gồm chữ ký) ----
    public static byte[] rentData(long ts, String veh, String bat) {
        byte[] v = veh.getBytes(StandardCharsets.UTF_8);
        byte[] b = bat.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(u32(ts), 0, 4);
        out.write(v.length);
        out.write(v, 0, v.length);
        out.write(b.length);
        out.write(b, 0, b.length);
        return out.toByteArray();
    }

    public static final long SWAP_DEFAULT_TS = 1796200050L;
    public static final byte[] SWAP_DEFAULT_NONCE = { 0x51, 0x52, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58 };

    public static byte[] swapData(String oldBat, String newBat, int soc) {
        return swapData(oldBat, newBat, soc, SWAP_DEFAULT_TS, SWAP_DEFAULT_NONCE);
    }

    /** SWAP cmdData: oldLen|old|newLen|new|soc|ts(4)|serverNonce(8). */
    public static byte[] swapData(String oldBat, String newBat, int soc, long ts, byte[] nonce8) {
        byte[] o = oldBat.getBytes(StandardCharsets.UTF_8);
        byte[] n = newBat.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(o.length);
        out.write(o, 0, o.length);
        out.write(n.length);
        out.write(n, 0, n.length);
        out.write(soc & 0xFF);
        out.write(u32(ts), 0, 4);
        out.write(nonce8, 0, 8);
        return out.toByteArray();
    }

    public static byte[] returnData(long ts, byte[] nonce8) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(u32(ts), 0, 4);
        out.write(nonce8, 0, 8);
        return out.toByteArray();
    }

    public static byte[] redeemData(long pts, long ts, byte[] nonce8) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(u32(pts), 0, 4);
        out.write(u32(ts), 0, 4);
        out.write(nonce8, 0, 8);
        return out.toByteArray();
    }

    // ---- lệnh đã ký bằng Issuer ----
    public static ResponseAPDU rent(CardSimulator sim, byte[] uid, long ts, String veh, String bat) {
        return cmd(sim, 0x31, 0, 0, signed(sim, ISSUER_KP, uid, (byte) 0x31, rentData(ts, veh, bat)));
    }

    public static ResponseAPDU swap(CardSimulator sim, byte[] uid, String oldBat, String newBat, int soc) {
        return cmd(sim, 0x32, 0, 0, signed(sim, ISSUER_KP, uid, (byte) 0x32, swapData(oldBat, newBat, soc)));
    }

    public static ResponseAPDU swap(CardSimulator sim, byte[] uid, String oldBat, String newBat, int soc, long ts, byte[] nonce8) {
        return cmd(sim, 0x32, 0, 0, signed(sim, ISSUER_KP, uid, (byte) 0x32, swapData(oldBat, newBat, soc, ts, nonce8)));
    }

    public static ResponseAPDU ret(CardSimulator sim, byte[] uid, long ts, byte[] nonce8) {
        return cmd(sim, 0x33, 0, 0, signed(sim, ISSUER_KP, uid, (byte) 0x33, returnData(ts, nonce8)));
    }

    public static ResponseAPDU redeem(CardSimulator sim, byte[] uid, long pts, long ts, byte[] nonce8) {
        return cmd(sim, 0x42, 0, 0, signed(sim, ISSUER_KP, uid, (byte) 0x42, redeemData(pts, ts, nonce8)));
    }

    public static byte[] packTopUp(CardSimulator sim, KeyPair kp, byte[] cardUid, long amount, long ts, byte[] nonce8) {
        ByteArrayOutputStream cmdData = new ByteArrayOutputStream(16);
        cmdData.write(u32(amount), 0, 4);
        cmdData.write(u32(ts), 0, 4);
        cmdData.write(nonce8, 0, 8);
        return signed(sim, kp, cardUid, (byte) 0x41, cmdData.toByteArray());
    }

    public static ResponseAPDU topUp(CardSimulator sim, byte[] uid, long amount, long ts, byte[] nonce8) {
        return cmd(sim, 0x41, 0, 0, packTopUp(sim, ISSUER_KP, uid, amount, ts, nonce8));
    }

    public static PublicKey readPublicKey(CardSimulator sim, TestContext ctx) throws Exception {
        ResponseAPDU r = sim.transmitCommand(new CommandAPDU(0x80, 0x04, 0, 0, 256));
        ctx.assertSw(0x9000, r, "GET_PUBLIC_KEY");
        byte[] d = r.getData();
        int modLen = ((d[0] & 0xFF) << 8) | (d[1] & 0xFF);
        byte[] mod = Arrays.copyOfRange(d, 2, 2 + modLen);
        int expOff = 2 + modLen;
        int expLen = ((d[expOff] & 0xFF) << 8) | (d[expOff + 1] & 0xFF);
        byte[] exp = Arrays.copyOfRange(d, expOff + 2, expOff + 2 + expLen);
        return KeyFactory.getInstance("RSA").generatePublic(
                new RSAPublicKeySpec(new BigInteger(1, mod), new BigInteger(1, exp)));
    }

    /** Biên lai chuẩn 41B: [16B uid][1B type][4B counter][4B amount][4B newBal][4B ts][8B nonce]. */
    public static byte[] receipt41(byte[] cardUid, byte txType, long txCounter, long amount, long newBalance, long ts, byte[] nonce8) {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(cardUid, 0, 16);
        payload.write(txType);
        payload.write(u32(txCounter), 0, 4);
        payload.write(u32(amount), 0, 4);
        payload.write(u32(newBalance), 0, 4);
        payload.write(u32(ts), 0, 4);
        payload.write(nonce8, 0, 8);
        return payload.toByteArray();
    }

    public static boolean verifyRaw(PublicKey pub, byte[] msg, byte[] sig) throws Exception {
        Signature verifier = Signature.getInstance("SHA1withRSA");
        verifier.initVerify(pub);
        verifier.update(msg);
        return verifier.verify(sig);
    }

    /** Host verifier: SHA1withRSA( DOMAIN_TX | receipt41 ). */
    public static boolean verifyReceipt(PublicKey pub, byte[] receipt41, byte[] sig) throws Exception {
        byte[] msg = new byte[1 + receipt41.length];
        msg[0] = DOMAIN_TX;
        System.arraycopy(receipt41, 0, msg, 1, receipt41.length);
        return verifyRaw(pub, msg, sig);
    }

    public static boolean verifyTxSig(
            PublicKey pub, byte[] cardUid, byte txType, long txCounter,
            long amount, long newBalance, long ts, byte[] nonce8, byte[] sigBytes) throws Exception {
        return verifyReceipt(pub, receipt41(cardUid, txType, txCounter, amount, newBalance, ts, nonce8), sigBytes);
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("RentalTest");
        final byte[] nonce1 = { 1, 2, 3, 4, 5, 6, 7, 8 };
        final byte[] nonce2 = { 9, 8, 7, 6, 5, 4, 3, 2 };

        ctx.run("On-chip rental state persists across reset/replug and enforces auth & state transitions", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                byte[] cardUid = Milestone1AppletTest.issueCard(sim, 0);
                ctx.assertSw(0x9000, topUp(sim, cardUid, 50000L, 1796199000L, nonce1), "TOPUP 50k");
                ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN");

                // Unauthenticated rejected
                ctx.assertSw(0x6982, cmd(sim, 0x30, 0, 0, null), "GET_RENTAL unauth");
                ctx.assertSw(0x6982, rent(sim, cardUid, 1796200000L, "EV-HN-001", "BAT-2026-0001"), "RENT unauth (even with valid issuer sig)");

                ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN");

                ctx.assertSw(0x6985, ret(sim, cardUid, 1796201000L, nonce2), "RETURN while idle rejected");

                long checkoutTs = 1796200000L;
                ctx.assertSw(0x9000, rent(sim, cardUid, checkoutTs, "EV-HN-001", "BAT-2026-0001"), "RENT_VEHICLE");
                ctx.assertSw(0x6985, rent(sim, cardUid, checkoutTs + 10, "EV-HN-002", "BAT-2026-0002"), "duplicate RENT rejected");

                Milestone1AppletTest.reconnect(sim);
                ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "re-login");

                ResponseAPDU st = cmd(sim, 0x30, 0, 0, null);
                ctx.assertSw(0x9000, st, "GET_RENTAL_STATE");
                byte[] d = st.getData();
                ctx.assertEquals(1, d[0] & 0xFF, "rentalStatus == 1");
                ctx.assertEquals(checkoutTs, readU32(d, 1), "checkoutTs persisted");
                int vehLen = d[5] & 0xFF;
                String veh = new String(d, 6, vehLen, StandardCharsets.UTF_8);
                int batLen = d[6 + vehLen] & 0xFF;
                String bat = new String(d, 7 + vehLen, batLen, StandardCharsets.UTF_8);
                ctx.assertEquals("EV-HN-001", veh, "vehicleId persisted");
                ctx.assertEquals("BAT-2026-0001", bat, "batterySerial persisted");

                ctx.assertSw(0x6A80, ret(sim, cardUid, checkoutTs - 1, nonce2), "returnTs < checkoutTs rejected");
                ctx.assertEquals(1, cmd(sim, 0x30, 0, 0, null).getData()[0] & 0xFF, "still ACTIVE after rejected return");
            }
        });

        ctx.run("On-chip fare & tier discount calculation with wallet deduction & domain-separated RSA receipt", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    byte[] cardUid = Milestone1AppletTest.issueCard(sim, 0);
                    PublicKey pubKey = readPublicKey(sim, ctx);

                    ctx.assertSw(0x9000, topUp(sim, cardUid, 100000L, 1796199000L, nonce1), "TOPUP 100k");
                    ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN");
                    ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN");

                    long t0 = 1796200000L;

                    // Case 1: Standard (tier 0, 0%), duration = 0s -> 400 VND -> bal 99,600
                    ctx.assertSw(0x9000, rent(sim, cardUid, t0, "EV-HN-001", "BAT-01"), "rent 1");
                    ResponseAPDU r1 = ret(sim, cardUid, t0, nonce2);
                    ctx.assertSw(0x9000, r1, "return 1");
                    byte[] b1 = r1.getData();
                    ctx.assertEquals(158, b1.length, "signed receipt 158B");
                    ctx.assertEquals(0L, readU32(b1, 0), "dur 0s");
                    ctx.assertEquals(1L, readU32(b1, 4), "min 1 min");
                    ctx.assertEquals(0, b1[9] & 0xFF, "0% discount");
                    ctx.assertEquals(400L, readU32(b1, 10), "gross 400");
                    ctx.assertEquals(0L, readU32(b1, 14), "disc 0");
                    ctx.assertEquals(400L, readU32(b1, 18), "final 400");
                    ctx.assertEquals(99600L, readU32(b1, 22), "newBal 99600");
                    ctx.assertEquals(2L, readU32(b1, 26), "txCounter 2");
                    byte[] sig1 = Arrays.copyOfRange(b1, 30, 158);
                    ctx.assertTrue(verifyTxSig(pubKey, cardUid, (byte) 0x02, 2L, 400L, 99600L, t0, nonce2, sig1),
                            "return 1 RSA sig valid over DOMAIN_TX|receipt");
                    ctx.assertTrue(!verifyRaw(pubKey, receipt41(cardUid, (byte) 0x02, 2L, 400L, 99600L, t0, nonce2), sig1),
                            "receipt sig does NOT verify without domain byte");

                    // Case 2: Monthly (tier 1, 20%), 61s -> 640 VND -> bal 98,960
                    ctx.assertSw(0x9000, cmd(sim, 0x22, 0, 0, Milestone1AppletTest.packSetTier(sim, ISSUER_KP, cardUid, 1)), "SET_TIER 1");
                    ctx.assertSw(0x9000, rent(sim, cardUid, t0, "EV-HN-002", "BAT-02"), "rent 2");
                    ResponseAPDU r2 = ret(sim, cardUid, t0 + 61L, nonce1);
                    ctx.assertSw(0x9000, r2, "return 2");
                    byte[] b2 = r2.getData();
                    ctx.assertEquals(640L, readU32(b2, 18), "final 640");
                    ctx.assertEquals(98960L, readU32(b2, 22), "newBal 98960");
                    ctx.assertEquals(3L, readU32(b2, 26), "txCounter 3");

                    // Case 3: VIP (tier 2, 40%), 3900s -> 15,600 VND -> bal 83,360
                    ctx.assertSw(0x9000, cmd(sim, 0x22, 0, 0, Milestone1AppletTest.packSetTier(sim, ISSUER_KP, cardUid, 2)), "SET_TIER 2");
                    ctx.assertSw(0x9000, rent(sim, cardUid, t0, "EV-HN-003", "BAT-03"), "rent 3");
                    ResponseAPDU r3 = ret(sim, cardUid, t0 + 3900L, nonce2);
                    ctx.assertSw(0x9000, r3, "return 3");
                    byte[] b3 = r3.getData();
                    ctx.assertEquals(15600L, readU32(b3, 18), "final 15600");
                    ctx.assertEquals(83360L, readU32(b3, 22), "newBal 83360");
                    ctx.assertEquals(4L, readU32(b3, 26), "txCounter 4");

                    // Case 4: exactly 30 days (max allowed) still computes: 43200 blocks * 400 * 60% = 10,368,000 > balance -> 6988
                    ctx.assertSw(0x9000, rent(sim, cardUid, t0, "EV-HN-004", "BAT-04"), "rent 4");
                    ctx.assertSw(0x6988, ret(sim, cardUid, t0 + 2592000L, nonce2), "30-day fare > balance -> 6988 (no wrap)");
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            }
        });

        ctx.run("Wallet mutual-RSA top-up, min-balance rent guard, insufficient return rollback & RSA unblock preservation", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    byte[] cardUid = Milestone1AppletTest.issueCard(sim, 0);
                    PublicKey pubKey = readPublicKey(sim, ctx);

                    ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN");
                    ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN");

                    ResponseAPDU bal0 = cmd(sim, 0x40, 0, 0, null);
                    ctx.assertSw(0x9000, bal0, "GET_BALANCE 0");
                    ctx.assertEquals(0L, readU32(bal0.getData(), 0), "initial balance 0");
                    ctx.assertEquals(0L, readU32(bal0.getData(), 4), "initial counter 0");

                    ctx.assertSw(0x6988, rent(sim, cardUid, 1796200000L, "EV-HN-001", "BAT-01"), "rent blocked < 10k");

                    ctx.assertSw(0x6982, cmd(sim, 0x41, 0, 0, packTopUp(sim, Milestone1AppletTest.WRONG_KP, cardUid, 10000L, 1796200000L, nonce1)), "topup wrong issuer key");
                    ctx.assertSw(0x6A80, topUp(sim, cardUid, 0L, 1796200000L, nonce1), "topup 0 amount");
                    ctx.assertSw(0x6989, topUp(sim, cardUid, 100000001L, 1796200000L, nonce1), "topup > 100M cap");
                    ctx.assertSw(0x6989, topUp(sim, cardUid, 0xFFFFFFFFL, 1796200000L, nonce1), "topup uint32 overflow -> 6989");
                    ctx.assertEquals(0L, readU32(cmd(sim, 0x40, 0, 0, null).getData(), 0), "balance unchanged after rejected top-ups");

                    ResponseAPDU top1 = topUp(sim, cardUid, 10000L, 1796200000L, nonce1);
                    ctx.assertSw(0x9000, top1, "TOPUP 10k");
                    byte[] td = top1.getData();
                    ctx.assertEquals(136, td.length, "topup resp 136B");
                    ctx.assertEquals(1L, readU32(td, 0), "txCounter == 1");
                    ctx.assertEquals(10000L, readU32(td, 4), "balance == 10000");
                    ctx.assertTrue(verifyTxSig(pubKey, cardUid, (byte) 0x01, 1L, 10000L, 10000L, 1796200000L, nonce1,
                            Arrays.copyOfRange(td, 8, 136)), "topup RSA sig valid");

                    long t0 = 1796200000L;
                    ctx.assertSw(0x9000, rent(sim, cardUid, t0, "EV-HN-001", "BAT-01"), "rent at 10k");

                    ctx.assertSw(0x6988, ret(sim, cardUid, t0 + 1800L, nonce2), "return blocked insufficient");
                    ctx.assertEquals(10000L, readU32(cmd(sim, 0x40, 0, 0, null).getData(), 0), "balance unchanged after failed return");
                    ctx.assertEquals(1, cmd(sim, 0x30, 0, 0, null).getData()[0] & 0xFF, "rental still ACTIVE after failed return");

                    ctx.assertSw(0x9000, topUp(sim, cardUid, 5000L, t0 + 1805L, nonce1), "TOPUP 5k");
                    ResponseAPDU retOk = ret(sim, cardUid, t0 + 1800L, nonce2);
                    ctx.assertSw(0x9000, retOk, "return succeeds after topup");
                    ctx.assertEquals(3000L, readU32(retOk.getData(), 22), "balance 3000");

                    byte[] unblockSig = Milestone1AppletTest.signAdminCmd(sim, ISSUER_KP, cardUid, (byte) 0x13, null);
                    ctx.assertSw(0x9000, cmd(sim, 0x13, 0, 0, unblockSig), "UNBLOCK_PIN");
                    ctx.assertSw(0x9000, pin(sim, 0x10, "222222"), "CREATE_PIN after unblock");
                    ctx.assertSw(0x9000, pin(sim, 0x11, "222222"), "VERIFY_PIN after unblock");
                    ResponseAPDU balAfterUnblock = cmd(sim, 0x40, 0, 0, null);
                    ctx.assertEquals(3000L, readU32(balAfterUnblock.getData(), 0), "balance preserved after UNBLOCK_PIN");
                    ctx.assertEquals(3L, readU32(balAfterUnblock.getData(), 4), "txCounter preserved after UNBLOCK_PIN");
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            }
        });

        ctx.run("Battery swap verifies serial, awards +10 Eco-Points when SoC>=15% (0 when <15%) & redeems points to wallet with RSA sig", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    byte[] cardUid = Milestone1AppletTest.issueCard(sim, 0);
                    PublicKey pubKey = readPublicKey(sim, ctx);

                    ctx.assertSw(0x9000, topUp(sim, cardUid, 20000L, 1796200000L, nonce1), "TOPUP 20k");
                    ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN");
                    ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN");
                    ctx.assertSw(0x9000, rent(sim, cardUid, 1796200000L, "EV-HN-001", "BAT-OLD-01"), "RENT");

                    ctx.assertSw(0x6A80, swap(sim, cardUid, "BAT-WRONG", "BAT-NEW-02", 20), "wrong old bat rejected");
                    ctx.assertSw(0x6A80, swap(sim, cardUid, "BAT-OLD-01", "BAT-NEW-02", 101), "SoC > 100 rejected");

                    ResponseAPDU rLow = swap(sim, cardUid, "BAT-OLD-01", "BAT-NEW-02", 14);
                    ctx.assertSw(0x9000, rLow, "swap SoC 14% ok");
                    ctx.assertEquals(0L, readU32(rLow.getData(), 0), "earned 0 pts at 14%");
                    ctx.assertEquals(0L, readU32(rLow.getData(), 4), "total 0 pts");
                    ctx.assertEquals(140, rLow.getData().length, "swap resp 140B");
                    ctx.assertEquals(2L, readU32(rLow.getData(), 8), "swap increments txCounter (2)");
                    ctx.assertTrue(verifyTxSig(pubKey, cardUid, (byte) 0x04, 2L, 0L, 0L, SWAP_DEFAULT_TS, SWAP_DEFAULT_NONCE,
                            Arrays.copyOfRange(rLow.getData(), 12, 140)), "0-point swap receipt signed");

                    ResponseAPDU rOk = swap(sim, cardUid, "BAT-NEW-02", "BAT-NEW-03", 15);
                    ctx.assertSw(0x9000, rOk, "swap SoC 15% ok");
                    ctx.assertEquals(10L, readU32(rOk.getData(), 0), "earned 10 pts at 15%");
                    ctx.assertEquals(10L, readU32(rOk.getData(), 4), "total 10 pts");
                    ctx.assertEquals(3L, readU32(rOk.getData(), 8), "txCounter 3");
                    ctx.assertTrue(verifyTxSig(pubKey, cardUid, (byte) 0x04, 3L, 10L, 10L, SWAP_DEFAULT_TS, SWAP_DEFAULT_NONCE,
                            Arrays.copyOfRange(rOk.getData(), 12, 140)), "eco reward receipt RSA sig valid");

                    byte[] sd = cmd(sim, 0x30, 0, 0, null).getData();
                    int vLen = sd[5] & 0xFF;
                    int bLen = sd[6 + vLen] & 0xFF;
                    ctx.assertEquals("BAT-NEW-03", new String(sd, 7 + vLen, bLen, StandardCharsets.UTF_8), "battery updated on chip");

                    ctx.assertSw(0x6988, redeem(sim, cardUid, 11L, 1796200100L, nonce2), "over redeem rejected");

                    ResponseAPDU rr = redeem(sim, cardUid, 10L, 1796200100L, nonce2);
                    ctx.assertSw(0x9000, rr, "redeem 10 pts ok");
                    byte[] rd = rr.getData();
                    ctx.assertEquals(140, rd.length, "redeem resp 140B");
                    ctx.assertEquals(4L, readU32(rd, 0), "txCounter 4");
                    ctx.assertEquals(25000L, readU32(rd, 4), "newBalance 25000");
                    ctx.assertEquals(0L, readU32(rd, 8), "remainingPoints 0");
                    ctx.assertTrue(verifyTxSig(pubKey, cardUid, (byte) 0x03, 4L, 5000L, 25000L, 1796200100L, nonce2,
                            Arrays.copyOfRange(rd, 12, 140)), "redeem RSA sig valid");
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            }
        });

        ctx.run("On-card circular EEPROM tx log stores 5 latest transactions (newest first), wraps on 6th & survives UNBLOCK_PIN", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    byte[] cardUid = Milestone1AppletTest.issueCard(sim, 0);
                    ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN");
                    ctx.assertSw(0x6982, cmd(sim, 0x43, 0, 0, null), "unauth logs rejected");
                    ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN");

                    for (int i = 1; i <= 6; i++) {
                        ctx.assertSw(0x9000, topUp(sim, cardUid, i * 10000L, 1796300000L + i * 10L, nonce1), "TOPUP #" + i);
                    }

                    ResponseAPDU logsResp = cmd(sim, 0x43, 0, 0, null);
                    ctx.assertSw(0x9000, logsResp, "GET_TX_LOGS");
                    byte[] ld = logsResp.getData();
                    ctx.assertEquals(1 + 5 * 17, ld.length, "5 records = 86B");
                    ctx.assertEquals(5, ld[0] & 0xFF, "count == 5");
                    ctx.assertEquals(0x01, ld[1] & 0xFF, "latest type TOPUP");
                    ctx.assertEquals(6L, readU32(ld, 2), "latest txCounter == 6");
                    ctx.assertEquals(60000L, readU32(ld, 6), "latest amount == 60000");
                    ctx.assertEquals(210000L, readU32(ld, 10), "latest balance == 210000");
                    ctx.assertEquals(1796300060L, readU32(ld, 14), "latest ts");

                    int oldestOff = 1 + 4 * 17;
                    ctx.assertEquals(2L, readU32(ld, oldestOff + 1), "oldest kept txCounter == 2 (#1 overwritten)");
                    ctx.assertEquals(20000L, readU32(ld, oldestOff + 5), "oldest kept amount == 20000");

                    byte[] unblockSig = Milestone1AppletTest.signAdminCmd(sim, ISSUER_KP, cardUid, (byte) 0x13, null);
                    ctx.assertSw(0x9000, cmd(sim, 0x13, 0, 0, unblockSig), "UNBLOCK_PIN");
                    ctx.assertSw(0x6982, cmd(sim, 0x43, 0, 0, null), "logs need PIN after unblock");
                    ctx.assertSw(0x9000, pin(sim, 0x10, "222222"), "CREATE_PIN after unblock");
                    ctx.assertSw(0x9000, pin(sim, 0x11, "222222"), "VERIFY_PIN after unblock");
                    ResponseAPDU logsAfterUnblock = cmd(sim, 0x43, 0, 0, null);
                    ctx.assertSw(0x9000, logsAfterUnblock, "GET_TX_LOGS after unblock");
                    ctx.assertEquals(5, logsAfterUnblock.getData()[0] & 0xFF, "5 logs preserved after unblock");
                    ctx.assertEquals(6L, readU32(logsAfterUnblock.getData(), 2), "latest still TX #6");
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            }
        });
    }
}
