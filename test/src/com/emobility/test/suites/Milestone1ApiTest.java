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

        ctx.run("HTTP API covers admin issue (per-card PUK) -> customer set PIN -> lock 3x -> unblock -> customer set new PIN -> profile & tier", new Runnable() {
            @Override
            public void run() {
                HttpServer server = null;
                Path tmpWeb = null;
                Path tmpStore = null;
                try {
                    tmpWeb = Files.createTempDirectory("m1-web-");
                    tmpStore = Files.createTempFile("m1-store-", ".json");
                    Files.deleteIfExists(tmpStore);
                    Files.write(tmpWeb.resolve("index.html"), "<h1>Milestone 1</h1>".getBytes(StandardCharsets.UTF_8));
                    server = KioskServerMain.startServer(0, tmpWeb, tmpStore);
                    int port = server.getAddress().getPort();

                    // Connect blank virtual card & Admin issues it with unique PUK + tier 1 (Monthly)
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/card/connect", "{}").get("ok"), "connect");
                    Map<String, Object> issueRes = reqJson(port, "POST", "/api/admin/issue",
                            "{\"puk\":\"44556677\",\"tier\":1,\"customerId\":\"KH-2026-001\",\"fullName\":\"Phạm Viết Hùng\",\"dob\":\"15/07/2004\",\"idNumber\":\"022204001234\"}");
                    ctx.assertEquals(Boolean.TRUE, issueRes.get("ok"), "admin issue");
                    Map<String, Object> issueData = (Map<String, Object>) issueRes.get("data");
                    Map<String, Object> issued = (Map<String, Object>) issueData.get("issued");
                    String uid = String.valueOf(issued.get("cardUid"));
                    ctx.assertEquals(16, uid.length(), "8-byte UID hex length");
                    ctx.assertEquals("44556677", issued.get("puk"), "PUK stored in admin record");

                    // Admin card lookup matches current cardUid
                    Map<String, Object> adminCards = (Map<String, Object>) reqJson(port, "GET", "/api/admin/cards", null).get("data");
                    ctx.assertEquals(uid, adminCards.get("currentUid"), "admin currentUid matches");
                    Map<String, Object> matched = (Map<String, Object>) adminCards.get("currentCardRecord");
                    ctx.assertEquals("44556677", matched.get("puk"), "matched record has per-card PUK");

                    // Customer creates their own PIN on first plug-in
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/pin/create", "{\"pin\":\"123456\"}").get("ok"), "customer create PIN");

                    // Wrong PIN 3x -> locked (SW=6983)
                    ctx.assertEquals("63C2", reqJson(port, "POST", "/api/pin/verify", "{\"pin\":\"000000\"}").get("sw"), "strike 1");
                    ctx.assertEquals("63C1", reqJson(port, "POST", "/api/pin/verify", "{\"pin\":\"000000\"}").get("sw"), "strike 2");
                    ctx.assertEquals("6983", reqJson(port, "POST", "/api/pin/verify", "{\"pin\":\"000000\"}").get("sw"), "strike 3 locked");

                    // Admin unblocks with per-card PUK -> customer sets new PIN & logs in
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/admin/unblock",
                            "{\"puk\":\"44556677\"}").get("ok"), "admin unblock");
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/pin/create", "{\"pin\":\"112233\"}").get("ok"), "customer re-creates PIN");
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/pin/verify", "{\"pin\":\"112233\"}").get("ok"), "login new PIN");

                    // Customer updates profile fields, disconnect + reconnect, login & verify persisted
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/info",
                            "{\"customerId\":\"KH-2026-001\",\"fullName\":\"Phạm Viết Hùng\",\"dob\":\"15/07/2004\",\"idNumber\":\"022204001234\"}").get("ok"),
                            "save info");

                    reqJson(port, "POST", "/api/card/disconnect", "{}");
                    reqJson(port, "POST", "/api/card/connect", "{}");
                    reqJson(port, "POST", "/api/pin/verify", "{\"pin\":\"112233\"}");

                    Map<String, Object> infoRes = reqJson(port, "GET", "/api/info", null);
                    ctx.assertEquals(Boolean.TRUE, infoRes.get("ok"), "get info ok");
                    Map<String, Object> info = (Map<String, Object>) infoRes.get("data");
                    ctx.assertEquals("Phạm Viết Hùng", info.get("fullName"), "EEPROM fullName persisted");
                    ctx.assertEquals(1L, ((Number) info.get("tier")).longValue(), "EEPROM tier Monthly preserved");

                    // Admin updates tier to VIP (2) using PUK
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/admin/tier",
                            "{\"tier\":2,\"puk\":\"44556677\"}").get("ok"), "admin set VIP tier");
                    Map<String, Object> infoAfterTier = (Map<String, Object>) reqJson(port, "GET", "/api/info", null).get("data");
                    ctx.assertEquals(2L, ((Number) infoAfterTier.get("tier")).longValue(), "tier upgraded to VIP");

                    // Change PIN & verify APDU traces recorded
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/pin/change",
                            "{\"oldPin\":\"112233\",\"newPin\":\"654321\"}").get("ok"), "change PIN");
                    List<Object> traces = (List<Object>) reqJson(port, "GET", "/api/traces", null).get("data");
                    ctx.assertTrue(traces.size() >= 6, "APDU traces recorded");

                    // Issue a 2nd virtual card with identical info & PUK -> must get distinct cardUid & store both cards
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/card/reset", "{}").get("ok"), "reset blank 2");
                    Map<String, Object> issue2Res = reqJson(port, "POST", "/api/admin/issue",
                            "{\"puk\":\"44556677\",\"tier\":0,\"customerId\":\"KH-2026-001\",\"fullName\":\"Phạm Viết Hùng\",\"dob\":\"15/07/2004\",\"idNumber\":\"022204001234\"}");
                    ctx.assertEquals(Boolean.TRUE, issue2Res.get("ok"), "admin issue 2");
                    String uid2 = String.valueOf(((Map<String, Object>) ((Map<String, Object>) issue2Res.get("data")).get("issued")).get("cardUid"));
                    ctx.assertTrue(!uid.equals(uid2), "2nd card has unique cardUid despite identical payload");

                    Map<String, Object> adminCards2 = (Map<String, Object>) reqJson(port, "GET", "/api/admin/cards", null).get("data");
                    List<Object> storedCards = (List<Object>) adminCards2.get("cards");
                    ctx.assertEquals(2, storedCards.size(), "StationStore stores both cards");

                    // Switch back to 1st card by cardUid & verify its VIP tier and PIN still work
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/card/select-sim",
                            "{\"cardUid\":\"" + uid + "\"}").get("ok"), "switch back to card 1");
                    ctx.assertEquals(Boolean.TRUE, reqJson(port, "POST", "/api/pin/verify",
                            "{\"pin\":\"654321\"}").get("ok"), "card 1 PIN preserved");
                    Map<String, Object> card1Info = (Map<String, Object>) reqJson(port, "GET", "/api/info", null).get("data");
                    ctx.assertEquals(2L, ((Number) card1Info.get("tier")).longValue(), "card 1 VIP tier preserved");
                } catch (Exception e) {
                    throw new AssertionError(e);
                } finally {
                    if (server != null) server.stop(0);
                    try {
                        if (tmpWeb != null) {
                            Files.deleteIfExists(tmpWeb.resolve("index.html"));
                            Files.deleteIfExists(tmpWeb);
                        }
                        if (tmpStore != null) Files.deleteIfExists(tmpStore);
                    } catch (Exception ignored) {}
                }
            }
        });
    }
}
