package com.emobility.test.suites;

import com.emobility.applet.ApduConstants;
import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Random;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

public class MobilityWalletTest {
    private static byte[] challenge(long seed) {
        byte[] c = new byte[16];
        new Random(seed).nextBytes(c);
        return c;
    }

    private static boolean verifyRsa(RSAPublicKey pub, byte[] msg, byte[] sig) throws Exception {
        Signature s = Signature.getInstance("SHA1withRSA");
        s.initVerify(pub);
        s.update(msg);
        return s.verify(sig);
    }

    private static ResponseAPDU topUp(CardSimulator sim, long amount, long ts, byte[] chal, boolean simulateAbort) {
        ByteArrayOutputStream in = new ByteArrayOutputStream();
        byte[] a = TestContext.u32(amount);
        byte[] t = TestContext.u32(ts);
        in.write(a, 0, 4);
        in.write(t, 0, 4);
        in.write(chal, 0, 16);
        int p1 = simulateAbort ? (ApduConstants.P1_SIMULATE_ABORT & 0xFF) : 0x00;
        return sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_TOP_UP & 0xFF, p1, 0, in.toByteArray(), 256));
    }

    private static ResponseAPDU rentVehicle(CardSimulator sim, long ts, String veh, String bat, byte[] chal) {
        byte[] vehB = veh.getBytes(StandardCharsets.US_ASCII);
        byte[] batB = bat.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream in = new ByteArrayOutputStream();
        byte[] t = TestContext.u32(ts);
        in.write(t, 0, 4);
        in.write(vehB.length);
        in.write(vehB, 0, vehB.length);
        in.write(batB.length);
        in.write(batB, 0, batB.length);
        in.write(chal, 0, 16);
        return sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_RENT_VEHICLE & 0xFF, 0, 0, in.toByteArray(), 256));
    }

    private static ResponseAPDU swapBattery(CardSimulator sim, long ts, int soc, String oldBat, String newBat, byte[] chal) {
        byte[] oldB = oldBat.getBytes(StandardCharsets.US_ASCII);
        byte[] newB = newBat.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream in = new ByteArrayOutputStream();
        byte[] t = TestContext.u32(ts);
        in.write(t, 0, 4);
        in.write(soc & 0xFF);
        in.write(oldB.length);
        in.write(oldB, 0, oldB.length);
        in.write(newB.length);
        in.write(newB, 0, newB.length);
        in.write(chal, 0, 16);
        return sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_SWAP_BATTERY & 0xFF, 0, 0, in.toByteArray(), 256));
    }

    private static ResponseAPDU returnVehicle(CardSimulator sim, long returnTs, byte[] chal, boolean simulateAbort) {
        ByteArrayOutputStream in = new ByteArrayOutputStream();
        byte[] t = TestContext.u32(returnTs);
        in.write(t, 0, 4);
        in.write(chal, 0, 16);
        int p1 = simulateAbort ? (ApduConstants.P1_SIMULATE_ABORT & 0xFF) : 0x00;
        return sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_RETURN_VEHICLE & 0xFF, p1, 0, in.toByteArray(), 256));
    }

    private static ResponseAPDU redeemPoints(CardSimulator sim, long pts, long ts, byte[] chal) {
        ByteArrayOutputStream in = new ByteArrayOutputStream();
        byte[] p = TestContext.u32(pts);
        byte[] t = TestContext.u32(ts);
        in.write(p, 0, 4);
        in.write(t, 0, 4);
        in.write(chal, 0, 16);
        return sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_REDEEM_POINTS & 0xFF, 0, 0, in.toByteArray(), 256));
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("MobilityWalletTest");

        ctx.run("TOP_UP validation, RSA-1024 receipt verification, tamper check, and Atomic Rollback", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = AuthKeyWrapTest.createSimulator();
                    ResponseAPDU iss = AuthKeyWrapTest.issueDefaultCard(sim, ApduConstants.TIER_STANDARD, "123456", "87654321");
                    ctx.assertSw(0x9000, iss, "issue");
                    byte[] cardUid = iss.getData();
                    RSAPublicKey pub = AuthKeyWrapTest.fetchRsaPublicKey(sim, ctx);
                    ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "123456"), "login");

                    ctx.assertSw(0x6A80, topUp(sim, 0L, 1_700_000_000L, challenge(1), false), "zero top-up rejected");
                    ctx.assertSw(0x6A84, topUp(sim, 50_000_001L, 1_700_000_000L, challenge(2), false), ">50M top-up rejected");

                    byte[] chal = challenge(3);
                    ResponseAPDU r = topUp(sim, 100_000L, 1_700_000_010L, chal, false);
                    ctx.assertSw(0x9000, r, "valid top-up 100k");
                    byte[] rd = r.getData();
                    ctx.assertEquals(136, rd.length, "TOP_UP response length");
                    long txSeq = TestContext.readU32(rd, 0);
                    long newBal = TestContext.readU32(rd, 4);
                    byte[] sig = Arrays.copyOfRange(rd, 8, 136);
                    ctx.assertEquals(1L, txSeq, "txSeq == 1");
                    ctx.assertEquals(100_000L, newBal, "balance == 100,000");

                    // Reconstruct canonical signed receipt
                    ByteArrayOutputStream msg = new ByteArrayOutputStream();
                    msg.write(cardUid);
                    msg.write(TestContext.u32(txSeq));
                    msg.write(ApduConstants.TX_TOP_UP);
                    msg.write(TestContext.u32(1_700_000_010L));
                    msg.write(TestContext.u32(100_000L));
                    msg.write(TestContext.u32(newBal));
                    msg.write(chal);
                    byte[] msgBytes = msg.toByteArray();
                    ctx.assertTrue(verifyRsa(pub, msgBytes, sig), "RSA-1024 signature verifies for TOP_UP");

                    // Tamper 1 bit -> must fail verification
                    msgBytes[msgBytes.length - 1] ^= 0x01;
                    ctx.assertFalse(verifyRsa(pub, msgBytes, sig), "tampered payload fails RSA verification");

                    // Simulated power-tear rollback (P1=0xFF)
                    ResponseAPDU abortResp = topUp(sim, 50_000L, 1_700_000_020L, challenge(4), true);
                    ctx.assertSw(0x6F01, abortResp, "TOP_UP simulated abort returns 6F01");

                    ResponseAPDU st = sim.transmitCommand(new CommandAPDU(
                            ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CARD_STATUS & 0xFF, 0, 0, 256));
                    ctx.assertEquals(100_000L, TestContext.readU32(st.getData(), 14), "balance unchanged after rollback");
                    ctx.assertEquals(1L, TestContext.readU32(st.getData(), 22), "txSeq unchanged after rollback");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
        });

        ctx.run("Rent, Battery Swap serial matching, Eco-Points (>=15%), and Redeem to Wallet", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = AuthKeyWrapTest.createSimulator();
                    byte[] cardUid = AuthKeyWrapTest.issueDefaultCard(sim, ApduConstants.TIER_STANDARD, "123456", "87654321").getData();
                    RSAPublicKey pub = AuthKeyWrapTest.fetchRsaPublicKey(sim, ctx);
                    ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "123456"), "login");

                    // Cannot rent with balance < 10,000
                    ctx.assertSw(0x6A90, rentVehicle(sim, 1_700_000_100L, "EV-HN-001", "BAT-2026-0001", challenge(10)),
                            "rent rejected when balance < 10k");

                    ctx.assertSw(0x9000, topUp(sim, 50_000L, 1_700_000_100L, challenge(11), false), "top-up 50k");

                    // Rent e-bike
                    byte[] rentChal = challenge(12);
                    ResponseAPDU rentR = rentVehicle(sim, 1_700_000_200L, "EV-HN-001", "BAT-2026-0001", rentChal);
                    ctx.assertSw(0x9000, rentR, "RENT_VEHICLE");
                    byte[] rData = rentR.getData();
                    long rentSeq = TestContext.readU32(rData, 0);
                    ByteArrayOutputStream rentMsg = new ByteArrayOutputStream();
                    rentMsg.write(cardUid);
                    rentMsg.write(TestContext.u32(rentSeq));
                    rentMsg.write(ApduConstants.TX_RENT_VEHICLE);
                    rentMsg.write(TestContext.u32(1_700_000_200L));
                    rentMsg.write("EV-HN-001".length());
                    rentMsg.write("EV-HN-001".getBytes(StandardCharsets.US_ASCII));
                    rentMsg.write("BAT-2026-0001".length());
                    rentMsg.write("BAT-2026-0001".getBytes(StandardCharsets.US_ASCII));
                    rentMsg.write(TestContext.u32(50_000L));
                    rentMsg.write(rentChal);
                    ctx.assertTrue(verifyRsa(pub, rentMsg.toByteArray(), Arrays.copyOfRange(rData, 8, 136)), "RENT RSA verified");

                    // Double rent rejected
                    ctx.assertSw(0x6985, rentVehicle(sim, 1_700_000_210L, "EV-HN-002", "BAT-2026-0002", challenge(13)),
                            "double rent rejected");

                    // Verify GET_RENTAL_STATE
                    ResponseAPDU rs = sim.transmitCommand(new CommandAPDU(
                            ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_RENTAL_STATE & 0xFF, 0, 0, 256));
                    ctx.assertSw(0x9000, rs, "GET_RENTAL_STATE");
                    byte[] rsd = rs.getData();
                    ctx.assertEquals(ApduConstants.RENTAL_ACTIVE, rsd[0], "status ACTIVE");
                    ctx.assertEquals(1_700_000_200L, TestContext.readU32(rsd, 1), "checkoutTs");
                    int vLen = rsd[5] & 0xFF;
                    ctx.assertEquals("EV-HN-001", new String(rsd, 6, vLen, StandardCharsets.US_ASCII), "vehicleId");
                    int bLen = rsd[6 + vLen] & 0xFF;
                    ctx.assertEquals("BAT-2026-0001", new String(rsd, 7 + vLen, bLen, StandardCharsets.US_ASCII), "batterySerial");

                    // Swap battery: wrong old serial -> 6A91
                    ctx.assertSw(0x6A91, swapBattery(sim, 1_700_000_300L, 50, "BAT-FAKE-9999", "BAT-2026-0002", challenge(14)),
                            "mismatched battery serial rejected");
                    // Invalid SoC > 100 -> 6A80
                    ctx.assertSw(0x6A80, swapBattery(sim, 1_700_000_300L, 101, "BAT-2026-0001", "BAT-2026-0002", challenge(15)),
                            "SoC > 100 rejected");

                    // Valid swap with SoC = 14% -> 0 Eco-Points
                    ResponseAPDU sw14 = swapBattery(sim, 1_700_000_300L, 14, "BAT-2026-0001", "BAT-2026-0002", challenge(16));
                    ctx.assertSw(0x9000, sw14, "swap at 14%");
                    ctx.assertEquals(0, sw14.getData()[4] & 0xFF, "14% awards 0 points");
                    ctx.assertEquals(0L, TestContext.readU32(sw14.getData(), 5), "total points == 0");

                    // Valid swap with SoC = 15% -> +10 Eco-Points
                    byte[] swChal = challenge(17);
                    ResponseAPDU sw15 = swapBattery(sim, 1_700_000_400L, 15, "BAT-2026-0002", "BAT-2026-0003", swChal);
                    ctx.assertSw(0x9000, sw15, "swap at 15%");
                    byte[] swd = sw15.getData();
                    ctx.assertEquals(10, swd[4] & 0xFF, "15% awards +10 points");
                    ctx.assertEquals(10L, TestContext.readU32(swd, 5), "total points == 10");

                    ByteArrayOutputStream swMsg = new ByteArrayOutputStream();
                    swMsg.write(cardUid);
                    swMsg.write(TestContext.u32(TestContext.readU32(swd, 0)));
                    swMsg.write(ApduConstants.TX_BATTERY_SWAP);
                    swMsg.write(TestContext.u32(1_700_000_400L));
                    swMsg.write(15);
                    swMsg.write(10);
                    swMsg.write("BAT-2026-0003".length());
                    swMsg.write("BAT-2026-0003".getBytes(StandardCharsets.US_ASCII));
                    swMsg.write(TestContext.u32(10L));
                    swMsg.write(swChal);
                    ctx.assertTrue(verifyRsa(pub, swMsg.toByteArray(), Arrays.copyOfRange(swd, 9, 137)), "SWAP RSA verified");

                    // Redeem Eco-Points: > available rejected (6A92)
                    ctx.assertSw(0x6A92, redeemPoints(sim, 11L, 1_700_000_500L, challenge(18)), "insufficient points rejected");

                    byte[] redChal = challenge(19);
                    ResponseAPDU redR = redeemPoints(sim, 10L, 1_700_000_500L, redChal);
                    ctx.assertSw(0x9000, redR, "redeem 10 points");
                    byte[] redD = redR.getData();
                    ctx.assertEquals(10_000L, TestContext.readU32(redD, 4), "10 pts = 10,000 VND");
                    ctx.assertEquals(60_000L, TestContext.readU32(redD, 8), "newBalance = 60,000 VND");
                    ctx.assertEquals(0L, TestContext.readU32(redD, 12), "remaining points = 0");

                    ByteArrayOutputStream redMsg = new ByteArrayOutputStream();
                    redMsg.write(cardUid);
                    redMsg.write(TestContext.u32(TestContext.readU32(redD, 0)));
                    redMsg.write(ApduConstants.TX_REDEEM_POINTS);
                    redMsg.write(TestContext.u32(1_700_000_500L));
                    redMsg.write(TestContext.u32(10_000L));
                    redMsg.write(TestContext.u32(60_000L));
                    redMsg.write(TestContext.u32(0L));
                    redMsg.write(redChal);
                    ctx.assertTrue(verifyRsa(pub, redMsg.toByteArray(), Arrays.copyOfRange(redD, 16, 144)), "REDEEM RSA verified");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
        });

        ctx.run("Return fee calculation (0s, 24h), tier discounts (0/20/40%), atomic rollback, and 5-slot log rotation", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = AuthKeyWrapTest.createSimulator();
                    byte[] cardUid = AuthKeyWrapTest.issueDefaultCard(sim, ApduConstants.TIER_STANDARD, "123456", "87654321").getData();
                    RSAPublicKey pub = AuthKeyWrapTest.fetchRsaPublicKey(sim, ctx);
                    ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "123456"), "login");

                    // 1) Standard tier, 0-second return -> min 1 block = 5,000 VND
                    ctx.assertSw(0x9000, topUp(sim, 10_000L, 1_700_001_000L, challenge(20), false), "topup 10k");
                    ctx.assertSw(0x9000, rentVehicle(sim, 1_700_001_100L, "EV-HN-001", "BAT-01", challenge(21)), "rent 1");
                    ctx.assertSw(0x6A80, returnVehicle(sim, 1_700_001_099L, challenge(22), false), "returnTs < checkoutTs rejected");
                    ResponseAPDU ret0 = returnVehicle(sim, 1_700_001_100L, challenge(23), false);
                    ctx.assertSw(0x9000, ret0, "return 0s");
                    ctx.assertEquals(0L, TestContext.readU32(ret0.getData(), 4), "dur == 0");
                    ctx.assertEquals(5_000L, TestContext.readU32(ret0.getData(), 8), "gross == 5000");
                    ctx.assertEquals(5_000L, TestContext.readU32(ret0.getData(), 12), "final Standard == 5000");
                    ctx.assertEquals(5_000L, TestContext.readU32(ret0.getData(), 16), "balance == 5000");

                    // 2) Monthly tier (-20%) + 24h duration (86,400s -> 480k gross -> 384k final), test insufficient balance & atomic rollback first
                    ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPuk(sim, "87654321"), "admin login");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_TIER & 0xFF, ApduConstants.TIER_MONTHLY, 0)), "set MONTHLY");
                    ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "123456"), "user login");
                    ctx.assertSw(0x9000, topUp(sim, 100_000L, 1_700_002_000L, challenge(24), false), "topup 100k -> 105k");
                    ctx.assertSw(0x9000, rentVehicle(sim, 1_700_002_100L, "EV-HN-002", "BAT-02", challenge(25)), "rent 2");

                    // Insufficient balance for 384k fee
                    ctx.assertSw(0x6A90, returnVehicle(sim, 1_700_002_100L + 86_400L, challenge(26), false),
                            "return rejected on insufficient balance");

                    // Top up 300k -> 405k, then simulate atomic rollback on return
                    ctx.assertSw(0x9000, topUp(sim, 300_000L, 1_700_002_200L, challenge(27), false), "topup 300k -> 405k");
                    ctx.assertSw(0x6F01, returnVehicle(sim, 1_700_002_100L + 86_400L, challenge(28), true),
                            "RETURN_VEHICLE simulated abort returns 6F01");
                    ResponseAPDU stMid = sim.transmitCommand(new CommandAPDU(
                            ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CARD_STATUS & 0xFF, 0, 0, 256));
                    ctx.assertEquals(ApduConstants.RENTAL_ACTIVE, stMid.getData()[13], "rental still ACTIVE after rollback");
                    ctx.assertEquals(405_000L, TestContext.readU32(stMid.getData(), 14), "balance still 405k after rollback");

                    // Now real Monthly 24h return
                    byte[] retChal = challenge(29);
                    ResponseAPDU retM = returnVehicle(sim, 1_700_002_100L + 86_400L, retChal, false);
                    ctx.assertSw(0x9000, retM, "Monthly 24h return");
                    byte[] rmd = retM.getData();
                    ctx.assertEquals(86_400L, TestContext.readU32(rmd, 4), "dur 86400");
                    ctx.assertEquals(480_000L, TestContext.readU32(rmd, 8), "gross 480k");
                    ctx.assertEquals(384_000L, TestContext.readU32(rmd, 12), "Monthly 20% off = 384k");
                    ctx.assertEquals(21_000L, TestContext.readU32(rmd, 16), "balance = 21k");

                    ByteArrayOutputStream retMsg = new ByteArrayOutputStream();
                    retMsg.write(cardUid);
                    retMsg.write(TestContext.u32(TestContext.readU32(rmd, 0)));
                    retMsg.write(ApduConstants.TX_RENTAL_PAY);
                    retMsg.write(TestContext.u32(1_700_002_100L + 86_400L));
                    retMsg.write(TestContext.u32(86_400L));
                    retMsg.write(TestContext.u32(480_000L));
                    retMsg.write(TestContext.u32(384_000L));
                    retMsg.write(TestContext.u32(21_000L));
                    retMsg.write(retChal);
                    ctx.assertTrue(verifyRsa(pub, retMsg.toByteArray(), Arrays.copyOfRange(rmd, 20, 148)), "RETURN RSA verified");

                    // 3) VIP tier (-40%) + 24h duration -> 288k
                    ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPuk(sim, "87654321"), "admin login 2");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_TIER & 0xFF, ApduConstants.TIER_VIP, 0)), "set VIP");
                    ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "123456"), "user login 2");
                    ctx.assertSw(0x9000, topUp(sim, 300_000L, 1_700_100_000L, challenge(30), false), "topup 300k -> 321k");
                    ctx.assertSw(0x9000, rentVehicle(sim, 1_700_100_100L, "EV-HN-003", "BAT-03", challenge(31)), "rent 3");
                    ResponseAPDU retV = returnVehicle(sim, 1_700_100_100L + 86_400L, challenge(32), false);
                    ctx.assertSw(0x9000, retV, "VIP 24h return");
                    ctx.assertEquals(288_000L, TestContext.readU32(retV.getData(), 12), "VIP 40% off = 288k");
                    ctx.assertEquals(33_000L, TestContext.readU32(retV.getData(), 16), "balance = 33k");

                    // Extra top-up to exceed 5 logged transactions (we now have 7 logged txs!)
                    ctx.assertSw(0x9000, topUp(sim, 11_000L, 1_700_200_000L, challenge(33), false), "topup 11k (#7 log)");

                    ResponseAPDU logsR = sim.transmitCommand(new CommandAPDU(
                            ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_TX_LOGS & 0xFF, 0, 0, 256));
                    ctx.assertSw(0x9000, logsR, "GET_TX_LOGS");
                    byte[] ld = logsR.getData();
                    ctx.assertEquals(5, ld[0] & 0xFF, "log count capped at 5");
                    // Newest entry is the 11k top-up, second newest is the 288k VIP return
                    ctx.assertEquals(ApduConstants.TX_TOP_UP, ld[5], "newest log is TOP_UP");
                    ctx.assertEquals(11_000L, TestContext.readU32(ld, 6), "newest log amt 11k");
                    ctx.assertEquals(ApduConstants.TX_RENTAL_PAY, ld[5 + 13], "2nd log is RENTAL_PAY");
                    ctx.assertEquals(288_000L, TestContext.readU32(ld, 5 + 13 + 1), "2nd log amt 288k");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
        });

        ctx.run("Regression #5: large fee near 50M VND cap (90 days = 43.2M VND) does not overflow uint32 during tier math", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = AuthKeyWrapTest.createSimulator();
                ctx.assertSw(0x9000, AuthKeyWrapTest.issueDefaultCard(sim, ApduConstants.TIER_STANDARD, "123456", "87654321"), "issue");
                ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "123456"), "login");
                ctx.assertSw(0x9000, topUp(sim, 50_000_000L, 1_700_000_000L, challenge(50), false), "topup 50M");
                ctx.assertSw(0x9000, rentVehicle(sim, 1_700_000_100L, "EV-HN-001", "BAT-01", challenge(51)), "rent");

                // 90 days = 90 * 86,400 = 7,776,000s = 8,640 blocks = 43,200,000 VND (previously overflowed 43.2M * 100 > 2^32)
                long ninetyDays = 90L * 86_400L;
                ResponseAPDU ret = returnVehicle(sim, 1_700_000_100L + ninetyDays, challenge(52), false);
                ctx.assertSw(0x9000, ret, "90-day Standard return succeeds without intermediate overflow");
                ctx.assertEquals(43_200_000L, TestContext.readU32(ret.getData(), 8), "gross == 43,200,000");
                ctx.assertEquals(43_200_000L, TestContext.readU32(ret.getData(), 12), "final Standard == 43,200,000");
                ctx.assertEquals(6_800_000L, TestContext.readU32(ret.getData(), 16), "remaining == 6,800,000");
            }
        });
    }
}
