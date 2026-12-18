package com.emobility.test.suites;

import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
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

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("RentalTest");

        ctx.run("On-chip rental state persists across reset/replug and enforces auth & state transitions", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        Milestone1AppletTest.packIssue("11223344", 0, "KH-01", "User A", "01/01/2000", "111"), 256)), "ISSUE_CARD");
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
                        0x80, 0x33, 0, 0, u32(1796201000L), 256)), "RETURN while idle rejected");

                // Rent vehicle
                long checkoutTs = 1796200000L;
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x31, 0, 0, packRent(checkoutTs, "EV-HN-001", "BAT-2026-0001"))), "RENT_VEHICLE");

                // Duplicate rent rejected
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x31, 0, 0, packRent(checkoutTs + 10, "EV-HN-002", "BAT-2026-0002"))), "duplicate RENT rejected");

                // Unplug + replug -> EEPROM rental state must persist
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
                        0x80, 0x33, 0, 0, u32(checkoutTs - 1), 256)), "returnTs < checkoutTs rejected");
            }
        });

        ctx.run("On-chip fare & tier discount calculation (Standard 0%, Monthly 20%, VIP 40%)", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                String puk = "77889900";
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        Milestone1AppletTest.packIssue(puk, 0, "KH-01", "User A", "01/01/2000", "111"), 256)), "ISSUE_CARD");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");

                long t0 = 1796200000L;

                // Case 1: Standard (tier 0, 0%), duration = 0s -> min 1 min = 400 VND
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x31, 0, 0, packRent(t0, "EV-HN-001", "BAT-01"))), "rent 1");
                ResponseAPDU r1 = sim.transmitCommand(new CommandAPDU(0x80, 0x33, 0, 0, u32(t0), 256));
                ctx.assertSw(0x9000, r1, "return 1");
                byte[] b1 = r1.getData();
                ctx.assertEquals(22, b1.length, "receipt 22B");
                ctx.assertEquals(0L, readU32(b1, 0), "dur 0s");
                ctx.assertEquals(1L, readU32(b1, 4), "min 1 min");
                ctx.assertEquals(0, b1[9] & 0xFF, "0% discount");
                ctx.assertEquals(400L, readU32(b1, 10), "gross 400");
                ctx.assertEquals(0L, readU32(b1, 14), "disc 0");
                ctx.assertEquals(400L, readU32(b1, 18), "final 400");

                // Case 2: Admin sets Monthly (tier 1, 20%), duration = 61s -> 2 mins = 800 -> 640 VND
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x22, 0, 0, Milestone1AppletTest.packSetTier(1, puk))), "SET_TIER 1");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x31, 0, 0, packRent(t0, "EV-HN-002", "BAT-02"))), "rent 2");
                ResponseAPDU r2 = sim.transmitCommand(new CommandAPDU(0x80, 0x33, 0, 0, u32(t0 + 61L), 256));
                ctx.assertSw(0x9000, r2, "return 2");
                byte[] b2 = r2.getData();
                ctx.assertEquals(61L, readU32(b2, 0), "dur 61s");
                ctx.assertEquals(2L, readU32(b2, 4), "2 mins");
                ctx.assertEquals(20, b2[9] & 0xFF, "20% discount");
                ctx.assertEquals(800L, readU32(b2, 10), "gross 800");
                ctx.assertEquals(160L, readU32(b2, 14), "disc 160");
                ctx.assertEquals(640L, readU32(b2, 18), "final 640");

                // Case 3: Admin sets VIP (tier 2, 40%), duration = 3900s (65m) -> 65 mins = 26,000 -> 15,600 VND
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x22, 0, 0, Milestone1AppletTest.packSetTier(2, puk))), "SET_TIER 2");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x31, 0, 0, packRent(t0, "EV-HN-003", "BAT-03"))), "rent 3");
                ResponseAPDU r3 = sim.transmitCommand(new CommandAPDU(0x80, 0x33, 0, 0, u32(t0 + 3900L), 256));
                ctx.assertSw(0x9000, r3, "return 3");
                byte[] b3 = r3.getData();
                ctx.assertEquals(3900L, readU32(b3, 0), "dur 3900s");
                ctx.assertEquals(65L, readU32(b3, 4), "65 mins");
                ctx.assertEquals(40, b3[9] & 0xFF, "40% discount");
                ctx.assertEquals(26000L, readU32(b3, 10), "gross 26000");
                ctx.assertEquals(10400L, readU32(b3, 14), "disc 10400");
                ctx.assertEquals(15600L, readU32(b3, 18), "final 15600");
            }
        });
    }
}
