package com.emobility.test.suites;

import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

public class AvatarAppletTest {
    private static final int CHUNK = 200;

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

    private static ResponseAPDU writeAvatarRaw(CardSimulator sim, byte[] data) {
        if (data.length == 0) {
            return sim.transmitCommand(new CommandAPDU(0x80, 0x23, 0x03, 0x00));
        }
        ResponseAPDU last = null;
        for (int off = 0; off < data.length; off += CHUNK) {
            int len = Math.min(CHUNK, data.length - off);
            int p1 = (off == 0 ? 0x01 : 0x00) | (off + len >= data.length ? 0x02 : 0x00);
            last = sim.transmitCommand(new CommandAPDU(0x80, 0x23, p1, 0x00, Arrays.copyOfRange(data, off, off + len)));
            if (last.getSW() != 0x9000) return last;
        }
        return last;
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
                CardSimulator sim = Milestone1AppletTest.newSim();
                byte[] sample1500 = makeSampleBytes(1500, 17);

                ctx.assertSw(0x6985, sim.transmitCommand(new CommandAPDU(0x80, 0x24, 0xFF, 0xFF, 256)),
                        "GET_AVATAR on unissued card -> 6985");
                ctx.assertSw(0x6985, writeAvatarRaw(sim, sample1500),
                        "SET_AVATAR on unissued card -> 6985");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        Milestone1AppletTest.packIssue("12345678", 1, "KH-AVT-01", "Nguyễn Văn A", "01/01/2000", "001200001234"),
                        256)), "ISSUE_CARD");
                ctx.assertEquals(0, readAvatarRaw(ctx, sim).length, "newly issued card has 0-byte avatar");

                ctx.assertSw(0x9000, writeAvatarRaw(sim, sample1500), "SET_AVATAR 1500B");
                ctx.assertArrayEquals(sample1500, readAvatarRaw(ctx, sim), "avatar bytes match immediately after write");

                sim.reset();
                sim.selectApplet(AIDUtil.create(Milestone1AppletTest.AID_HEX));
                ctx.assertArrayEquals(sample1500, readAvatarRaw(ctx, sim), "avatar persists across reconnect/reselect");
            }
        });

        ctx.run("After PIN created, unauth SET_AVATAR fails 6982; after verifyPin customer overwrites and clears", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        Milestone1AppletTest.packIssue("87654321", 0, "KH-AVT-02", "Trần Thị B", "02/02/2001", "001201005678"),
                        256)), "ISSUE_CARD");

                byte[] initial500 = makeSampleBytes(500, 42);
                ctx.assertSw(0x9000, writeAvatarRaw(sim, initial500), "SET_AVATAR before PIN");
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x10, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "CREATE_PIN");

                byte[] updated800 = makeSampleBytes(800, 99);
                ctx.assertSw(0x6982, writeAvatarRaw(sim, updated800), "unauthenticated SET_AVATAR -> 6982");
                ctx.assertSw(0x6982, sim.transmitCommand(new CommandAPDU(0x80, 0x24, 0xFF, 0xFF, 256)),
                        "unauthenticated GET_AVATAR -> 6982");

                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x11, 0, 0, "123456".getBytes(StandardCharsets.US_ASCII))), "VERIFY_PIN");
                ctx.assertArrayEquals(initial500, readAvatarRaw(ctx, sim), "initial encrypted avatar decrypted intact");
                ctx.assertSw(0x9000, writeAvatarRaw(sim, updated800), "customer overwrote avatar");
                ctx.assertArrayEquals(updated800, readAvatarRaw(ctx, sim), "overwritten avatar matches");

                ctx.assertSw(0x9000, writeAvatarRaw(sim, new byte[0]), "clear avatar");
                ctx.assertEquals(0, readAvatarRaw(ctx, sim).length, "cleared avatar length is 0");
            }
        });

        ctx.run("Avatar > 8192B fails with 6A84; interrupted partial write preserves previously committed avatar", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(
                        0x80, 0x02, 0, 0,
                        Milestone1AppletTest.packIssue("11223344", 2, "KH-AVT-03", "Lê Văn C", "03/03/2002", "001202009999"),
                        256)), "ISSUE_CARD");

                byte[] committed = makeSampleBytes(600, 7);
                ctx.assertSw(0x9000, writeAvatarRaw(sim, committed), "initial committed avatar");
                ctx.assertArrayEquals(committed, readAvatarRaw(ctx, sim), "initial committed avatar matches");

                byte[] oversized = makeSampleBytes(8200, 55);
                ctx.assertSw(0x6A84, writeAvatarRaw(sim, oversized), "oversized avatar (>8192B) -> 6A84");
                ctx.assertArrayEquals(committed, readAvatarRaw(ctx, sim), "oversized write did not corrupt committed avatar");

                byte[] partialChunk = new byte[200];
                Arrays.fill(partialChunk, (byte) 0xAA);
                ctx.assertSw(0x9000, sim.transmitCommand(new CommandAPDU(0x80, 0x23, 0x01, 0x00, partialChunk)),
                        "interrupted start chunk accepted into staging");
                ctx.assertArrayEquals(committed, readAvatarRaw(ctx, sim),
                        "interrupted partial write left committed avatar intact");

                ResponseAPDU pastEnd = sim.transmitCommand(new CommandAPDU(0x80, 0x24, 0x02, 0x58, 256)); // 600 = 0x0258
                ctx.assertSw(0x9000, pastEnd, "GET_AVATAR at offset == avatarLen returns 9000");
                ctx.assertEquals(0, pastEnd.getData().length, "GET_AVATAR at offset == avatarLen returns 0 bytes");
            }
        });
    }
}
