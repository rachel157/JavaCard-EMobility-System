package com.emobility.kiosk.api;

import com.emobility.kiosk.client.EMobilityCardClient;
import com.emobility.kiosk.store.StationStore;
import com.emobility.kiosk.transport.CardTransport;
import com.emobility.kiosk.transport.JCardSimTransport;
import com.emobility.kiosk.transport.PcscCardTransport;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * REST JSON API handler for the offline Web Kiosk.
 * Serializes smart card channel operations on a single monitor to prevent APDU interleaving.
 */
public class KioskApiHandler implements HttpHandler {
    private final JCardSimTransport simTransport;
    private final PcscCardTransport pcscTransport;
    private final EMobilityCardClient client;
    private final StationStore store;
    private final Object cardLock = new Object();

    public KioskApiHandler(JCardSimTransport simTransport, PcscCardTransport pcscTransport,
                           EMobilityCardClient client, StationStore store) {
        this.simTransport = simTransport;
        this.pcscTransport = pcscTransport;
        this.client = client;
        this.store = store;
    }

    @Override
    public void handle(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();
        ex.getResponseHeaders().set("Cache-Control", "no-store");

        if ("OPTIONS".equalsIgnoreCase(method)) {
            ex.sendResponseHeaders(204, -1);
            return;
        }

        try {
            if ("GET".equals(method) && "/api/avatar".equals(path)) {
                handleGetAvatarBinary(ex);
                return;
            }

            Map<String, Object> body = "POST".equals(method) ? readJsonBody(ex) : new LinkedHashMap<String, Object>();
            Object data;
            synchronized (cardLock) {
                data = dispatch(method, path, body);
            }
            Map<String, Object> envelope = new LinkedHashMap<String, Object>();
            envelope.put("ok", Boolean.TRUE);
            envelope.put("data", data);
            sendJson(ex, 200, envelope);
        } catch (EMobilityCardClient.CardApduException e) {
            Map<String, Object> err = new LinkedHashMap<String, Object>();
            err.put("ok", Boolean.FALSE);
            err.put("error", e.getMessage());
            err.put("sw", String.format("%04X", e.sw));
            sendJson(ex, 400, err);
        } catch (IllegalArgumentException | IllegalStateException e) {
            Map<String, Object> err = new LinkedHashMap<String, Object>();
            err.put("ok", Boolean.FALSE);
            err.put("error", e.getMessage());
            sendJson(ex, 400, err);
        } catch (Exception e) {
            Map<String, Object> err = new LinkedHashMap<String, Object>();
            err.put("ok", Boolean.FALSE);
            err.put("error", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            sendJson(ex, 500, err);
        }
    }

    private void handleGetAvatarBinary(HttpExchange ex) throws Exception {
        byte[] img;
        synchronized (cardLock) {
            if (!client.getTransport().isConnected()) {
                sendText(ex, 404, "Card not connected");
                return;
            }
            img = client.downloadAvatar();
        }
        if (img == null || img.length == 0) {
            sendText(ex, 404, "No avatar stored");
            return;
        }
        ex.getResponseHeaders().set("Content-Type", "image/jpeg");
        ex.sendResponseHeaders(200, img.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(img);
        }
    }

    private Object dispatch(String method, String path, Map<String, Object> body) throws Exception {
        CardTransport tr = client.getTransport();

        if ("GET".equals(method) && "/api/system/state".equals(path)) {
            return buildSystemState();
        }
        if ("POST".equals(method) && "/api/card/mode".equals(path)) {
            String mode = str(body, "mode", "sim");
            tr.disconnect();
            if ("pcsc".equalsIgnoreCase(mode)) {
                client.setTransport(pcscTransport);
            } else {
                client.setTransport(simTransport);
            }
            return buildSystemState();
        }
        if ("POST".equals(method) && "/api/card/connect".equals(path)) {
            String reader = str(body, "reader", null);
            tr.connect(reader);
            return buildSystemState();
        }
        if ("POST".equals(method) && "/api/card/disconnect".equals(path)) {
            tr.disconnect();
            return buildSystemState();
        }
        if ("POST".equals(method) && "/api/card/reset".equals(path)) {
            tr.resetCard();
            return buildSystemState();
        }
        if ("POST".equals(method) && "/api/card/quick-sample".equals(path)) {
            if (!"sim".equals(tr.getMode())) {
                tr.disconnect();
                client.setTransport(simTransport);
            }
            long tierVal = num(body, "tier", 1L);
            if (tierVal < 0L || tierVal > 2L) throw new IllegalArgumentException("Phân hạng thẻ không hợp lệ (0..2)");
            Map<String, Object> res = client.issueQuickSampleCard((int) tierVal);
            res.put("systemState", buildSystemState());
            return res;
        }
        if ("GET".equals(method) && "/api/apdu/traces".equals(path)) {
            return client.getTraces();
        }
        if ("POST".equals(method) && "/api/apdu/clear".equals(path)) {
            client.clearTraces();
            return Boolean.TRUE;
        }
        if ("POST".equals(method) && "/api/auth/verify-pin".equals(path)) {
            client.verifyPin(str(body, "pin", ""));
            return buildSystemState();
        }
        if ("POST".equals(method) && "/api/auth/verify-puk".equals(path)) {
            client.verifyPuk(str(body, "puk", ""));
            return buildSystemState();
        }
        if ("POST".equals(method) && "/api/auth/change-pin".equals(path)) {
            return client.changePin(str(body, "oldPin", ""), str(body, "newPin", ""));
        }
        if ("POST".equals(method) && "/api/auth/unblock-puk".equals(path)) {
            client.unblockPuk(str(body, "puk", ""), str(body, "newPin", ""));
            return buildSystemState();
        }
        if ("POST".equals(method) && "/api/auth/logout".equals(path)) {
            client.logout();
            return buildSystemState();
        }
        if ("POST".equals(method) && "/api/admin/issue".equals(path)) {
            boolean resetSim = bool(body, "resetSimulator", false);
            if (resetSim && "sim".equals(tr.getMode())) {
                tr.resetCard();
            } else if (!tr.isConnected()) {
                tr.connect(null);
            }
            long tierVal = num(body, "tier", 0L);
            if (tierVal < 0L || tierVal > 2L) throw new IllegalArgumentException("Phân hạng thẻ không hợp lệ (0..2)");
            int tier = (int) tierVal;
            String pin = str(body, "pin", "");
            String puk = str(body, "puk", "");
            String cid = str(body, "customerId", "");
            String name = str(body, "fullName", "");
            String dob = str(body, "dob", "");
            String idNum = str(body, "idNumber", "");
            byte[] avatar = decodeBase64Image(str(body, "avatarBase64", null));
            if (avatar == null && bool(body, "useDefaultAvatar", false)) {
                avatar = EMobilityCardClient.generateSamplePortraitJpeg(cid);
            }
            Map<String, Object> issued = client.issueCard(tier, pin, puk, cid, name, dob, idNum, avatar);
            issued.put("systemState", buildSystemState());
            return issued;
        }
        if ("POST".equals(method) && "/api/admin/tier".equals(path)) {
            long tierVal = num(body, "tier", -1L);
            if (tierVal < 0L || tierVal > 2L) throw new IllegalArgumentException("Phân hạng thẻ không hợp lệ (0..2)");
            client.setTier((int) tierVal);
            return buildSystemState();
        }
        if ("GET".equals(method) && "/api/profile".equals(path)) {
            return client.getProfile();
        }
        if ("POST".equals(method) && "/api/profile".equals(path)) {
            client.setProfile(
                    str(body, "customerId", ""),
                    str(body, "fullName", ""),
                    str(body, "dob", ""),
                    str(body, "idNumber", ""));
            return client.getProfile();
        }
        if ("POST".equals(method) && "/api/avatar".equals(path)) {
            byte[] avatar = decodeBase64Image(str(body, "avatarBase64", null));
            if (avatar == null || avatar.length == 0) {
                throw new IllegalArgumentException("Chưa chọn ảnh chân dung hợp lệ");
            }
            client.uploadAvatar(avatar);
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("bytesUploaded", Long.valueOf(avatar.length));
            return out;
        }
        if ("GET".equals(method) && "/api/crypto/proof".equals(path)) {
            return client.getCryptoProof();
        }
        if ("GET".equals(method) && "/api/station/inventory".equals(path)) {
            return store.getInventorySnapshot();
        }
        if ("POST".equals(method) && "/api/station/reset-inventory".equals(path)) {
            store.resetDemoInventory();
            return store.getInventorySnapshot();
        }
        if ("POST".equals(method) && "/api/mobility/rent".equals(path)) {
            String vehicleId = str(body, "vehicleId", "");
            String batSerial = str(body, "batterySerial", null);
            if (batSerial == null || batSerial.isEmpty()) {
                Map<String, Object> veh = store.findVehicle(vehicleId);
                if (veh == null) {
                    throw new IllegalArgumentException("Không tìm thấy mã xe: " + vehicleId);
                }
                batSerial = (String) veh.get("batterySerial");
            }
            return client.rentVehicle(vehicleId, batSerial);
        }
        if ("POST".equals(method) && "/api/mobility/swap-battery".equals(path)) {
            String returnedSerial = str(body, "returnedSerial", "");
            long socVal = num(body, "returnedSoc", -1L);
            if (socVal < 0L || socVal > 100L) throw new IllegalArgumentException("Dung lượng pin trả lại (SoC) phải từ 0..100%");
            String newSerial = str(body, "newSerial", "");
            return client.swapBattery(returnedSerial, (int) socVal, newSerial);
        }
        if ("POST".equals(method) && "/api/mobility/return".equals(path)) {
            long simMinutes = num(body, "simulatedMinutes", -1L);
            long simSec = (simMinutes >= 0L) ? (simMinutes * 60L) : -1L;
            boolean simAbort = bool(body, "simulateAbort", false);
            return client.returnVehicle(simSec, simAbort);
        }
        if ("POST".equals(method) && "/api/wallet/topup".equals(path)) {
            long amount = num(body, "amount", 0L);
            boolean simAbort = bool(body, "simulateAbort", false);
            return client.topUp(amount, simAbort);
        }
        if ("POST".equals(method) && "/api/wallet/redeem".equals(path)) {
            long pts = num(body, "points", 0L);
            return client.redeemPoints(pts);
        }
        if ("GET".equals(method) && "/api/wallet/logs".equals(path)) {
            return client.getTxLogs();
        }

        throw new IllegalArgumentException("Không tìm thấy endpoint API: " + method + " " + path);
    }

    private Map<String, Object> buildSystemState() throws Exception {
        CardTransport tr = client.getTransport();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("mode", tr.getMode());
        out.put("connected", Boolean.valueOf(tr.isConnected()));
        out.put("activeReader", tr.getActiveReader());
        out.put("readers", tr.listReaders());
        out.put("inventory", store.getInventorySnapshot());

        if (tr.isConnected()) {
            Map<String, Object> status = client.getCardStatus();
            out.put("cardStatus", status);
            if (Boolean.TRUE.equals(status.get("userAuthenticated"))) {
                out.put("rentalState", client.getRentalState());
            } else {
                out.put("rentalState", null);
            }
        } else {
            out.put("cardStatus", null);
            out.put("rentalState", null);
        }
        return out;
    }

    private static byte[] decodeBase64Image(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String clean = raw.trim();
        int comma = clean.indexOf(',');
        if (comma >= 0 && clean.substring(0, comma).contains("base64")) {
            clean = clean.substring(comma + 1);
        }
        return Base64.getDecoder().decode(clean);
    }

    private static Map<String, Object> readJsonBody(HttpExchange ex) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (InputStream is = ex.getRequestBody()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
        }
        String text = new String(baos.toByteArray(), StandardCharsets.UTF_8).trim();
        if (text.isEmpty()) {
            return new LinkedHashMap<String, Object>();
        }
        return MiniJson.parseObject(text);
    }

    private static String str(Map<String, Object> map, String key, String def) {
        Object v = map.get(key);
        return v == null ? def : String.valueOf(v);
    }

    private static long num(Map<String, Object> map, String key, long def) {
        Object v = map.get(key);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String && !((String) v).trim().isEmpty()) {
            return Long.parseLong(((String) v).trim());
        }
        return def;
    }

    private static boolean bool(Map<String, Object> map, String key, boolean def) {
        Object v = map.get(key);
        if (v instanceof Boolean) return ((Boolean) v).booleanValue();
        if (v instanceof String) return Boolean.parseBoolean((String) v);
        return def;
    }

    private static void sendJson(HttpExchange ex, int status, Object obj) throws IOException {
        byte[] bytes = MiniJson.stringify(obj).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendText(HttpExchange ex, int status, String msg) throws IOException {
        byte[] bytes = msg.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
