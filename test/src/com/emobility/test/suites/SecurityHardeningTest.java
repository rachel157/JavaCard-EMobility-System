package com.emobility.test.suites;

import com.emobility.applet.UInt32Util;
import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import javax.smartcardio.ResponseAPDU;

import static com.emobility.test.suites.Milestone1AppletTest.ISSUER_KP;
import static com.emobility.test.suites.Milestone1AppletTest.WRONG_KP;
import static com.emobility.test.suites.Milestone1AppletTest.cmd;
import static com.emobility.test.suites.Milestone1AppletTest.pin;
import static com.emobility.test.suites.Milestone1AppletTest.signAdminCmd;
import static com.emobility.test.suites.Milestone1AppletTest.signed;

/** Kiểm thử đối kháng cho PART A (issuer-sig cho lệnh giá trị, quyền đọc, tràn số). */
public class SecurityHardeningTest {
    private static final byte[] N8 = { 1, 1, 2, 3, 5, 8, 13, 21 };
    private static final long T0 = 1796200000L;

    /** Ảnh chụp toàn bộ trạng thái giá trị: số dư/bộ đếm/điểm | trạng thái thuê | nhật ký | status. */
    private static byte[] snapshot(CardSimulator sim) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[][] parts = {
                cmd(sim, 0x40, 0, 0, null).getData(),
                cmd(sim, 0x30, 0, 0, null).getData(),
                cmd(sim, 0x43, 0, 0, null).getData(),
                Arrays.copyOfRange(Milestone1AppletTest.status(sim), 0, 24) };
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** Thử 4 kiểu tấn công chữ ký: thiếu, sai khóa, chữ ký bị sửa, replay (không nonce mới & nonce mới). */
    private static void attackSig(TestContext ctx, CardSimulator sim, byte[] uid, int ins, byte[] data, byte[] replaySig, String name) {
        byte[] before = snapshot(sim);
        ctx.assertSw(0x6982, cmd(sim, ins, 0, 0, data), name + " without sig -> 6982");
        ctx.assertArrayEquals(before, snapshot(sim), name + " without sig: state unchanged");

        ctx.assertSw(0x6982, cmd(sim, ins, 0, 0, signed(sim, WRONG_KP, uid, (byte) ins, data)), name + " wrong key -> 6982");
        ctx.assertArrayEquals(before, snapshot(sim), name + " wrong key: state unchanged");

        byte[] tampered = signed(sim, ISSUER_KP, uid, (byte) ins, data);
        tampered[data.length - 1] ^= 0x01; // sửa byte cuối của cmdData sau khi ký (giữ nguyên cấu trúc)
        ctx.assertSw(0x6982, cmd(sim, ins, 0, 0, tampered), name + " tampered data -> 6982");
        ctx.assertArrayEquals(before, snapshot(sim), name + " tampered: state unchanged");

        byte[] otherIns = signed(sim, ISSUER_KP, uid, (byte) 0x41, data); // chữ ký cho INS khác
        ctx.assertSw(0x6982, cmd(sim, ins, 0, 0, otherIns), name + " sig bound to other INS -> 6982");

        byte[] otherCard = signed(sim, ISSUER_KP, new byte[16], (byte) ins, data); // chữ ký cho UID khác
        ctx.assertSw(0x6982, cmd(sim, ins, 0, 0, otherCard), name + " sig bound to other UID -> 6982");

        if (replaySig != null) {
            ctx.assertSw(0x6982, cmd(sim, ins, 0, 0, concat(data, replaySig)), name + " replay (no fresh nonce) -> 6982");
            signAdminCmd(sim, ISSUER_KP, uid, (byte) 0x13, null); // lấy nonce mới, không dùng
            ctx.assertSw(0x6982, cmd(sim, ins, 0, 0, concat(data, replaySig)), name + " replay (fresh nonce) -> 6982");
        }
        ctx.assertArrayEquals(before, snapshot(sim), name + " all attacks: state unchanged");
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("SecurityHardeningTest");

        ctx.run("RENT/SWAP/RETURN/REDEEM without sig, wrong key, tampered, other INS/UID, replayed sig -> 6982 with no state change", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                byte[] uid = Milestone1AppletTest.issueAndLogin(sim, 0, "123456");
                ctx.assertSw(0x9000, RentalTest.topUp(sim, uid, 100000L, T0 - 100, N8), "TOPUP");

                // RENT: first capture a legit signature from a previous rent cycle for the replay test
                byte[] rentD = RentalTest.rentData(T0, "EV-01", "BAT-A");
                byte[] rentSig = signAdminCmd(sim, ISSUER_KP, uid, (byte) 0x31, rentD);
                ctx.assertSw(0x9000, cmd(sim, 0x31, 0, 0, concat(rentD, rentSig)), "legit RENT");
                byte[] retD = RentalTest.returnData(T0 + 120, N8);
                byte[] retSig = signAdminCmd(sim, ISSUER_KP, uid, (byte) 0x33, retD);
                ctx.assertSw(0x9000, cmd(sim, 0x33, 0, 0, concat(retD, retSig)), "legit RETURN");
                attackSig(ctx, sim, uid, 0x31, rentD, rentSig, "RENT");

                ctx.assertSw(0x9000, RentalTest.rent(sim, uid, T0 + 200, "EV-02", "BAT-B"), "RENT again");
                byte[] swapD = RentalTest.swapData("BAT-B", "BAT-C", 40);
                byte[] swapSig = signAdminCmd(sim, ISSUER_KP, uid, (byte) 0x32, swapD);
                ctx.assertSw(0x9000, cmd(sim, 0x32, 0, 0, concat(swapD, swapSig)), "legit SWAP B->C");
                // Swap back C->B would be a new legit op; replay of B->C must fail, and of course forging +points
                attackSig(ctx, sim, uid, 0x32, RentalTest.swapData("BAT-C", "BAT-D", 90), null, "SWAP");
                ctx.assertSw(0x6982, cmd(sim, 0x32, 0, 0, concat(swapD, swapSig)), "SWAP replay -> 6982");

                attackSig(ctx, sim, uid, 0x33, retD, retSig, "RETURN");

                byte[] redeemD = RentalTest.redeemData(10L, T0 + 400, N8);
                attackSig(ctx, sim, uid, 0x42, redeemD, null, "REDEEM");
                byte[] redeemSig = signAdminCmd(sim, ISSUER_KP, uid, (byte) 0x42, redeemD);
                ctx.assertSw(0x9000, cmd(sim, 0x42, 0, 0, concat(redeemD, redeemSig)), "legit REDEEM");
                byte[] before = snapshot(sim);
                ctx.assertSw(0x6982, cmd(sim, 0x42, 0, 0, concat(redeemD, redeemSig)), "REDEEM replay -> 6982");
                ctx.assertArrayEquals(before, snapshot(sim), "REDEEM replay: state unchanged");

                // Garbage signature (all 0xFF, >= modulus) is rejected cleanly
                signAdminCmd(sim, ISSUER_KP, uid, (byte) 0x42, redeemD);
                byte[] ff = new byte[128];
                Arrays.fill(ff, (byte) 0xFF);
                ctx.assertSw(0x6982, cmd(sim, 0x42, 0, 0, concat(redeemD, ff)), "garbage sig -> 6982");
                ctx.assertArrayEquals(before, snapshot(sim), "garbage sig: state unchanged");
            }
        });

        ctx.run("SWAP sanity: newBat == oldBat -> 6A80; SoC > 100 -> 6A80; state unchanged", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                byte[] uid = Milestone1AppletTest.issueAndLogin(sim, 0, "123456");
                ctx.assertSw(0x9000, RentalTest.topUp(sim, uid, 50000L, T0, N8), "TOPUP");
                ctx.assertSw(0x9000, RentalTest.rent(sim, uid, T0, "EV-01", "BAT-SAME"), "RENT");
                byte[] before = snapshot(sim);
                ctx.assertSw(0x6A80, RentalTest.swap(sim, uid, "BAT-SAME", "BAT-SAME", 40), "SWAP same battery -> 6A80");
                ctx.assertArrayEquals(before, snapshot(sim), "no Eco-Points farmed, state unchanged");
                ctx.assertSw(0x6A80, RentalTest.swap(sim, uid, "BAT-SAME", "BAT-NEW", 200), "SWAP SoC 200 -> 6A80");
                ctx.assertArrayEquals(before, snapshot(sim), "state unchanged after SoC 200");
            }
        });

        ctx.run("SWAP eco-reward receipt (type 04) is card-signed in TX domain; tampered receipt / wrong type / AUTH domain fail; tx log records type 04", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    byte[] uid = Milestone1AppletTest.issueAndLogin(sim, 0, "123456");
                    java.security.PublicKey pub = RentalTest.readPublicKey(sim, ctx);
                    ctx.assertSw(0x9000, RentalTest.topUp(sim, uid, 50000L, T0, N8), "TOPUP (tx #1)");
                    ctx.assertSw(0x9000, RentalTest.rent(sim, uid, T0, "EV-01", "BAT-A"), "RENT");
                    byte[] n = { 7, 7, 7, 7, 1, 2, 3, 4 };
                    ResponseAPDU r = RentalTest.swap(sim, uid, "BAT-A", "BAT-B", 40, T0 + 300, n);
                    ctx.assertSw(0x9000, r, "SWAP");
                    byte[] d = r.getData();
                    ctx.assertEquals(140, d.length, "SWAP resp = earned|total|txCounter|sig128");
                    long earned = RentalTest.readU32(d, 0), total = RentalTest.readU32(d, 4), ctr = RentalTest.readU32(d, 8);
                    ctx.assertEquals(10L, earned, "earned 10");
                    ctx.assertEquals(10L, total, "total 10");
                    ctx.assertEquals(2L, ctr, "txCounter incremented to 2");
                    byte[] sig = Arrays.copyOfRange(d, 12, 140);
                    ctx.assertTrue(RentalTest.verifyTxSig(pub, uid, (byte) 0x04, ctr, earned, total, T0 + 300, n, sig), "genuine swap receipt verifies");
                    // Host-side tampering of the unsigned-looking fields must break verification
                    ctx.assertTrue(!RentalTest.verifyTxSig(pub, uid, (byte) 0x04, ctr, 1000L, total, T0 + 300, n, sig), "inflated earned -> invalid");
                    ctx.assertTrue(!RentalTest.verifyTxSig(pub, uid, (byte) 0x04, ctr, earned, 1000L, T0 + 300, n, sig), "inflated total -> invalid");
                    ctx.assertTrue(!RentalTest.verifyTxSig(pub, uid, (byte) 0x04, ctr + 1, earned, total, T0 + 300, n, sig), "other txCounter -> invalid");
                    ctx.assertTrue(!RentalTest.verifyTxSig(pub, uid, (byte) 0x03, ctr, earned, total, T0 + 300, n, sig), "type 03 -> invalid");
                    ctx.assertTrue(!RentalTest.verifyTxSig(pub, uid, (byte) 0x04, ctr, earned, total, T0 + 301, n, sig), "other ts -> invalid");
                    ctx.assertTrue(!RentalTest.verifyTxSig(pub, uid, (byte) 0x04, ctr, earned, total, T0 + 300, N8, sig), "other nonce -> invalid");
                    byte[] flipped = sig.clone();
                    flipped[5] ^= 0x01;
                    ctx.assertTrue(!RentalTest.verifyTxSig(pub, uid, (byte) 0x04, ctr, earned, total, T0 + 300, n, flipped), "flipped sig bit -> invalid");
                    byte[] auth = new byte[1 + 41];
                    auth[0] = 0x41;
                    System.arraycopy(RentalTest.receipt41(uid, (byte) 0x04, ctr, earned, total, T0 + 300, n), 0, auth, 1, 41);
                    ctx.assertTrue(!RentalTest.verifyRaw(pub, auth, sig), "swap receipt not valid in AUTH domain");
                    ResponseAPDU logs = cmd(sim, 0x43, 0, 0, null);
                    ctx.assertEquals(2, logs.getData()[0] & 0xFF, "2 tx log records");
                    ctx.assertEquals(0x04, logs.getData()[1] & 0xFF, "latest log type 04 (eco reward)");
                    ctx.assertEquals(10L, RentalTest.readU32(logs.getData(), 6), "log amount = points");
                    // SWAP without ts/nonce (old layout) is rejected structurally before any state change
                    byte[] before = snapshot(sim);
                    byte[] oldLayout = Arrays.copyOf(RentalTest.swapData("BAT-B", "BAT-C", 60), RentalTest.swapData("BAT-B", "BAT-C", 60).length - 12);
                    ctx.assertSw(0x6700, cmd(sim, 0x32, 0, 0, signed(sim, ISSUER_KP, uid, (byte) 0x32, oldLayout)), "old SWAP layout (no ts/nonce) -> 6700");
                    ctx.assertArrayEquals(before, snapshot(sim), "old layout: state unchanged");
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            }
        });

        ctx.run("GET_BALANCE / GET_TX_LOGS without PIN -> 6982 (before CREATE_PIN, before VERIFY, after LOGOUT)", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                ctx.assertSw(0x6985, cmd(sim, 0x40, 0, 0, null), "GET_BALANCE unissued -> 6985");
                byte[] uid = Milestone1AppletTest.issueCard(sim, 0);
                ctx.assertSw(0x9000, RentalTest.topUp(sim, uid, 12345L, T0, N8), "staff TOPUP without customer PIN still allowed");
                ctx.assertSw(0x6982, cmd(sim, 0x40, 0, 0, null), "GET_BALANCE before CREATE_PIN -> 6982");
                ctx.assertSw(0x6982, cmd(sim, 0x43, 0, 0, null), "GET_TX_LOGS before CREATE_PIN -> 6982");
                ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN");
                ctx.assertSw(0x6982, cmd(sim, 0x40, 0, 0, null), "GET_BALANCE before VERIFY -> 6982");
                ctx.assertSw(0x6982, cmd(sim, 0x43, 0, 0, null), "GET_TX_LOGS before VERIFY -> 6982");
                ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN");
                ResponseAPDU b = cmd(sim, 0x40, 0, 0, null);
                ctx.assertSw(0x9000, b, "GET_BALANCE after VERIFY");
                ctx.assertEquals(12345L, RentalTest.readU32(b.getData(), 0), "balance");
                ctx.assertSw(0x9000, cmd(sim, 0x03, 0, 0, null), "LOGOUT");
                ctx.assertSw(0x6982, cmd(sim, 0x40, 0, 0, null), "GET_BALANCE after LOGOUT -> 6982");
                ctx.assertSw(0x6982, cmd(sim, 0x43, 0, 0, null), "GET_TX_LOGS after LOGOUT -> 6982");
                // GET_STATUS stays public
                ctx.assertSw(0x9000, cmd(sim, 0x01, 0, 0, null), "GET_STATUS public");
            }
        });

        ctx.run("Overflow rejected: absurd rental duration -> 6A80 (no wrap), UInt32Util add/addShort/mulShort report overflow", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                byte[] uid = Milestone1AppletTest.issueAndLogin(sim, 0, "123456");
                ctx.assertSw(0x9000, RentalTest.topUp(sim, uid, 100000L, T0, N8), "TOPUP");
                ctx.assertSw(0x9000, RentalTest.rent(sim, uid, 0L, "EV-01", "BAT-A"), "RENT at ts=0");
                byte[] before = snapshot(sim);
                // dur = 0xFFFFFFFF s: old code computed blocks*400 modulo 2^32 -> tiny fare
                ctx.assertSw(0x6A80, RentalTest.ret(sim, uid, 0xFFFFFFFFL, N8), "RETURN with ~136-year duration -> 6A80");
                ctx.assertArrayEquals(before, snapshot(sim), "state unchanged after overflow attempt");
                ctx.assertSw(0x6A80, RentalTest.ret(sim, uid, 2592001L, N8), "RETURN 30 days + 1s -> 6A80");
                ctx.assertArrayEquals(before, snapshot(sim), "state unchanged after duration cap");

                byte[] out = new byte[4];
                byte[] scratch = new byte[8];
                ctx.assertEquals(1, UInt32Util.mulShort(new byte[] { 0x01, 0, 0, 0 }, (short) 0, (short) 256, out, (short) 0, scratch, (short) 0),
                        "0x01000000 * 256 overflows");
                ctx.assertEquals(0, UInt32Util.mulShort(new byte[] { 0x00, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF }, (short) 0, (short) 256, out, (short) 0, scratch, (short) 0),
                        "0x00FFFFFF * 256 fits");
                ctx.assertArrayEquals(new byte[] { (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x00 }, out, "0x00FFFFFF * 256 = 0xFFFFFF00");
                ctx.assertEquals(1, UInt32Util.mulShort(new byte[] { 0x04, 0x3B, 0x5F, (byte) 0xCA }, (short) 0, (short) 400, out, (short) 0, scratch, (short) 0),
                        "71,000,010 * 400 overflows (old code wrapped silently)");
                ctx.assertEquals(1, UInt32Util.add(new byte[] { (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF }, (short) 0,
                        new byte[] { 0, 0, 0, 1 }, (short) 0, out, (short) 0), "add overflow");
                ctx.assertEquals(1, UInt32Util.addShort(new byte[] { (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xC5 }, (short) 0,
                        (short) 59, out, (short) 0), "addShort overflow");
                ctx.assertEquals(0, UInt32Util.addShort(new byte[] { 0, 0, (byte) 0xFF, (byte) 0xFF }, (short) 0,
                        (short) 1, out, (short) 0), "addShort no overflow");
                ctx.assertArrayEquals(new byte[] { 0, 1, 0, 0 }, out, "0xFFFF + 1 = 0x10000");
            }
        });

        ctx.run("Admin challenge is single-use and bound: TOPUP signed for card A rejected on card B", new Runnable() {
            @Override
            public void run() {
                CardSimulator a = Milestone1AppletTest.newSim();
                CardSimulator b = Milestone1AppletTest.newSim();
                // UID tường minh: RandomData của jCardSim là DRBG không seed (2 sim cùng lịch sử => cùng UID ngẫu nhiên)
                byte[] uidA = Milestone1AppletTest.issueCardExplicit(a, 0, "ST01-261224-000A");
                Milestone1AppletTest.issueCardExplicit(b, 0, "ST01-261224-000B");
                byte[] data = new byte[16];
                System.arraycopy(RentalTest.u32(50000L), 0, data, 0, 4);
                // nonce obtained from B, but signature over card A's UID
                byte[] sig = signAdminCmd(b, ISSUER_KP, uidA, (byte) 0x41, data);
                ctx.assertSw(0x6982, cmd(b, 0x41, 0, 0, concat(data, sig)), "cross-card TOPUP -> 6982");
            }
        });

        ctx.run("SWAP P1 is bound by issuer-sig: flipping P1 0x01->0x00 to farm Eco-Points -> 6982 with no state change", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                byte[] uid = Milestone1AppletTest.issueAndLogin(sim, 0, "123456");
                ctx.assertSw(0x9000, RentalTest.topUp(sim, uid, 50000L, T0, N8), "TOPUP");
                ctx.assertSw(0x9000, RentalTest.rent(sim, uid, T0, "EV-01", "BAT-A"), "RENT");

                byte[] swapD = RentalTest.swapData("BAT-A", "BAT-B", 40);
                // Issuer authorizes SWAP with P1=0x01 (reward suppressed, e.g. daily cap reached)
                byte[] before = snapshot(sim);
                byte[] sigForSuppress = Milestone1AppletTest.signAdminCmd(sim, ISSUER_KP, uid, (byte) 0x32, (byte) 0x01, swapD);
                // MITM flips P1 from 0x01 -> 0x00 trying to mint +10 Eco-Points
                ctx.assertSw(0x6982, cmd(sim, 0x32, 0x00, 0x00, concat(swapD, sigForSuppress)), "SWAP P1 tampered 0x01->0x00 -> 6982");
                ctx.assertArrayEquals(before, snapshot(sim), "no Eco-Points farmed after P1 tamper");

                // Flipping P1 from 0x00 -> 0x01 is also rejected
                byte[] sigForAllow = Milestone1AppletTest.signAdminCmd(sim, ISSUER_KP, uid, (byte) 0x32, (byte) 0x00, swapD);
                ctx.assertSw(0x6982, cmd(sim, 0x32, 0x01, 0x00, concat(swapD, sigForAllow)), "SWAP P1 tampered 0x00->0x01 -> 6982");
                ctx.assertArrayEquals(before, snapshot(sim), "state unchanged after 0x00->0x01 tamper");

                // Invalid P1 (0x02) or non-zero P2 -> 6A86
                ctx.assertSw(0x6A86, cmd(sim, 0x32, 0x02, 0x00, concat(swapD, sigForAllow)), "SWAP invalid P1=0x02 -> 6A86");
                ctx.assertSw(0x6A86, cmd(sim, 0x32, 0x00, 0x01, concat(swapD, sigForAllow)), "SWAP non-zero P2 -> 6A86");
                ctx.assertArrayEquals(before, snapshot(sim), "state unchanged after invalid P1/P2");

                // Legitimate P1=0x01 succeeds with 0 earned points despite 40% SoC
                byte[] legitSuppressSig = Milestone1AppletTest.signAdminCmd(sim, ISSUER_KP, uid, (byte) 0x32, (byte) 0x01, swapD);
                ResponseAPDU okSuppress = cmd(sim, 0x32, 0x01, 0x00, concat(swapD, legitSuppressSig));
                ctx.assertSw(0x9000, okSuppress, "legit SWAP with P1=0x01 succeeds");
                ctx.assertEquals(0L, RentalTest.readU32(okSuppress.getData(), 0), "earned 0 points when P1=0x01");
                ctx.assertEquals(0L, RentalTest.readU32(okSuppress.getData(), 4), "total 0 Eco-Points");
            }
        });
    }
}
