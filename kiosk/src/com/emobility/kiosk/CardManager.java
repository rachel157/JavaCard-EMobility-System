package com.emobility.kiosk;

import com.emobility.applet.EMobilityApplet;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.smartcardio.Card;
import javax.smartcardio.CardChannel;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import javax.smartcardio.TerminalFactory;

/**
 * Lớp giao tiếp thẻ thông minh (hỗ trợ nhiều thẻ ảo jCardSim trong RAM & đầu đọc PC/SC thật).
 */
public class CardManager {
    public static final class ApduError extends Exception {
        public final int sw;
        public ApduError(int sw, String msg) { super(msg); this.sw = sw; }
    }

    private static final class VirtualCardSlot {
        final String slotId;
        final CardSimulator sim;
        String cardUid = "";
        String ownerName = "";
        String tierName = "";

        VirtualCardSlot(String slotId, CardSimulator sim) {
            this.slotId = slotId;
            this.sim = sim;
        }

        String displayLabel() {
            if (cardUid.isEmpty()) {
                return slotId + " · Phôi trắng";
            }
            String shortUid = cardUid.length() > 6 ? cardUid.substring(0, 6) : cardUid;
            if (!ownerName.isEmpty()) {
                return slotId + " · " + ownerName + " (" + tierName + " · " + shortUid + ")";
            }
            return slotId + " · " + cardUid;
        }
    }

    private static final String APPLET_AID_HEX = "454D4F42000101";
    private static final byte[] APPLET_AID_BYTES = { 0x45, 0x4D, 0x4F, 0x42, 0x00, 0x01, 0x01 };
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int MAX_VIRTUAL_SLOTS = 20;

    private String mode = "sim"; // "sim" hoặc "pcsc"
    private final AID simAid = AIDUtil.create(APPLET_AID_HEX);
    private final Map<String, VirtualCardSlot> virtualSlots = new LinkedHashMap<String, VirtualCardSlot>();
    private int nextSlotSeq = 1;
    private VirtualCardSlot activeSlot;
    private boolean simConnected = false;

    private Card pcscCard;
    private CardChannel pcscChannel;
    private String activeReader;

    private final Deque<Map<String, Object>> traces = new ArrayDeque<Map<String, Object>>();

    public CardManager() {
        createFreshBlankSlot();
    }

    private VirtualCardSlot createFreshBlankSlot() {
        while (virtualSlots.size() >= MAX_VIRTUAL_SLOTS) {
            String oldestKey = virtualSlots.keySet().iterator().next();
            if (activeSlot != null && oldestKey.equals(activeSlot.slotId)) break;
            virtualSlots.remove(oldestKey);
        }
        String id = "Thẻ #" + (nextSlotSeq++);
        CardSimulator newSim = new CardSimulator();
        newSim.installApplet(simAid, EMobilityApplet.class);
        VirtualCardSlot slot = new VirtualCardSlot(id, newSim);
        virtualSlots.put(id, slot);
        activeSlot = slot;
        simConnected = false;
        return slot;
    }

    public static String generateRandomPuk() {
        int val = SECURE_RANDOM.nextInt(100_000_000);
        return String.format("%08d", Integer.valueOf(val));
    }

    public synchronized void setMode(String newMode) {
        disconnect();
        this.mode = "pcsc".equalsIgnoreCase(newMode) ? "pcsc" : "sim";
    }

    public synchronized String getMode() { return mode; }

    public synchronized boolean isConnected() {
        return "sim".equals(mode) ? (simConnected && activeSlot != null) : (pcscCard != null && pcscChannel != null);
    }

    public synchronized String getActiveSlotId() {
        return activeSlot == null ? "" : activeSlot.slotId;
    }

    public synchronized boolean isUidInTray(String cardUid) {
        if (cardUid == null || cardUid.isEmpty()) return false;
        for (VirtualCardSlot s : virtualSlots.values()) {
            if (cardUid.equals(s.cardUid)) return true;
        }
        return false;
    }

    public synchronized List<Map<String, Object>> listVirtualCards() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (VirtualCardSlot s : virtualSlots.values()) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("slotId", s.slotId);
            m.put("cardUid", s.cardUid);
            m.put("label", s.displayLabel());
            boolean isActive = activeSlot != null && s.slotId.equals(activeSlot.slotId);
            m.put("active", Boolean.valueOf(isActive));
            m.put("connected", Boolean.valueOf(isActive && simConnected));
            out.add(m);
        }
        return out;
    }

    public synchronized List<String> listReaders() {
        if ("sim".equals(mode)) {
            return Collections.singletonList("jCardSim 3.0.4 Virtual Reader");
        }
        List<String> out = new ArrayList<String>();
        try {
            for (CardTerminal t : TerminalFactory.getDefault().terminals().list()) {
                out.add(t.getName());
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public synchronized void connect(String readerName) throws Exception {
        if ("sim".equals(mode)) {
            if (activeSlot == null) {
                createFreshBlankSlot();
            }
            if (!activeSlot.sim.selectApplet(simAid)) {
                throw new IllegalStateException("Không thể chọn EMobilityApplet trên jCardSim");
            }
            simConnected = true;
            return;
        }
        disconnect();
        List<CardTerminal> terminals = TerminalFactory.getDefault().terminals().list();
        if (terminals.isEmpty()) {
            throw new IllegalStateException("Không tìm thấy đầu đọc thẻ PC/SC nào trên máy tính");
        }
        CardTerminal target = terminals.get(0);
        if (readerName != null && !readerName.isEmpty()) {
            for (CardTerminal t : terminals) {
                if (t.getName().equals(readerName)) { target = t; break; }
            }
        }
        if (!target.isCardPresent()) {
            throw new IllegalStateException("Chưa đặt thẻ lên đầu đọc: " + target.getName());
        }
        pcscCard = target.connect("*");
        pcscChannel = pcscCard.getBasicChannel();
        activeReader = target.getName();
        ResponseAPDU sel = pcscChannel.transmit(new CommandAPDU(0x00, 0xA4, 0x04, 0x00, APPLET_AID_BYTES));
        if (sel.getSW() != 0x9000) {
            disconnect();
            throw new IllegalStateException("Không tìm thấy Applet trên thẻ vật lý (SW=" + String.format("%04X", sel.getSW()) + ")");
        }
    }

    public synchronized void disconnect() {
        if ("sim".equals(mode)) {
            if (simConnected && activeSlot != null) {
                activeSlot.sim.reset();
                simConnected = false;
            }
        } else {
            if (pcscCard != null) {
                try { pcscCard.disconnect(true); } catch (Exception ignored) {}
            }
            pcscCard = null;
            pcscChannel = null;
            activeReader = null;
        }
    }

    /**
     * Lắp phôi thẻ trắng mới để phát hành thêm thẻ (giữ nguyên các thẻ đã phát hành trước đó trong RAM).
     */
    public synchronized void resetBlankCard() throws Exception {
        if ("sim".equals(mode)) {
            if (simConnected && activeSlot != null) {
                activeSlot.sim.reset();
                simConnected = false;
            }
            if (activeSlot != null && activeSlot.cardUid.isEmpty()) {
                // Nếu khe hiện tại vẫn là phôi trắng chưa phát hành, dùng lại khe này để tránh tạo rác nhiều phôi rỗng
                CardSimulator fresh = new CardSimulator();
                fresh.installApplet(simAid, EMobilityApplet.class);
                VirtualCardSlot replacement = new VirtualCardSlot(activeSlot.slotId, fresh);
                virtualSlots.put(activeSlot.slotId, replacement);
                activeSlot = replacement;
            } else {
                createFreshBlankSlot();
            }
            connect(null);
        } else {
            String prev = activeReader;
            disconnect();
            connect(prev);
        }
    }

    /**
     * Chọn cắm một thẻ ảo khác đang nằm trong khay (theo slotId hoặc cardUid).
     */
    public synchronized void selectVirtualCard(String slotIdOrUid) throws Exception {
        VirtualCardSlot target = null;
        if (slotIdOrUid != null && !slotIdOrUid.isEmpty()) {
            target = virtualSlots.get(slotIdOrUid);
            if (target == null) {
                for (VirtualCardSlot s : virtualSlots.values()) {
                    if (slotIdOrUid.equals(s.cardUid)) {
                        target = s;
                        break;
                    }
                }
            }
        }
        if (target == null) {
            throw new IllegalArgumentException("Không tìm thấy thẻ ảo này trong phiên hiện tại");
        }
        setMode("sim");
        disconnect();
        activeSlot = target;
        connect(null);
    }

    public synchronized Map<String, Object> initSampleCard() throws Exception {
        setMode("sim");
        resetBlankCard();
        String puk = generateRandomPuk();
        String cid = "KH-2026-001";
        String name = "Phạm Viết Hùng";
        String dob = "15/07/2004";
        String cccd = "022204001234";
        int tier = 1;
        String uid = issueCard(puk, tier, cid, name, dob, cccd);
        createPin("123456");
        verifyPin("123456");

        Map<String, Object> rec = new LinkedHashMap<String, Object>();
        rec.put("cardUid", uid);
        rec.put("puk", puk);
        rec.put("tier", Long.valueOf(tier));
        rec.put("tierName", tierName(tier));
        rec.put("customerId", cid);
        rec.put("fullName", name);
        rec.put("dob", dob);
        rec.put("idNumber", cccd);
        rec.put("issuedAt", Long.valueOf(System.currentTimeMillis() / 1000L));
        return rec;
    }

    private ResponseAPDU send(String name, CommandAPDU cmd) throws Exception {
        if (!isConnected()) {
            throw new IllegalStateException("Chưa cắm thẻ vào đầu đọc");
        }
        long t0 = System.nanoTime();
        ResponseAPDU resp = "sim".equals(mode) ? activeSlot.sim.transmitCommand(cmd) : pcscChannel.transmit(cmd);
        long ms = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);

        Map<String, Object> tr = new LinkedHashMap<String, Object>();
        tr.put("name", name);
        tr.put("cmdHex", toHex(cmd.getBytes()));
        tr.put("respHex", toHex(resp.getData()));
        tr.put("sw", String.format("%04X", resp.getSW()));
        tr.put("ms", Long.valueOf(ms));
        traces.addFirst(tr);
        while (traces.size() > 40) traces.removeLast();
        return resp;
    }

    private void checkSw(ResponseAPDU r, String op) throws ApduError {
        int sw = r.getSW();
        if (sw == 0x9000) return;
        if ((sw & 0xFFF0) == 0x63C0) {
            throw new ApduError(sw, "Sai mã PIN/PUK! Còn lại " + (sw & 0x0F) + " lần thử.");
        }
        switch (sw) {
            case 0x6982: throw new ApduError(sw, "Chưa xác thực mã PIN (" + op + ").");
            case 0x6983: throw new ApduError(sw, "THẺ ĐÃ BỊ KHÓA do nhập sai quá số lần quy định!");
            case 0x6985: throw new ApduError(sw, "Trạng thái thẻ không hợp lệ (" + op + ").");
            case 0x6A80: throw new ApduError(sw, "Định dạng dữ liệu không hợp lệ (" + op + ").");
            case 0x6A84: throw new ApduError(sw, "Dữ liệu vượt quá kích thước vùng nhớ cho phép trên thẻ.");
            case 0x6A88: throw new ApduError(sw, "Chưa có thông tin cá nhân lưu trên thẻ.");
            default: throw new ApduError(sw, "Lỗi thẻ tại " + op + " (SW=" + String.format("%04X", sw) + ").");
        }
    }

    public synchronized Map<String, Object> getCardStatus() throws Exception {
        ResponseAPDU r = send("GET_STATUS", new CommandAPDU(0x80, 0x01, 0, 0, 256));
        checkSw(r, "GET_STATUS");
        byte[] d = r.getData();
        boolean isIssued = d[0] != 0;
        boolean hasPin = d[1] != 0;
        int pinTries = d[2] & 0xFF;
        boolean validated = d[3] != 0;
        boolean hasInfo = d[4] != 0;
        int tier = d[5] & 0xFF;
        int rentalStatus = d[6] & 0xFF;
        int pukTries = d[7] & 0xFF;
        String cardUid = isIssued ? toCompactHex(d, 8, 8) : "";

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("isIssued", Boolean.valueOf(isIssued));
        m.put("hasPin", Boolean.valueOf(hasPin));
        m.put("pinTries", Long.valueOf(pinTries));
        m.put("pinLocked", Boolean.valueOf(isIssued && hasPin && pinTries == 0));
        m.put("pukTries", Long.valueOf(pukTries));
        m.put("pukLocked", Boolean.valueOf(isIssued && pukTries == 0));
        m.put("authenticated", Boolean.valueOf(validated));
        m.put("hasInfo", Boolean.valueOf(hasInfo));
        m.put("tier", Long.valueOf(tier));
        m.put("tierName", tierName(tier));
        m.put("discountPercent", Long.valueOf(tierDiscount(tier)));
        m.put("rentalStatus", Long.valueOf(rentalStatus));
        m.put("renting", Boolean.valueOf(rentalStatus == 1));
        m.put("cardUid", cardUid);
        return m;
    }

    public synchronized String issueCard(String puk, int tier, String customerId, String fullName, String dob, String idNumber)
            throws Exception {
        validatePuk(puk);
        if (tier < 0 || tier > 2) {
            throw new IllegalArgumentException("Hạng thẻ không hợp lệ (0..2)");
        }
        byte[] infoBytes = packInfoFields(customerId, fullName, dob, idNumber);
        byte[] pukBytes = puk.getBytes(StandardCharsets.US_ASCII);
        byte[] hostSeed = new byte[8];
        SECURE_RANDOM.nextBytes(hostSeed);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(pukBytes.length);
        out.write(pukBytes);
        out.write(tier);
        out.write(infoBytes);
        out.write(hostSeed, 0, hostSeed.length);

        ResponseAPDU r = send("ISSUE_CARD", new CommandAPDU(0x80, 0x02, 0, 0, out.toByteArray(), 256));
        checkSw(r, "ISSUE_CARD");
        byte[] d = r.getData();
        String uid = toCompactHex(d, 0, d.length);
        if ("sim".equals(mode) && activeSlot != null) {
            activeSlot.cardUid = uid;
            activeSlot.ownerName = fullName == null ? "" : fullName.trim();
            activeSlot.tierName = tierName(tier);
        }
        return uid;
    }

    public synchronized void createPin(String pin) throws Exception {
        validatePin(pin);
        ResponseAPDU r = send("CREATE_PIN", new CommandAPDU(0x80, 0x10, 0, 0, pin.getBytes(StandardCharsets.US_ASCII)));
        checkSw(r, "CREATE_PIN");
    }

    public synchronized void verifyPin(String pin) throws Exception {
        validatePin(pin);
        ResponseAPDU r = send("VERIFY_PIN", new CommandAPDU(0x80, 0x11, 0, 0, pin.getBytes(StandardCharsets.US_ASCII)));
        checkSw(r, "VERIFY_PIN");
    }

    public synchronized void changePin(String oldPin, String newPin) throws Exception {
        validatePin(oldPin);
        validatePin(newPin);
        ResponseAPDU r = send("CHANGE_PIN", new CommandAPDU(0x80, 0x12, 0, 0, packTwo(oldPin, newPin)));
        checkSw(r, "CHANGE_PIN");
    }

    public synchronized void unblockPin(String puk) throws Exception {
        validatePuk(puk);
        ResponseAPDU r = send("UNBLOCK_PIN", new CommandAPDU(0x80, 0x13, 0, 0, puk.getBytes(StandardCharsets.US_ASCII)));
        checkSw(r, "UNBLOCK_PIN");
    }

    public synchronized void logout() throws Exception {
        ResponseAPDU r = send("LOGOUT", new CommandAPDU(0x80, 0x03, 0, 0));
        checkSw(r, "LOGOUT");
    }

    public synchronized void saveInfo(String customerId, String fullName, String dob, String idNumber) throws Exception {
        byte[] infoBytes = packInfoFields(customerId, fullName, dob, idNumber);
        ResponseAPDU r = send("SET_INFO", new CommandAPDU(0x80, 0x20, 0, 0, infoBytes));
        checkSw(r, "SET_INFO");
        if ("sim".equals(mode) && activeSlot != null) {
            activeSlot.ownerName = fullName == null ? "" : fullName.trim();
        }
    }

    public synchronized Map<String, Object> readInfo() throws Exception {
        ResponseAPDU r = send("GET_INFO", new CommandAPDU(0x80, 0x21, 0, 0, 256));
        checkSw(r, "GET_INFO");
        byte[] d = r.getData();
        int p = 0;
        int tier = d[p++] & 0xFF;
        int idLen = d[p++] & 0xFF;
        String cid = new String(d, p, idLen, StandardCharsets.UTF_8); p += idLen;
        int nameLen = d[p++] & 0xFF;
        String name = new String(d, p, nameLen, StandardCharsets.UTF_8); p += nameLen;
        int dobLen = d[p++] & 0xFF;
        String dob = new String(d, p, dobLen, StandardCharsets.UTF_8); p += dobLen;
        int cccdLen = d[p++] & 0xFF;
        String cccd = new String(d, p, cccdLen, StandardCharsets.UTF_8);

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("tier", Long.valueOf(tier));
        m.put("tierName", tierName(tier));
        m.put("discountPercent", Long.valueOf(tierDiscount(tier)));
        m.put("customerId", cid);
        m.put("fullName", name);
        m.put("dob", dob);
        m.put("idNumber", cccd);
        return m;
    }

    public synchronized void setTier(int tier, String puk) throws Exception {
        if (tier < 0 || tier > 2) {
            throw new IllegalArgumentException("Hạng thẻ không hợp lệ (0..2)");
        }
        validatePuk(puk);
        byte[] pukB = puk.getBytes(StandardCharsets.US_ASCII);
        byte[] payload = new byte[1 + pukB.length];
        payload[0] = (byte) tier;
        System.arraycopy(pukB, 0, payload, 1, pukB.length);

        ResponseAPDU r = send("SET_TIER", new CommandAPDU(0x80, 0x22, 0, 0, payload));
        checkSw(r, "SET_TIER");
        if ("sim".equals(mode) && activeSlot != null) {
            activeSlot.tierName = tierName(tier);
        }
    }

    public synchronized Map<String, Object> getRentalState() throws Exception {
        ResponseAPDU r = send("GET_RENTAL_STATE", new CommandAPDU(0x80, 0x30, 0, 0, 256));
        checkSw(r, "GET_RENTAL_STATE");
        byte[] d = r.getData();
        int p = 0;
        int status = d[p++] & 0xFF;
        long checkoutTs = readUint32(d, p); p += 4;
        int vehLen = d[p++] & 0xFF;
        String vehId = new String(d, p, vehLen, StandardCharsets.UTF_8); p += vehLen;
        int batLen = d[p++] & 0xFF;
        String batSerial = new String(d, p, batLen, StandardCharsets.UTF_8);

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("status", Long.valueOf(status));
        m.put("renting", Boolean.valueOf(status == 1));
        m.put("checkoutTs", Long.valueOf(checkoutTs));
        m.put("vehicleId", vehId);
        m.put("batterySerial", batSerial);
        return m;
    }

    public synchronized void rentVehicle(String vehicleId, String batterySerial, long checkoutTs) throws Exception {
        byte[] vehB = (vehicleId == null ? "" : vehicleId.trim()).getBytes(StandardCharsets.UTF_8);
        byte[] batB = (batterySerial == null ? "" : batterySerial.trim()).getBytes(StandardCharsets.UTF_8);
        if (vehB.length == 0 || vehB.length > 20) {
            throw new IllegalArgumentException("Mã xe phải từ 1..20 ký tự");
        }
        if (batB.length == 0 || batB.length > 20) {
            throw new IllegalArgumentException("Mã seri pin phải từ 1..20 ký tự");
        }
        if (checkoutTs < 0 || checkoutTs > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("Thời gian nhận xe không hợp lệ");
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUint32(out, checkoutTs);
        out.write(vehB.length); out.write(vehB);
        out.write(batB.length); out.write(batB);

        ResponseAPDU r = send("RENT_VEHICLE", new CommandAPDU(0x80, 0x31, 0, 0, out.toByteArray()));
        checkSw(r, "RENT_VEHICLE");
    }

    public synchronized Map<String, Object> returnVehicle(long returnTs) throws Exception {
        if (returnTs < 0 || returnTs > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("Thời gian trả xe không hợp lệ");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUint32(out, returnTs);

        ResponseAPDU r = send("RETURN_VEHICLE", new CommandAPDU(0x80, 0x33, 0, 0, out.toByteArray(), 256));
        checkSw(r, "RETURN_VEHICLE");
        byte[] d = r.getData();
        int p = 0;
        long durationSec = readUint32(d, p); p += 4;
        long blocks = readUint32(d, p); p += 4;
        int tier = d[p++] & 0xFF;
        int discountPct = d[p++] & 0xFF;
        long grossFee = readUint32(d, p); p += 4;
        long discountAmt = readUint32(d, p); p += 4;
        long finalFee = readUint32(d, p);

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("durationSec", Long.valueOf(durationSec));
        m.put("blocks", Long.valueOf(blocks));
        m.put("tier", Long.valueOf(tier));
        m.put("tierName", tierName(tier));
        m.put("discountPercent", Long.valueOf(discountPct));
        m.put("grossFee", Long.valueOf(grossFee));
        m.put("discountAmount", Long.valueOf(discountAmt));
        m.put("finalFee", Long.valueOf(finalFee));
        m.put("returnTs", Long.valueOf(returnTs));
        return m;
    }

    public synchronized List<Map<String, Object>> getTraces() {
        return new ArrayList<Map<String, Object>>(traces);
    }

    public synchronized void clearTraces() { traces.clear(); }

    private static byte[] packInfoFields(String customerId, String fullName, String dob, String idNumber) {
        byte[] idB = (customerId == null ? "" : customerId).getBytes(StandardCharsets.UTF_8);
        byte[] nameB = (fullName == null ? "" : fullName).getBytes(StandardCharsets.UTF_8);
        byte[] dobB = (dob == null ? "" : dob).getBytes(StandardCharsets.UTF_8);
        byte[] cccdB = (idNumber == null ? "" : idNumber).getBytes(StandardCharsets.UTF_8);

        if (idB.length == 0 || idB.length > 20) throw new IllegalArgumentException("Mã KH phải từ 1..20 byte UTF-8");
        if (nameB.length == 0 || nameB.length > 64) throw new IllegalArgumentException("Họ tên phải từ 1..64 byte UTF-8");
        if (dobB.length == 0 || dobB.length > 12) throw new IllegalArgumentException("Ngày sinh phải từ 1..12 byte");
        if (cccdB.length == 0 || cccdB.length > 20) throw new IllegalArgumentException("CCCD/GPLX phải từ 1..20 byte");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(idB.length); out.write(idB, 0, idB.length);
        out.write(nameB.length); out.write(nameB, 0, nameB.length);
        out.write(dobB.length); out.write(dobB, 0, dobB.length);
        out.write(cccdB.length); out.write(cccdB, 0, cccdB.length);
        return out.toByteArray();
    }

    private static void validatePin(String pin) {
        if (pin == null || !pin.matches("\\d{4,8}")) {
            throw new IllegalArgumentException("Mã PIN phải gồm 4 đến 8 chữ số (0-9)");
        }
    }

    private static void validatePuk(String puk) {
        if (puk == null || !puk.matches("\\d{8}")) {
            throw new IllegalArgumentException("Mã PUK Quản trị phải gồm đúng 8 chữ số");
        }
    }

    private static byte[] packTwo(String a, String b) {
        byte[] aB = a.getBytes(StandardCharsets.US_ASCII);
        byte[] bB = b.getBytes(StandardCharsets.US_ASCII);
        byte[] out = new byte[2 + aB.length + bB.length];
        out[0] = (byte) aB.length;
        System.arraycopy(aB, 0, out, 1, aB.length);
        out[1 + aB.length] = (byte) bB.length;
        System.arraycopy(bB, 0, out, 2 + aB.length, bB.length);
        return out;
    }

    public static String tierName(int t) {
        if (t == 1) return "Vé tháng";
        if (t == 2) return "VIP";
        return "Thường";
    }

    private static int tierDiscount(int t) {
        if (t == 1) return 20;
        if (t == 2) return 40;
        return 0;
    }

    private static void writeUint32(ByteArrayOutputStream out, long v) {
        out.write((int) ((v >>> 24) & 0xFF));
        out.write((int) ((v >>> 16) & 0xFF));
        out.write((int) ((v >>> 8) & 0xFF));
        out.write((int) (v & 0xFF));
    }

    private static long readUint32(byte[] d, int off) {
        return ((long) (d[off] & 0xFF) << 24)
                | ((long) (d[off + 1] & 0xFF) << 16)
                | ((long) (d[off + 2] & 0xFF) << 8)
                | ((long) (d[off + 3] & 0xFF));
    }

    private static String toCompactHex(byte[] data, int off, int len) {
        StringBuilder sb = new StringBuilder(len * 2);
        for (int i = 0; i < len; i++) {
            sb.append(String.format("%02X", data[off + i] & 0xFF));
        }
        return sb.toString();
    }

    private static String toHex(byte[] data) {
        if (data == null || data.length == 0) return "";
        StringBuilder sb = new StringBuilder(data.length * 3);
        for (int i = 0; i < data.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format("%02X", data[i] & 0xFF));
        }
        return sb.toString();
    }
}
