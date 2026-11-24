package com.emobility.test.suites;

import com.emobility.applet.ApduConstants;
import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

public class ProfileAvatarTest {
    public static byte[] packProfile(String id, String fullName, String dob, String cccd) {
        byte[] idB = id.getBytes(StandardCharsets.UTF_8);
        byte[] nameB = fullName.getBytes(StandardCharsets.UTF_8);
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

    public static void uploadAvatar(CardSimulator sim, byte[] data, TestContext ctx) {
        byte[] initData = new byte[] {
            (byte) ((data.length >>> 8) & 0xFF),
            (byte) (data.length & 0xFF)
        };
        ResponseAPDU initResp = sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_AVATAR_UPLOAD_INIT & 0xFF, 0, 0, initData));
        ctx.assertSw(0x9000, initResp, "AVATAR_UPLOAD_INIT");

        int chunkSize = ApduConstants.AVATAR_CHUNK_SIZE;
        int totalChunks = (data.length + chunkSize - 1) / chunkSize;
        for (int idx = 0; idx < totalChunks; idx++) {
            int off = idx * chunkSize;
            int len = Math.min(chunkSize, data.length - off);
            byte[] chunk = Arrays.copyOfRange(data, off, off + len);
            int isLast = (idx == totalChunks - 1) ? 1 : 0;
            ResponseAPDU r = sim.transmitCommand(new CommandAPDU(
                    ApduConstants.CLA & 0xFF, ApduConstants.INS_AVATAR_UPLOAD_CHUNK & 0xFF, idx, isLast, chunk));
            ctx.assertSw(0x9000, r, "AVATAR_UPLOAD_CHUNK #" + idx);
        }
    }

    public static byte[] downloadAvatar(CardSimulator sim, TestContext ctx) {
        ResponseAPDU info = sim.transmitCommand(new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_AVATAR_INFO & 0xFF, 0, 0, 256));
        ctx.assertSw(0x9000, info, "AVATAR_INFO");
        byte[] infoD = info.getData();
        int plainLen = ((infoD[0] & 0xFF) << 8) | (infoD[1] & 0xFF);
        int chunkSize = ((infoD[4] & 0xFF) << 8) | (infoD[5] & 0xFF);
        int totalChunks = (plainLen + chunkSize - 1) / chunkSize;

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int idx = 0; idx < totalChunks; idx++) {
            ResponseAPDU r = sim.transmitCommand(new CommandAPDU(
                    ApduConstants.CLA & 0xFF, ApduConstants.INS_AVATAR_DOWNLOAD_CHUNK & 0xFF, idx, 0, 256));
            ctx.assertSw(0x9000, r, "AVATAR_DOWNLOAD_CHUNK #" + idx);
            byte[] part = r.getData();
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("ProfileAvatarTest");

        ctx.run("Profile requires auth, round-trips Vietnamese UTF-8, rejects >64 UTF-8 bytes", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = AuthKeyWrapTest.createSimulator();
                ctx.assertSw(0x9000, AuthKeyWrapTest.issueDefaultCard(sim, ApduConstants.TIER_MONTHLY, "123456", "87654321"), "issue");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_LOGOUT & 0xFF, 0, 0)), "logout");

                byte[] payload = packProfile("KH-2026-001", "Phạm Viết Hùng", "15/07/2004", "022204001234");
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_PROFILE & 0xFF, 0, 0, payload)),
                        "SET_PROFILE unauth rejected");

                ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "123456"), "login");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_PROFILE & 0xFF, 0, 0, payload)),
                        "SET_PROFILE");

                ResponseAPDU getP = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_PROFILE & 0xFF, 0, 0, 256));
                ctx.assertSw(0x9000, getP, "GET_PROFILE");
                ctx.assertArrayEquals(payload, getP.getData(), "decrypted Vietnamese profile matches byte-for-byte");

                // Review Focus #1: Vietnamese string with <=64 chars but >64 UTF-8 bytes
                String longVnName = "Nguyễn Trần Hoàng Phương Thảo Đặng Thị Minh Ánh Việt Nam"; // >64 UTF-8 bytes
                ctx.assertTrue(longVnName.length() <= 64, "char length <= 64");
                ctx.assertTrue(longVnName.getBytes(StandardCharsets.UTF_8).length > 64, "UTF-8 bytes > 64");
                byte[] badPayload = packProfile("KH-01", longVnName, "01/01/2000", "123456789012");
                ctx.assertSw(0x6A84, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_PROFILE & 0xFF, 0, 0, badPayload)),
                        "oversized UTF-8 fullName rejected with 6A84");
            }
        });

        ctx.run("Chunked AES-128-CBC avatar exact boundaries (192B, 384B, 5123B) and overflow reject", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = AuthKeyWrapTest.createSimulator();
                ctx.assertSw(0x9000, AuthKeyWrapTest.issueDefaultCard(sim, ApduConstants.TIER_STANDARD, "123456", "87654321"), "issue");
                ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "123456"), "login");

                // Oversized init (> 8176B)
                ResponseAPDU over = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_AVATAR_UPLOAD_INIT & 0xFF, 0, 0,
                        new byte[] { (byte) (8177 >>> 8), (byte) (8177 & 0xFF) }));
                ctx.assertSw(0x6A84, over, "avatar > 8176B rejected");

                Random rnd = new Random(42L);
                int[] sizes = { 192, 384, 5123 };
                for (int sz : sizes) {
                    byte[] img = new byte[sz];
                    rnd.nextBytes(img);
                    uploadAvatar(sim, img, ctx);
                    byte[] downloaded = downloadAvatar(sim, ctx);
                    ctx.assertArrayEquals(img, downloaded, "avatar round-trip for size " + sz);
                }
            }
        });

        ctx.run("AES Key Wrapping proof: CHANGE_PIN and PUK UNBLOCK keep profile & avatar ciphertext intact", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = AuthKeyWrapTest.createSimulator();
                ctx.assertSw(0x9000, AuthKeyWrapTest.issueDefaultCard(sim, ApduConstants.TIER_VIP, "123456", "87654321"), "issue");
                ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "123456"), "login");

                byte[] profile = packProfile("KH-VIP-99", "Lê Thị Ngọc Mai", "20/11/2002", "079202009988");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_PROFILE & 0xFF, 0, 0, profile)), "set profile");
                byte[] avatar = new byte[2055];
                new Random(99L).nextBytes(avatar);
                uploadAvatar(sim, avatar, ctx);

                ResponseAPDU proof1 = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CRYPTO_PROOF & 0xFF, 0, 0, 256));
                ctx.assertSw(0x9000, proof1, "proof1");
                byte[] p1 = proof1.getData();

                // Change PIN
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_CHANGE_PIN & 0xFF, 0, 0,
                        AuthKeyWrapTest.buildTwoSecretData("123456", "654321"))), "change PIN");

                ResponseAPDU proof2 = sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CRYPTO_PROOF & 0xFF, 0, 0, 256));
                ctx.assertSw(0x9000, proof2, "proof2");
                byte[] p2 = proof2.getData();

                // Wrapped MK changed, profile & avatar IV + cipher prefixes untouched 100%!
                ctx.assertFalse(Arrays.equals(Arrays.copyOfRange(p1, 0, 16), Arrays.copyOfRange(p2, 0, 16)),
                        "wrappedMkByPin changed");
                ctx.assertArrayEquals(Arrays.copyOfRange(p1, 16, 80), Arrays.copyOfRange(p2, 16, 80),
                        "profile & avatar ciphertexts untouched after CHANGE_PIN");

                // Re-login with new PIN and verify decryption
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_LOGOUT & 0xFF, 0, 0)), "logout");
                ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "654321"), "login with new PIN");
                ctx.assertArrayEquals(profile, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_PROFILE & 0xFF, 0, 0, 256)).getData(),
                        "profile decrypts identically after CHANGE_PIN");
                ctx.assertArrayEquals(avatar, downloadAvatar(sim, ctx),
                        "avatar decrypts identically after CHANGE_PIN");

                // Lock card 3x wrong PIN, recover via Admin PUK, verify profile & avatar STILL decrypt identically
                ctx.assertSw(0x63C2, AuthKeyWrapTest.verifyPin(sim, "000000"), "fail 1");
                ctx.assertSw(0x63C1, AuthKeyWrapTest.verifyPin(sim, "000000"), "fail 2");
                ctx.assertSw(0x6983, AuthKeyWrapTest.verifyPin(sim, "000000"), "fail 3 -> locked");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_UNBLOCK_PUK & 0xFF, 0, 0,
                        AuthKeyWrapTest.buildTwoSecretData("87654321", "998877"))), "PUK unblock");

                ctx.assertSw(0x9000, AuthKeyWrapTest.verifyPin(sim, "998877"), "login after PUK unblock");
                ctx.assertArrayEquals(profile, sim.transmitCommand(new CommandAPDU(
                        ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_PROFILE & 0xFF, 0, 0, 256)).getData(),
                        "profile preserved after PUK recovery");
                ctx.assertArrayEquals(avatar, downloadAvatar(sim, ctx),
                        "avatar preserved after PUK recovery");
            }
        });
    }
}
