package com.emobility.test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.smartcardio.ResponseAPDU;

public class TestContext {
    private final List<String> lines = new ArrayList<String>();
    private int passed = 0;
    private int failed = 0;
    private String currentSuite = "";

    public void startSuite(String name) {
        currentSuite = name;
        log("=== SUITE: " + name + " ===");
    }

    public void run(String testName, Runnable body) {
        try {
            body.run();
            passed++;
            log("  [PASS] " + currentSuite + " :: " + testName);
        } catch (Throwable t) {
            failed++;
            log("  [FAIL] " + currentSuite + " :: " + testName + " -> " + t.getClass().getSimpleName() + ": " + t.getMessage());
            for (StackTraceElement el : t.getStackTrace()) {
                if (el.getClassName().startsWith("com.emobility")) {
                    log("         at " + el.toString());
                }
            }
        }
    }

    public void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }

    public void assertFalse(boolean cond, String msg) {
        if (cond) {
            throw new AssertionError(msg);
        }
    }

    public void assertEquals(long expected, long actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    public void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(msg + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    public void assertArrayEquals(byte[] expected, byte[] actual, String msg) {
        if (!Arrays.equals(expected, actual)) {
            throw new AssertionError(msg + " (expected=" + toHex(expected) + ", actual=" + toHex(actual) + ")");
        }
    }

    public void assertSw(int expectedSw, ResponseAPDU resp, String msg) {
        int actual = resp.getSW();
        if (expectedSw != actual) {
            throw new AssertionError(msg + " (expected SW=0x" + String.format("%04X", expectedSw)
                    + ", actual SW=0x" + String.format("%04X", actual) + ")");
        }
    }

    public static byte[] u32(long val) {
        return new byte[] {
            (byte) ((val >>> 24) & 0xFF),
            (byte) ((val >>> 16) & 0xFF),
            (byte) ((val >>> 8) & 0xFF),
            (byte) (val & 0xFF)
        };
    }

    public static long readU32(byte[] buf, int off) {
        return (((long) (buf[off] & 0xFF)) << 24)
                | (((long) (buf[off + 1] & 0xFF)) << 16)
                | (((long) (buf[off + 2] & 0xFF)) << 8)
                | ((long) (buf[off + 3] & 0xFF));
    }

    public static String toHex(byte[] data) {
        if (data == null) return "null";
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format("%02X", b & 0xFF));
        }
        return sb.toString();
    }

    public void log(String line) {
        lines.add(line);
        System.out.println(line);
    }

    public int getPassed() { return passed; }
    public int getFailed() { return failed; }
    public List<String> getLines() { return lines; }
}
