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
    public static final byte[] ZERO_UID = new byte[16];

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

    public static void reconnect(CardSimulator sim) {
        sim.reset();
        sim.selectApplet(AIDUtil.create(AID_HEX));
    }

    /** issuer-sig = SHA1withRSA(cardUid(16) | ins | p1 | cmdData | nonce(16)), nonce lấy từ INS 0x06. */
    public static byte[] signAdminCmd(CardSimulator sim, KeyPair kp, byte[] cardUid, byte ins, byte[] cmdData) {
        return signAdminCmd(sim, kp, cardUid, ins, (byte) 0, cmdData);
    }

    /** issuer-sig = SHA1withRSA(cardUid(16) | ins | p1 | cmdData | nonce(16)), nonce lấy từ INS 0x06. */
    public static byte[] signAdminCmd(CardSimulator sim, KeyPair kp, byte[] cardUid, byte ins, byte p1, byte[] cmdData) {
        try {
            ResponseAPDU ch = sim.transmitCommand(new CommandAPDU(0x80, 0x06, 0, 0, 256));
            if (ch.getSW() != 0x9000) {
                throw new RuntimeException("INS_GET_ADMIN_CHALLENGE failed: " + Integer.toHexString(ch.getSW()));
            }
            byte[] cardNonce = ch.getData();
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            payload.write(cardUid, 0, 16);
            payload.write(ins);
            payload.write(p1);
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

    /** cmdData || issuer-sig (p1 = 0). */
    public static byte[] signed(CardSimulator sim, KeyPair kp, byte[] cardUid, byte ins, byte[] cmdData) {
        return signed(sim, kp, cardUid, ins, (byte) 0, cmdData);
    }

    /** cmdData || issuer-sig với p1 tường minh. */
    public static byte[] signed(CardSimulator sim, KeyPair kp, byte[] cardUid, byte ins, byte p1, byte[] cmdData) {
        byte[] sig = signAdminCmd(sim, kp, cardUid, ins, p1, cmdData);
        byte[] out = new byte[cmdData.length + sig.length];
        System.arraycopy(cmdData, 0, out, 0, cmdData.length);
        System.arraycopy(sig, 0, out, cmdData.length, sig.length);
        return out;
    }

    /** ISSUE_CARD payload: [tier]([uid16]) + issuer-sig tính với cardUid = 16 byte 0x00 và P1 = 0/1. */
    public static byte[] packIssue(CardSimulator sim, KeyPair kp, int tier, byte[] explicitUid) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tier & 0xFF);
        if (explicitUid != null) out.write(explicitUid, 0, explicitUid.length);
        byte p1 = (byte) (explicitUid != null ? 0x01 : 0x00);
        return signed(sim, kp, ZERO_UID, (byte) 0x02, p1, out.toByteArray());
    }

    public static byte[] issueCard(CardSimulator sim, int tier) {
        ResponseAPDU r = sim.transmitCommand(new CommandAPDU(0x80, 0x02, 0, 0, packIssue(sim, ISSUER_KP, tier, null), 256));
        if (r.getSW() != 0x9000) throw new RuntimeException("ISSUE_CARD failed: " + Integer.toHexString(r.getSW()));
        return r.getData();
    }

    public static byte[] issueCardExplicit(CardSimulator sim, int tier, String uid16) {
        byte[] uid = uid16.getBytes(StandardCharsets.US_ASCII);
        ResponseAPDU r = sim.transmitCommand(new CommandAPDU(0x80, 0x02, 0x01, 0, packIssue(sim, ISSUER_KP, tier, uid), 256));
        if (r.getSW() != 0x9000) throw new RuntimeException("ISSUE_CARD(P1=1) failed: " + Integer.toHexString(r.getSW()));
        return r.getData();
    }

    public static ResponseAPDU cmd(CardSimulator sim, int ins, int p1, int p2, byte[] data) {
        return data == null
                ? sim.transmitCommand(new CommandAPDU(0x80, ins, p1, p2, 256))
                : sim.transmitCommand(new CommandAPDU(0x80, ins, p1, p2, data, 256));
    }

    public static ResponseAPDU pin(CardSimulator sim, int ins, String pinCode) {
        return sim.transmitCommand(new CommandAPDU(0x80, ins, 0, 0, pinCode.getBytes(StandardCharsets.US_ASCII)));
    }

    /** ISSUE -> CREATE_PIN -> VERIFY_PIN. Trả về cardUid. */
    public static byte[] issueAndLogin(CardSimulator sim, int tier, String pinCode) {
        byte[] uid = issueCard(sim, tier);
        if (pin(sim, 0x10, pinCode).getSW() != 0x9000) throw new RuntimeException("CREATE_PIN failed");
        if (pin(sim, 0x11, pinCode).getSW() != 0x9000) throw new RuntimeException("VERIFY_PIN failed");
        return uid;
    }

    public static byte[] status(CardSimulator sim) {
        return sim.transmitCommand(new CommandAPDU(0x80, 0x01, 0, 0, 256)).getData();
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

    public static byte[] packSetTier(CardSimulator sim, KeyPair kp, byte[] cardUid, int tier) {
        return signed(sim, kp, cardUid, (byte) 0x22, new byte[] { (byte) (tier & 0xFF) });
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("Milestone1AppletTest");

        ctx.run("Issuer loads RSA Public Key once, issues card via issuer-sig (zero-UID rule), then customer sets own PIN", new Runnable() {
            @Override
            public void run() {
                // Blank card without Issuer Public Key cannot be issued (and has no admin challenge)
                CardSimulator noKeySim = newBlankSimNoKey();
                ctx.assertSw(0x6985, cmd(noKeySim, 0x06, 0, 0, null), "GET_ADMIN_CHALLENGE without issuer key rejected");
                ctx.assertSw(0x6985, cmd(noKeySim, 0x02, 0, 0, new byte[129]), "ISSUE_CARD without issuer key rejected");

                CardSimulator sim = newSim();
                byte[] st0 = status(sim);
                ctx.assertEquals(24, st0.length, "status 24B (8B flags + 16B cardUid)");
                ctx.assertEquals(0, st0[0] & 0xFF, "isIssued == 0");
                ctx.assertEquals(0, st0[1] & 0xFF, "hasPin == 0");
                ctx.assertEquals(1, st0[7] & 0xFF, "hasIssuerKey == 1");

                // SET_ISSUER_KEY is one-shot: second attempt (even before issue) rejected
                ctx.assertSw(0x6985, cmd(sim, 0x07, 0, 0, encodeIssuerPubKey(WRONG_KP)), "second SET_ISSUER_KEY rejected");

                ctx.assertSw(0x6985, pin(sim, 0x10, "123456"), "CREATE_PIN on unissued rejected");

                // ISSUE without signature / wrong key / trailing bytes rejected, card stays blank
                ctx.assertSw(0x6982, cmd(sim, 0x02, 0, 0, new byte[] { 1 }), "ISSUE without sig -> 6982");
                ctx.assertSw(0x6982, cmd(sim, 0x02, 0, 0, packIssue(sim, WRONG_KP, 1, null)), "ISSUE wrong issuer key -> 6982");
                ctx.assertSw(0x6700, cmd(sim, 0x02, 0, 0, signed(sim, ISSUER_KP, ZERO_UID, (byte) 0x02, new byte[] { 1, 0x55 })),
                        "ISSUE P1=0 with trailing byte -> 6700");
                ctx.assertSw(0x6A80, cmd(sim, 0x02, 0, 0, packIssue(sim, ISSUER_KP, 3, null)), "ISSUE invalid tier -> 6A80");
                ctx.assertEquals(0, status(sim)[0] & 0xFF, "still not issued after rejected ISSUE attempts");

                ResponseAPDU issueR = cmd(sim, 0x02, 0, 0, packIssue(sim, ISSUER_KP, 1, null));
                ctx.assertSw(0x9000, issueR, "ISSUE_CARD");
                ctx.assertEquals(16, issueR.getData().length, "cardUid 16B returned");

                ctx.assertSw(0x6985, cmd(sim, 0x02, 0, 0, packIssue(sim, ISSUER_KP, 0, null)), "duplicate ISSUE_CARD rejected");
                ctx.assertSw(0x6985, cmd(sim, 0x07, 0, 0, encodeIssuerPubKey(WRONG_KP)), "SET_ISSUER_KEY rejected after issue");

                byte[] st1 = status(sim);
                ctx.assertEquals(1, st1[0] & 0xFF, "isIssued == 1");
                ctx.assertEquals(0, st1[1] & 0xFF, "hasPin == 0");
                ctx.assertEquals(0, st1[4] & 0xFF, "hasInfo == 0 (no profile carried by ISSUE)");
                ctx.assertEquals(1, st1[5] & 0xFF, "tier == 1");
                ctx.assertArrayEquals(issueR.getData(), Arrays.copyOfRange(st1, 8, 24), "status cardUid matches");

                ctx.assertSw(0x6A80, pin(sim, 0x10, "123"), "PIN < 4 digits rejected");
                ctx.assertSw(0x6A80, pin(sim, 0x10, "12ab56"), "non-digit PIN rejected");
                ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN");
                ctx.assertSw(0x6985, pin(sim, 0x10, "654321"), "duplicate CREATE_PIN rejected");
            }
        });

        ctx.run("Verify PIN locks after 3 wrong tries (6983); Issuer RSA signature unblocks (anti-replay) and lets customer set new PIN", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                byte[] cardUid = issueAndLogin(sim, 2, "123456");
                ctx.assertSw(0x9000, cmd(sim, 0x20, 0, 0, packInfoFields("KH-01", "User A", "01/01/2000", "123456")), "SET_INFO");
                ctx.assertSw(0x9000, cmd(sim, 0x03, 0, 0, null), "LOGOUT");

                ctx.assertSw(0x63C2, pin(sim, 0x11, "000000"), "wrong 1 -> 2 left");
                ctx.assertSw(0x63C1, pin(sim, 0x11, "000000"), "wrong 2 -> 1 left");
                ctx.assertSw(0x6983, pin(sim, 0x11, "000000"), "wrong 3 -> locked");
                ctx.assertSw(0x6983, pin(sim, 0x11, "123456"), "correct PIN blocked when locked");

                byte[] badSig = signAdminCmd(sim, WRONG_KP, cardUid, (byte) 0x13, null);
                ctx.assertSw(0x6982, cmd(sim, 0x13, 0, 0, badSig), "wrong issuer key rejected");
                ctx.assertEquals(0, status(sim)[2] & 0xFF, "still locked after wrong-key unblock");

                byte[] goodSig = signAdminCmd(sim, ISSUER_KP, cardUid, (byte) 0x13, null);
                ctx.assertSw(0x9000, cmd(sim, 0x13, 0, 0, goodSig), "UNBLOCK_PIN via Issuer RSA sig");

                byte[] st = status(sim);
                ctx.assertEquals(0, st[1] & 0xFF, "hasPin reset to 0 after unblock");
                ctx.assertEquals(3, st[2] & 0xFF, "pinTries restored to 3");
                ctx.assertEquals(0, st[4] & 0xFF, "hasInfo reset after unblock");
                ctx.assertEquals(2, st[5] & 0xFF, "tier preserved");

                ctx.assertSw(0x6985, pin(sim, 0x11, "123456"), "verify before new CREATE_PIN rejected");
                ctx.assertSw(0x9000, pin(sim, 0x10, "654321"), "customer sets new PIN");
                ctx.assertSw(0x6982, cmd(sim, 0x13, 0, 0, goodSig), "replayed admin sig rejected");

                ctx.assertSw(0x9000, pin(sim, 0x11, "654321"), "login with new PIN");
                ctx.assertSw(0x6A88, cmd(sim, 0x21, 0, 0, null), "old encrypted info wiped on UNBLOCK_PIN");
            }
        });

        ctx.run("Change PIN updates PIN, and old PIN fails", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                issueAndLogin(sim, 0, "123456");

                ctx.assertSw(0x6A80, cmd(sim, 0x12, 0, 0, packTwoSecrets("123456", "123456")), "new PIN same as old PIN rejected");
                ctx.assertSw(0x9000, cmd(sim, 0x12, 0, 0, packTwoSecrets("123456", "246810")), "CHANGE_PIN");

                ctx.assertSw(0x9000, cmd(sim, 0x03, 0, 0, null), "LOGOUT");
                ctx.assertSw(0x63C2, pin(sim, 0x11, "123456"), "old PIN fails");
                ctx.assertSw(0x9000, pin(sim, 0x11, "246810"), "new PIN succeeds");

                ctx.assertSw(0x63C2, cmd(sim, 0x12, 0, 0, packTwoSecrets("999999", "111111")), "wrong old PIN #1 -> 2 left");
                byte[] stAfter1 = status(sim);
                ctx.assertEquals(1, stAfter1[3] & 0xFF, "still authenticated after wrong old PIN #1");
                ctx.assertEquals(2, stAfter1[2] & 0xFF, "pinTries == 2");

                ctx.assertSw(0x63C1, cmd(sim, 0x12, 0, 0, packTwoSecrets("999999", "111111")), "wrong old PIN #2 -> 1 left");
                byte[] stAfter2 = status(sim);
                ctx.assertEquals(1, stAfter2[3] & 0xFF, "still authenticated after wrong old PIN #2");
                ctx.assertEquals(1, stAfter2[2] & 0xFF, "pinTries == 1");

                ctx.assertSw(0x6983, cmd(sim, 0x12, 0, 0, packTwoSecrets("999999", "111111")), "wrong old PIN #3 -> locked (6983)");
                byte[] stAfter3 = status(sim);
                ctx.assertEquals(0, stAfter3[3] & 0xFF, "logged out after lock");
                ctx.assertEquals(0, stAfter3[2] & 0xFF, "pinTries == 0");
                ctx.assertSw(0x6983, cmd(sim, 0x12, 0, 0, packTwoSecrets("246810", "111111")), "cannot change PIN once locked");
            }
        });

        ctx.run("Profile only after PIN (6985/6982), encrypted & persists across replug; Admin SET_TIER needs Issuer RSA sig", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = newSim();
                byte[] cardUid = issueCard(sim, 1);
                byte[] fields = packInfoFields("KH-2026-001", "Nguyễn Văn An", "15/07/2004", "022204001234");

                // A4: no personal data before PIN exists
                ctx.assertSw(0x6985, cmd(sim, 0x20, 0, 0, fields), "SET_INFO before CREATE_PIN -> 6985");
                ctx.assertSw(0x6985, cmd(sim, 0x21, 0, 0, null), "GET_INFO before CREATE_PIN -> 6985");
                ctx.assertEquals(0, status(sim)[4] & 0xFF, "hasInfo still 0");

                ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN");
                ctx.assertSw(0x6982, cmd(sim, 0x20, 0, 0, fields), "SET_INFO before VERIFY_PIN -> 6982");
                ctx.assertEquals(0, status(sim)[4] & 0xFF, "hasInfo still 0 after rejected SET_INFO");

                ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN");
                ctx.assertSw(0x9000, cmd(sim, 0x20, 0, 0, fields), "SET_INFO");

                reconnect(sim);
                ctx.assertSw(0x6982, cmd(sim, 0x21, 0, 0, null), "GET_INFO requires PIN after replug");

                ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "re-login");
                ResponseAPDU getR = cmd(sim, 0x21, 0, 0, null);
                ctx.assertSw(0x9000, getR, "GET_INFO");
                byte[] expectedFull = new byte[1 + fields.length];
                expectedFull[0] = 1;
                System.arraycopy(fields, 0, expectedFull, 1, fields.length);
                ctx.assertArrayEquals(expectedFull, getR.getData(), "EEPROM customer info & tier preserved");

                ctx.assertSw(0x6982, cmd(sim, 0x22, 0, 0, new byte[] { 2 }), "SET_TIER without sig");
                ctx.assertSw(0x6982, cmd(sim, 0x22, 0, 0, packSetTier(sim, WRONG_KP, cardUid, 2)), "SET_TIER wrong key");
                ctx.assertEquals(1, status(sim)[5] & 0xFF, "tier unchanged after rejected SET_TIER");
                ctx.assertSw(0x9000, cmd(sim, 0x22, 0, 0, packSetTier(sim, ISSUER_KP, cardUid, 2)), "SET_TIER VIP");
                ctx.assertEquals(2, cmd(sim, 0x21, 0, 0, null).getData()[0] & 0xFF, "tier updated to VIP (2)");

                byte[] bad = packInfoFields("KH-1", "Nguyễn Trần Hoàng Phương Thảo Đặng Thị Minh Ánh Việt Nam", "01/01/2000", "123456789012");
                ctx.assertSw(0x6A84, cmd(sim, 0x20, 0, 0, bad), "oversized UTF-8 rejected");
                ctx.assertArrayEquals(fields, Arrays.copyOfRange(cmd(sim, 0x21, 0, 0, null).getData(), 1, 1 + fields.length),
                        "profile unchanged after rejected SET_INFO");
            }
        });
    }
}
