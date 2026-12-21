package com.emobility.test.suites;

import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

public class CryptoAuthAndOverwriteTest {

    private static byte[] packExplicitIssue(
            int tier,
            String id,
            String name,
            String dob,
            String cccd,
            String explicitUid16
    ) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] base = Milestone1AppletTest.packIssue(tier, id, name, dob, cccd);
        out.write(base, 0, base.length);
        byte[] uidB = explicitUid16.getBytes(StandardCharsets.US_ASCII);
        out.write(uidB, 0, uidB.length);
        return out.toByteArray();
    }

    private static PublicKey decodeOnChipPublicKey(byte[] data) throws Exception {
        int modLen = ((data[0] & 0xFF) << 8) | (data[1] & 0xFF);
        byte[] modBytes = Arrays.copyOfRange(data, 2, 2 + modLen);
        int expOff = 2 + modLen;
        int expLen = ((data[expOff] & 0xFF) << 8) | (data[expOff + 1] & 0xFF);
        byte[] expBytes = Arrays.copyOfRange(data, expOff + 2, expOff + 2 + expLen);

        RSAPublicKeySpec spec = new RSAPublicKeySpec(new BigInteger(1, modBytes), new BigInteger(1, expBytes));
        return KeyFactory.getInstance("RSA").generatePublic(spec);
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("CryptoAuthAndOverwriteTest");

        ctx.run("RSA-1024 keypair generated on chip; Challenge-Response signature verifies with PublicKey", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    String uid16 = "ST01-261218-0001";
                    ResponseAPDU issueR = sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0x01, 0x00,
                            packExplicitIssue(2, "KH-RSA1", "Nguyễn Văn RSA", "01/01/1998", "001098001122", uid16),
                            256));
                    ctx.assertSw(0x9000, issueR, "ISSUE_CARD with 16B explicit structured UID");
                    ctx.assertEquals(uid16, new String(issueR.getData(), StandardCharsets.US_ASCII), "structured UID stored on chip");

                    ResponseAPDU pubR = sim.transmitCommand(new CommandAPDU(0x80, 0x04, 0, 0, 256));
                    ctx.assertSw(0x9000, pubR, "INS_GET_PUBLIC_KEY");
                    PublicKey pubKey = decodeOnChipPublicKey(pubR.getData());

                    byte[] challenge = new byte[32];
                    new SecureRandom().nextBytes(challenge);
                    ResponseAPDU sigR = sim.transmitCommand(new CommandAPDU(0x80, 0x05, 0, 0, challenge, 256));
                    ctx.assertSw(0x9000, sigR, "INS_SIGN_CHALLENGE");
                    ctx.assertEquals(128, sigR.getData().length, "RSA-1024 signature is 128B");

                    Signature verifier = Signature.getInstance("SHA1withRSA");
                    verifier.initVerify(pubKey);
                    verifier.update(challenge);
                    ctx.assertTrue(verifier.verify(sigR.getData()), "Challenge-Response RSA signature valid");

                    // Tampered challenge must fail verification
                    challenge[0] ^= 0xFF;
                    verifier.initVerify(pubKey);
                    verifier.update(challenge);
                    ctx.assertTrue(!verifier.verify(sigR.getData()), "Tampered challenge fails RSA verification");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });

        ctx.run("Wipe (INS 0x08) + Re-issue requires Issuer RSA sig, rotates RSA key & UID, and rejects wrong key", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    String uid1 = "ST01-261218-0001";
                    String uid2 = "ST01-261218-0002";

                    ResponseAPDU ir1 = sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0x01, 0x00,
                            packExplicitIssue(0, "KH-OLD", "Chủ Cũ", "01/01/1995", "001095000001", uid1),
                            256));
                    ctx.assertSw(0x9000, ir1, "initial issue");
                    byte[] uid1Bytes = ir1.getData();
                    byte[] pub1 = sim.transmitCommand(new CommandAPDU(0x80, 0x04, 0, 0, 256)).getData();

                    // Wrong Issuer key rejected on wipe
                    byte[] badWipe = Milestone1AppletTest.signAdminCmd(sim, Milestone1AppletTest.WRONG_KP, uid1Bytes, (byte) 0x08, null);
                    ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x08, 0, 0, badWipe)), "wrong issuer key rejected on wipe");

                    // Valid Issuer key wipes card (preserving issuerPublicKey) -> re-issue assigns new UID & rotates RSA keypair
                    byte[] goodWipe = Milestone1AppletTest.signAdminCmd(sim, Milestone1AppletTest.ISSUER_KP, uid1Bytes, (byte) 0x08, null);
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x08, 0, 0, goodWipe)), "WIPE_CARD with Issuer RSA sig");

                    ResponseAPDU ovR = sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0x01, 0x00,
                            packExplicitIssue(2, "KH-NEW", "Chủ Mới", "02/02/1999", "001099000002", uid2),
                            256));
                    ctx.assertSw(0x9000, ovR, "re-issue after wipe");
                    ctx.assertEquals(uid2, new String(ovR.getData(), StandardCharsets.US_ASCII), "new UID assigned");

                    byte[] pub2 = sim.transmitCommand(new CommandAPDU(0x80, 0x04, 0, 0, 256)).getData();
                    ctx.assertTrue(!Arrays.equals(pub1, pub2), "RSA keypair rotated on overwrite");

                    // Customer creates PIN, logs in, and reads overwritten profile
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN on overwritten card");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");
                    ResponseAPDU infoR = sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256));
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
                    String uid16 = "ST01-261218-0009";
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0x01, 0x00,
                            packExplicitIssue(1, "KH-PIN1", "Nguyễn Văn PIN", "15/06/1998", "001098009999", uid16),
                            256)), "issue card");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");

                    byte[] avatar = new byte[300];
                    for (int i = 0; i < avatar.length; i++) {
                        avatar[i] = (byte) ((i * 31 + 7) & 0xFF);
                    }
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x23, 0x01, 0x00, Arrays.copyOfRange(avatar, 0, 200))), "SET_AVATAR chunk 1");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x23, 0x02, 0x00, Arrays.copyOfRange(avatar, 200, 300))), "SET_AVATAR chunk 2");

                    // Read avatar to populate avatarTempBuf, then logout
                    ResponseAPDU av1 = sim.transmitCommand(new CommandAPDU(0x80, 0x24, 0x00, 0x00, 256));
                    ctx.assertSw(0x9000, av1, "GET_AVATAR chunk 1");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x03, 0, 0)), "INS_LOGOUT");

                    // Unauthenticated GET_AVATAR must fail after logout
                    ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x24, 0x00, 0x00, 256)),
                            "GET_AVATAR rejected after logout");

                    // Re-verify, change PIN, logout, verify with new PIN
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN before change");
                    ByteArrayOutputStream cp = new ByteArrayOutputStream();
                    cp.write(6);
                    cp.write("123456".getBytes(StandardCharsets.US_ASCII));
                    cp.write(6);
                    cp.write("654321".getBytes(StandardCharsets.US_ASCII));
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x12, 0, 0, cp.toByteArray())), "CHANGE_PIN");

                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x03, 0, 0)), "INS_LOGOUT after change");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x11, 0, 0, "654321".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN with new PIN");

                    ResponseAPDU infoAfter = sim.transmitCommand(new CommandAPDU(0x80, 0x21, 0, 0, 256));
                    ctx.assertSw(0x9000, infoAfter, "GET_INFO after PIN change");
                    ctx.assertEquals(1, infoAfter.getData()[0] & 0xFF, "tier preserved");

                    ResponseAPDU avChunk1 = sim.transmitCommand(new CommandAPDU(0x80, 0x24, 0x00, 0x00, 256));
                    ResponseAPDU avChunk2 = sim.transmitCommand(new CommandAPDU(0x80, 0x24, 0x00, 200, 256));
                    ctx.assertSw(0x9000, avChunk1, "GET_AVATAR chunk 1 after PIN change");
                    ctx.assertSw(0x9000, avChunk2, "GET_AVATAR chunk 2 after PIN change");
                    ByteArrayOutputStream readBack = new ByteArrayOutputStream();
                    readBack.write(avChunk1.getData());
                    readBack.write(avChunk2.getData());
                    ctx.assertTrue(Arrays.equals(avatar, readBack.toByteArray()), "avatar bytes preserved after PIN change");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
    }
}
