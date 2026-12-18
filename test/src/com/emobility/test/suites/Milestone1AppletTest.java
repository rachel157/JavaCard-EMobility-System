package com.emobility.test.suites;

import com.emobility.applet.EMobilityApplet;
import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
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

    public static byte[] packInfoFields(String id, String name, String dob, String cccd) {
        byte[] idB = id.getBytes(StandardCharsets.UTF_8);
        byte[] nameB = name.getBytes(StandardCharsets.UTF_8);
        byte[] dobB = dob.getBytes(StandardCharsets.UTF_8);
        byte[] cccdB = cccd.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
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

    public static byte[] packIssue(String puk, int tier, String id, String name, String dob, String cccd) {
        byte[] pukB = puk.getBytes(StandardCharsets.US_ASCII);
        byte[] info = packInfoFields(id, name, dob, cccd);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(pukB.length);
        out.write(pukB, 0, pukB.length);
        out.write(tier & 0xFF);
        out.write(info, 0, info.length);
        return out.toByteArray();
    }

    public static byte[] packSetTier(int tier, String puk) {
        byte[] pukB = puk.getBytes(StandardCharsets.US_ASCII);
        byte[] out = new byte[1 + pukB.length];
        out[0] = (byte) (tier & 0xFF);
        System.arraycopy(pukB, 0, out, 1, pukB.length);
        return out;
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("Milestone1AppletTest");

        ctx.run("Admin issues blank card with unique UID & per-card PUK, then customer sets own PIN", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ResponseAPDU st0 = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256));
                ctx.assertSw(0x9000, st0, "initial status");
                ctx.assertEquals(24, st0.getData().length, "status 24B (8B flags + 16B cardUid)");
                ctx.assertEquals(0, st0.getData()[0] & 0xFF, "isIssued == 0");
                ctx.assertEquals(0, st0.getData()[1] & 0xFF, "hasPin == 0");

                // Unissued blank card cannot create PIN
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN on unissued rejected");

                // Admin issues card with per-card PUK "39481720" and tier 1 (Monthly)
                ResponseAPDU issueR = sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue("39481720", 1, "KH-2026-001", "Phạm Viết Hùng", "15/07/2004", "022204001234"),
                        256));
                ctx.assertSw(0x9000, issueR, "ISSUE_CARD");
                ctx.assertEquals(16, issueR.getData().length, "cardUid 16B returned");

                // Duplicate ISSUE_CARD rejected
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue("11112222", 0, "KH-2", "Other", "01/01/2000", "999"),
                        256)), "duplicate ISSUE_CARD rejected");

                // Status now shows isIssued=1, hasPin=0, tier=1, cardUid matched
                ResponseAPDU st1 = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256));
                ctx.assertSw(0x9000, st1, "post-issue status");
                ctx.assertEquals(1, st1.getData()[0] & 0xFF, "isIssued == 1");
                ctx.assertEquals(0, st1.getData()[1] & 0xFF, "hasPin == 0");
                ctx.assertEquals(1, st1.getData()[5] & 0xFF, "tier == 1");
                ctx.assertArrayEquals(issueR.getData(), Arrays.copyOfRange(st1.getData(), 8, 24), "status cardUid matches");

                // Invalid PIN (< 4 digits or non-digit) rejected
                ctx.assertSw(0x6A80, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123".getBytes(StandardCharsets.US_ASCII))), "PIN < 4 digits rejected");
                ctx.assertSw(0x6A80, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "12ab56".getBytes(StandardCharsets.US_ASCII))), "non-digit PIN rejected");

                // Customer registers PIN
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                // Duplicate CREATE_PIN rejected
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "654321".getBytes(StandardCharsets.US_ASCII))), "duplicate CREATE_PIN rejected");
            }
        });

        ctx.run("Verify PIN locks after 3 wrong tries (6983); Admin PUK unblocks and lets customer set new PIN", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue("55667788", 2, "KH-01", "User A", "01/01/2000", "123456"), 256)), "ISSUE_CARD");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");

                ctx.assertSw(0x63C2, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "000000".getBytes(StandardCharsets.US_ASCII))), "wrong 1 -> 2 left");
                ctx.assertSw(0x63C1, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "000000".getBytes(StandardCharsets.US_ASCII))), "wrong 2 -> 1 left");
                ctx.assertSw(0x6983, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "000000".getBytes(StandardCharsets.US_ASCII))), "wrong 3 -> locked");
                ctx.assertSw(0x6983, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "correct PIN blocked when locked");

                // Wrong hardcoded PUK "87654321" rejected (4 tries left for PUK)
                ctx.assertSw(0x63C4, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x13, 0, 0, "87654321".getBytes(StandardCharsets.US_ASCII))), "wrong PUK rejected");

                // Correct per-card PUK "55667788" unblocks and resets hasPin=false
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x13, 0, 0, "55667788".getBytes(StandardCharsets.US_ASCII))), "UNBLOCK_PIN");

                ResponseAPDU st = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256));
                ctx.assertEquals(0, st.getData()[1] & 0xFF, "hasPin reset to 0 after unblock");
                ctx.assertEquals(3, st.getData()[2] & 0xFF, "pinTries restored to 3");
                ctx.assertEquals(2, st.getData()[5] & 0xFF, "tier preserved");

                // Cannot verify before customer sets new PIN
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "verify before new CREATE_PIN rejected");

                // Customer sets their own new PIN and logs in; old PIN-encrypted info was wiped on UNBLOCK_PIN (Phương án 1)
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "654321".getBytes(StandardCharsets.US_ASCII))), "customer sets new PIN");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "654321".getBytes(StandardCharsets.US_ASCII))), "login with new PIN");
                ResponseAPDU infoR = sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256));
                ctx.assertSw(0x6A88, infoR, "old encrypted info wiped on UNBLOCK_PIN (PUK cannot decrypt)");
            }
        });

        ctx.run("Change PIN updates PIN, and old PIN fails", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue("12121212", 0, "KH-01", "User", "01/01/2000", "111"), 256)), "ISSUE_CARD");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "login");

                ctx.assertSw(0x6A80, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x12, 0, 0, packTwoSecrets("123456", "123456"))), "new PIN same as old PIN rejected");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x12, 0, 0, packTwoSecrets("123456", "246810"))), "CHANGE_PIN");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x03, 0, 0)), "LOGOUT");
                ctx.assertSw(0x63C2, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "old PIN fails");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "246810".getBytes(StandardCharsets.US_ASCII))), "new PIN succeeds");

                // 3 consecutive wrong old PIN attempts during CHANGE_PIN stay authenticated for tries 1 & 2, then lock on try 3
                ctx.assertSw(0x63C2, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x12, 0, 0, packTwoSecrets("999999", "111111"))), "wrong old PIN #1 -> 2 left");
                ResponseAPDU stAfter1 = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256));
                ctx.assertEquals(1, stAfter1.getData()[3] & 0xFF, "still authenticated after wrong old PIN #1");
                ctx.assertEquals(2, stAfter1.getData()[2] & 0xFF, "pinTries == 2");

                ctx.assertSw(0x63C1, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x12, 0, 0, packTwoSecrets("999999", "111111"))), "wrong old PIN #2 -> 1 left");
                ResponseAPDU stAfter2 = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256));
                ctx.assertEquals(1, stAfter2.getData()[3] & 0xFF, "still authenticated after wrong old PIN #2");
                ctx.assertEquals(1, stAfter2.getData()[2] & 0xFF, "pinTries == 1");

                ctx.assertSw(0x6983, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x12, 0, 0, packTwoSecrets("999999", "111111"))), "wrong old PIN #3 -> locked (6983)");
                ResponseAPDU stAfter3 = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256));
                ctx.assertEquals(0, stAfter3.getData()[3] & 0xFF, "logged out after lock");
                ctx.assertEquals(0, stAfter3.getData()[2] & 0xFF, "pinTries == 0");
                ctx.assertSw(0x6983, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x12, 0, 0, packTwoSecrets("246810", "111111"))), "cannot change PIN once locked");
            }
        });

        ctx.run("Vietnamese profile persists across replug; customer cannot change tier; Admin SET_TIER works with PUK", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue("90909090", 1, "KH-2026-001", "Phạm Viết Hùng", "15/07/2004", "022204001234"), 256)), "ISSUE_CARD");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");

                byte[] updatedFields = packInfoFields("KH-2026-001", "Nguyễn Văn An", "15/07/2004", "022204001234");
                // Must fail before VERIFY_PIN
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x20, 0, 0, updatedFields)), "SET_INFO unauth rejected");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x20, 0, 0, updatedFields)), "SET_INFO");

                // Simulate unplug + replug
                sim.reset();
                sim.selectApplet(AIDUtil.create(AID_HEX));
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256)), "GET_INFO requires PIN after replug");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "re-login");
                ResponseAPDU getR = sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256));
                ctx.assertSw(0x9000, getR, "GET_INFO");
                byte[] expectedFull = new byte[1 + updatedFields.length];
                expectedFull[0] = 1; // tier preserved as 1
                System.arraycopy(updatedFields, 0, expectedFull, 1, updatedFields.length);
                ctx.assertArrayEquals(expectedFull, getR.getData(), "EEPROM customer info & tier preserved");

                // Admin SET_TIER with wrong PUK fails; with correct PUK updates to VIP (2)
                ctx.assertSw(0x63C4, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x22, 0, 0, packSetTier(2, "00000000"))), "SET_TIER wrong PUK");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x22, 0, 0, packSetTier(2, "90909090"))), "SET_TIER VIP");
                ResponseAPDU getR2 = sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256));
                ctx.assertEquals(2, getR2.getData()[0] & 0xFF, "tier updated to VIP (2)");

                // Oversized UTF-8 name (>64B) rejected with 6A84
                byte[] bad = packInfoFields("KH-1", "Nguyễn Trần Hoàng Phương Thảo Đặng Thị Minh Ánh Việt Nam", "01/01/2000", "123456789012");
                ctx.assertSw(0x6A84, sim.transmitCommand(new CommandAPDU(0x80, 0x20, 0, 0, bad)), "oversized UTF-8 rejected");
            }
        });
    }
}
