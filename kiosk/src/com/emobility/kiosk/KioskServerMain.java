package com.emobility.kiosk;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Máy chủ HTTP cục bộ (JDK 8 HttpServer) phục vụ giao diện phần mềm Kiosk.
 */
public class KioskServerMain {
    public static HttpServer startServer(int port, Path webDir) throws IOException {
        return startServer(port, webDir, Paths.get("data/station-store.json"));
    }

    public static HttpServer startServer(int port, Path webDir, Path storePath) throws IOException {
        final Path webRoot = webDir.toAbsolutePath().normalize();
        final CardManager card = new CardManager();
        final StationStore store = new StationStore(storePath);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/api/", new ApiHandler(card, store));
        server.createContext("/", new StaticHandler(webRoot));
        server.setExecutor(Executors.newFixedThreadPool(4, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "kiosk-worker");
                t.setDaemon(true);
                return t;
            }
        }));
        server.start();
        return server;
    }

    public static void main(String[] args) throws Exception {
        int port = 8090;
        Path webDir = Paths.get("kiosk/web");
        Path storePath = Paths.get("data/station-store.json");
        for (String arg : args) {
            if (arg.startsWith("--port=")) port = Integer.parseInt(arg.substring("--port=".length()));
            else if (arg.startsWith("--web-dir=")) webDir = Paths.get(arg.substring("--web-dir=".length()));
            else if (arg.startsWith("--store=")) storePath = Paths.get(arg.substring("--store=".length()));
        }
        HttpServer server = startServer(port, webDir, storePath);
        int actualPort = server.getAddress().getPort();
        System.out.println("==================================================================");
        System.out.println("  E-Mobility Kiosk Server READY");
        System.out.println("  Kiosk Khach hang : http://localhost:" + actualPort + "/");
        System.out.println("  Quay Quan tri    : http://localhost:" + actualPort + "/admin");
        System.out.println("  Nhan Ctrl+C de dung.");
        System.out.println("==================================================================");
    }

    private static final class ApiHandler implements HttpHandler {
        private final CardManager card;
        private final StationStore store;
        private final List<Map<String, Object>> fleet;

        ApiHandler(CardManager card, StationStore store) {
            this.card = card;
            this.store = store;
            this.fleet = createDefaultFleet();
        }

        private static List<Map<String, Object>> createDefaultFleet() {
            List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
            list.add(vehicle("EV-HN-001", "VinFast Evo200", "BAT-2026-0001", 96));
            list.add(vehicle("EV-HN-002", "VinFast Feliz S", "BAT-2026-0002", 92));
            list.add(vehicle("EV-HN-003", "Dat Bike Quantum", "BAT-2026-0003", 89));
            list.add(vehicle("EV-HN-004", "VinFast Klara S", "BAT-2026-0004", 98));
            return list;
        }

        private static Map<String, Object> vehicle(String id, String model, String batterySerial, int soc) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("vehicleId", id);
            m.put("model", model);
            m.put("batterySerial", batterySerial);
            m.put("batterySoc", Long.valueOf(soc));
            return m;
        }

        @Override
        public void handle(HttpExchange ex) throws IOException {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            try {
                Map<String, Object> body = "POST".equals(method) ? readBody(ex) : new LinkedHashMap<String, Object>();
                Object data = dispatch(method, path, body);
                Map<String, Object> ok = new LinkedHashMap<String, Object>();
                ok.put("ok", Boolean.TRUE);
                ok.put("data", data);
                sendJson(ex, 200, ok);
            } catch (CardManager.ApduError e) {
                Map<String, Object> err = new LinkedHashMap<String, Object>();
                err.put("ok", Boolean.FALSE);
                err.put("error", e.getMessage());
                err.put("sw", String.format("%04X", e.sw));
                sendJson(ex, 400, err);
            } catch (Exception e) {
                Map<String, Object> err = new LinkedHashMap<String, Object>();
                err.put("ok", Boolean.FALSE);
                err.put("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                sendJson(ex, 400, err);
            }
        }

        private Object dispatch(String method, String path, Map<String, Object> b) throws Exception {
            if ("GET".equals(method) && "/api/state".equals(path)) return buildState();
            if ("POST".equals(method) && "/api/card/mode".equals(path)) {
                card.setMode(str(b, "mode", "sim"));
                return buildState();
            }
            if ("POST".equals(method) && "/api/card/connect".equals(path)) {
                card.connect(str(b, "reader", null));
                return buildState();
            }
            if ("POST".equals(method) && "/api/card/disconnect".equals(path)) {
                card.disconnect();
                return buildState();
            }
            if ("POST".equals(method) && "/api/card/reset".equals(path)) {
                card.resetBlankCard();
                return buildState();
            }
            if ("POST".equals(method) && "/api/card/select-sim".equals(path)) {
                String target = str(b, "slotId", "");
                if (target.isEmpty()) target = str(b, "cardUid", "");
                card.selectVirtualCard(target);
                return buildState();
            }
            if ("POST".equals(method) && "/api/card/sample".equals(path)) {
                Map<String, Object> sampleRec = card.initSampleCard();
                store.upsertCard(sampleRec);
                return buildState();
            }
            if ("POST".equals(method) && "/api/pin/create".equals(path)) {
                card.createPin(str(b, "pin", ""));
                return buildState();
            }
            if ("POST".equals(method) && "/api/pin/verify".equals(path)) {
                card.verifyPin(str(b, "pin", ""));
                return buildState();
            }
            if ("POST".equals(method) && "/api/pin/change".equals(path)) {
                card.changePin(str(b, "oldPin", ""), str(b, "newPin", ""));
                return buildState();
            }
            if ("POST".equals(method) && "/api/pin/unblock".equals(path)) {
                card.unblockPin(str(b, "puk", ""));
                return buildState();
            }
            if ("POST".equals(method) && "/api/admin/unblock".equals(path)) {
                card.unblockPin(str(b, "puk", ""));
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("state", buildState());
                out.put("admin", buildAdminSnapshot());
                return out;
            }
            if ("POST".equals(method) && "/api/pin/logout".equals(path)) {
                card.logout();
                return buildState();
            }
            if ("GET".equals(method) && "/api/info".equals(path)) {
                return card.readInfo();
            }
            if ("POST".equals(method) && "/api/info".equals(path)) {
                String cid = str(b, "customerId", "");
                String name = str(b, "fullName", "");
                String dob = str(b, "dob", "");
                String cccd = str(b, "idNumber", "");
                card.saveInfo(cid, name, dob, cccd);
                Map<String, Object> cs = card.getCardStatus();
                String uid = str(cs, "cardUid", "");
                store.updateInfo(uid, cid, name, dob, cccd);
                return card.readInfo();
            }
            if ("GET".equals(method) && "/api/admin/cards".equals(path)) {
                return buildAdminSnapshot();
            }
            if ("POST".equals(method) && "/api/admin/issue".equals(path)) {
                String puk = str(b, "puk", "").trim();
                if (puk.isEmpty()) puk = CardManager.generateRandomPuk();
                int tier = (int) num(b, "tier", 0L);
                String cid = str(b, "customerId", "").trim();
                String name = str(b, "fullName", "").trim();
                String dob = str(b, "dob", "").trim();
                String cccd = str(b, "idNumber", "").trim();

                String uid = card.issueCard(puk, tier, cid, name, dob, cccd);
                Map<String, Object> rec = new LinkedHashMap<String, Object>();
                rec.put("cardUid", uid);
                rec.put("puk", puk);
                rec.put("tier", Long.valueOf(tier));
                rec.put("tierName", CardManager.tierName(tier));
                rec.put("customerId", cid);
                rec.put("fullName", name);
                rec.put("dob", dob);
                rec.put("idNumber", cccd);
                rec.put("issuedAt", Long.valueOf(System.currentTimeMillis() / 1000L));
                store.upsertCard(rec);

                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("issued", rec);
                out.put("state", buildState());
                out.put("admin", buildAdminSnapshot());
                return out;
            }
            if ("POST".equals(method) && "/api/admin/tier".equals(path)) {
                int tier = (int) num(b, "tier", 0L);
                String puk = str(b, "puk", "").trim();
                card.setTier(tier, puk);
                Map<String, Object> cs = card.getCardStatus();
                String uid = str(cs, "cardUid", "");
                store.updateTier(uid, tier, CardManager.tierName(tier));

                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("state", buildState());
                out.put("admin", buildAdminSnapshot());
                return out;
            }
            if ("GET".equals(method) && "/api/rental".equals(path)) {
                return card.getRentalState();
            }
            if ("POST".equals(method) && "/api/rental/rent".equals(path)) {
                String vehId = str(b, "vehicleId", "");
                String batSerial = str(b, "batterySerial", "");
                long nowSec = System.currentTimeMillis() / 1000L;
                long ts = num(b, "checkoutTs", nowSec);
                card.rentVehicle(vehId, batSerial, ts);
                return buildState();
            }
            if ("POST".equals(method) && "/api/rental/return".equals(path)) {
                Map<String, Object> before = card.getRentalState();
                long checkoutTs = ((Number) before.get("checkoutTs")).longValue();
                String prevVeh = String.valueOf(before.get("vehicleId"));
                String prevBat = String.valueOf(before.get("batterySerial"));

                long returnTs;
                if (b.containsKey("returnTs") && b.get("returnTs") != null) {
                    returnTs = num(b, "returnTs", System.currentTimeMillis() / 1000L);
                } else {
                    long simMinutes = num(b, "simulatedMinutes", -1L);
                    if (simMinutes >= 0L) {
                        returnTs = checkoutTs + simMinutes * 60L;
                    } else {
                        long nowSec = System.currentTimeMillis() / 1000L;
                        returnTs = Math.max(checkoutTs, nowSec);
                    }
                }

                Map<String, Object> receipt = card.returnVehicle(returnTs);
                receipt.put("vehicleId", prevVeh);
                receipt.put("batterySerial", prevBat);
                receipt.put("checkoutTs", Long.valueOf(checkoutTs));

                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("receipt", receipt);
                out.put("state", buildState());
                return out;
            }
            if ("GET".equals(method) && "/api/traces".equals(path)) return card.getTraces();
            if ("POST".equals(method) && "/api/traces/clear".equals(path)) {
                card.clearTraces();
                return Boolean.TRUE;
            }
            throw new IllegalArgumentException("Unknown API: " + method + " " + path);
        }

        private Map<String, Object> buildState() throws Exception {
            Map<String, Object> st = new LinkedHashMap<String, Object>();
            st.put("mode", card.getMode());
            st.put("connected", Boolean.valueOf(card.isConnected()));
            st.put("readers", card.listReaders());
            st.put("simCards", card.listVirtualCards());
            st.put("activeSlotId", card.getActiveSlotId());
            st.put("fleet", fleet);
            if (card.isConnected()) {
                Map<String, Object> cs = card.getCardStatus();
                st.put("card", cs);
                if (Boolean.TRUE.equals(cs.get("authenticated"))) {
                    st.put("info", Boolean.TRUE.equals(cs.get("hasInfo")) ? card.readInfo() : null);
                    st.put("rental", card.getRentalState());
                } else {
                    st.put("info", null);
                    st.put("rental", null);
                }
            } else {
                st.put("card", null);
                st.put("info", null);
                st.put("rental", null);
            }
            return st;
        }

        private Map<String, Object> buildAdminSnapshot() throws Exception {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            String uid = "";
            if (card.isConnected()) {
                Map<String, Object> cs = card.getCardStatus();
                uid = str(cs, "cardUid", "");
            }
            out.put("currentUid", uid);
            out.put("currentCardRecord", uid.isEmpty() ? null : store.findByUid(uid));
            List<Map<String, Object>> list = store.listCards();
            for (Map<String, Object> rec : list) {
                String recUid = str(rec, "cardUid", "");
                rec.put("inTray", Boolean.valueOf(card.isUidInTray(recUid)));
            }
            out.put("cards", list);
            return out;
        }
    }

    private static final class StaticHandler implements HttpHandler {
        private final Path root;
        StaticHandler(Path root) { this.root = root; }

        @Override
        public void handle(HttpExchange ex) throws IOException {
            String raw = ex.getRequestURI().getRawPath();
            if (raw == null || raw.contains("..") || raw.contains("\\")) {
                ex.sendResponseHeaders(403, -1);
                return;
            }
            String rel = raw.equals("/") ? "index.html"
                    : (raw.equals("/admin") || raw.equals("/admin/")) ? "admin.html"
                    : raw.substring(1);
            Path target = root.resolve(rel).normalize();
            if (!target.startsWith(root) || !Files.exists(target) || Files.isDirectory(target)) {
                ex.sendResponseHeaders(404, -1);
                return;
            }
            byte[] bytes = Files.readAllBytes(target);
            String name = target.getFileName().toString().toLowerCase();
            String ct = name.endsWith(".css") ? "text/css; charset=UTF-8"
                    : name.endsWith(".js") ? "application/javascript; charset=UTF-8"
                    : "text/html; charset=UTF-8";
            ex.getResponseHeaders().set("Content-Type", ct);
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
        }
    }

    private static Map<String, Object> readBody(HttpExchange ex) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (InputStream is = ex.getRequestBody()) {
            byte[] buf = new byte[2048];
            int n;
            while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
        }
        return MiniJson.parseObject(new String(baos.toByteArray(), StandardCharsets.UTF_8));
    }

    private static void sendJson(HttpExchange ex, int status, Object obj) throws IOException {
        byte[] bytes = MiniJson.stringify(obj).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static String str(Map<String, Object> m, String k, String d) {
        Object v = m.get(k);
        return v == null ? d : String.valueOf(v);
    }

    private static long num(Map<String, Object> m, String k, long d) {
        Object v = m.get(k);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String && !((String) v).trim().isEmpty()) return Long.parseLong(((String) v).trim());
        return d;
    }
}
