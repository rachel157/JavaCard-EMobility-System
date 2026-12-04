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
 * Kho lưu trữ cục bộ (JSON) cho Quản trị viên tra cứu thẻ đã phát hành theo Card UID (Cách 1).
 */
public class StationStore {
    private final Path filePath;
    private final Map<String, Map<String, Object>> cardsByUid = new LinkedHashMap<String, Map<String, Object>>();

    public StationStore(Path filePath) {
        this.filePath = filePath;
        load();
    }

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        cardsByUid.clear();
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
        } catch (Exception ignored) {
            // Nếu file lỗi định dạng, giữ trạng thái rỗng an toàn thay vì làm sập Kiosk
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
}
