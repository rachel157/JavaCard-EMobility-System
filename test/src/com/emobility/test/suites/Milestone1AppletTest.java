package com.emobility.test.suites;

import com.emobility.applet.EMobilityApplet;
import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

public class Milestone1AppletTest {
    public static final String AID_HEX = "454D4F42000101";

    public static CardSimulator newSim() {
        CardSimulator sim = new CardSimulator();
        AID aid = AIDUtil.create(AID_HEX);
        sim.installApplet(aid, EMobilityApplet.class);
        sim.selectApplet(aid);
        return sim;
    }

    public static byte[] packTwoSecrets(String first, String second) {
        byte[] a = first.getBytes(StandardCharsets.US_ASCII);
        byte[] b = second.getBytes(StandardCharsets.US_ASCII);
        byte[] out = new byte[2 + a.length + b.length];
        out[0] = (byte) a.length;
        System.arraycopy(a, 0, out, 1, a.length);
        out[1 + a.length] = (byte) b.length;
        System.arraycopy(b, 0, out, 2 + a.length, b.length);
        return out;
    }

    public static byte[] packInfo(int tier, String id, String name, String dob, String cccd) {
        byte[] idB = id.getBytes(StandardCharsets.UTF_8);
        byte[] nameB = name.getBytes(StandardCharsets.UTF_8);
        byte[] dobB = dob.getBytes(StandardCharsets.UTF_8);
        byte[] cccdB = cccd.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tier & 0xFF);
        out.write(idB.length);
        out.write(idB, 0, idB.length);
        out.write(nameB.length);
        out.write(nameB, 0, nameB.length);
        out.write(dobB.length);
        out.write(dobB, 0, dobB.length);
        out.write(cccdB.length);
        out.write(cccdB, 0, cccdB.length);
        return out.toByteArray();
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("Milestone1AppletTest");

        ctx.run("Create PIN, reject invalid PIN, and reject duplicate CREATE_PIN", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ResponseAPDU st0 = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256));
                ctx.assertSw(0x9000, st0, "initial status");
                ctx.assertEquals(0, st0.getData()[0] & 0xFF, "hasPin == 0");
                ctx.assertEquals(3, st0.getData()[1] & 0xFF, "pinTries == 3");

                // Invalid PIN (< 4 digits or non-digit)
                ctx.assertSw(0x6A80, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123".getBytes(StandardCharsets.US_ASCII))), "PIN < 4 digits rejected");
                ctx.assertSw(0x6A80, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "12ab56".getBytes(StandardCharsets.US_ASCII))), "non-digit PIN rejected");

                // Valid CREATE_PIN
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                // Duplicate CREATE_PIN rejected
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "654321".getBytes(StandardCharsets.US_ASCII))), "duplicate CREATE_PIN rejected");
            }
        });

        ctx.run("Verify PIN limits wrong tries to 3, locks card (6983), and unblocks with Admin PUK", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");

                ctx.assertSw(0x63C2, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "000000".getBytes(StandardCharsets.US_ASCII))), "wrong 1 -> 2 left");
                ctx.assertSw(0x63C1, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "000000".getBytes(StandardCharsets.US_ASCII))), "wrong 2 -> 1 left");
                ctx.assertSw(0x6983, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "000000".getBytes(StandardCharsets.US_ASCII))), "wrong 3 -> locked");
                ctx.assertSw(0x6983, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "correct PIN still blocked when locked");

                // Unblock via Admin PUK (default "87654321")
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x13, 0, 0, packTwoSecrets("87654321", "654321"))), "UNBLOCK_PIN");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "654321".getBytes(StandardCharsets.US_ASCII))), "new PIN works");
            }
        });

        ctx.run("Change PIN updates PIN, and 3 wrong old PINs lock session", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "login");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x12, 0, 0, packTwoSecrets("123456", "246810"))), "CHANGE_PIN");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x03, 0, 0)), "LOGOUT");
                ctx.assertSw(0x63C2, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "old PIN fails");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "246810".getBytes(StandardCharsets.US_ASCII))), "new PIN succeeds");
            }
        });

        ctx.run("Store and read Vietnamese customer info on EEPROM across card reset/replug", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");

                byte[] info = packInfo(1, "KH-2026-001", "Phạm Viết Hùng", "15/07/2004", "022204001234");
                // Must fail before VERIFY_PIN
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x20, 0, 0, info)), "SET_INFO unauth rejected");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x20, 0, 0, info)), "SET_INFO");

                // Simulate unplug + replug (reset + select) -> EEPROM data MUST persist while session requires PIN again
                sim.reset();
                sim.selectApplet(AIDUtil.create(AID_HEX));
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256)), "GET_INFO requires PIN after replug");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "re-login");
                ResponseAPDU getR = sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256));
                ctx.assertSw(0x9000, getR, "GET_INFO");
                ctx.assertArrayEquals(info, getR.getData(), "EEPROM customer info preserved byte-for-byte");

                // Oversized UTF-8 name (>64B) rejected with 6A84
                byte[] bad = packInfo(0, "KH-1", "Nguyễn Trần Hoàng Phương Thảo Đặng Thị Minh Ánh Việt Nam", "01/01/2000", "123456789012");
                ctx.assertSw(0x6A84, sim.transmitCommand(new CommandAPDU(0x80, 0x20, 0, 0, bad)), "oversized UTF-8 rejected");
            }
        });
    }
}
