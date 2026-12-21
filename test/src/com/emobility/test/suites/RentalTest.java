package com.emobility.test.suites;

import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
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

public class RentalTest {
    private static byte[] u32(long v) {
        return new byte[] {
            (byte) ((v >>> 24) & 0xFF),
            (byte) ((v >>> 16) & 0xFF),
            (byte) ((v >>> 8) & 0xFF),
            (byte) (v & 0xFF)
        };
    }

    private static long readU32(byte[] d, int off) {
        return ((long) (d[off] & 0xFF) << 24)
                | ((long) (d[off + 1] & 0xFF) << 16)
                | ((long) (d[off + 2] & 0xFF) << 8)
                | ((long) (d[off + 3] & 0xFF));
    }

    private static byte[] packRent(long ts, String veh, String bat) {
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

    private static byte[] packReturn(long ts, byte[] nonce8) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(u32(ts), 0, 4);
        out.write(nonce8, 0, 8);
        return out.toByteArray();
    }

    private static byte[] packTopUp(CardSimulator sim, KeyPair kp, byte[] cardUid, long amount, long ts, byte[] nonce8) {
        ByteArrayOutputStream cmdData = new ByteArrayOutputStream(16);
        cmdData.write(u32(amount), 0, 4);
        cmdData.write(u32(ts), 0, 4);
        cmdData.write(nonce8, 0, 8);
        byte[] dataBytes = cmdData.toByteArray();
        byte[] sig = Milestone1AppletTest.signAdminCmd(sim, kp, cardUid, (byte) 0x41, dataBytes);
        ByteArrayOutputStream out = new ByteArrayOutputStream(144);
        out.write(dataBytes, 0, 16);
        out.write(sig, 0, sig.length);
        return out.toByteArray();
    }

    private static PublicKey readPublicKey(CardSimulator sim, TestContext ctx) throws Exception {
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

    private static boolean verifyTxSig(
            PublicKey pub, byte[] cardUid, byte txType, long txCounter,
            long amount, long newBalance, long ts, byte[] nonce8, byte[] sigBytes) throws Exception {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(cardUid, 0, 16);
        payload.write(txType);
        payload.write(u32(txCounter), 0, 4);
        payload.write(u32(amount), 0, 4);
        payload.write(u32(newBalance), 0, 4);
        payload.write(u32(ts), 0, 4);
        payload.write(nonce8, 0, 8);
        Signature verifier = Signature.getInstance("SHA1withRSA");
        verifier.initVerify(pub);
        verifier.update(payload.toByteArray());
        return verifier.verify(sigBytes);
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("RentalTest");
        final byte[] nonce1 = { 1, 2, 3, 4, 5, 6, 7, 8 };
        final byte[] nonce2 = { 9, 8, 7, 6, 5, 4, 3, 2 };

        ctx.run("On-chip rental state persists across reset/replug and enforces auth & state transitions", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                ResponseAPDU ir = sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        Milestone1AppletTest.packIssue(0, "KH-01", "User A", "01/01/2000", "111"), 256));
                ctx.assertSw(0x9000, ir, "ISSUE_CARD");
                byte[] cardUid = ir.getData();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x41, 0, 0, packTopUp(sim, Milestone1AppletTest.ISSUER_KP, cardUid, 50000L, 1796199000L, nonce1), 256)), "TOPUP 50k");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");

                // Unauthenticated rejected
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x30, 0, 0, 256)), "GET_RENTAL unauth");
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x31, 0, 0, packRent(1796200000L, "EV-HN-001", "BAT-2026-0001"))), "RENT unauth");

                // Authenticate
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");

                // Cannot return when idle
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x33, 0, 0, packReturn(1796201000L, nonce2), 256)), "RETURN while idle rejected");

                // Rent vehicle
                long checkoutTs = 1796200000L;
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x31, 0, 0, packRent(checkoutTs, "EV-HN-001", "BAT-2026-0001"))), "RENT_VEHICLE");

                // Duplicate rent rejected
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x31, 0, 0, packRent(checkoutTs + 10, "EV-HN-002", "BAT-2026-0002"))), "duplicate RENT rejected");

                // Unplug + replug -> EEPROM rental state & balance must persist
                sim.reset();
                sim.selectApplet(AIDUtil.create(Milestone1AppletTest.AID_HEX));
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "re-login");

                ResponseAPDU st = sim.transmitCommand(new CommandAPDU(0x80, 0x30, 0, 0, 256));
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

                // Return with returnTs < checkoutTs rejected
                ctx.assertSw(0x6A80, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x33, 0, 0, packReturn(checkoutTs - 1, nonce2), 256)), "returnTs < checkoutTs rejected");
            }
        });

        ctx.run("On-chip fare & tier discount calculation with wallet deduction & RSA signature", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    ResponseAPDU issueResp = sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0, 0,
                            Milestone1AppletTest.packIssue(0, "KH-01", "User A", "01/01/2000", "111"), 256));
                    ctx.assertSw(0x9000, issueResp, "ISSUE_CARD");
                    byte[] cardUid = issueResp.getData();
                    PublicKey pubKey = readPublicKey(sim, ctx);

                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x41, 0, 0, packTopUp(sim, Milestone1AppletTest.ISSUER_KP, cardUid, 100000L, 1796199000L, nonce1), 256)), "TOPUP 100k");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");

                    long t0 = 1796200000L;

                    // Case 1: Standard (tier 0, 0%), duration = 0s -> 400 VND -> bal 99,600
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x31, 0, 0, packRent(t0, "EV-HN-001", "BAT-01"))), "rent 1");
                    ResponseAPDU r1 = sim.transmitCommand(new CommandAPDU(0x80, 0x33, 0, 0, packReturn(t0, nonce2), 256));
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
                    ctx.assertTrue(verifyTxSig(pubKey, cardUid, (byte) 0x02, 2L, 400L, 99600L, t0, nonce2,
                            Arrays.copyOfRange(b1, 30, 158)), "return 1 RSA sig valid");

                    // Case 2: Monthly (tier 1, 20%), 61s -> 640 VND -> bal 98,960
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x22, 0, 0, Milestone1AppletTest.packSetTier(sim, Milestone1AppletTest.ISSUER_KP, cardUid, 1))), "SET_TIER 1");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x31, 0, 0, packRent(t0, "EV-HN-002", "BAT-02"))), "rent 2");
                    ResponseAPDU r2 = sim.transmitCommand(new CommandAPDU(0x80, 0x33, 0, 0, packReturn(t0 + 61L, nonce1), 256));
                    ctx.assertSw(0x9000, r2, "return 2");
                    byte[] b2 = r2.getData();
                    ctx.assertEquals(640L, readU32(b2, 18), "final 640");
                    ctx.assertEquals(98960L, readU32(b2, 22), "newBal 98960");
                    ctx.assertEquals(3L, readU32(b2, 26), "txCounter 3");

                    // Case 3: VIP (tier 2, 40%), 3900s -> 15,600 VND -> bal 83,360
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x22, 0, 0, Milestone1AppletTest.packSetTier(sim, Milestone1AppletTest.ISSUER_KP, cardUid, 2))), "SET_TIER 2");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x31, 0, 0, packRent(t0, "EV-HN-003", "BAT-03"))), "rent 3");
                    ResponseAPDU r3 = sim.transmitCommand(new CommandAPDU(0x80, 0x33, 0, 0, packReturn(t0 + 3900L, nonce2), 256));
                    ctx.assertSw(0x9000, r3, "return 3");
                    byte[] b3 = r3.getData();
                    ctx.assertEquals(15600L, readU32(b3, 18), "final 15600");
                    ctx.assertEquals(83360L, readU32(b3, 22), "newBal 83360");
                    ctx.assertEquals(4L, readU32(b3, 26), "txCounter 4");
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
                    ResponseAPDU issueResp = sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0, 0,
                            Milestone1AppletTest.packIssue(0, "KH-W1", "Wallet User", "01/01/1999", "222"), 256));
                    ctx.assertSw(0x9000, issueResp, "ISSUE_CARD");
                    byte[] cardUid = issueResp.getData();
                    PublicKey pubKey = readPublicKey(sim, ctx);

                    ResponseAPDU bal0 = sim.transmitCommand(new CommandAPDU(0x80, 0x40, 0, 0, 256));
                    ctx.assertSw(0x9000, bal0, "GET_BALANCE 0");
                    ctx.assertEquals(0L, readU32(bal0.getData(), 0), "initial balance 0");
                    ctx.assertEquals(0L, readU32(bal0.getData(), 4), "initial counter 0");

                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");

                    ctx.assertSw(0x6988, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x31, 0, 0, packRent(1796200000L, "EV-HN-001", "BAT-01"))), "rent blocked < 10k");

                    // Top-up rejected on wrong Issuer RSA key, zero amount, and > 100M cap
                    ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x41, 0, 0, packTopUp(sim, Milestone1AppletTest.WRONG_KP, cardUid, 10000L, 1796200000L, nonce1), 256)), "topup wrong issuer key");
                    ctx.assertSw(0x6A80, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x41, 0, 0, packTopUp(sim, Milestone1AppletTest.ISSUER_KP, cardUid, 0L, 1796200000L, nonce1), 256)), "topup 0 amount");
                    ctx.assertSw(0x6989, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x41, 0, 0, packTopUp(sim, Milestone1AppletTest.ISSUER_KP, cardUid, 100000001L, 1796200000L, nonce1), 256)), "topup > 100M cap");

                    // Valid mutual-RSA top-up 10,000 VND -> valid Card RSA signature
                    ResponseAPDU top1 = sim.transmitCommand(new CommandAPDU(
                            0x80, 0x41, 0, 0, packTopUp(sim, Milestone1AppletTest.ISSUER_KP, cardUid, 10000L, 1796200000L, nonce1), 256));
                    ctx.assertSw(0x9000, top1, "TOPUP 10k");
                    byte[] td = top1.getData();
                    ctx.assertEquals(136, td.length, "topup resp 136B");
                    ctx.assertEquals(1L, readU32(td, 0), "txCounter == 1");
                    ctx.assertEquals(10000L, readU32(td, 4), "balance == 10000");
                    ctx.assertTrue(verifyTxSig(pubKey, cardUid, (byte) 0x01, 1L, 10000L, 10000L, 1796200000L, nonce1,
                            Arrays.copyOfRange(td, 8, 136)), "topup RSA sig valid");

                    long t0 = 1796200000L;
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x31, 0, 0, packRent(t0, "EV-HN-001", "BAT-01"))), "rent at 10k");

                    ctx.assertSw(0x6988, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x33, 0, 0, packReturn(t0 + 1800L, nonce2), 256)), "return blocked insufficient");
                    ResponseAPDU balAfterFail = sim.transmitCommand(new CommandAPDU(0x80, 0x40, 0, 0, 256));
                    ctx.assertEquals(10000L, readU32(balAfterFail.getData(), 0), "balance unchanged after failed return");
                    ResponseAPDU rentStillActive = sim.transmitCommand(new CommandAPDU(0x80, 0x30, 0, 0, 256));
                    ctx.assertEquals(1, rentStillActive.getData()[0] & 0xFF, "rental still ACTIVE after failed return");

                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x41, 0, 0, packTopUp(sim, Milestone1AppletTest.ISSUER_KP, cardUid, 5000L, t0 + 1805L, nonce1), 256)), "TOPUP 5k");
                    ResponseAPDU retOk = sim.transmitCommand(new CommandAPDU(
                            0x80, 0x33, 0, 0, packReturn(t0 + 1800L, nonce2), 256));
                    ctx.assertSw(0x9000, retOk, "return succeeds after topup");
                    ctx.assertEquals(3000L, readU32(retOk.getData(), 22), "balance 3000");

                    byte[] unblockSig = Milestone1AppletTest.signAdminCmd(sim, Milestone1AppletTest.ISSUER_KP, cardUid, (byte) 0x13, null);
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x13, 0, 0, unblockSig)), "UNBLOCK_PIN");
                    ResponseAPDU balAfterUnblock = sim.transmitCommand(new CommandAPDU(0x80, 0x40, 0, 0, 256));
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
                    ResponseAPDU issueResp = sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0, 0,
                            Milestone1AppletTest.packIssue(0, "KH-SW1", "Swap User", "01/01/1998", "333"), 256));
                    ctx.assertSw(0x9000, issueResp, "ISSUE_CARD");
                    byte[] cardUid = issueResp.getData();
                    PublicKey pubKey = readPublicKey(sim, ctx);

                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x41, 0, 0, packTopUp(sim, Milestone1AppletTest.ISSUER_KP, cardUid, 20000L, 1796200000L, nonce1), 256)), "TOPUP 20k");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x31, 0, 0, packRent(1796200000L, "EV-HN-001", "BAT-OLD-01"))), "RENT");

                    // Wrong old battery serial -> 0x6A80
                    ByteArrayOutputStream badSwap = new ByteArrayOutputStream();
                    badSwap.write(9); badSwap.write("BAT-WRONG".getBytes(StandardCharsets.UTF_8));
                    badSwap.write(10); badSwap.write("BAT-NEW-02".getBytes(StandardCharsets.UTF_8));
                    badSwap.write(20);
                    ctx.assertSw(0x6A80, sim.transmitCommand(new CommandAPDU(0x80, 0x32, 0, 0, badSwap.toByteArray(), 256)), "wrong old bat rejected");

                    // Swap with SoC = 14% (< 15%) -> succeeds, updates serial, awards 0 Eco-Points
                    ByteArrayOutputStream lowSoc = new ByteArrayOutputStream();
                    lowSoc.write(10); lowSoc.write("BAT-OLD-01".getBytes(StandardCharsets.UTF_8));
                    lowSoc.write(10); lowSoc.write("BAT-NEW-02".getBytes(StandardCharsets.UTF_8));
                    lowSoc.write(14);
                    ResponseAPDU rLow = sim.transmitCommand(new CommandAPDU(0x80, 0x32, 0, 0, lowSoc.toByteArray(), 256));
                    ctx.assertSw(0x9000, rLow, "swap SoC 14% ok");
                    ctx.assertEquals(0L, readU32(rLow.getData(), 0), "earned 0 pts at 14%");
                    ctx.assertEquals(0L, readU32(rLow.getData(), 4), "total 0 pts");

                    // Swap with SoC = 15% (>= 15%) -> awards +10 Eco-Points & updates batterySerial to BAT-NEW-03
                    ByteArrayOutputStream okSoc = new ByteArrayOutputStream();
                    okSoc.write(10); okSoc.write("BAT-NEW-02".getBytes(StandardCharsets.UTF_8));
                    okSoc.write(10); okSoc.write("BAT-NEW-03".getBytes(StandardCharsets.UTF_8));
                    okSoc.write(15);
                    ResponseAPDU rOk = sim.transmitCommand(new CommandAPDU(0x80, 0x32, 0, 0, okSoc.toByteArray(), 256));
                    ctx.assertSw(0x9000, rOk, "swap SoC 15% ok");
                    ctx.assertEquals(10L, readU32(rOk.getData(), 0), "earned 10 pts at 15%");
                    ctx.assertEquals(10L, readU32(rOk.getData(), 4), "total 10 pts");

                    // Verify rental state now holds BAT-NEW-03
                    ResponseAPDU st = sim.transmitCommand(new CommandAPDU(0x80, 0x30, 0, 0, 256));
                    byte[] sd = st.getData();
                    int vLen = sd[5] & 0xFF;
                    int bLen = sd[6 + vLen] & 0xFF;
                    ctx.assertEquals("BAT-NEW-03", new String(sd, 7 + vLen, bLen, StandardCharsets.UTF_8), "battery updated on chip");

                    // Redeem 11 pts (> 10) -> 0x6988
                    ByteArrayOutputStream overRedeem = new ByteArrayOutputStream();
                    overRedeem.write(u32(11L)); overRedeem.write(u32(1796200100L)); overRedeem.write(nonce2);
                    ctx.assertSw(0x6988, sim.transmitCommand(new CommandAPDU(0x80, 0x42, 0, 0, overRedeem.toByteArray(), 256)), "over redeem rejected");

                    // Redeem 10 pts -> +5,000 VND (bal 25,000, rem 0 pts, txCounter 2, valid RSA sig)
                    ByteArrayOutputStream redeem = new ByteArrayOutputStream();
                    redeem.write(u32(10L)); redeem.write(u32(1796200100L)); redeem.write(nonce2);
                    ResponseAPDU rr = sim.transmitCommand(new CommandAPDU(0x80, 0x42, 0, 0, redeem.toByteArray(), 256));
                    ctx.assertSw(0x9000, rr, "redeem 10 pts ok");
                    byte[] rd = rr.getData();
                    ctx.assertEquals(140, rd.length, "redeem resp 140B");
                    ctx.assertEquals(2L, readU32(rd, 0), "txCounter 2");
                    ctx.assertEquals(25000L, readU32(rd, 4), "newBalance 25000");
                    ctx.assertEquals(0L, readU32(rd, 8), "remainingPoints 0");
                    ctx.assertTrue(verifyTxSig(pubKey, cardUid, (byte) 0x03, 2L, 5000L, 25000L, 1796200100L, nonce2,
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
                    ResponseAPDU ir = sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0, 0,
                            Milestone1AppletTest.packIssue(0, "KH-LG1", "Log User", "01/01/1997", "444"), 256));
                    ctx.assertSw(0x9000, ir, "ISSUE_CARD");
                    byte[] cardUid = ir.getData();
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                    ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x43, 0, 0, 256)), "unauth logs rejected");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");

                    for (int i = 1; i <= 6; i++) {
                        ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                                0x80, 0x41, 0, 0, packTopUp(sim, Milestone1AppletTest.ISSUER_KP, cardUid, i * 10000L, 1796300000L + i * 10L, nonce1), 256)), "TOPUP #" + i);
                    }

                    ResponseAPDU logsResp = sim.transmitCommand(new CommandAPDU(0x80, 0x43, 0, 0, 256));
                    ctx.assertSw(0x9000, logsResp, "GET_TX_LOGS");
                    byte[] ld = logsResp.getData();
                    ctx.assertEquals(1 + 5 * 17, ld.length, "5 records = 86B");
                    ctx.assertEquals(5, ld[0] & 0xFF, "count == 5");
                    // Index 0 = TX #6 (60k, bal 210k), Index 4 = TX #2 (20k, bal 30k)
                    ctx.assertEquals(0x01, ld[1] & 0xFF, "latest type TOPUP");
                    ctx.assertEquals(6L, readU32(ld, 2), "latest txCounter == 6");
                    ctx.assertEquals(60000L, readU32(ld, 6), "latest amount == 60000");
                    ctx.assertEquals(210000L, readU32(ld, 10), "latest balance == 210000");
                    ctx.assertEquals(1796300060L, readU32(ld, 14), "latest ts");

                    int oldestOff = 1 + 4 * 17;
                    ctx.assertEquals(2L, readU32(ld, oldestOff + 1), "oldest kept txCounter == 2 (#1 overwritten)");
                    ctx.assertEquals(20000L, readU32(ld, oldestOff + 5), "oldest kept amount == 20000");

                    // UNBLOCK_PIN preserves EEPROM tx logs
                    byte[] unblockSig = Milestone1AppletTest.signAdminCmd(sim, Milestone1AppletTest.ISSUER_KP, cardUid, (byte) 0x13, null);
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x13, 0, 0, unblockSig)), "UNBLOCK_PIN");
                    ResponseAPDU logsAfterUnblock = sim.transmitCommand(new CommandAPDU(0x80, 0x43, 0, 0, 256));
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
