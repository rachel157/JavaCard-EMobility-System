package com.emobility.test.suites;

import com.emobility.kiosk.KioskServerMain;
import com.emobility.kiosk.api.MiniJson;
import com.emobility.test.TestContext;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public class KioskApiTest {
    private static final class HttpRes {
        final int status;
        final byte[] body;
        final String contentType;

        HttpRes(int status, byte[] body, String contentType) {
            this.status = status;
            this.body = body;
            this.contentType = contentType;
        }

        String text() {
            return new String(body, StandardCharsets.UTF_8);
        }

        Map<String, Object> json() {
            return MiniJson.parseObject(text());
        }
    }

    private static HttpRes req(int port, String method, String path, String jsonBody) throws Exception {
        URL url = new URL("http://127.0.0.1:" + port + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        if (jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
        }
        int status = conn.getResponseCode();
        InputStream is = (status >= 400) ? conn.getErrorStream() : conn.getInputStream();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        if (is != null) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            is.close();
        }
        return new HttpRes(status, baos.toByteArray(), conn.getContentType());
    }

    @SuppressWarnings("unchecked")
    public static void runAll(final TestContext ctx) {
        ctx.startSuite("KioskApiTest");

        ctx.run("REST API end-to-end flow: sample card, auth, rental, swap, atomic rollback, KeyWrap proof, logs, security", new Runnable() {
            @Override
            public void run() {
                HttpServer server = null;
                try {
                    Path tmpWeb = Files.createTempDirectory("emobility-web-");
                    Files.write(tmpWeb.resolve("index.html"), "<html><body>Kiosk OK</body></html>".getBytes(StandardCharsets.UTF_8));
                    File tmpStore = Files.createTempFile("emobility-api-store-", ".json").toFile();
                    tmpStore.delete();
                    tmpStore.deleteOnExit();

                    server = KioskServerMain.startServer(0, tmpWeb, tmpStore.toPath());
                    int port = server.getAddress().getPort();

                    // Static file serving + path traversal check
                    HttpRes idx = req(port, "GET", "/", null);
                    ctx.assertEquals(200, idx.status, "GET / returns 200");
                    ctx.assertTrue(idx.text().contains("Kiosk OK"), "index.html served");

                    HttpRes trav = req(port, "GET", "/../build.xml", null);
                    ctx.assertTrue(trav.status == 403 || trav.status == 404, "path traversal blocked (" + trav.status + ")");

                    // Quick sample issuance (VIP tier = 2)
                    HttpRes sample = req(port, "POST", "/api/card/quick-sample", "{\"tier\":2}");
                    ctx.assertEquals(200, sample.status, "quick-sample 200");
                    Map<String, Object> sJson = sample.json();
                    ctx.assertEquals(Boolean.TRUE, sJson.get("ok"), "quick-sample ok");

                    // Profile & JPEG avatar
                    HttpRes prof = req(port, "GET", "/api/profile", null);
                    ctx.assertEquals(200, prof.status, "GET /api/profile");
                    Map<String, Object> profData = (Map<String, Object>) prof.json().get("data");
                    ctx.assertEquals("Phạm Viết Hùng", profData.get("fullName"), "Vietnamese name over HTTP JSON");

                    HttpRes av = req(port, "GET", "/api/avatar", null);
                    ctx.assertEquals(200, av.status, "GET /api/avatar");
                    ctx.assertTrue(av.contentType != null && av.contentType.contains("image/jpeg"), "image/jpeg content-type");
                    ctx.assertEquals(0xFF, av.body[0] & 0xFF, "JPEG SOI 0");
                    ctx.assertEquals(0xD8, av.body[1] & 0xFF, "JPEG SOI 1");

                    // Rent EV-HN-001
                    HttpRes rent = req(port, "POST", "/api/mobility/rent", "{\"vehicleId\":\"EV-HN-001\"}");
                    ctx.assertEquals(200, rent.status, "rent 200");
                    Map<String, Object> rentData = (Map<String, Object>) rent.json().get("data");
                    ctx.assertEquals(Boolean.TRUE, rentData.get("rsaVerified"), "rent rsaVerified");

                    // Swap battery: wrong serial -> 6A91
                    HttpRes badSwap = req(port, "POST", "/api/mobility/swap-battery",
                            "{\"returnedSerial\":\"BAT-FAKE\",\"returnedSoc\":50,\"newSerial\":\"BAT-2026-0006\"}");
                    Map<String, Object> badSwapJson = badSwap.json();
                    ctx.assertEquals(Boolean.FALSE, badSwapJson.get("ok"), "wrong serial rejected");
                    ctx.assertEquals("6A91", badSwapJson.get("sw"), "SW=6A91 on battery mismatch");

                    // Swap battery: valid serial, SoC=20% -> +10 Eco-Points
                    HttpRes okSwap = req(port, "POST", "/api/mobility/swap-battery",
                            "{\"returnedSerial\":\"BAT-2026-0001\",\"returnedSoc\":20,\"newSerial\":\"BAT-2026-0006\"}");
                    ctx.assertEquals(200, okSwap.status, "swap 200");
                    Map<String, Object> swapData = (Map<String, Object>) okSwap.json().get("data");
                    ctx.assertEquals(10L, ((Number) swapData.get("pointsAwarded")).longValue(), "+10 pts");
                    ctx.assertEquals(Boolean.TRUE, swapData.get("rsaVerified"), "swap rsaVerified");

                    // Redeem 10 Eco-Points -> +10,000 VND
                    HttpRes redeem = req(port, "POST", "/api/wallet/redeem", "{\"points\":10}");
                    ctx.assertEquals(200, redeem.status, "redeem 200");
                    Map<String, Object> redData = (Map<String, Object>) redeem.json().get("data");
                    ctx.assertEquals(10_000L, ((Number) redData.get("vndAdded")).longValue(), "+10k VND");

                    // Return with simulateAbort=true -> 6F01, state unchanged
                    HttpRes abortRet = req(port, "POST", "/api/mobility/return",
                            "{\"simulatedMinutes\":60,\"simulateAbort\":true}");
                    Map<String, Object> abortJson = abortRet.json();
                    ctx.assertEquals(Boolean.FALSE, abortJson.get("ok"), "abort ok=false");
                    ctx.assertEquals("6F01", abortJson.get("sw"), "SW=6F01");

                    // Real return 60 minutes (VIP -40%: 20,000 * 0.6 = 12,000)
                    HttpRes okRet = req(port, "POST", "/api/mobility/return",
                            "{\"simulatedMinutes\":60,\"simulateAbort\":false}");
                    ctx.assertEquals(200, okRet.status, "return 200");
                    Map<String, Object> retData = (Map<String, Object>) okRet.json().get("data");
                    ctx.assertEquals(12_000L, ((Number) retData.get("finalFee")).longValue(), "VIP 1h = 12,000 VND");
                    ctx.assertEquals(Boolean.TRUE, retData.get("rsaVerified"), "return rsaVerified");

                    // Change PIN & verify AES Key Wrapping proof over HTTP
                    HttpRes chPin = req(port, "POST", "/api/auth/change-pin",
                            "{\"oldPin\":\"123456\",\"newPin\":\"654321\"}");
                    ctx.assertEquals(200, chPin.status, "change-pin 200");
                    Map<String, Object> chData = (Map<String, Object>) chPin.json().get("data");
                    ctx.assertEquals(Boolean.TRUE, chData.get("wrappedMkChanged"), "wrappedMkChanged == true");
                    ctx.assertEquals(Boolean.TRUE, chData.get("profileCipherUnchanged"), "profileCipherUnchanged == true");
                    ctx.assertEquals(Boolean.TRUE, chData.get("avatarCipherUnchanged"), "avatarCipherUnchanged == true");

                    // Logs & APDU traces
                    HttpRes logs = req(port, "GET", "/api/wallet/logs", null);
                    ctx.assertEquals(200, logs.status, "logs 200");
                    List<Object> logList = (List<Object>) logs.json().get("data");
                    ctx.assertEquals(4, logList.size(), "4 logged transactions");

                    HttpRes traces = req(port, "GET", "/api/apdu/traces", null);
                    ctx.assertEquals(200, traces.status, "traces 200");
                    List<Object> traceList = (List<Object>) traces.json().get("data");
                    ctx.assertTrue(traceList.size() > 5, "APDU traces recorded");

                    // Admin issue fresh card with resetSimulator=true
                    HttpRes adminIssue = req(port, "POST", "/api/admin/issue",
                            "{\"resetSimulator\":true,\"pin\":\"246810\",\"puk\":\"11223344\",\"tier\":0,"
                            + "\"customerId\":\"KH-NEW-02\",\"fullName\":\"Trần Minh Quân\",\"dob\":\"02/09/2003\",\"idNumber\":\"001203005678\"}");
                    ctx.assertEquals(200, adminIssue.status, "admin issue fresh card 200");
                    ctx.assertEquals(Boolean.TRUE, adminIssue.json().get("ok"), "admin issue ok");

                    // Clean up temp web dir
                    Files.deleteIfExists(tmpWeb.resolve("index.html"));
                    Files.deleteIfExists(tmpWeb);
                } catch (Exception e) {
                    throw new AssertionError(e);
                } finally {
                    if (server != null) {
                        server.stop(0);
                    }
                }
            }
        });
    }
}
