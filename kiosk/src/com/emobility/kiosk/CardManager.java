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
 * Lớp giao tiếp thẻ thông minh với 2 khe đọc độc lập (Khách hàng & Quản trị viên),
 * dùng chung khay thẻ ảo jCardSim trong RAM và khóa độc quyền theo từng thẻ.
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
        String holderSide = "none"; // "none" | "customer" | "admin"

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

    private static final class ReaderContext {
        final String side; // "customer" | "admin"
        String mode = "sim"; // "sim" | "pcsc"
        VirtualCardSlot selectedSlot;
        boolean simConnected = false;
        Card pcscCard;
        CardChannel pcscChannel;
        String activeReader;

        ReaderContext(String side) {
            this.side = side;
        }

        boolean isConnected() {
            if ("sim".equals(mode)) {
                return simConnected && selectedSlot != null && side.equals(selectedSlot.holderSide);
            }
            return pcscCard != null && pcscChannel != null;
        }
    }

    private static final String APPLET_AID_HEX = "454D4F42000101";
    private static final byte[] APPLET_AID_BYTES = { 0x45, 0x4D, 0x4F, 0x42, 0x00, 0x01, 0x01 };
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int MAX_VIRTUAL_SLOTS = 20;

    private final AID simAid = AIDUtil.create(APPLET_AID_HEX);
    private final Map<String, VirtualCardSlot> virtualSlots = new LinkedHashMap<String, VirtualCardSlot>();
    private final Map<String, ReaderContext> contexts = new LinkedHashMap<String, ReaderContext>();
    private int nextSlotSeq = 1;

    private final Deque<Map<String, Object>> traces = new ArrayDeque<Map<String, Object>>();

    public CardManager() {
        ReaderContext cust = new ReaderContext("customer");
        ReaderContext adm = new ReaderContext("admin");
        contexts.put("customer", cust);
        contexts.put("admin", adm);

        VirtualCardSlot first = createFreshBlankSlot();
        cust.selectedSlot = first;
        adm.selectedSlot = first;
    }

    private static String resolveSide(String side) {
        return "admin".equalsIgnoreCase(side) ? "admin" : "customer";
    }

    private static String sideLabel(String side) {
        return "admin".equals(side) ? "Quầy Quản trị viên" : "Trạm Khách hàng";
    }

    private ReaderContext ctxOf(String side) {
        return contexts.get(resolveSide(side));
    }

    private ReaderContext otherCtx(String side) {
        return "admin".equals(resolveSide(side)) ? contexts.get("customer") : contexts.get("admin");
    }

    private VirtualCardSlot createFreshBlankSlot() {
        while (virtualSlots.size() >= MAX_VIRTUAL_SLOTS) {
            String candidate = null;
            for (VirtualCardSlot s : virtualSlots.values()) {
                if ("none".equals(s.holderSide)
                        && contexts.get("customer").selectedSlot != s
                        && contexts.get("admin").selectedSlot != s) {
                    candidate = s.slotId;
                    break;
                }
            }
            if (candidate == null) break;
            virtualSlots.remove(candidate);
        }
        String id = "Thẻ #" + (nextSlotSeq++);
        CardSimulator newSim = new CardSimulator();
        newSim.installApplet(simAid, EMobilityApplet.class);
        VirtualCardSlot slot = new VirtualCardSlot(id, newSim);
        virtualSlots.put(id, slot);
        return slot;
    }

    public static String generateRandomPuk() {
        int val = SECURE_RANDOM.nextInt(100_000_000);
        return String.format("%08d", Integer.valueOf(val));
    }

    public synchronized void setMode(String newMode) {
        setMode(newMode, null);
    }

    public synchronized void setMode(String newMode, String side) {
        ReaderContext ctx = ctxOf(side);
        disconnect(side);
        ctx.mode = "pcsc".equalsIgnoreCase(newMode) ? "pcsc" : "sim";
    }

    public synchronized String getMode() {
        return getMode(null);
    }

    public synchronized String getMode(String side) {
        return ctxOf(side).mode;
    }

    public synchronized boolean isConnected() {
        return isConnected(null);
    }

    public synchronized boolean isConnected(String side) {
        return ctxOf(side).isConnected();
    }

    public synchronized String getActiveSlotId() {
        return getActiveSlotId(null);
    }

    public synchronized String getActiveSlotId(String side) {
        ReaderContext ctx = ctxOf(side);
        return ctx.selectedSlot == null ? "" : ctx.selectedSlot.slotId;
    }

    public synchronized String getSelectedSlotBusyBy(String side) {
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode)) {
            if (ctx.selectedSlot != null
                    && !"none".equals(ctx.selectedSlot.holderSide)
                    && !ctx.side.equals(ctx.selectedSlot.holderSide)) {
                return ctx.selectedSlot.holderSide;
            }
            return "";
        }
        ReaderContext other = otherCtx(side);
        if ("pcsc".equals(other.mode) && other.isConnected()) {
            List<String> readers = listReaders(side);
            if (readers.size() <= 1) {
                return other.side;
            }
        }
        return "";
    }

    public synchronized String getSlotHolderByUid(String cardUid) {
        if (cardUid == null || cardUid.isEmpty()) return "none";
        for (VirtualCardSlot s : virtualSlots.values()) {
            if (cardUid.equals(s.cardUid)) {
                return s.holderSide;
            }
        }
        return "none";
    }

    public synchronized boolean isUidInTray(String cardUid) {
        if (cardUid == null || cardUid.isEmpty()) return false;
        for (VirtualCardSlot s : virtualSlots.values()) {
            if (cardUid.equals(s.cardUid)) return true;
        }
        return false;
    }

    public synchronized List<Map<String, Object>> listVirtualCards() {
        return listVirtualCards(null);
    }

    public synchronized List<Map<String, Object>> listVirtualCards(String side) {
        ReaderContext ctx = ctxOf(side);
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (VirtualCardSlot s : virtualSlots.values()) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            boolean isSelected = ctx.selectedSlot != null && s.slotId.equals(ctx.selectedSlot.slotId);
            boolean isConnHere = isSelected && ctx.simConnected && ctx.side.equals(s.holderSide);
            boolean busyByOther = !"none".equals(s.holderSide) && !ctx.side.equals(s.holderSide);
            String label = s.displayLabel();
            if (busyByOther) {
                label = label + " (Đang cắm ở " + ("admin".equals(s.holderSide) ? "Admin" : "Khách hàng") + ")";
            }
            m.put("slotId", s.slotId);
            m.put("cardUid", s.cardUid);
            m.put("label", label);
            m.put("active", Boolean.valueOf(isSelected));
            m.put("connected", Boolean.valueOf(isConnHere));
            m.put("holderSide", s.holderSide);
            m.put("busyByOther", Boolean.valueOf(busyByOther));
            out.add(m);
        }
        return out;
    }

    public synchronized List<String> listReaders() {
        return listReaders(null);
    }

    public synchronized List<String> listReaders(String side) {
        if ("sim".equals(ctxOf(side).mode)) {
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
        connect(readerName, null);
    }

    public synchronized void connect(String readerName, String side) throws Exception {
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode)) {
            if (ctx.selectedSlot == null) {
                VirtualCardSlot free = findFirstFreeSlot();
                ctx.selectedSlot = (free != null) ? free : createFreshBlankSlot();
            }
            if (!"none".equals(ctx.selectedSlot.holderSide) && !ctx.side.equals(ctx.selectedSlot.holderSide)) {
                throw new IllegalStateException(
                        "Thẻ " + ctx.selectedSlot.slotId + " đang được cắm tại " + sideLabel(ctx.selectedSlot.holderSide)
                                + ". Vui lòng chọn thẻ khác hoặc rút thẻ bên đó trước!");
            }
            if (!ctx.selectedSlot.sim.selectApplet(simAid)) {
                throw new IllegalStateException("Không thể chọn EMobilityApplet trên jCardSim");
            }
            ctx.simConnected = true;
            ctx.selectedSlot.holderSide = ctx.side;
            return;
        }
        disconnect(side);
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
        ReaderContext other = otherCtx(side);
        if ("pcsc".equals(other.mode) && other.isConnected() && target.getName().equals(other.activeReader)) {
            throw new IllegalStateException(
                    "Đầu đọc " + target.getName() + " đang được sử dụng tại " + sideLabel(other.side)
                            + ". Vui lòng rút thẻ bên đó trước!");
        }
        if (!target.isCardPresent()) {
            throw new IllegalStateException("Chưa đặt thẻ lên đầu đọc: " + target.getName());
        }
        ctx.pcscCard = target.connect("*");
        ctx.pcscChannel = ctx.pcscCard.getBasicChannel();
        ctx.activeReader = target.getName();
        ResponseAPDU sel = ctx.pcscChannel.transmit(new CommandAPDU(0x00, 0xA4, 0x04, 0x00, APPLET_AID_BYTES));
        if (sel.getSW() != 0x9000) {
            disconnect(side);
            throw new IllegalStateException("Không tìm thấy Applet trên thẻ vật lý (SW=" + String.format("%04X", sel.getSW()) + ")");
        }
    }

    private VirtualCardSlot findFirstFreeSlot() {
        for (VirtualCardSlot s : virtualSlots.values()) {
            if ("none".equals(s.holderSide)) return s;
        }
        return null;
    }

    public synchronized void disconnect() {
        disconnect(null);
    }

    public synchronized void disconnect(String side) {
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode)) {
            if (ctx.simConnected && ctx.selectedSlot != null) {
                if (ctx.side.equals(ctx.selectedSlot.holderSide)) {
                    ctx.selectedSlot.sim.reset();
                    ctx.selectedSlot.holderSide = "none";
                }
                ctx.simConnected = false;
            }
        } else {
            if (ctx.pcscCard != null) {
                try { ctx.pcscCard.disconnect(true); } catch (Exception ignored) {}
            }
            ctx.pcscCard = null;
            ctx.pcscChannel = null;
            ctx.activeReader = null;
        }
    }

    /**
     * Lắp phôi thẻ trắng mới trên khe đọc của phía gọi (không ảnh hưởng thẻ đang cắm ở phía còn lại).
     */
    public synchronized void resetBlankCard() throws Exception {
        resetBlankCard(null);
    }

    public synchronized void resetBlankCard(String side) throws Exception {
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode)) {
            disconnect(side);
            if (ctx.selectedSlot != null
                    && ctx.selectedSlot.cardUid.isEmpty()
                    && "none".equals(ctx.selectedSlot.holderSide)) {
                CardSimulator fresh = new CardSimulator();
                fresh.installApplet(simAid, EMobilityApplet.class);
                VirtualCardSlot oldSlot = ctx.selectedSlot;
                VirtualCardSlot replacement = new VirtualCardSlot(oldSlot.slotId, fresh);
                virtualSlots.put(oldSlot.slotId, replacement);
                ctx.selectedSlot = replacement;
                ReaderContext other = otherCtx(side);
                if (other.selectedSlot == oldSlot) {
                    other.selectedSlot = replacement;
                }
            } else {
                ctx.selectedSlot = createFreshBlankSlot();
            }
            connect(null, side);
        } else {
            String prev = ctx.activeReader;
            disconnect(side);
            connect(prev, side);
        }
    }

    /**
     * Chọn cắm một thẻ ảo trong khay vào khe đọc của phía gọi (theo slotId hoặc cardUid).
     */
    public synchronized void selectVirtualCard(String slotIdOrUid) throws Exception {
        selectVirtualCard(slotIdOrUid, null);
    }

    public synchronized void selectVirtualCard(String slotIdOrUid, String side) throws Exception {
        ReaderContext ctx = ctxOf(side);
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
        if (!"none".equals(target.holderSide) && !ctx.side.equals(target.holderSide)) {
            throw new IllegalStateException(
                    "Thẻ " + target.slotId + " đang được cắm tại " + sideLabel(target.holderSide)
                            + ". Vui lòng chọn thẻ khác hoặc rút thẻ bên đó trước!");
        }
        setMode("sim", side);
        disconnect(side);
        ctx.selectedSlot = target;
        connect(null, side);
    }

    public synchronized Map<String, Object> initSampleCard() throws Exception {
        return initSampleCard(null);
    }

    public synchronized Map<String, Object> initSampleCard(String side) throws Exception {
        setMode("sim", side);
        resetBlankCard(side);
        String puk = generateRandomPuk();
        String cid = "KH-2026-001";
        String name = "Phạm Viết Hùng";
        String dob = "15/07/2004";
        String cccd = "022204001234";
        int tier = 1;
        String uid = issueCard(side, puk, tier, cid, name, dob, cccd);
        createPin(side, "123456");
        verifyPin(side, "123456");

        Map<String, Object> rec = new LinkedHashMap<String, Object>();
        rec.put("cardUid", uid);
        rec.put("puk", puk);
        rec.put("tier", Long.valueOf(tier));
        rec.put("tierName", tierName(tier));
        rec.put("customerId", cid);
        rec.put("fullName", name);
        rec.put("dob", dob);
        rec.put("idNumber", cccd);
        rec.put("hasPin", Boolean.TRUE);
        rec.put("pinLocked", Boolean.FALSE);
        rec.put("pinTries", Long.valueOf(3L));
        rec.put("issuedAt", Long.valueOf(System.currentTimeMillis() / 1000L));
        return rec;
    }

    private ResponseAPDU send(String side, String name, CommandAPDU cmd) throws Exception {
        ReaderContext ctx = ctxOf(side);
        if (!ctx.isConnected()) {
            throw new IllegalStateException("Chưa cắm thẻ vào đầu đọc tại " + sideLabel(ctx.side));
        }
        long t0 = System.nanoTime();
        ResponseAPDU resp = "sim".equals(ctx.mode)
                ? ctx.selectedSlot.sim.transmitCommand(cmd)
                : ctx.pcscChannel.transmit(cmd);
        long ms = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);

        Map<String, Object> tr = new LinkedHashMap<String, Object>();
        tr.put("side", ctx.side);
        tr.put("name", name);
        tr.put("cmdHex", toHex(cmd.getBytes()));
        tr.put("respHex", toHex(resp.getData()));
        tr.put("sw", String.format("%04X", resp.getSW()));
        tr.put("ms", Long.valueOf(ms));
        traces.addFirst(tr);
        while (traces.size() > 50) traces.removeLast();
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
        return getCardStatus(null);
    }

    public synchronized Map<String, Object> getCardStatus(String side) throws Exception {
        ResponseAPDU r = send(side, "GET_STATUS", new CommandAPDU(0x80, 0x01, 0, 0, 256));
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
        String cardUid = isIssued ? toCompactHex(d, 8, d.length - 8) : "";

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
        return issueCard(null, puk, tier, customerId, fullName, dob, idNumber);
    }

    public synchronized String issueCard(String side, String puk, int tier, String customerId, String fullName, String dob, String idNumber)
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

        ResponseAPDU r = send(side, "ISSUE_CARD", new CommandAPDU(0x80, 0x02, 0, 0, out.toByteArray(), 256));
        checkSw(r, "ISSUE_CARD");
        byte[] d = r.getData();
        String uid = toCompactHex(d, 0, d.length);
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode) && ctx.selectedSlot != null) {
            ctx.selectedSlot.cardUid = uid;
            ctx.selectedSlot.ownerName = fullName == null ? "" : fullName.trim();
            ctx.selectedSlot.tierName = tierName(tier);
        }
        return uid;
    }

    public synchronized void createPin(String pin) throws Exception { createPin(null, pin); }

    public synchronized void createPin(String side, String pin) throws Exception {
        validatePin(pin);
        ResponseAPDU r = send(side, "CREATE_PIN", new CommandAPDU(0x80, 0x10, 0, 0, pin.getBytes(StandardCharsets.US_ASCII)));
        checkSw(r, "CREATE_PIN");
    }

    public synchronized void verifyPin(String pin) throws Exception { verifyPin(null, pin); }

    public synchronized void verifyPin(String side, String pin) throws Exception {
        validatePin(pin);
        ResponseAPDU r = send(side, "VERIFY_PIN", new CommandAPDU(0x80, 0x11, 0, 0, pin.getBytes(StandardCharsets.US_ASCII)));
        checkSw(r, "VERIFY_PIN");
    }

    public synchronized void changePin(String oldPin, String newPin) throws Exception { changePin(null, oldPin, newPin); }

    public synchronized void changePin(String side, String oldPin, String newPin) throws Exception {
        validatePin(oldPin);
        validatePin(newPin);
        if (oldPin.equals(newPin)) {
            throw new IllegalArgumentException("Mã PIN mới không được trùng với mã PIN hiện tại");
        }
        ResponseAPDU r = send(side, "CHANGE_PIN", new CommandAPDU(0x80, 0x12, 0, 0, packTwo(oldPin, newPin)));
        checkSw(r, "CHANGE_PIN");
    }

    public synchronized void unblockPin(String puk) throws Exception { unblockPin(null, puk); }

    public synchronized void unblockPin(String side, String puk) throws Exception {
        validatePuk(puk);
        ResponseAPDU r = send(side, "UNBLOCK_PIN", new CommandAPDU(0x80, 0x13, 0, 0, puk.getBytes(StandardCharsets.US_ASCII)));
        checkSw(r, "UNBLOCK_PIN");
    }

    public synchronized void logout() throws Exception { logout(null); }

    public synchronized void logout(String side) throws Exception {
        ResponseAPDU r = send(side, "LOGOUT", new CommandAPDU(0x80, 0x03, 0, 0));
        checkSw(r, "LOGOUT");
    }

    public synchronized void saveInfo(String customerId, String fullName, String dob, String idNumber) throws Exception {
        saveInfo(null, customerId, fullName, dob, idNumber);
    }

    public synchronized void saveInfo(String side, String customerId, String fullName, String dob, String idNumber) throws Exception {
        byte[] infoBytes = packInfoFields(customerId, fullName, dob, idNumber);
        ResponseAPDU r = send(side, "SET_INFO", new CommandAPDU(0x80, 0x20, 0, 0, infoBytes));
        checkSw(r, "SET_INFO");
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode) && ctx.selectedSlot != null) {
            ctx.selectedSlot.ownerName = fullName == null ? "" : fullName.trim();
        }
    }

    public synchronized Map<String, Object> readInfo() throws Exception { return readInfo(null); }

    public synchronized Map<String, Object> readInfo(String side) throws Exception {
        ResponseAPDU r = send(side, "GET_INFO", new CommandAPDU(0x80, 0x21, 0, 0, 256));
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

    public synchronized void setTier(int tier, String puk) throws Exception { setTier(null, tier, puk); }

    public synchronized void setTier(String side, int tier, String puk) throws Exception {
        if (tier < 0 || tier > 2) {
            throw new IllegalArgumentException("Hạng thẻ không hợp lệ (0..2)");
        }
        validatePuk(puk);
        byte[] pukB = puk.getBytes(StandardCharsets.US_ASCII);
        byte[] payload = new byte[1 + pukB.length];
        payload[0] = (byte) tier;
        System.arraycopy(pukB, 0, payload, 1, pukB.length);

        ResponseAPDU r = send(side, "SET_TIER", new CommandAPDU(0x80, 0x22, 0, 0, payload));
        checkSw(r, "SET_TIER");
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode) && ctx.selectedSlot != null) {
            ctx.selectedSlot.tierName = tierName(tier);
        }
    }

    public synchronized void setAvatar(byte[] jpegBytes) throws Exception {
        setAvatar(null, jpegBytes);
    }

    public synchronized void setAvatar(String side, byte[] jpegBytes) throws Exception {
        if (jpegBytes == null || jpegBytes.length == 0) {
            ResponseAPDU r = send(side, "SET_AVATAR", new CommandAPDU(0x80, 0x23, 0x03, 0x00));
            checkSw(r, "SET_AVATAR");
            return;
        }
        final int chunkSize = 200;
        int offset = 0;
        while (offset < jpegBytes.length) {
            int len = Math.min(chunkSize, jpegBytes.length - offset);
            int p1 = 0;
            if (offset == 0) p1 |= 0x01;
            if (offset + len >= jpegBytes.length) p1 |= 0x02;
            byte[] chunk = new byte[len];
            System.arraycopy(jpegBytes, offset, chunk, 0, len);
            ResponseAPDU r = send(side, "SET_AVATAR", new CommandAPDU(0x80, 0x23, p1, 0x00, chunk));
            checkSw(r, "SET_AVATAR");
            offset += len;
        }
    }

    public synchronized byte[] getAvatar() throws Exception {
        return getAvatar(null);
    }

    public synchronized byte[] getAvatar(String side) throws Exception {
        ResponseAPDU lenResp = send(side, "GET_AVATAR_LEN", new CommandAPDU(0x80, 0x24, 0xFF, 0xFF, 256));
        checkSw(lenResp, "GET_AVATAR");
        byte[] lenData = lenResp.getData();
        if (lenData.length < 2) {
            return new byte[0];
        }
        int totalLen = ((lenData[0] & 0xFF) << 8) | (lenData[1] & 0xFF);
        if (totalLen == 0) {
            return new byte[0];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(totalLen);
        int offset = 0;
        while (offset < totalLen) {
            int p1 = (offset >> 8) & 0xFF;
            int p2 = offset & 0xFF;
            ResponseAPDU chunkResp = send(side, "GET_AVATAR", new CommandAPDU(0x80, 0x24, p1, p2, 256));
            checkSw(chunkResp, "GET_AVATAR");
            byte[] chunk = chunkResp.getData();
            if (chunk.length == 0) {
                break;
            }
            out.write(chunk, 0, chunk.length);
            offset += chunk.length;
        }
        return out.toByteArray();
    }

    public synchronized Map<String, Object> getRentalState() throws Exception { return getRentalState(null); }

    public synchronized Map<String, Object> getRentalState(String side) throws Exception {
        ResponseAPDU r = send(side, "GET_RENTAL_STATE", new CommandAPDU(0x80, 0x30, 0, 0, 256));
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
        rentVehicle(null, vehicleId, batterySerial, checkoutTs);
    }

    public synchronized void rentVehicle(String side, String vehicleId, String batterySerial, long checkoutTs) throws Exception {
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

        ResponseAPDU r = send(side, "RENT_VEHICLE", new CommandAPDU(0x80, 0x31, 0, 0, out.toByteArray()));
        checkSw(r, "RENT_VEHICLE");
    }

    public synchronized Map<String, Object> returnVehicle(long returnTs) throws Exception {
        return returnVehicle(null, returnTs);
    }

    public synchronized Map<String, Object> returnVehicle(String side, long returnTs) throws Exception {
        if (returnTs < 0 || returnTs > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("Thời gian trả xe không hợp lệ");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUint32(out, returnTs);

        ResponseAPDU r = send(side, "RETURN_VEHICLE", new CommandAPDU(0x80, 0x33, 0, 0, out.toByteArray(), 256));
        checkSw(r, "RETURN_VEHICLE");
        byte[] d = r.getData();
        int p = 0;
        long durationSec = readUint32(d, p); p += 4;
        long billedMinutes = readUint32(d, p); p += 4;
        int tier = d[p++] & 0xFF;
        int discountPct = d[p++] & 0xFF;
        long grossFee = readUint32(d, p); p += 4;
        long discountAmt = readUint32(d, p); p += 4;
        long finalFee = readUint32(d, p);

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("durationSec", Long.valueOf(durationSec));
        m.put("billedMinutes", Long.valueOf(billedMinutes));
        m.put("blocks", Long.valueOf(billedMinutes));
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
