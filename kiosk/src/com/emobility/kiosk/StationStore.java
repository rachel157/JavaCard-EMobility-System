package com.emobility.kiosk;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Kho lưu trữ cục bộ (JSON) cho Quản trị viên tra cứu thẻ đã phát hành theo Card UID
 * và quản lý trạng thái đội xe dùng chung toàn trạm.
 */
public class StationStore {
    private final Path filePath;
    private final Map<String, Map<String, Object>> cardsByUid = new LinkedHashMap<String, Map<String, Object>>();
    private final Map<String, Map<String, Object>> fleetById = new LinkedHashMap<String, Map<String, Object>>();

    public StationStore(Path filePath) {
        this.filePath = filePath;
        load();
    }

    private void initDefaultFleet() {
        fleetById.clear();
        putDefaultVehicle("EV-HN-001", "VinFast Evo200", "BAT-2026-0001", 96);
        putDefaultVehicle("EV-HN-002", "VinFast Feliz S", "BAT-2026-0002", 92);
        putDefaultVehicle("EV-HN-003", "Dat Bike Quantum", "BAT-2026-0003", 89);
        putDefaultVehicle("EV-HN-004", "VinFast Klara S", "BAT-2026-0004", 98);
    }

    private void putDefaultVehicle(String id, String model, String batterySerial, int soc) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("vehicleId", id);
        m.put("model", model);
        m.put("batterySerial", batterySerial);
        m.put("batterySoc", Long.valueOf(soc));
        m.put("status", "available");
        m.put("rentedByUid", "");
        m.put("rentedByName", "");
        m.put("rentedAt", Long.valueOf(0L));
        fleetById.put(id, m);
    }

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        cardsByUid.clear();
        initDefaultFleet();
        if (filePath == null || !Files.exists(filePath)) {
            return;
        }
        try {
            String raw = new String(Files.readAllBytes(filePath), StandardCharsets.UTF_8).trim();
            if (raw.isEmpty()) return;
            Map<String, Object> root = MiniJson.parseObject(raw);
            Object arrObj = root.get("cards");
            if (arrObj instanceof List) {
                for (Object item : (List<Object>) arrObj) {
                    if (item instanceof Map) {
                        Map<String, Object> rec = new LinkedHashMap<String, Object>((Map<String, Object>) item);
                        Object uid = rec.get("cardUid");
                        if (uid != null && !String.valueOf(uid).isEmpty()) {
                            cardsByUid.put(String.valueOf(uid), rec);
                        }
                    }
                }
            }
            Object fleetObj = root.get("fleet");
            if (fleetObj instanceof List) {
                for (Object item : (List<Object>) fleetObj) {
                    if (item instanceof Map) {
                        Map<String, Object> rec = new LinkedHashMap<String, Object>((Map<String, Object>) item);
                        Object vidObj = rec.get("vehicleId");
                        if (vidObj != null) {
                            String vid = String.valueOf(vidObj);
                            if (fleetById.containsKey(vid)) {
                                Map<String, Object> base = fleetById.get(vid);
                                Object st = rec.get("status");
                                base.put("status", "rented".equals(st) ? "rented" : "available");
                                base.put("rentedByUid", rec.get("rentedByUid") == null ? "" : String.valueOf(rec.get("rentedByUid")));
                                base.put("rentedByName", rec.get("rentedByName") == null ? "" : String.valueOf(rec.get("rentedByName")));
                                Object at = rec.get("rentedAt");
                                base.put("rentedAt", at instanceof Number ? Long.valueOf(((Number) at).longValue()) : Long.valueOf(0L));
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Nếu file lỗi định dạng, giữ trạng thái mặc định an toàn thay vì làm sập Kiosk
        }
    }

    private synchronized void save() throws IOException {
        if (filePath == null) return;
        Path parent = filePath.toAbsolutePath().getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("cards", new ArrayList<Map<String, Object>>(cardsByUid.values()));
        root.put("fleet", new ArrayList<Map<String, Object>>(fleetById.values()));
        Files.write(filePath, MiniJson.stringify(root).getBytes(StandardCharsets.UTF_8));
    }

    public synchronized void upsertCard(Map<String, Object> record) throws IOException {
        if (record == null) return;
        Object uidObj = record.get("cardUid");
        if (uidObj == null) return;
        String uid = String.valueOf(uidObj);
        cardsByUid.remove(uid);
        cardsByUid.put(uid, new LinkedHashMap<String, Object>(record));
        save();
    }

    public synchronized void updateTier(String cardUid, int tier, String tierName) throws IOException {
        if (cardUid == null || cardUid.isEmpty()) return;
        Map<String, Object> rec = cardsByUid.get(cardUid);
        if (rec == null) return;
        rec.put("tier", Long.valueOf(tier));
        rec.put("tierName", tierName);
        save();
    }

    public synchronized void updateInfo(String cardUid, String customerId, String fullName, String dob, String idNumber)
            throws IOException {
        if (cardUid == null || cardUid.isEmpty()) return;
        Map<String, Object> rec = cardsByUid.get(cardUid);
        if (rec == null) return;
        rec.put("customerId", customerId);
        rec.put("fullName", fullName);
        rec.put("dob", dob);
        rec.put("idNumber", idNumber);
        save();
    }

    public synchronized void updatePinStatus(String cardUid, boolean hasPin, boolean pinLocked, int pinTries)
            throws IOException {
        if (cardUid == null || cardUid.isEmpty()) return;
        Map<String, Object> rec = cardsByUid.get(cardUid);
        if (rec == null) return;
        rec.put("hasPin", Boolean.valueOf(hasPin));
        rec.put("pinLocked", Boolean.valueOf(pinLocked));
        rec.put("pinTries", Long.valueOf(pinTries));
        save();
    }

    public synchronized Map<String, Object> findByUid(String cardUid) {
        if (cardUid == null || cardUid.isEmpty()) return null;
        Map<String, Object> rec = cardsByUid.get(cardUid);
        return rec == null ? null : new LinkedHashMap<String, Object>(rec);
    }

    public synchronized List<Map<String, Object>> listCards() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> rec : cardsByUid.values()) {
            out.add(new LinkedHashMap<String, Object>(rec));
        }
        Collections.reverse(out);
        return out;
    }

    public synchronized List<Map<String, Object>> listFleet() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> v : fleetById.values()) {
            out.add(new LinkedHashMap<String, Object>(v));
        }
        return out;
    }

    public synchronized Map<String, Object> findVehicle(String vehicleId) {
        if (vehicleId == null || vehicleId.isEmpty()) return null;
        Map<String, Object> v = fleetById.get(vehicleId);
        return v == null ? null : new LinkedHashMap<String, Object>(v);
    }

    public synchronized void markVehicleRented(String vehicleId, String cardUid, String ownerName, long rentedAt)
            throws IOException {
        Map<String, Object> v = fleetById.get(vehicleId);
        if (v == null) return;
        v.put("status", "rented");
        v.put("rentedByUid", cardUid == null ? "" : cardUid);
        v.put("rentedByName", ownerName == null ? "" : ownerName);
        v.put("rentedAt", Long.valueOf(rentedAt));
        save();
    }

    public synchronized void markVehicleAvailable(String vehicleId) throws IOException {
        Map<String, Object> v = fleetById.get(vehicleId);
        if (v == null) return;
        v.put("status", "available");
        v.put("rentedByUid", "");
        v.put("rentedByName", "");
        v.put("rentedAt", Long.valueOf(0L));
        save();
    }

    /**
     * Dọn sạch các bản ghi thẻ phiên cũ và đặt lại toàn bộ đội xe về trạng thái Sẵn sàng khi khởi động phiên mới.
     */
    public synchronized void resetForNewSession() throws IOException {
        cardsByUid.clear();
        initDefaultFleet();
        save();
    }
}
