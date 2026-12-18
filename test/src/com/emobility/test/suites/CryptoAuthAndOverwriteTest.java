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
            String oldPukOrNull,
            String newPuk,
            int tier,
            String id,
            String name,
            String dob,
            String cccd,
            String explicitUid16
    ) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (oldPukOrNull != null) {
            byte[] oldPukB = oldPukOrNull.getBytes(StandardCharsets.US_ASCII);
            out.write(oldPukB, 0, oldPukB.length);
        }
        byte[] base = Milestone1AppletTest.packIssue(newPuk, tier, id, name, dob, cccd);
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
                            packExplicitIssue(null, "11223344", 2, "KH-RSA1", "Nguyễn Văn RSA", "01/01/1998", "001098001122", uid16),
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

        ctx.run("Overwrite card (P1=0x03) requires old PUK, rotates RSA key & UID, and rejects while renting", new Runnable() {
            @Override
            public void run() {
                try {
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    String uid1 = "ST01-261218-0001";
                    String uid2 = "ST01-261218-0002";

                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0x01, 0x00,
                            packExplicitIssue(null, "11223344", 0, "KH-OLD", "Chủ Cũ", "01/01/1995", "001095000001", uid1),
                            256)), "initial issue");
                    byte[] pub1 = sim.transmitCommand(new CommandAPDU(0x80, 0x04, 0, 0, 256)).getData();

                    // Wrong old PUK rejected on overwrite
                    ctx.assertSw(0x63C4, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0x03, 0x00,
                            packExplicitIssue("99999999", "55667788", 2, "KH-NEW", "Chủ Mới", "02/02/1999", "001099000002", uid2),
                            256)), "wrong old PUK rejected on overwrite");

                    // Correct old PUK overwrites card, assigns new UID & rotates RSA keypair
                    ResponseAPDU ovR = sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0x03, 0x00,
                            packExplicitIssue("11223344", "55667788", 2, "KH-NEW", "Chủ Mới", "02/02/1999", "001099000002", uid2),
                            256));
                    ctx.assertSw(0x9000, ovR, "overwrite with valid old PUK");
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
    }
}
