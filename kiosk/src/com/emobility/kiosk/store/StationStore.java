package com.emobility.kiosk.store;

import com.emobility.kiosk.api.MiniJson;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Local JSON persistence for Kiosk station state:
 * - Registered issued cards' RSA-1024 Public Keys (indexed by cardUid hex)
 * - Simulated e-bike fleet & battery swap cabinet slots
 */
public class StationStore {
    private final Path storePath;
    private Map<String, Object> root;

    public StationStore(Path storePath) throws IOException {
        this.storePath = storePath;
        loadOrInit();
    }

    @SuppressWarnings("unchecked")
    private synchronized void loadOrInit() throws IOException {
        if (Files.exists(storePath)) {
            String raw = new String(Files.readAllBytes(storePath), StandardCharsets.UTF_8);
            if (!raw.trim().isEmpty()) {
                this.root = MiniJson.parseObject(raw);
                ensureDefaults();
                return;
            }
        }
        this.root = new LinkedHashMap<String, Object>();
        ensureDefaults();
        persist();
    }

    @SuppressWarnings("unchecked")
    private void ensureDefaults() {
        if (!(root.get("publicKeys") instanceof Map)) {
            root.put("publicKeys", new LinkedHashMap<String, Object>());
        }
        if (!(root.get("vehicles") instanceof List) || ((List<?>) root.get("vehicles")).isEmpty()) {
            root.put("vehicles", defaultVehicles());
        }
        if (!(root.get("batteries") instanceof List) || ((List<?>) root.get("batteries")).isEmpty()) {
            root.put("batteries", defaultBatteries());
        }
    }

    private List<Object> defaultVehicles() {
        List<Object> list = new ArrayList<Object>();
        list.add(makeVehicle("EV-HN-001", "VinFast Evo200 Lite", "BAT-2026-0001", 96, "AVAILABLE", null));
        list.add(makeVehicle("EV-HN-002", "VinFast Feliz S", "BAT-2026-0002", 92, "AVAILABLE", null));
        list.add(makeVehicle("EV-HN-003", "Dat Bike Quantum", "BAT-2026-0003", 89, "AVAILABLE", null));
        list.add(makeVehicle("EV-HN-004", "Yadea VoltGuard", "BAT-2026-0004", 100, "AVAILABLE", null));
        list.add(makeVehicle("EV-HN-005", "Selex Camel 2", "BAT-2026-0005", 94, "AVAILABLE", null));
        return list;
    }

    private List<Object> defaultBatteries() {
        List<Object> list = new ArrayList<Object>();
        list.add(makeBattery("BAT-2026-0006", "Slot A1", 100, "READY"));
        list.add(makeBattery("BAT-2026-0007", "Slot A2", 98, "READY"));
        list.add(makeBattery("BAT-2026-0008", "Slot A3", 95, "READY"));
        list.add(makeBattery("BAT-2026-0009", "Slot B1", 100, "READY"));
        list.add(makeBattery("BAT-2026-0010", "Slot B2", 97, "READY"));
        list.add(makeBattery("BAT-2026-0011", "Slot B3", 91, "READY"));
        return list;
    }

    private Map<String, Object> makeVehicle(String id, String model, String bat, int soc, String status, String rentedBy) {
        Map<String, Object> v = new LinkedHashMap<String, Object>();
        v.put("vehicleId", id);
        v.put("model", model);
        v.put("batterySerial", bat);
        v.put("batterySoc", Long.valueOf(soc));
        v.put("status", status);
        v.put("rentedBy", rentedBy);
        return v;
    }

    private Map<String, Object> makeBattery(String serial, String slot, int soc, String status) {
        Map<String, Object> b = new LinkedHashMap<String, Object>();
        b.put("serial", serial);
        b.put("slot", slot);
        b.put("soc", Long.valueOf(soc));
        b.put("status", status);
        return b;
    }

    private void persist() throws IOException {
        Path parent = storePath.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        Files.write(storePath, MiniJson.stringify(root).getBytes(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    public synchronized void savePublicKey(String cardUidHex, String modulusHex, String exponentHex, String label) throws IOException {
        Map<String, Object> keys = (Map<String, Object>) root.get("publicKeys");
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("modulusHex", modulusHex);
        entry.put("exponentHex", exponentHex);
        entry.put("label", label);
        entry.put("registeredAt", Long.valueOf(System.currentTimeMillis() / 1000L));
        keys.put(cardUidHex.toUpperCase(), entry);
        persist();
    }

    @SuppressWarnings("unchecked")
    public synchronized RSAPublicKey getPublicKey(String cardUidHex) {
        if (cardUidHex == null) return null;
        Map<String, Object> keys = (Map<String, Object>) root.get("publicKeys");
        Object raw = keys.get(cardUidHex.toUpperCase());
        if (!(raw instanceof Map)) {
            return null;
        }
        Map<String, Object> entry = (Map<String, Object>) raw;
        try {
            BigInteger mod = new BigInteger((String) entry.get("modulusHex"), 16);
            BigInteger exp = new BigInteger((String) entry.get("exponentHex"), 16);
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(mod, exp));
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> findVehicle(String vehicleId) {
        List<Object> vehicles = (List<Object>) root.get("vehicles");
        for (Object o : vehicles) {
            Map<String, Object> v = (Map<String, Object>) o;
            if (vehicleId.equals(v.get("vehicleId"))) {
                return v;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public synchronized void markVehicleRented(String vehicleId, String cardUidHex) throws IOException {
        Map<String, Object> v = findVehicle(vehicleId);
        if (v != null) {
            v.put("status", "RENTED");
            v.put("rentedBy", cardUidHex);
            persist();
        }
    }

    @SuppressWarnings("unchecked")
    public synchronized void markVehicleReturned(String vehicleId, String currentBatterySerial) throws IOException {
        Map<String, Object> v = findVehicle(vehicleId);
        if (v != null) {
            v.put("status", "AVAILABLE");
            v.put("rentedBy", null);
            if (currentBatterySerial != null && !currentBatterySerial.isEmpty()) {
                v.put("batterySerial", currentBatterySerial);
            }
            persist();
        }
    }

    @SuppressWarnings("unchecked")
    public synchronized void swapCabinetBattery(String vehicleId, String returnedSerial, int returnedSoc, String newSerial) throws IOException {
        List<Object> bats = (List<Object>) root.get("batteries");
        for (Object o : bats) {
            Map<String, Object> b = (Map<String, Object>) o;
            if (newSerial.equals(b.get("serial"))) {
                b.put("serial", returnedSerial);
                b.put("soc", Long.valueOf(returnedSoc));
                b.put("status", "CHARGING");
                break;
            }
        }
        if (vehicleId != null) {
            Map<String, Object> v = findVehicle(vehicleId);
            if (v != null) {
                v.put("batterySerial", newSerial);
                v.put("batterySoc", Long.valueOf(100L));
            }
        }
        persist();
    }

    public synchronized void resetDemoInventory() throws IOException {
        root.put("vehicles", defaultVehicles());
        root.put("batteries", defaultBatteries());
        persist();
    }

    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> getInventorySnapshot() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("vehicles", root.get("vehicles"));
        out.put("batteries", root.get("batteries"));
        Map<String, Object> keys = (Map<String, Object>) root.get("publicKeys");
        out.put("registeredCardCount", Long.valueOf(keys.size()));
        return out;
    }
}
