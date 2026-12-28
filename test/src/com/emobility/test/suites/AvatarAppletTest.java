package com.emobility.test.suites;

import com.emobility.test.TestContext;
import com.licel.jcardsim.smartcardio.CardSimulator;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

import static com.emobility.test.suites.Milestone1AppletTest.cmd;
import static com.emobility.test.suites.Milestone1AppletTest.pin;

public class AvatarAppletTest {
    public static final int CHUNK = 192; // AVATAR_CHUNK

    public static byte[] makeSampleBytes(int len, int seed) {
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

    /** Tải lên: mảnh 192B, P1 bit0 = start, bit1 = finish (mảnh cuối 0..192B). */
    public static ResponseAPDU writeAvatar(CardSimulator sim, byte[] data) {
        if (data.length == 0) {
            return sim.transmitCommand(new CommandAPDU(0x80, 0x23, 0x03, 0x00));
        }
        ResponseAPDU last = null;
        int off = 0;
        while (true) {
            int len = Math.min(CHUNK, data.length - off);
            boolean finish = off + len >= data.length;
            int p1 = (off == 0 ? 0x01 : 0x00) | (finish ? 0x02 : 0x00);
            last = len == 0
                    ? sim.transmitCommand(new CommandAPDU(0x80, 0x23, p1, 0x00))
                    : sim.transmitCommand(new CommandAPDU(0x80, 0x23, p1, 0x00, Arrays.copyOfRange(data, off, off + len)));
            if (last.getSW() != 0x9000 || finish) return last;
            off += len;
        }
    }

    public static int readAvatarLen(TestContext ctx, CardSimulator sim) {
        ResponseAPDU lenResp = sim.transmitCommand(new CommandAPDU(0x80, 0x24, 0xFF, 0xFF, 256));
        ctx.assertSw(0x9000, lenResp, "GET_AVATAR length");
        byte[] ld = lenResp.getData();
        ctx.assertEquals(2, ld.length, "avatar length is 2 bytes");
        return ((ld[0] & 0xFF) << 8) | (ld[1] & 0xFF);
    }

    /** Tải xuống: P1P2 = offset bản rõ (bội số 192). */
    public static byte[] readAvatar(TestContext ctx, CardSimulator sim) {
        int totalLen = readAvatarLen(ctx, sim);
        ByteArrayOutputStream out = new ByteArrayOutputStream(totalLen);
        int offset = 0;
        while (offset < totalLen) {
            ResponseAPDU chunkResp = sim.transmitCommand(
                    new CommandAPDU(0x80, 0x24, (offset >> 8) & 0xFF, offset & 0xFF, 256));
            ctx.assertSw(0x9000, chunkResp, "GET_AVATAR chunk at " + offset);
            byte[] chunk = chunkResp.getData();
            ctx.assertEquals(Math.min(CHUNK, totalLen - offset), chunk.length, "chunk length at " + offset);
            out.write(chunk, 0, chunk.length);
            offset += chunk.length;
        }
        return out.toByteArray();
    }

    public static void runAll(final TestContext ctx) {
        ctx.startSuite("AvatarAppletTest");

        ctx.run("Avatar not accessible before PIN: unissued/no-PIN -> 6985, PIN not verified -> 6982, nothing stored", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                byte[] sample = makeSampleBytes(500, 17);

                ctx.assertSw(0x6985, cmd(sim, 0x24, 0xFF, 0xFF, null), "GET_AVATAR on unissued card -> 6985");
                ctx.assertSw(0x6985, writeAvatar(sim, sample), "SET_AVATAR on unissued card -> 6985");

                Milestone1AppletTest.issueCard(sim, 1);
                ctx.assertSw(0x6985, writeAvatar(sim, sample), "SET_AVATAR after ISSUE, before CREATE_PIN -> 6985");
                ctx.assertSw(0x6985, cmd(sim, 0x24, 0xFF, 0xFF, null), "GET_AVATAR before CREATE_PIN -> 6985");

                ctx.assertSw(0x9000, pin(sim, 0x10, "123456"), "CREATE_PIN");
                ctx.assertSw(0x6982, writeAvatar(sim, sample), "SET_AVATAR before VERIFY_PIN -> 6982");
                ctx.assertSw(0x6982, cmd(sim, 0x24, 0xFF, 0xFF, null), "GET_AVATAR before VERIFY_PIN -> 6982");
                ctx.assertSw(0x6982, cmd(sim, 0x24, 0x00, 0x00, null), "GET_AVATAR chunk before VERIFY_PIN -> 6982");

                ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "VERIFY_PIN");
                ctx.assertEquals(0, readAvatarLen(ctx, sim), "no avatar stored by rejected attempts");
            }
        });

        ctx.run("Streaming CBC avatar round-trip byte-exact for sizes 1,100,191,192,193,384,1500,8192 (+ persists across reconnect)", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                Milestone1AppletTest.issueAndLogin(sim, 0, "123456");
                int[] sizes = { 1, 100, 191, 192, 193, 384, 1500, 8192 };
                for (int n : sizes) {
                    byte[] sample = makeSampleBytes(n, n);
                    ctx.assertSw(0x9000, writeAvatar(sim, sample), "SET_AVATAR " + n + "B");
                    ctx.assertEquals(n, readAvatarLen(ctx, sim), "plain length " + n);
                    ctx.assertArrayEquals(sample, readAvatar(ctx, sim), "avatar " + n + "B byte-exact");
                }
                byte[] last = makeSampleBytes(8192, 8192);
                Milestone1AppletTest.reconnect(sim);
                ctx.assertSw(0x6982, cmd(sim, 0x24, 0xFF, 0xFF, null), "GET_AVATAR requires PIN after reconnect");
                ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "re-login");
                ctx.assertArrayEquals(last, readAvatar(ctx, sim), "8192B avatar persists across reconnect");

                // Offset beyond end returns 0 bytes; misaligned offset rejected
                ResponseAPDU pastEnd = cmd(sim, 0x24, 0x20, 0x40, null); // 8256 = 43*192
                ctx.assertSw(0x9000, pastEnd, "offset >= plainLen -> 9000");
                ctx.assertEquals(0, pastEnd.getData().length, "offset >= plainLen -> 0 bytes");
                ctx.assertSw(0x6A86, cmd(sim, 0x24, 0x00, 0x64, null), "offset 100 (not multiple of 192) -> 6A86");
                ctx.assertSw(0x6A86, cmd(sim, 0x24, 0x00, 0xC1, null), "offset 193 -> 6A86");

                ctx.assertSw(0x9000, writeAvatar(sim, new byte[0]), "clear avatar");
                ctx.assertEquals(0, readAvatarLen(ctx, sim), "cleared avatar length is 0");
            }
        });

        ctx.run("Chunk rules: >8192B -> 6A84, non-final chunk != 192 -> 6700, continuation without start -> 6985; failures leave no half avatar", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                Milestone1AppletTest.issueAndLogin(sim, 2, "123456");

                byte[] committed = makeSampleBytes(600, 7);
                ctx.assertSw(0x9000, writeAvatar(sim, committed), "initial committed avatar");
                ctx.assertArrayEquals(committed, readAvatar(ctx, sim), "initial avatar matches");

                // Continuation chunk with no upload in progress
                ctx.assertSw(0x6985, cmd(sim, 0x23, 0x00, 0x00, new byte[CHUNK]), "middle chunk without start -> 6985");
                ctx.assertSw(0x6985, cmd(sim, 0x23, 0x02, 0x00, new byte[10]), "finish chunk without start -> 6985");
                ctx.assertArrayEquals(committed, readAvatar(ctx, sim), "rejected stray chunks do not touch avatar");

                ctx.assertSw(0x6A86, cmd(sim, 0x23, 0x04, 0x00, new byte[CHUNK]), "bad P1 -> 6A86");
                ctx.assertSw(0x6700, cmd(sim, 0x23, 0x01, 0x00, new byte[200]), "start chunk 200B (non-final) -> 6700");
                ctx.assertArrayEquals(committed, readAvatar(ctx, sim), "rejected start chunk did not start upload");

                byte[] oversized = makeSampleBytes(8200, 55);
                ctx.assertSw(0x6A84, writeAvatar(sim, oversized), "oversized avatar (>8192B) -> 6A84");
                ctx.assertEquals(0, readAvatarLen(ctx, sim), "aborted oversized upload leaves no avatar (never half)");
                ctx.assertSw(0x6985, cmd(sim, 0x23, 0x02, 0x00, new byte[8]), "upload aborted after 6A84");

                ctx.assertSw(0x9000, writeAvatar(sim, committed), "re-upload");
                ctx.assertSw(0x9000, cmd(sim, 0x23, 0x01, 0x00, new byte[CHUNK]), "start a new upload");
                ctx.assertSw(0x6700, cmd(sim, 0x23, 0x00, 0x00, new byte[100]), "middle chunk 100B -> 6700");
                ctx.assertEquals(0, readAvatarLen(ctx, sim), "upload aborted -> no avatar");
                ctx.assertSw(0x6985, cmd(sim, 0x23, 0x02, 0x00, new byte[8]), "cannot finish an aborted upload");
            }
        });

        ctx.run("Unfinished avatar upload (tear / reconnect / logout) leaves no avatar, never a half avatar", new Runnable() {
            @Override
            public void run() {
                CardSimulator sim = Milestone1AppletTest.newSim();
                Milestone1AppletTest.issueAndLogin(sim, 0, "123456");
                byte[] committed = makeSampleBytes(1000, 3);
                ctx.assertSw(0x9000, writeAvatar(sim, committed), "committed avatar");

                // Start + 2 chunks then card is pulled (reset) before finish
                ctx.assertSw(0x9000, cmd(sim, 0x23, 0x01, 0x00, new byte[CHUNK]), "start chunk");
                ctx.assertSw(0x9000, cmd(sim, 0x23, 0x00, 0x00, new byte[CHUNK]), "middle chunk");
                ctx.assertEquals(0, readAvatarLen(ctx, sim), "during upload avatar reads as absent");
                Milestone1AppletTest.reconnect(sim);
                ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "re-login");
                ctx.assertEquals(0, readAvatarLen(ctx, sim), "after tear: no avatar");
                ctx.assertSw(0x6985, cmd(sim, 0x23, 0x02, 0x00, new byte[10]), "cannot resume upload after reconnect");

                // Logout mid-upload also aborts
                ctx.assertSw(0x9000, cmd(sim, 0x23, 0x01, 0x00, new byte[CHUNK]), "start chunk 2");
                ctx.assertSw(0x9000, cmd(sim, 0x03, 0, 0, null), "LOGOUT");
                ctx.assertSw(0x9000, pin(sim, 0x11, "123456"), "re-login 2");
                ctx.assertSw(0x6985, cmd(sim, 0x23, 0x02, 0x00, new byte[10]), "upload aborted by logout");
                ctx.assertEquals(0, readAvatarLen(ctx, sim), "no avatar after aborted upload");
            }
        });
    }
}
