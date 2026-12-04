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
 * Máy chủ HTTP cục bộ (JDK 8 HttpServer) phục vụ giao diện phần mềm Kiosk cho Báo cáo Lần 1.
 */
public class KioskServerMain {
    public static HttpServer startServer(int port, Path webDir) throws IOException {
        final Path webRoot = webDir.toAbsolutePath().normalize();
        final CardManager card = new CardManager();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/api/", new ApiHandler(card));
        server.createContext("/", new StaticHandler(webRoot));
        server.setExecutor(Executors.newFixedThreadPool(4, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "kiosk-m1-worker");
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
        for (String arg : args) {
            if (arg.startsWith("--port=")) port = Integer.parseInt(arg.substring("--port=".length()));
            else if (arg.startsWith("--web-dir=")) webDir = Paths.get(arg.substring("--web-dir=".length()));
        }
        HttpServer server = startServer(port, webDir);
        System.out.println("==================================================================");
        System.out.println("  JavaCard E-Mobility Kiosk — BAO CAO LAN 1 READY");
        System.out.println("  Mo trinh duyet tai: http://localhost:" + server.getAddress().getPort());
        System.out.println("  Nhan Ctrl+C de dung.");
        System.out.println("==================================================================");
    }

    private static final class ApiHandler implements HttpHandler {
        private final CardManager card;
        private final List<Map<String, Object>> fleet;

        ApiHandler(CardManager card) {
            this.card = card;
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
            if ("POST".equals(method) && "/api/card/sample".equals(path)) {
                card.initSampleCard();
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
                card.unblockPin(str(b, "puk", ""), str(b, "newPin", ""));
                return buildState();
            }
            if ("POST".equals(method) && "/api/pin/logout".equals(path)) {
                card.logout();
                return buildState();
            }
            if ("GET".equals(method) && "/api/info".equals(path)) {
                return card.readInfo();
            }
            if ("POST".equals(method) && "/api/info".equals(path)) {
                long t = num(b, "tier", 0L);
                card.saveInfo((int) t, str(b, "customerId", ""), str(b, "fullName", ""),
                        str(b, "dob", ""), str(b, "idNumber", ""));
                return card.readInfo();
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
            Path target = root.resolve(raw.equals("/") ? "index.html" : raw.substring(1)).normalize();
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
