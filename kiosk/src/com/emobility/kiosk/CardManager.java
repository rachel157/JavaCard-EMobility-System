package com.emobility.kiosk;

import com.emobility.applet.EMobilityApplet;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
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
 * Lớp giao tiếp thẻ thông minh cho Báo cáo Lần 1 (hỗ trợ cả jCardSim giả lập & đầu đọc PC/SC thật).
 */
public class CardManager {
    public static final class ApduError extends Exception {
        public final int sw;
        public ApduError(int sw, String msg) { super(msg); this.sw = sw; }
    }

    private static final String APPLET_AID_HEX = "454D4F42000101";
    private static final byte[] APPLET_AID_BYTES = { 0x45, 0x4D, 0x4F, 0x42, 0x00, 0x01, 0x01 };

    private String mode = "sim"; // "sim" hoặc "pcsc"
    private CardSimulator sim;
    private final AID simAid = AIDUtil.create(APPLET_AID_HEX);
    private boolean simConnected = false;

    private Card pcscCard;
    private CardChannel pcscChannel;
    private String activeReader;

    private final Deque<Map<String, Object>> traces = new ArrayDeque<Map<String, Object>>();

    public CardManager() {
        initBlankSimulator();
    }

    private void initBlankSimulator() {
        this.sim = new CardSimulator();
        this.sim.installApplet(simAid, EMobilityApplet.class);
        this.simConnected = false;
    }

    public synchronized void setMode(String newMode) {
        disconnect();
        this.mode = "pcsc".equalsIgnoreCase(newMode) ? "pcsc" : "sim";
    }

    public synchronized String getMode() { return mode; }

    public synchronized boolean isConnected() {
        return "sim".equals(mode) ? simConnected : (pcscCard != null && pcscChannel != null);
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
            if (!sim.selectApplet(simAid)) {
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
            if (simConnected) {
                sim.reset();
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

    public synchronized void resetBlankCard() throws Exception {
        if ("sim".equals(mode)) {
            initBlankSimulator();
            connect(null);
        } else {
            String prev = activeReader;
            disconnect();
            connect(prev);
        }
    }

    public synchronized void initSampleCard() throws Exception {
        setMode("sim");
        resetBlankCard();
        createPin("123456");
        verifyPin("123456");
        saveInfo(1, "KH-2026-001", "Phạm Viết Hùng", "15/07/2004", "022204001234");
    }

    private ResponseAPDU send(String name, CommandAPDU cmd) throws Exception {
        if (!isConnected()) {
            throw new IllegalStateException("Chưa cắm thẻ vào đầu đọc");
        }
        long t0 = System.nanoTime();
        ResponseAPDU resp = "sim".equals(mode) ? sim.transmitCommand(cmd) : pcscChannel.transmit(cmd);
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
            case 0x6983: throw new ApduError(sw, "THẺ ĐÃ BỊ KHÓA do nhập sai mã PIN 3 lần liên tiếp!");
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
        boolean hasPin = d[0] != 0;
        int pinTries = d[1] & 0xFF;
        boolean validated = d[2] != 0;
        boolean hasInfo = d[3] != 0;
        int tier = d[4] & 0xFF;
        int rentalStatus = d.length > 5 ? (d[5] & 0xFF) : 0;

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("hasPin", Boolean.valueOf(hasPin));
        m.put("pinTries", Long.valueOf(pinTries));
        m.put("pinLocked", Boolean.valueOf(hasPin && pinTries == 0));
        m.put("authenticated", Boolean.valueOf(validated));
        m.put("hasInfo", Boolean.valueOf(hasInfo));
        m.put("tier", Long.valueOf(tier));
        m.put("tierName", tierName(tier));
        m.put("discountPercent", Long.valueOf(tierDiscount(tier)));
        m.put("rentalStatus", Long.valueOf(rentalStatus));
        m.put("renting", Boolean.valueOf(rentalStatus == 1));
        return m;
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

    public synchronized void unblockPin(String puk, String newPin) throws Exception {
        if (puk == null || !puk.matches("\\d{8}")) {
            throw new IllegalArgumentException("Mã PUK Quản trị phải gồm đúng 8 chữ số");
        }
        validatePin(newPin);
        ResponseAPDU r = send("UNBLOCK_PIN", new CommandAPDU(0x80, 0x13, 0, 0, packTwo(puk, newPin)));
        checkSw(r, "UNBLOCK_PIN");
    }

    public synchronized void logout() throws Exception {
        ResponseAPDU r = send("LOGOUT", new CommandAPDU(0x80, 0x03, 0, 0));
        checkSw(r, "LOGOUT");
    }

    public synchronized void saveInfo(int tier, String customerId, String fullName, String dob, String idNumber) throws Exception {
        if (tier < 0 || tier > 2) throw new IllegalArgumentException("Hạng thẻ không hợp lệ (0..2)");
        byte[] idB = (customerId == null ? "" : customerId).getBytes(StandardCharsets.UTF_8);
        byte[] nameB = (fullName == null ? "" : fullName).getBytes(StandardCharsets.UTF_8);
        byte[] dobB = (dob == null ? "" : dob).getBytes(StandardCharsets.UTF_8);
        byte[] cccdB = (idNumber == null ? "" : idNumber).getBytes(StandardCharsets.UTF_8);

        if (idB.length == 0 || idB.length > 20) throw new IllegalArgumentException("Mã KH phải từ 1..20 byte UTF-8");
        if (nameB.length == 0 || nameB.length > 64) throw new IllegalArgumentException("Họ tên phải từ 1..64 byte UTF-8");
        if (dobB.length == 0 || dobB.length > 12) throw new IllegalArgumentException("Ngày sinh phải từ 1..12 byte");
        if (cccdB.length == 0 || cccdB.length > 20) throw new IllegalArgumentException("CCCD/GPLX phải từ 1..20 byte");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tier);
        out.write(idB.length); out.write(idB);
        out.write(nameB.length); out.write(nameB);
        out.write(dobB.length); out.write(dobB);
        out.write(cccdB.length); out.write(cccdB);

        ResponseAPDU r = send("SET_INFO", new CommandAPDU(0x80, 0x20, 0, 0, out.toByteArray()));
        checkSw(r, "SET_INFO");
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
        m.put("customerId", cid);
        m.put("fullName", name);
        m.put("dob", dob);
        m.put("idNumber", cccd);
        return m;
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

    private static void validatePin(String pin) {
        if (pin == null || !pin.matches("\\d{4,8}")) {
            throw new IllegalArgumentException("Mã PIN phải gồm 4 đến 8 chữ số (0-9)");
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

    private static String tierName(int t) {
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
