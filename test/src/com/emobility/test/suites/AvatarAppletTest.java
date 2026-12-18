package com.emobility.test.suites;

import com.emobility.kiosk.CardManager;
import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

public class AvatarAppletTest {
    private static byte[] makeSampleBytes(int len, int seed) {
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            out[i] = (byte) ((i * 31 + seed) & 0xFF);
        }
        if (len >= 4) {
            out[0] = (byte) 0xFF;
            out[1] = (byte) 0xD8;
            out[len - 2] = (byte) 0xFF;
            out[len - 1] = (byte) 0xD9;
        }
        return out;
    }

    private static byte[] readAvatarRaw(TestContext ctx, CardSimulator sim) {
        ResponseAPDU lenResp = sim.transmitCommand(new CommandAPDU(0x80, 0x24, 0xFF, 0xFF, 256));
        ctx.assertSw(0x9000, lenResp, "GET_AVATAR length");
        byte[] ld = lenResp.getData();
        ctx.assertEquals(2, ld.length, "avatar length is 2 bytes");
        int totalLen = ((ld[0] & 0xFF) << 8) | (ld[1] & 0xFF);
        ByteArrayOutputStream out = new ByteArrayOutputStream(totalLen);
        int offset = 0;
        while (offset < totalLen) {
            ResponseAPDU chunkResp = sim.transmitCommand(
                    new CommandAPDU(0x80, 0x24, (offset >> 8) & 0xFF, offset & 0xFF, 256));
            ctx.assertSw(0x9000, chunkResp, "GET_AVATAR chunk at " + offset);
            byte[] chunk = chunkResp.getData();
            if (chunk.length == 0) break;
            out.write(chunk, 0, chunk.length);
            offset += chunk.length;
        }
        return out.toByteArray();
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("AvatarAppletTest");

        ctx.run("Staff writes 1500B chunked avatar after ISSUE_CARD (before PIN) and persists across reconnect", new Runnable() {
            @Override
            public void run() {
                try {
                    CardManager cm = new CardManager();
                    cm.connect(null, "admin");

                    // Unissued blank card must reject SET_AVATAR and GET_AVATAR with 6985
                    try {
                        cm.getAvatar("admin");
                        throw new AssertionError("Expected ApduError 6985 for GET_AVATAR on unissued card");
                    } catch (CardManager.ApduError e) {
                        ctx.assertEquals(0x6985, e.sw, "GET_AVATAR on unissued card -> 6985");
                    }

                    byte[] sample1500 = makeSampleBytes(1500, 17);
                    try {
                        cm.setAvatar("admin", sample1500);
                        throw new AssertionError("Expected ApduError 6985 for SET_AVATAR on unissued card");
                    } catch (CardManager.ApduError e) {
                        ctx.assertEquals(0x6985, e.sw, "SET_AVATAR on unissued card -> 6985");
                    }

                    cm.issueCard("admin", "12345678", 1, "KH-AVT-01", "Nguyễn Văn A", "01/01/2000", "001200001234");
                    ctx.assertEquals(0, cm.getAvatar("admin").length, "newly issued card has 0-byte avatar");

                    // Staff uploads 1500B avatar before customer creates PIN
                    cm.setAvatar("admin", sample1500);
                    byte[] readImmediate = cm.getAvatar("admin");
                    ctx.assertArrayEquals(sample1500, readImmediate, "avatar bytes match immediately after write");

                    // Disconnect admin, reconnect on customer side -> EEPROM persistence
                    cm.disconnect("admin");
                    cm.connect(null, "customer");
                    byte[] readAfterReconnect = cm.getAvatar("customer");
                    ctx.assertArrayEquals(sample1500, readAfterReconnect, "avatar persists across reconnect/reselect");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });

        ctx.run("After PIN created, unauth SET_AVATAR fails 6982; after verifyPin customer overwrites and clears", new Runnable() {
            @Override
            public void run() {
                try {
                    CardManager cm = new CardManager();
                    cm.connect(null, "admin");
                    cm.issueCard("admin", "87654321", 0, "KH-AVT-02", "Trần Thị B", "02/02/2001", "001201005678");

                    byte[] initial500 = makeSampleBytes(500, 42);
                    cm.setAvatar("admin", initial500);
                    cm.createPin("admin", "123456");

                    // Now hasPin == true and user is NOT authenticated -> SET_AVATAR must fail 6982
                    byte[] updated800 = makeSampleBytes(800, 99);
                    try {
                        cm.setAvatar("admin", updated800);
                        throw new AssertionError("Expected ApduError 6982 for unauthenticated SET_AVATAR");
                    } catch (CardManager.ApduError e) {
                        ctx.assertEquals(0x6982, e.sw, "unauthenticated SET_AVATAR -> 6982");
                    }
                    // Encrypted avatar also requires PIN authentication before decrypting
                    try {
                        cm.getAvatar("admin");
                        throw new AssertionError("Expected ApduError 6982 for unauthenticated GET_AVATAR after PIN created");
                    } catch (CardManager.ApduError e) {
                        ctx.assertEquals(0x6982, e.sw, "unauthenticated GET_AVATAR -> 6982");
                    }

                    // Verify PIN, verify initial encrypted avatar decrypts intact, then overwrite and clear
                    cm.verifyPin("admin", "123456");
                    ctx.assertArrayEquals(initial500, cm.getAvatar("admin"), "initial encrypted avatar decrypted intact after verifyPin");
                    cm.setAvatar("admin", updated800);
                    ctx.assertArrayEquals(updated800, cm.getAvatar("admin"), "customer overwrote avatar after verifyPin");

                    cm.setAvatar("admin", new byte[0]);
                    ctx.assertEquals(0, cm.getAvatar("admin").length, "clearing avatar with empty byte[] yields length 0");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });

        ctx.run("Avatar > 8192B fails with 6A84; interrupted partial write preserves previously committed avatar", new Runnable() {
            @Override
            public void run() {
                try {
                    // Part 1: > 8192B rejected with SW 6A84 and preserves previous avatar
                    CardManager cm = new CardManager();
                    cm.connect(null, "admin");
                    cm.issueCard("admin", "11223344", 2, "KH-AVT-03", "Lê Văn C", "03/03/2002", "001202009999");

                    byte[] committed = makeSampleBytes(600, 7);
                    cm.setAvatar("admin", committed);
                    ctx.assertArrayEquals(committed, cm.getAvatar("admin"), "initial committed avatar");

                    byte[] oversized = makeSampleBytes(8200, 55);
                    try {
                        cm.setAvatar("admin", oversized);
                        throw new AssertionError("Expected ApduError 6A84 for avatar > 8192B");
                    } catch (CardManager.ApduError e) {
                        ctx.assertEquals(0x6A84, e.sw, "oversized avatar (>8192B) -> 6A84");
                    }
                    ctx.assertArrayEquals(committed, cm.getAvatar("admin"), "oversized write did not corrupt committed avatar");

                    // Part 2: Interrupted partial write (P1=0x01 only, no P1=0x02 finish) preserves committed avatar
                    CardSimulator sim = Milestone1AppletTest.newSim();
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x02, 0, 0,
                            Milestone1AppletTest.packIssue("55667788", 1, "KH-AVT-04", "Phạm D", "04/04/2003", "001203001111"),
                            256)), "ISSUE_CARD");

                    byte[] original350 = makeSampleBytes(350, 13);
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x23, 0x01, 0x00, Arrays.copyOfRange(original350, 0, 200))), "SET_AVATAR start chunk");
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x23, 0x02, 0x00, Arrays.copyOfRange(original350, 200, 350))), "SET_AVATAR finish chunk");
                    ctx.assertArrayEquals(original350, readAvatarRaw(ctx, sim), "original 350B avatar committed");

                    // Send only start chunk (P1=0x01) of a new avatar without finish bit (0x02)
                    byte[] partialChunk = new byte[200];
                    Arrays.fill(partialChunk, (byte) 0xAA);
                    ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                            0x80, 0x23, 0x01, 0x00, partialChunk)), "interrupted start chunk accepted into staging");

                    // Previously committed avatar must remain completely intact
                    ctx.assertArrayEquals(original350, readAvatarRaw(ctx, sim), "interrupted partial write left committed avatar intact");

                    // Reading at offset >= avatarLen returns 0 bytes with 9000
                    ResponseAPDU pastEnd = sim.transmitCommand(new CommandAPDU(0x80, 0x24, 0x01, 0x5E, 256)); // 350 = 0x015E
                    ctx.assertSw(0x9000, pastEnd, "GET_AVATAR at offset == avatarLen returns 9000");
                    ctx.assertEquals(0, pastEnd.getData().length, "GET_AVATAR at offset == avatarLen returns 0 bytes");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
    }
}
