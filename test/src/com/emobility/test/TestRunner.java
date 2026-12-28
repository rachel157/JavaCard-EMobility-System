package com.emobility.test;

import com.emobility.test.suites.AvatarAppletTest;
import com.emobility.test.suites.CryptoAuthAndOverwriteTest;
import com.emobility.test.suites.Milestone1AppletTest;
import com.emobility.test.suites.RentalTest;
import com.emobility.test.suites.SecurityHardeningTest;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

public class TestRunner {
    public static void main(String[] args) throws Exception {
        String reportDir = "build/reports";
        for (String arg : args) {
            if (arg.startsWith("--report-dir=")) {
                reportDir = arg.substring("--report-dir=".length());
            }
        }

        TestContext ctx = new TestContext();
        Milestone1AppletTest.runAll(ctx);
        RentalTest.runAll(ctx);
        AvatarAppletTest.runAll(ctx);
        CryptoAuthAndOverwriteTest.runAll(ctx);
        SecurityHardeningTest.runAll(ctx);

        ctx.log("------------------------------------------------------------------");
        ctx.log("TOTAL: " + (ctx.getPassed() + ctx.getFailed())
                + " | PASSED: " + ctx.getPassed()
                + " | FAILED: " + ctx.getFailed());

        File dir = new File(reportDir);
        if (!dir.exists()) dir.mkdirs();
        try (PrintWriter pw = new PrintWriter(new OutputStreamWriter(
                new FileOutputStream(new File(dir, "test-report.txt")), StandardCharsets.UTF_8))) {
            for (String line : ctx.getLines()) {
                pw.println(line);
            }
        }

        if (ctx.getFailed() > 0) {
            System.exit(1);
        }
    }
}
