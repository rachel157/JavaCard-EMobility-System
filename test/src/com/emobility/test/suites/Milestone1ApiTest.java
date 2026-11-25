package com.emobility.test.suites;

import com.emobility.kiosk.KioskServerMain;
import com.emobility.kiosk.MiniJson;
import com.emobility.test.TestContext;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public class Milestone1ApiTest {
    private static Map<String, Object> reqJson(int port, String method, String path, String body) throws Exception {
        URL url = new URL("http://127.0.0.1:" + port + path);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setRequestMethod(method);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        if (is != null) {
            byte[] buf = new byte[2048];
            int n;
            while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
            is.close();
        }
        return MiniJson.parseObject(new String(baos.toByteArray(), StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    public static void runAll(final TestContext ctx) {
        ctx.startSuite("Milestone1ApiTest");

        ctx.run("HTTP API covers blank card -> create PIN -> lock 3x -> unblock -> save/read EEPROM info -> change PIN", new Runnable() {
            @Override
            public void run() {
                HttpServer server = null;
                try {
                    Path tmpWeb = Files.createTempDirectory("m1-web-");
                    Files.write(tmpWeb.resolve("index.html"), "<h1>Milestone 1</h1>".getBytes(StandardCharsets.UTF_8));
                    server = KioskServerMain.startServer(0, tmpWeb);
                    int port = server.getAddress().getPort();

                    // Connect blank virtual card & create PIN
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/card/connect", "{}").get("ok"), "connect");
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/pin/create", "{\"pin\":\"123456\"}").get("ok"), "create PIN");

                    // Wrong PIN 3x -> locked (SW=6983)
                    ctx.assertEquals("63C2", reqJson(port, "POST", "/api/pin/verify", "{\"pin\":\"000000\"}").get("sw"), "strike 1");
                    ctx.assertEquals("63C1", reqJson(port, "POST", "/api/pin/verify", "{\"pin\":\"000000\"}").get("sw"), "strike 2");
                    ctx.assertEquals("6983", reqJson(port, "POST", "/api/pin/verify", "{\"pin\":\"000000\"}").get("sw"), "strike 3 locked");

                    // Unblock & login
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/pin/unblock",
                            "{\"puk\":\"87654321\",\"newPin\":\"112233\"}").get("ok"), "unblock");
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/pin/verify", "{\"pin\":\"112233\"}").get("ok"), "login");

                    // Save Vietnamese customer info to EEPROM, disconnect + reconnect, login & read back
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/info",
                            "{\"tier\":2,\"customerId\":\"KH-2026-001\",\"fullName\":\"Phạm Viết Hùng\",\"dob\":\"15/07/2004\",\"idNumber\":\"022204001234\"}").get("ok"),
                            "save info");

                    reqJson(port, "POST", "/api/card/disconnect", "{}");
                    reqJson(port, "POST", "/api/card/connect", "{}");
                    reqJson(port, "POST", "/api/pin/verify", "{\"pin\":\"112233\"}");

                    Map<String, Object> infoRes = reqJson(port, "GET", "/api/info", null);
                    ctx.assertEquals(Boolean.TRUE, infoRes.get("ok"), "get info ok");
                    Map<String, Object> info = (Map<String, Object>) infoRes.get("data");
                    ctx.assertEquals("Phạm Viết Hùng", info.get("fullName"), "EEPROM fullName persisted");
                    ctx.assertEquals(2L, ((Number) info.get("tier")).longValue(), "EEPROM tier VIP persisted");

                    // Change PIN & verify APDU traces recorded
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/pin/change",
                            "{\"oldPin\":\"112233\",\"newPin\":\"654321\"}").get("ok"), "change PIN");
                    List<Object> traces = (List<Object>) reqJson(port, "GET", "/api/traces", null).get("data");
                    ctx.assertTrue(traces.size() >= 6, "APDU traces recorded");

                    Files.deleteIfExists(tmpWeb.resolve("index.html"));
                    Files.deleteIfExists(tmpWeb);
                } catch (Exception e) {
                    throw new AssertionError(e);
                } finally {
                    if (server != null) server.stop(0);
                }
            }
        });
    }
}
