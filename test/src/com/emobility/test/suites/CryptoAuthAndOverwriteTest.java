package com.emobility.test.suites;

import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.smartcardio.ResponseAPDU;

import static com.emobility.test.suites.Milestone1AppletTest.ISSUER_KP;
import static com.emobility.test.suites.Milestone1AppletTest.WRONG_KP;
import static com.emobility.test.suites.Milestone1AppletTest.cmd;
import static com.emobility.test.suites.Milestone1AppletTest.pin;
import static com.emobility.test.suites.Milestone1AppletTest.status;

public class CryptoAuthAndOverwriteTest {
    public static final byte DOMAIN_AUTH = 0x41;

    /** Host verifier cho INS 0x05: SHA1withRSA( 0x41 | cardUid | challenge ). */
    public static boolean verifyAuth(PublicKey pub, byte[] cardUid, byte[] challenge, byte[] sig) throws Exception {
        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        msg.write(DOMAIN_AUTH);
        msg.write(cardUid, 0, 16);
        msg.write(challenge, 0, challenge.length);
        return RentalTest.verifyRaw(pub, msg.toByteArray(), sig);
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("CryptoAuthAndOverwriteTest");

        ctx.run("RSA-1024 keypair on chip; SIGN_CHALLENGE (16..32B) signs DOMAIN_AUTH|UID|challenge", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    String uid16 = "ST01-261218-0001";
                    byte[] uid = Milestone1AppletTest.issueCardExplicit(sim, 2, uid16);
                    ctx.assertEquals(uid16, new String(uid, StandardCharsets.US_ASCII), "structured UID stored on chip");
                    PublicKey pubKey = RentalTest.readPublicKey(sim, ctx);

                    for (int len : new int[] { 16, 32 }) {
                        byte[] challenge = new byte[len];
                        new SecureRandom().nextBytes(challenge);
                        ResponseAPDU sigR = cmd(sim, 0x05, 0, 0, challenge);
                        ctx.assertSw(0x9000, sigR, "INS_SIGN_CHALLENGE " + len + "B");
                        ctx.assertEquals(128, sigR.getData().length, "RSA-1024 signature is 128B");
                        ctx.assertTrue(verifyAuth(pubKey, uid, challenge, sigR.getData()), "auth sig valid over 0x41|uid|challenge");
                        ctx.assertTrue(!RentalTest.verifyRaw(pubKey, challenge, sigR.getData()), "sig is NOT over the raw challenge");
                        challenge[0] ^= 0xFF;
                        ctx.assertTrue(!verifyAuth(pubKey, uid, challenge, sigR.getData()), "tampered challenge fails");
                    }
                    ctx.assertSw(0x6700, cmd(sim, 0x05, 0, 0, new byte[15]), "challenge 15B -> 6700");
                    ctx.assertSw(0x6700, cmd(sim, 0x05, 0, 0, new byte[33]), "challenge 33B -> 6700");
                    ctx.assertSw(0x6700, cmd(sim, 0x05, 0, 0, new byte[41]), "41B receipt-sized input -> 6700");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });

        ctx.run("Receipt forgery via SIGN_CHALLENGE (0x05) fails host receipt verification", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    byte[] uid = Milestone1AppletTest.issueCard(sim, 0);
                    PublicKey pubKey = RentalTest.readPublicKey(sim, ctx);
                    byte[] n8 = { 7, 7, 7, 7, 7, 7, 7, 7 };
                    // Attacker wants a receipt "TOPUP 50,000,000 VND" signed by the card
                    byte[] forged = RentalTest.receipt41(uid, (byte) 0x01, 1L, 50000000L, 50000000L, 1796200000L, n8);
                    byte[] forgedDomain = new byte[42];
                    forgedDomain[0] = RentalTest.DOMAIN_TX;
                    System.arraycopy(forged, 0, forgedDomain, 1, 41);

                    // Try every window of the forged message that fits the 16..32B challenge limits
                    for (byte[] candidate : new byte[][] {
                            Arrays.copyOfRange(forged, 0, 32), Arrays.copyOfRange(forged, 9, 41),
                            Arrays.copyOfRange(forgedDomain, 0, 32), Arrays.copyOfRange(forgedDomain, 10, 42),
                            Arrays.copyOfRange(forged, 17, 41) }) {
                        ResponseAPDU r = cmd(sim, 0x05, 0, 0, candidate);
                        ctx.assertSw(0x9000, r, "oracle answers");
                        ctx.assertTrue(!RentalTest.verifyReceipt(pubKey, forged, r.getData()),
                                "0x05 signature never verifies as DOMAIN_TX receipt");
                        ctx.assertTrue(!RentalTest.verifyRaw(pubKey, forged, r.getData()),
                                "nor as a legacy undomained receipt");
                    }
                    ctx.assertSw(0x6700, cmd(sim, 0x05, 0, 0, forgedDomain), "full 42B receipt payload not signable");
                    ctx.assertSw(0x6700, cmd(sim, 0x05, 0, 0, forged), "full 41B receipt not signable");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });

        ctx.run("Wipe + re-issue need issuer-sig, rotate RSA key & UID; issuer key survives WIPE and cannot be replaced (6985)", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    byte[] uid1Bytes = Milestone1AppletTest.issueCardExplicit(sim, 0, "ST01-261218-0001");
                    byte[] pub1 = cmd(sim, 0x04, 0, 0, null).getData();

                    ctx.assertSw(0x6982, cmd(sim, 0x08, 0, 0, null), "WIPE without sig -> 6982");
                    byte[] badWipe = Milestone1AppletTest.signAdminCmd(sim, WRONG_KP, uid1Bytes, (byte) 0x08, null);
                    ctx.assertSw(0x6982, cmd(sim, 0x08, 0, 0, badWipe), "wrong issuer key rejected on wipe");
                    ctx.assertEquals(1, status(sim)[0] & 0xFF, "card still issued");

                    byte[] goodWipe = Milestone1AppletTest.signAdminCmd(sim, ISSUER_KP, uid1Bytes, (byte) 0x08, null);
                    ctx.assertSw(0x9000, cmd(sim, 0x08, 0, 0, goodWipe), "WIPE_CARD with Issuer RSA sig");
                    byte[] st = status(sim);
                    ctx.assertEquals(0, st[0] & 0xFF, "not issued after wipe");
                    ctx.assertEquals(1, st[7] & 0xFF, "hasIssuerKey kept after wipe");
                    ctx.assertArrayEquals(new byte[16], Arrays.copyOfRange(st, 8, 24), "UID zeroed after wipe");

                    // A9: SET_ISSUER_KEY after WIPE -> 6985; the original key is still the only one accepted
                    ctx.assertSw(0x6985, cmd(sim, 0x07, 0, 0, Milestone1AppletTest.encodeIssuerPubKey(WRONG_KP)),
                            "SET_ISSUER_KEY after WIPE -> 6985");
                    byte[] rogueIssue = Milestone1AppletTest.packIssue(sim, WRONG_KP, 2, "ST01-ROGUE-00001".getBytes(StandardCharsets.US_ASCII));
                    ctx.assertSw(0x6982, cmd(sim, 0x02, 0x01, 0, rogueIssue), "ISSUE signed by rogue key rejected");
                    ctx.assertEquals(0, status(sim)[0] & 0xFF, "still blank");

                    byte[] uid2 = Milestone1AppletTest.issueCardExplicit(sim, 2, "ST01-261218-0002");
                    ctx.assertEquals("ST01-261218-0002", new String(uid2, StandardCharsets.US_ASCII), "new UID assigned");
                    byte[] pub2 = cmd(sim, 0x04, 0, 0, null).getData();
                    ctx.assertTrue(!Arrays.equals(pub1, pub2), "RSA keypair rotated on overwrite");

                    ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN on overwritten card");
                    ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN");
                    ctx.assertSw(0x6A88, cmd(sim, 0x21, 0, 0, null), "no profile until host pushes it");
                    byte[] fields = Milestone1AppletTest.packInfoFields("KH-NEW", "Chủ Mới", "02/02/1999", "001099000002");
                    ctx.assertSw(0x9000, cmd(sim, 0x20, 0, 0, fields), "host pushes profile after PIN");
                    ResponseAPDU infoR = cmd(sim, 0x21, 0, 0, null);
                    ctx.assertSw(0x9000, infoR, "GET_INFO on overwritten card");
                    ctx.assertEquals(2, infoR.getData()[0] & 0xFF, "new VIP tier active");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });

        ctx.run("Change PIN preserves encrypted info & avatar across logout and re-login", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    Milestone1AppletTest.issueCardExplicit(sim, 1, "ST01-261218-0009");
                    ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN");
                    ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN");
                    byte[] fields = Milestone1AppletTest.packInfoFields("KH-PIN1", "Nguyễn Văn PIN", "15/06/1998", "001098009999");
                    ctx.assertSw(0x9000, cmd(sim, 0x20, 0, 0, fields), "SET_INFO");

                    byte[] avatar = AvatarAppletTest.makeSampleBytes(300, 7);
                    ctx.assertSw(0x9000, AvatarAppletTest.writeAvatar(sim, avatar), "SET_AVATAR 300B");
                    ctx.assertSw(0x9000, cmd(sim, 0x03, 0, 0, null), "INS_LOGOUT");
                    ctx.assertSw(0x6982, cmd(sim, 0x24, 0x00, 0x00, null), "GET_AVATAR rejected after logout");

                    ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN before change");
                    ctx.assertSw(0x9000, cmd(sim, 0x12, 0, 0, Milestone1AppletTest.packTwoSecrets("123456", "654321")), "CHANGE_PIN");
                    ctx.assertSw(0x9000, cmd(sim, 0x03, 0, 0, null), "INS_LOGOUT after change");
                    ctx.assertSw(0x9000, pin(sim, 0x11, "654321"), "VERIFY_PIN with new PIN");

                    ResponseAPDU infoAfter = cmd(sim, 0x21, 0, 0, null);
                    ctx.assertSw(0x9000, infoAfter, "GET_INFO after PIN change");
                    ctx.assertEquals(1, infoAfter.getData()[0] & 0xFF, "tier preserved");
                    ctx.assertArrayEquals(fields, Arrays.copyOfRange(infoAfter.getData(), 1, infoAfter.getData().length), "profile preserved");
                    ctx.assertArrayEquals(avatar, AvatarAppletTest.readAvatar(ctx, sim), "avatar bytes preserved after PIN change");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
    }
}
