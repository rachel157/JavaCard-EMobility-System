package com.emobility.test.suites;

import com.emobility.applet.ApduConstants;
import com.emobility.applet.EMobilityApplet;
import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

public class AuthKeyWrapTest {
    public static final String APPLET_AID_HEX = "454D4F42000101";

    public static CardSimulator createSimulator() {
        CardSimulator sim = new CardSimulator();
        AID aid = AIDUtil.create(APPLET_AID_HEX);
        sim.installApplet(aid, EMobilityApplet.class);
        sim.selectApplet(aid);
        return sim;
    }

    public static byte[] buildIssueData(String pin, String puk) {
        byte[] pinB = pin.getBytes(StandardCharsets.US_ASCII);
        byte[] pukB = puk.getBytes(StandardCharsets.US_ASCII);
        byte[] out = new byte[2 + pinB.length + pukB.length];
        out[0] = (byte) pinB.length;
        System.arraycopy(pinB, 0, out, 1, pinB.length);
        out[1 + pinB.length] = (byte) pukB.length;
        System.arraycopy(pukB, 0, out, 2 + pinB.length, pukB.length);
        return out;
    }

    public static byte[] buildTwoSecretData(String first, String second) {
        return buildIssueData(first, second);
    }

    public static ResponseAPDU issueDefaultCard(CardSimulator sim, byte tier, String pin, String puk) {
        return sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF,
                ApduConstants.INS_ISSUE_CARD & 0xFF,
                tier & 0xFF,
                0x00,
                buildIssueData(pin, puk)));
    }

    public static ResponseAPDU verifyPin(CardSimulator sim, String pin) {
        return sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF,
                ApduConstants.INS_VERIFY_PIN & 0xFF,
                0x00,
                0x00,
                pin.getBytes(StandardCharsets.US_ASCII)));
    }

    public static ResponseAPDU verifyPuk(CardSimulator sim, String puk) {
        return sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF,
                ApduConstants.INS_VERIFY_PUK & 0xFF,
                0x00,
                0x00,
                puk.getBytes(StandardCharsets.US_ASCII)));
    }

    public static RSAPublicKey fetchRsaPublicKey(CardSimulator sim, TestContext ctx) throws Exception {
        ResponseAPDU modResp = sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_PUBLIC_KEY & 0xFF, 0x00, 0x00, 256));
        ctx.assertSw(0x9000, modResp, "GET_PUBLIC_KEY modulus");
        ResponseAPDU expResp = sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_PUBLIC_KEY & 0xFF, 0x01, 0x00, 256));
        ctx.assertSw(0x9000, expResp, "GET_PUBLIC_KEY exponent");

        BigInteger mod = new BigInteger(1, modResp.getData());
        BigInteger exp = new BigInteger(1, expResp.getData());
        return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(mod, exp));
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("AuthKeyWrapTest");

        ctx.run("Fresh card status and one-time issuance with RSA-1024 keypair", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = createSimulator();
                    ResponseAPDU st0 = sim.transmitCommand(new CommandAPDU(
                            ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CARD_STATUS & 0xFF, 0, 0, 256));
                    ctx.assertSw(0x9000, st0, "initial status");
                    byte[] d0 = st0.getData();
                    ctx.assertEquals(29, d0.length, "status length is 29B");
                    ctx.assertEquals(0, d0[0], "isIssued == 0");
                    ctx.assertEquals(3, d0[9], "pinTries == 3");
                    ctx.assertEquals(5, d0[10], "pukTries == 5");

                    ResponseAPDU iss = issueDefaultCard(sim, ApduConstants.TIER_STANDARD, "123456", "87654321");
                    ctx.assertSw(0x9000, iss, "ISSUE_CARD");
                    ctx.assertEquals(8, iss.getData().length, "cardUid is 8 bytes");

                    // Second issuance must fail
                    ResponseAPDU iss2 = issueDefaultCard(sim, ApduConstants.TIER_VIP, "123456", "87654321");
                    ctx.assertSw(0x6985, iss2, "re-issuance rejected");

                    RSAPublicKey pub = fetchRsaPublicKey(sim, ctx);
                    ctx.assertEquals(1024, pub.getModulus().bitLength(), "RSA modulus is 1024-bit");
                    ctx.assertEquals(65537L, pub.getPublicExponent().longValue(), "RSA exponent is 65537");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
        });

        ctx.run("PIN locks after 3 wrong tries and Admin PUK restores access", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = createSimulator();
                ctx.assertSw(0x9000, issueDefaultCard(sim, ApduConstants.TIER_STANDARD, "123456", "87654321"), "issue");

                ctx.assertSw(0x63C2, verifyPin(sim, "000000"), "1st wrong PIN -> 2 tries left");
                ctx.assertSw(0x63C1, verifyPin(sim, "000000"), "2nd wrong PIN -> 1 try left");
                ctx.assertSw(0x6983, verifyPin(sim, "000000"), "3rd wrong PIN -> locked");
                ctx.assertSw(0x6983, verifyPin(sim, "123456"), "correct PIN still blocked when locked");

                // Wrong PUK
                ResponseAPDU badPuk = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_UNBLOCK_PUK & 0xFF, 0, 0,
                        buildTwoSecretData("11111111", "654321")));
                ctx.assertSw(0x63C4, badPuk, "wrong PUK decrements tries");

                // Valid PUK unblock
                ResponseAPDU okPuk = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_UNBLOCK_PUK & 0xFF, 0, 0,
                        buildTwoSecretData("87654321", "654321")));
                ctx.assertSw(0x9000, okPuk, "valid PUK unblock");

                // Old PIN fails, new PIN works
                ctx.assertSw(0x63C2, verifyPin(sim, "123456"), "old PIN fails after unblock");
                ctx.assertSw(0x9000, verifyPin(sim, "654321"), "new PIN succeeds after unblock");

                ResponseAPDU st = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CARD_STATUS & 0xFF, 0, 0, 256));
                ctx.assertSw(0x9000, st, "status after login");
                ctx.assertEquals(0x05, st.getData()[11] & 0xFF, "authFlags == USER_PIN | MK_UNLOCKED");
                ctx.assertEquals(3, st.getData()[9] & 0xFF, "pinTries reset to 3");
            }
        });

        ctx.run("CHANGE_PIN re-wraps MK, rejects wrong old PIN, and LOGOUT wipes transient MK", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = createSimulator();
                ctx.assertSw(0x9000, issueDefaultCard(sim, ApduConstants.TIER_STANDARD, "123456", "87654321"), "issue");
                ctx.assertSw(0x9000, verifyPin(sim, "123456"), "login");

                ResponseAPDU proofBefore = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CRYPTO_PROOF & 0xFF, 0, 0, 256));
                ctx.assertSw(0x9000, proofBefore, "proof before");
                byte[] wrappedBefore = Arrays.copyOfRange(proofBefore.getData(), 0, 16);

                // Wrong old PIN in CHANGE_PIN must NOT mutate wrappedMkByPin and must decrement tries
                ResponseAPDU badChange = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_CHANGE_PIN & 0xFF, 0, 0,
                        buildTwoSecretData("999999", "112233")));
                ctx.assertSw(0x63C2, badChange, "wrong old PIN in CHANGE_PIN");

                ResponseAPDU proofStillSame = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CRYPTO_PROOF & 0xFF, 0, 0, 256));
                ctx.assertArrayEquals(wrappedBefore, Arrays.copyOfRange(proofStillSame.getData(), 0, 16),
                        "wrappedMkByPin unchanged after failed CHANGE_PIN");

                // Valid CHANGE_PIN
                ResponseAPDU okChange = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_CHANGE_PIN & 0xFF, 0, 0,
                        buildTwoSecretData("123456", "112233")));
                ctx.assertSw(0x9000, okChange, "valid CHANGE_PIN");

                ResponseAPDU proofAfter = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CRYPTO_PROOF & 0xFF, 0, 0, 256));
                ctx.assertSw(0x9000, proofAfter, "proof after");
                byte[] wrappedAfter = Arrays.copyOfRange(proofAfter.getData(), 0, 16);
                ctx.assertFalse(Arrays.equals(wrappedBefore, wrappedAfter), "wrappedMkByPin MUST change on CHANGE_PIN");

                // LOGOUT clears session & MK
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_LOGOUT & 0xFF, 0, 0)), "LOGOUT");
                ResponseAPDU st = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CARD_STATUS & 0xFF, 0, 0, 256));
                ctx.assertEquals(0x00, st.getData()[11] & 0xFF, "authFlags cleared on LOGOUT");

                // Old PIN fails, new PIN succeeds
                ctx.assertSw(0x63C2, verifyPin(sim, "123456"), "old PIN fails");
                ctx.assertSw(0x9000, verifyPin(sim, "112233"), "new PIN succeeds");
            }
        });

        ctx.run("SET_TIER requires Admin PUK and rejects regular User PIN", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = createSimulator();
                ctx.assertSw(0x9000, issueDefaultCard(sim, ApduConstants.TIER_STANDARD, "123456", "87654321"), "issue");
                ctx.assertSw(0x9000, verifyPin(sim, "123456"), "user login");

                ResponseAPDU userTier = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_TIER & 0xFF,
                        ApduConstants.TIER_VIP & 0xFF, 0));
                ctx.assertSw(0x6982, userTier, "user cannot self-upgrade tier");

                ctx.assertSw(0x9000, verifyPuk(sim, "87654321"), "admin PUK login");
                ResponseAPDU adminTier = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_TIER & 0xFF,
                        ApduConstants.TIER_VIP & 0xFF, 0));
                ctx.assertSw(0x9000, adminTier, "admin sets tier to VIP");

                ResponseAPDU st = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CARD_STATUS & 0xFF, 0, 0, 256));
                ctx.assertEquals(ApduConstants.TIER_VIP, st.getData()[12], "tier persisted as VIP");
            }
        });

        ctx.run("Regression #1: failed CHANGE_PIN lockout while authenticated wipes transient MK and blocks profile/avatar", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = createSimulator();
                ctx.assertSw(0x9000, issueDefaultCard(sim, ApduConstants.TIER_STANDARD, "123456", "87654321"), "issue");
                ctx.assertSw(0x9000, verifyPin(sim, "123456"), "login");

                byte[] profile = ProfileAvatarTest.packProfile("KH-LOCK", "Test User", "01/01/2000", "012345678901");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_PROFILE & 0xFF, 0, 0, profile)), "set profile");

                // 3 failed CHANGE_PIN attempts while logged in must lock card AND wipe transient MK
                ctx.assertSw(0x63C2, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_CHANGE_PIN & 0xFF, 0, 0,
                        buildTwoSecretData("000000", "112233"))), "bad change 1");
                ctx.assertSw(0x63C1, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_CHANGE_PIN & 0xFF, 0, 0,
                        buildTwoSecretData("000000", "112233"))), "bad change 2");
                ctx.assertSw(0x6983, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_CHANGE_PIN & 0xFF, 0, 0,
                        buildTwoSecretData("000000", "112233"))), "bad change 3 -> locked");

                ResponseAPDU st = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CARD_STATUS & 0xFF, 0, 0, 256));
                ctx.assertEquals(0x00, st.getData()[11] & 0xFF, "authFlags must be 0x00 (MK wiped)");
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_PROFILE & 0xFF, 0, 0, 256)),
                        "GET_PROFILE rejected on locked card");
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_AVATAR_INFO & 0xFF, 0, 0, 256)),
                        "AVATAR_INFO rejected on locked card");
            }
        });
    }
}
