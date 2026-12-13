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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Máy chủ HTTP cục bộ (JDK 8 HttpServer) phục vụ giao diện phần mềm Kiosk & Quầy Quản trị.
 */
public class KioskServerMain {
    public static HttpServer startServer(int port, Path webDir) throws IOException {
        return startServer(port, webDir, Paths.get("data/station-store.json"));
    }

    public static HttpServer startServer(int port, Path webDir, Path storePath) throws IOException {
        final Path webRoot = webDir.toAbsolutePath().normalize();
        final CardManager card = new CardManager();
        final StationStore store = new StationStore(storePath);
        store.resetForNewSession();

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

        ApiHandler(CardManager card, StationStore store) {
            this.card = card;
            this.store = store;
        }

        @Override
        public void handle(HttpExchange ex) throws IOException {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            String side = normalizeSide(ex.getRequestHeaders().getFirst("X-Kiosk-Side"));
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            try {
                Map<String, Object> body = "POST".equals(method) ? readBody(ex) : new LinkedHashMap<String, Object>();
                Object data = dispatch(method, path, body, side);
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

        private static String normalizeSide(String raw) {
            if (raw != null && "admin".equalsIgnoreCase(raw.trim())) {
                return "admin";
            }
            return "customer";
        }

        private Object dispatch(String method, String path, Map<String, Object> b, String side) throws Exception {
            if ("GET".equals(method) && "/api/state".equals(path)) return buildState(side);
            if ("POST".equals(method) && "/api/card/mode".equals(path)) {
                card.setMode(str(b, "mode", "sim"), side);
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/card/connect".equals(path)) {
                card.connect(str(b, "reader", null), side);
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/card/disconnect".equals(path)) {
                card.disconnect(side);
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/card/reset".equals(path)) {
                card.resetBlankCard(side);
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/card/select-sim".equals(path)) {
                String target = str(b, "slotId", "");
                if (target.isEmpty()) target = str(b, "cardUid", "");
                card.selectVirtualCard(target, side);
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/card/sample".equals(path)) {
                Map<String, Object> sampleRec = card.initSampleCard(side);
                store.upsertCard(sampleRec);
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/pin/create".equals(path)) {
                card.createPin(side, str(b, "pin", ""));
                syncCardPinStatusToStore(side);
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/pin/verify".equals(path)) {
                try {
                    card.verifyPin(side, str(b, "pin", ""));
                } finally {
                    syncCardPinStatusToStore(side);
                }
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/pin/change".equals(path)) {
                try {
                    card.changePin(side, str(b, "oldPin", ""), str(b, "newPin", ""));
                } finally {
                    syncCardPinStatusToStore(side);
                }
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/pin/unblock".equals(path)) {
                card.unblockPin(side, str(b, "puk", ""));
                syncCardPinStatusToStore(side);
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/admin/unblock".equals(path)) {
                card.unblockPin(side, str(b, "puk", ""));
                syncCardPinStatusToStore(side);
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("state", buildState(side));
                out.put("admin", buildAdminSnapshot(side));
                return out;
            }
            if ("POST".equals(method) && "/api/pin/logout".equals(path)) {
                card.logout(side);
                return buildState(side);
            }
            if ("GET".equals(method) && "/api/info".equals(path)) {
                return card.readInfo(side);
            }
            if ("POST".equals(method) && "/api/info".equals(path)) {
                String cid = str(b, "customerId", "");
                String name = str(b, "fullName", "");
                String dob = str(b, "dob", "");
                String cccd = str(b, "idNumber", "");
                card.saveInfo(side, cid, name, dob, cccd);
                Map<String, Object> cs = card.getCardStatus(side);
                String uid = str(cs, "cardUid", "");
                store.updateInfo(uid, cid, name, dob, cccd);
                return card.readInfo(side);
            }
            if ("GET".equals(method) && "/api/admin/cards".equals(path)) {
                return buildAdminSnapshot(side);
            }
            if ("POST".equals(method) && "/api/admin/issue".equals(path)) {
                String puk = str(b, "puk", "").trim();
                if (puk.isEmpty()) puk = CardManager.generateRandomPuk();
                int tier = (int) num(b, "tier", 0L);
                String cid = str(b, "customerId", "").trim();
                String name = str(b, "fullName", "").trim();
                String dob = str(b, "dob", "").trim();
                String cccd = str(b, "idNumber", "").trim();

                String uid = card.issueCard(side, puk, tier, cid, name, dob, cccd);
                Map<String, Object> rec = new LinkedHashMap<String, Object>();
                rec.put("cardUid", uid);
                rec.put("puk", puk);
                rec.put("tier", Long.valueOf(tier));
                rec.put("tierName", CardManager.tierName(tier));
                rec.put("customerId", cid);
                rec.put("fullName", name);
                rec.put("dob", dob);
                rec.put("idNumber", cccd);
                rec.put("hasPin", Boolean.FALSE);
                rec.put("pinLocked", Boolean.FALSE);
                rec.put("pinTries", Long.valueOf(3L));
                rec.put("issuedAt", Long.valueOf(System.currentTimeMillis() / 1000L));
                store.upsertCard(rec);

                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("issued", rec);
                out.put("state", buildState(side));
                out.put("admin", buildAdminSnapshot(side));
                return out;
            }
            if ("POST".equals(method) && "/api/admin/tier".equals(path)) {
                int tier = (int) num(b, "tier", 0L);
                String puk = str(b, "puk", "").trim();
                card.setTier(side, tier, puk);
                Map<String, Object> cs = card.getCardStatus(side);
                String uid = str(cs, "cardUid", "");
                store.updateTier(uid, tier, CardManager.tierName(tier));

                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("state", buildState(side));
                out.put("admin", buildAdminSnapshot(side));
                return out;
            }
            if ("GET".equals(method) && "/api/rental".equals(path)) {
                return card.getRentalState(side);
            }
            if ("POST".equals(method) && "/api/rental/rent".equals(path)) {
                String vehId = str(b, "vehicleId", "").trim();
                Map<String, Object> veh = store.findVehicle(vehId);
                if (veh == null) {
                    throw new IllegalArgumentException("Không tìm thấy xe " + vehId + " trong danh sách trạm");
                }
                if (!"available".equals(str(veh, "status", "available"))) {
                    throw new IllegalStateException("Xe " + vehId + " hiện đang được khách hàng khác thuê. Vui lòng chọn xe khác!");
                }
                String expectedBat = str(veh, "batterySerial", "");
                String reqBat = str(b, "batterySerial", "").trim();
                if (!reqBat.isEmpty() && !expectedBat.equals(reqBat)) {
                    throw new IllegalArgumentException("Mã pin không khớp với pin đang lắp trên xe " + vehId);
                }
                // Luôn lấy giờ hệ thống của Server để chống gian lận thời gian thuê
                long nowSec = System.currentTimeMillis() / 1000L;
                Map<String, Object> cs = card.getCardStatus(side);
                String uid = str(cs, "cardUid", "");
                String ownerName = "";
                Map<String, Object> rec = store.findByUid(uid);
                if (rec != null) {
                    ownerName = str(rec, "fullName", "");
                }

                card.rentVehicle(side, vehId, expectedBat, nowSec);
                store.markVehicleRented(vehId, uid, ownerName, nowSec);
                return buildState(side);
            }
            if ("POST".equals(method) && "/api/rental/return".equals(path)) {
                Map<String, Object> before = card.getRentalState(side);
                if (!Boolean.TRUE.equals(before.get("renting"))) {
                    throw new IllegalStateException("Thẻ hiện không có chuyến thuê xe nào đang hoạt động");
                }
                boolean dockLocked = Boolean.TRUE.equals(b.get("dockLocked"));
                if (!dockLocked) {
                    throw new IllegalStateException("Trụ khóa chưa ghi nhận xe đã vào bến. Vui lòng đưa xe vào trụ khóa trước khi trả!");
                }
                String prevVeh = str(before, "vehicleId", "");
                String expectedBat = str(before, "batterySerial", "");
                String dockBat = str(b, "dockBatterySerial", "").trim();
                if (dockBat.isEmpty() || !expectedBat.equals(dockBat)) {
                    throw new IllegalStateException(
                            "Cảm biến hộc pin báo mã pin không khớp! Thẻ ghi nhận " + expectedBat
                                    + ", hộc đọc được " + (dockBat.isEmpty() ? "(trống)" : dockBat) + ".");
                }
                long checkoutTs = ((Number) before.get("checkoutTs")).longValue();
                // Luôn lấy đồng hồ thật của Server (bỏ qua mọi tham số thời gian từ client)
                long nowSec = System.currentTimeMillis() / 1000L;
                long returnTs = Math.max(checkoutTs, nowSec);

                Map<String, Object> receipt = card.returnVehicle(side, returnTs);
                store.markVehicleAvailable(prevVeh);

                receipt.put("vehicleId", prevVeh);
                receipt.put("batterySerial", expectedBat);
                receipt.put("checkoutTs", Long.valueOf(checkoutTs));

                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("receipt", receipt);
                out.put("state", buildState(side));
                return out;
            }
            if ("GET".equals(method) && "/api/traces".equals(path)) return card.getTraces();
            if ("POST".equals(method) && "/api/traces/clear".equals(path)) {
                card.clearTraces();
                return Boolean.TRUE;
            }
            throw new IllegalArgumentException("Unknown API: " + method + " " + path);
        }

        private void syncCardPinStatusToStore(String side) {
            try {
                if (!card.isConnected(side)) return;
                Map<String, Object> cs = card.getCardStatus(side);
                String uid = str(cs, "cardUid", "");
                if (uid.isEmpty()) return;
                boolean hasPin = Boolean.TRUE.equals(cs.get("hasPin"));
                boolean pinLocked = Boolean.TRUE.equals(cs.get("pinLocked"));
                int pinTries = (int) num(cs, "pinTries", 3L);
                store.updatePinStatus(uid, hasPin, pinLocked, pinTries);
            } catch (Exception ignored) {
            }
        }

        private Map<String, Object> buildState(String side) throws Exception {
            boolean connected = card.isConnected(side);
            String busyBy = card.getSelectedSlotBusyBy(side);

            Map<String, Object> st = new LinkedHashMap<String, Object>();
            st.put("side", side);
            st.put("mode", card.getMode(side));
            st.put("connected", Boolean.valueOf(connected));
            st.put("blockedBy", busyBy);
            st.put("selectedSlotBusyBy", busyBy);
            st.put("readers", card.listReaders(side));
            st.put("simCards", card.listVirtualCards(side));
            st.put("activeSlotId", card.getActiveSlotId(side));
            st.put("fleet", store.listFleet());
            if (connected) {
                Map<String, Object> cs = card.getCardStatus(side);
                st.put("card", cs);
                if (Boolean.TRUE.equals(cs.get("authenticated"))) {
                    st.put("info", Boolean.TRUE.equals(cs.get("hasInfo")) ? card.readInfo(side) : null);
                    st.put("rental", card.getRentalState(side));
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

        private Map<String, Object> buildAdminSnapshot(String side) throws Exception {
            String busyBy = card.getSelectedSlotBusyBy(side);
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("blockedBy", busyBy);
            out.put("selectedSlotBusyBy", busyBy);
            String uid = "";
            if (card.isConnected(side)) {
                Map<String, Object> cs = card.getCardStatus(side);
                uid = str(cs, "cardUid", "");
            }
            out.put("currentUid", uid);
            out.put("currentCardRecord", uid.isEmpty() ? null : store.findByUid(uid));
            List<Map<String, Object>> list = store.listCards();
            for (Map<String, Object> rec : list) {
                String recUid = str(rec, "cardUid", "");
                rec.put("inTray", Boolean.valueOf(card.isUidInTray(recUid)));
                rec.put("heldBySide", card.getSlotHolderByUid(recUid));
            }
            out.put("cards", list);
            out.put("fleet", store.listFleet());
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
        if (v != null) {
            try { return Long.parseLong(String.valueOf(v)); } catch (Exception ignored) {}
        }
        return d;
    }
}
