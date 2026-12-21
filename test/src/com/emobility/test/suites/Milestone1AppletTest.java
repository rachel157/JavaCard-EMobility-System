package com.emobility.test.suites;

import com.emobility.applet.EMobilityApplet;
import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

public class Milestone1AppletTest {
    public static final String AID_HEX = "454D4F42000101";
    public static final KeyPair ISSUER_KP = generateRsa1024();
    public static final KeyPair WRONG_KP = generateRsa1024();

    private static KeyPair generateRsa1024() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(1024);
            return kpg.generateKeyPair();
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    public static byte[] encodeIssuerPubKey(KeyPair kp) {
        RSAPublicKey pub = (RSAPublicKey) kp.getPublic();
        byte[] mod = stripLeadingZero(pub.getModulus().toByteArray());
        byte[] exp = stripLeadingZero(pub.getPublicExponent().toByteArray());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write((mod.length >> 8) & 0xFF);
        out.write(mod.length & 0xFF);
        out.write(mod, 0, mod.length);
        out.write((exp.length >> 8) & 0xFF);
        out.write(exp.length & 0xFF);
        out.write(exp, 0, exp.length);
        return out.toByteArray();
    }

    private static byte[] stripLeadingZero(byte[] b) {
        if (b.length > 1 && b[0] == 0) {
            return Arrays.copyOfRange(b, 1, b.length);
        }
        return b;
    }

    public static CardSimulator newBlankSimNoKey() {
        CardSimulator sim = new CardSimulator();
        AID aid = AIDUtil.create(AID_HEX);
        sim.installApplet(aid, EMobilityApplet.class);
        sim.selectApplet(aid);
        return sim;
    }

    public static CardSimulator newSim() {
        CardSimulator sim = newBlankSimNoKey();
        ResponseAPDU r = sim.transmitCommand(new CommandAPDU(0x80, 0x07, 0, 0, encodeIssuerPubKey(ISSUER_KP)));
        if (r.getSW() != 0x9000) {
            throw new RuntimeException("INS_SET_ISSUER_KEY failed: " + Integer.toHexString(r.getSW()));
        }
        return sim;
    }

    public static byte[] signAdminCmd(CardSimulator sim, KeyPair kp, byte[] cardUid, byte ins, byte[] cmdData) {
        try {
            ResponseAPDU ch = sim.transmitCommand(new CommandAPDU(0x80, 0x06, 0, 0, 256));
            if (ch.getSW() != 0x9000) {
                throw new RuntimeException("INS_GET_ADMIN_CHALLENGE failed: " + Integer.toHexString(ch.getSW()));
            }
            byte[] cardNonce = ch.getData();
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            payload.write(cardUid, 0, 16);
            payload.write(ins);
            if (cmdData != null && cmdData.length > 0) {
                payload.write(cmdData, 0, cmdData.length);
            }
            payload.write(cardNonce, 0, 16);
            Signature signer = Signature.getInstance("SHA1withRSA");
            signer.initSign(kp.getPrivate());
            signer.update(payload.toByteArray());
            return signer.sign();
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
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

    public static byte[] packIssue(int tier, String id, String name, String dob, String cccd) {
        byte[] info = packInfoFields(id, name, dob, cccd);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tier & 0xFF);
        out.write(info, 0, info.length);
        return out.toByteArray();
    }

    public static byte[] packSetTier(CardSimulator sim, KeyPair kp, byte[] cardUid, int tier) {
        byte[] t = new byte[] { (byte) (tier & 0xFF) };
        byte[] sig = signAdminCmd(sim, kp, cardUid, (byte) 0x22, t);
        byte[] out = new byte[1 + sig.length];
        out[0] = t[0];
        System.arraycopy(sig, 0, out, 1, sig.length);
        return out;
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("Milestone1AppletTest");

        ctx.run("Issuer loads RSA Public Key (no PUK on chip), issues card with unique UID, then customer sets own PIN", new Runnable() {
            @Override
            public void run() {
                // Blank card without Issuer Public Key cannot be issued
                CardSimulator noKeySim = newBlankSimNoKey();
                ctx.assertSw(0x6985, noKeySim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue(1, "KH-0", "No Key", "01/01/2000", "000"), 256)), "ISSUE_CARD without issuer key rejected");

                CardSimulator sim = newSim();
                ResponseAPDU st0 = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256));
                ctx.assertSw(0x9000, st0, "initial status");
                ctx.assertEquals(24, st0.getData().length, "status 24B (8B flags + 16B cardUid)");
                ctx.assertEquals(0, st0.getData()[0] & 0xFF, "isIssued == 0");
                ctx.assertEquals(0, st0.getData()[1] & 0xFF, "hasPin == 0");
                ctx.assertEquals(1, st0.getData()[7] & 0xFF, "hasIssuerKey == 1");

                // Unissued blank card cannot create PIN
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN on unissued rejected");

                ResponseAPDU issueR = sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue(1, "KH-2026-001", "Phạm Viết Hùng", "15/07/2004", "022204001234"),
                        256));
                ctx.assertSw(0x9000, issueR, "ISSUE_CARD");
                ctx.assertEquals(16, issueR.getData().length, "cardUid 16B returned");

                // Duplicate ISSUE_CARD & SET_ISSUER_KEY rejected once issued
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue(0, "KH-2", "Other", "01/01/2000", "999"), 256)), "duplicate ISSUE_CARD rejected");
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x07, 0, 0, encodeIssuerPubKey(WRONG_KP))), "SET_ISSUER_KEY rejected after issue");

                ResponseAPDU st1 = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256));
                ctx.assertSw(0x9000, st1, "post-issue status");
                ctx.assertEquals(1, st1.getData()[0] & 0xFF, "isIssued == 1");
                ctx.assertEquals(0, st1.getData()[1] & 0xFF, "hasPin == 0");
                ctx.assertEquals(1, st1.getData()[5] & 0xFF, "tier == 1");
                ctx.assertArrayEquals(issueR.getData(), Arrays.copyOfRange(st1.getData(), 8, 24), "status cardUid matches");

                ctx.assertSw(0x6A80, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123".getBytes(StandardCharsets.US_ASCII))), "PIN < 4 digits rejected");
                ctx.assertSw(0x6A80, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "12ab56".getBytes(StandardCharsets.US_ASCII))), "non-digit PIN rejected");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "654321".getBytes(StandardCharsets.US_ASCII))), "duplicate CREATE_PIN rejected");
            }
        });

        ctx.run("Verify PIN locks after 3 wrong tries (6983); Issuer RSA signature unblocks (anti-replay) and lets customer set new PIN", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ResponseAPDU ir = sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue(2, "KH-01", "User A", "01/01/2000", "123456"), 256));
                ctx.assertSw(0x9000, ir, "ISSUE_CARD");
                byte[] cardUid = ir.getData();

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

                // Wrong RSA key signature rejected with 6982
                byte[] badSig = signAdminCmd(sim, WRONG_KP, cardUid, (byte) 0x13, null);
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x13, 0, 0, badSig)), "wrong issuer key rejected");

                // Valid Issuer RSA signature unblocks and resets hasPin=false
                byte[] goodSig = signAdminCmd(sim, ISSUER_KP, cardUid, (byte) 0x13, null);
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x13, 0, 0, goodSig)), "UNBLOCK_PIN via Issuer RSA sig");

                ResponseAPDU st = sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256));
                ctx.assertEquals(0, st.getData()[1] & 0xFF, "hasPin reset to 0 after unblock");
                ctx.assertEquals(3, st.getData()[2] & 0xFF, "pinTries restored to 3");
                ctx.assertEquals(2, st.getData()[5] & 0xFF, "tier preserved");

                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "verify before new CREATE_PIN rejected");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "654321".getBytes(StandardCharsets.US_ASCII))), "customer sets new PIN");
                // Replaying old goodSig must fail (cardNonce is single-use)
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x13, 0, 0, goodSig)), "replayed admin sig rejected");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "654321".getBytes(StandardCharsets.US_ASCII))), "login with new PIN");
                ctx.assertSw(0x6A88, sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256)),
                        "old encrypted info wiped on UNBLOCK_PIN");
            }
        });

        ctx.run("Change PIN updates PIN, and old PIN fails", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue(0, "KH-01", "User", "01/01/2000", "111"), 256)), "ISSUE_CARD");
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

        ctx.run("Vietnamese profile persists across replug; customer cannot change tier; Admin SET_TIER works with Issuer RSA sig", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                ResponseAPDU ir = sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        packIssue(1, "KH-2026-001", "Phạm Viết Hùng", "15/07/2004", "022204001234"), 256));
                ctx.assertSw(0x9000, ir, "ISSUE_CARD");
                byte[] cardUid = ir.getData();

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");

                byte[] updatedFields = packInfoFields("KH-2026-001", "Nguyễn Văn An", "15/07/2004", "022204001234");
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x20, 0, 0, updatedFields)), "SET_INFO unauth rejected");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x20, 0, 0, updatedFields)), "SET_INFO");

                sim.reset();
                sim.selectApplet(AIDUtil.create(AID_HEX));
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256)), "GET_INFO requires PIN after replug");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "re-login");
                ResponseAPDU getR = sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256));
                ctx.assertSw(0x9000, getR, "GET_INFO");
                byte[] expectedFull = new byte[1 + updatedFields.length];
                expectedFull[0] = 1;
                System.arraycopy(updatedFields, 0, expectedFull, 1, updatedFields.length);
                ctx.assertArrayEquals(expectedFull, getR.getData(), "EEPROM customer info & tier preserved");

                // Wrong Issuer RSA key fails; valid Issuer RSA signature updates to VIP (2)
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x22, 0, 0, packSetTier(sim, WRONG_KP, cardUid, 2))), "SET_TIER wrong key");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x22, 0, 0, packSetTier(sim, ISSUER_KP, cardUid, 2))), "SET_TIER VIP");
                ResponseAPDU getR2 = sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256));
                ctx.assertEquals(2, getR2.getData()[0] & 0xFF, "tier updated to VIP (2)");

                byte[] bad = packInfoFields("KH-1", "Nguyễn Trần Hoàng Phương Thảo Đặng Thị Minh Ánh Việt Nam", "01/01/2000", "123456789012");
                ctx.assertSw(0x6A84, sim.transmitCommand(new CommandAPDU(0x80, 0x20, 0, 0, bad)), "oversized UTF-8 rejected");
            }
        });
    }
}
