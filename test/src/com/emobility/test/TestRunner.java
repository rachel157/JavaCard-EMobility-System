package com.emobility.test;

import com.emobility.test.suites.AuthKeyWrapTest;
import com.emobility.test.suites.FoundationTest;
import com.emobility.test.suites.KioskApiTest;
import com.emobility.test.suites.KioskClientTest;
import com.emobility.test.suites.MobilityWalletTest;
import com.emobility.test.suites.ProfileAvatarTest;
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
        FoundationTest.runAll(ctx);
        AuthKeyWrapTest.runAll(ctx);
        ProfileAvatarTest.runAll(ctx);
        MobilityWalletTest.runAll(ctx);
        KioskClientTest.runAll(ctx);
        KioskApiTest.runAll(ctx);

        ctx.log("------------------------------------------------------------------");
        ctx.log("TOTAL: " + (ctx.getPassed() + ctx.getFailed())
                + " | PASSED: " + ctx.getPassed()
                + " | FAILED: " + ctx.getFailed());

        File dir = new File(reportDir);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        File reportFile = new File(dir, "test-report.txt");
        try (PrintWriter pw = new PrintWriter(new OutputStreamWriter(new FileOutputStream(reportFile), StandardCharsets.UTF_8))) {
            for (String line : ctx.getLines()) {
                pw.println(line);
            }
        }

        if (ctx.getFailed() > 0) {
            System.exit(1);
        }
    }
}
