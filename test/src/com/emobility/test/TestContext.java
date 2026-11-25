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
        if (!cond) throw new AssertionError(msg);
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
            throw new AssertionError(msg);
        }
    }

    public void assertSw(int expectedSw, ResponseAPDU resp, String msg) {
        int actual = resp.getSW();
        if (expectedSw != actual) {
            throw new AssertionError(msg + " (expected SW=0x" + String.format("%04X", expectedSw)
                    + ", actual SW=0x" + String.format("%04X", actual) + ")");
        }
    }

    public void log(String line) {
        lines.add(line);
        System.out.println(line);
    }

    public int getPassed() { return passed; }
    public int getFailed() { return failed; }
    public List<String> getLines() { return lines; }
}
