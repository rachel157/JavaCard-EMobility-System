package com.xanhsm.service;

import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import javacard.framework.Applet;
import org.springframework.stereotype.Service;

import javax.smartcardio.Card;
import javax.smartcardio.CardChannel;
import javax.smartcardio.CardException;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import javax.smartcardio.TerminalFactory;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class CardGatewayService {

    private static final String APPLET_AID_HEX = "454D4F42000101";
    private static final byte[] APPLET_AID_BYTES = { 0x45, 0x4D, 0x4F, 0x42, 0x00, 0x01, 0x01 };
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int MAX_VIRTUAL_SLOTS = 20;
    private static final int AVATAR_CHUNK_SIZE = 200;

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
                return slotId + " · Thẻ trắng";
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

    private final AID simAid = AIDUtil.create(APPLET_AID_HEX);
    private final Class<? extends Applet> appletClass = loadAppletClass();
    private final IssuerKeyService issuerKeyService;
    // shortcut: single shared customer/admin ReaderContext per JVM (1 Kiosk + 1 Staff counter); multi-user cloud demos need session-keyed contexts
    private final Map<String, VirtualCardSlot> virtualSlots = new LinkedHashMap<>();
    private final Map<String, ReaderContext> contexts = new LinkedHashMap<>();
    private int nextSlotSeq = 1;

    @SuppressWarnings("unchecked")
    private static Class<? extends Applet> loadAppletClass() {
        try {
            return (Class<? extends Applet>) Class.forName("com.emobility.applet.EMobilityApplet");
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("Không thể khởi tạo ứng dụng thẻ ảo.", ex);
        }
    }

    public CardGatewayService(IssuerKeyService issuerKeyService) {
        this.issuerKeyService = issuerKeyService;
        initFreshState();
    }

    private void initFreshState() {
        virtualSlots.clear();
        contexts.clear();
        nextSlotSeq = 1;

        ReaderContext cust = new ReaderContext("customer");
        ReaderContext adm = new ReaderContext("admin");
        contexts.put("customer", cust);
        contexts.put("admin", adm);

        VirtualCardSlot first = createFreshBlankSlot();
        cust.selectedSlot = first;
        adm.selectedSlot = first;
    }

    public synchronized void resetAllForTests() {
        disconnect("customer");
        disconnect("admin");
        initFreshState();
    }

    public static String resolveSide(String side) {
        return "admin".equalsIgnoreCase(side) ? "admin" : "customer";
    }

    private static String sideLabel(String side) {
        return "admin".equals(side) ? "Quầy Nhân viên" : "Trạm Khách hàng";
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
            if (candidate == null) {
                break;
            }
            virtualSlots.remove(candidate);
        }
        String id = "Thẻ #" + (nextSlotSeq++);
        CardSimulator newSim = new CardSimulator();
        newSim.installApplet(simAid, appletClass);
        VirtualCardSlot slot = new VirtualCardSlot(id, newSim);
        virtualSlots.put(id, slot);
        return slot;
    }

    private VirtualCardSlot findFirstFreeSlot() {
        for (VirtualCardSlot s : virtualSlots.values()) {
            if ("none".equals(s.holderSide)) {
                return s;
            }
        }
        return null;
    }

    public static String generateRandomPuk() {
        int val = SECURE_RANDOM.nextInt(100_000_000);
        return String.format("%08d", val);
    }

    public synchronized void setMode(String side, String newMode) {
        ReaderContext ctx = ctxOf(side);
        disconnect(side);
        ctx.mode = "pcsc".equalsIgnoreCase(newMode) ? "pcsc" : "sim";
    }

    public synchronized String getMode(String side) {
        return ctxOf(side).mode;
    }

    public synchronized boolean isConnected(String side) {
        return ctxOf(side).isConnected();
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
        if (cardUid == null || cardUid.isEmpty()) {
            return "none";
        }
        for (VirtualCardSlot s : virtualSlots.values()) {
            if (cardUid.equals(s.cardUid)) {
                return s.holderSide;
            }
        }
        return "none";
    }

    public synchronized boolean isUidInTray(String cardUid) {
        if (cardUid == null || cardUid.isEmpty()) {
            return false;
        }
        for (VirtualCardSlot s : virtualSlots.values()) {
            if (cardUid.equals(s.cardUid)) {
                return true;
            }
        }
        return false;
    }

    public synchronized void removeVirtualCardByUid(String cardUid) {
        if (cardUid == null || cardUid.isBlank()) {
            return;
        }
        String targetSlotId = null;
        for (VirtualCardSlot s : virtualSlots.values()) {
            if (cardUid.equals(s.cardUid)) {
                targetSlotId = s.slotId;
                break;
            }
        }
        if (targetSlotId == null) {
            return;
        }

        VirtualCardSlot removed = virtualSlots.remove(targetSlotId);
        if (removed != null) {
            removed.holderSide = "none";
        }

        for (ReaderContext ctx : contexts.values()) {
            if (ctx.selectedSlot == removed) {
                if ("sim".equals(ctx.mode)) {
                    ctx.simConnected = false;
                }
                VirtualCardSlot fallback = findFirstFreeSlot();
                if (fallback == null) {
                    fallback = virtualSlots.isEmpty() ? createFreshBlankSlot() : virtualSlots.values().iterator().next();
                }
                ctx.selectedSlot = fallback;
            }
        }
    }

    public synchronized List<Map<String, Object>> listVirtualCards(String side) {
        ReaderContext ctx = ctxOf(side);
        List<Map<String, Object>> out = new ArrayList<>();
        for (VirtualCardSlot s : virtualSlots.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            boolean isSelected = ctx.selectedSlot != null && s.slotId.equals(ctx.selectedSlot.slotId);
            boolean isConnHere = isSelected && ctx.simConnected && ctx.side.equals(s.holderSide);
            boolean busyByOther = !"none".equals(s.holderSide) && !ctx.side.equals(s.holderSide);
            String label = s.displayLabel();
            if (busyByOther) {
                label = label + " (Đang cắm ở " + ("admin".equals(s.holderSide) ? "Quầy Nhân viên" : "Trạm Khách hàng") + ")";
            }
            m.put("slotId", s.slotId);
            m.put("cardUid", s.cardUid);
            m.put("label", label);
            m.put("active", isSelected);
            m.put("connected", isConnHere);
            m.put("holderSide", s.holderSide);
            m.put("busyByOther", busyByOther);
            out.add(m);
        }
        return out;
    }

    public synchronized List<String> listReaders(String side) {
        if ("sim".equals(ctxOf(side).mode)) {
            return Collections.singletonList("Đầu đọc thẻ ảo (Mô phỏng)");
        }
        List<String> out = new ArrayList<>();
        try {
            for (CardTerminal t : TerminalFactory.getDefault().terminals().list()) {
                out.add(t.getName());
            }
        } catch (Exception ignored) {
            // No physical reader available
        }
        return out;
    }

    public synchronized void connect(String side, String readerName) {
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode)) {
            if (ctx.selectedSlot == null) {
                VirtualCardSlot free = findFirstFreeSlot();
                ctx.selectedSlot = (free != null) ? free : createFreshBlankSlot();
            }
            if (!"none".equals(ctx.selectedSlot.holderSide) && !ctx.side.equals(ctx.selectedSlot.holderSide)) {
                throw new IllegalStateException(
                        "Thẻ " + ctx.selectedSlot.slotId + " đang được cắm tại " + sideLabel(ctx.selectedSlot.holderSide)
                                + ". Vui lòng chọn thẻ khác hoặc rút thẻ bên đó trước.");
            }
            if (!ctx.selectedSlot.sim.selectApplet(simAid)) {
                throw new IllegalStateException("Không thể kết nối với thẻ ảo. Vui lòng thử lại.");
            }
            ctx.simConnected = true;
            ctx.selectedSlot.holderSide = ctx.side;
            return;
        }

        disconnect(side);
        try {
            List<CardTerminal> terminals = TerminalFactory.getDefault().terminals().list();
            if (terminals.isEmpty()) {
                throw new IllegalStateException("Không tìm thấy đầu đọc thẻ vật lý nào trên máy tính.");
            }
            CardTerminal target = terminals.get(0);
            if (readerName != null && !readerName.isBlank()) {
                for (CardTerminal t : terminals) {
                    if (t.getName().equals(readerName)) {
                        target = t;
                        break;
                    }
                }
            }
            ReaderContext other = otherCtx(side);
            if ("pcsc".equals(other.mode) && other.isConnected() && target.getName().equals(other.activeReader)) {
                throw new IllegalStateException(
                        "Đầu đọc " + target.getName() + " đang được sử dụng tại " + sideLabel(other.side)
                                + ". Vui lòng rút thẻ bên đó trước.");
            }
            if (!target.isCardPresent()) {
                throw new IllegalStateException("Chưa đặt thẻ lên đầu đọc: " + target.getName() + ".");
            }
            ctx.pcscCard = target.connect("*");
            ctx.pcscChannel = ctx.pcscCard.getBasicChannel();
            ctx.activeReader = target.getName();
            ResponseAPDU sel = ctx.pcscChannel.transmit(new CommandAPDU(0x00, 0xA4, 0x04, 0x00, APPLET_AID_BYTES));
            if (sel.getSW() != 0x9000) {
                disconnect(side);
                throw new IllegalStateException("Không nhận diện được thẻ Xanh-SM trên đầu đọc vật lý.");
            }
        } catch (CardException ex) {
            disconnect(side);
            throw new IllegalStateException("Không thể kết nối đầu đọc thẻ vật lý. Vui lòng kiểm tra kết nối.");
        }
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
                try {
                    ctx.pcscCard.disconnect(true);
                } catch (Exception ignored) {
                }
            }
            ctx.pcscCard = null;
            ctx.pcscChannel = null;
            ctx.activeReader = null;
        }
    }

    public synchronized void resetBlankCard(String side) {
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode)) {
            disconnect(side);
            if (ctx.selectedSlot != null
                    && ctx.selectedSlot.cardUid.isEmpty()
                    && "none".equals(ctx.selectedSlot.holderSide)) {
                CardSimulator fresh = new CardSimulator();
                fresh.installApplet(simAid, appletClass);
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
            connect(side, null);
        } else {
            String prev = ctx.activeReader;
            disconnect(side);
            connect(side, prev);
        }
    }

    public synchronized void selectVirtualCard(String side, String slotIdOrUid) {
        ReaderContext ctx = ctxOf(side);
        VirtualCardSlot target = null;
        if (slotIdOrUid != null && !slotIdOrUid.isBlank()) {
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
            throw new IllegalArgumentException("Không tìm thấy thẻ ảo này trong phiên hiện tại.");
        }
        if (!"none".equals(target.holderSide) && !ctx.side.equals(target.holderSide)) {
            throw new IllegalStateException(
                    "Thẻ " + target.slotId + " đang được cắm tại " + sideLabel(target.holderSide)
                            + ". Vui lòng chọn thẻ khác hoặc rút thẻ bên đó trước.");
        }
        setMode(side, "sim");
        disconnect(side);
        ctx.selectedSlot = target;
        connect(side, null);
    }

    private ResponseAPDU send(String side, CommandAPDU cmd) {
        ReaderContext ctx = ctxOf(side);
        if (!ctx.isConnected()) {
            throw new IllegalStateException("Chưa cắm thẻ vào đầu đọc tại " + sideLabel(ctx.side) + ".");
        }
        if ("sim".equals(ctx.mode)) {
            return ctx.selectedSlot.sim.transmitCommand(cmd);
        }
        try {
            return ctx.pcscChannel.transmit(cmd);
        } catch (CardException ex) {
            throw new IllegalStateException("Mất kết nối với thẻ. Vui lòng đặt lại thẻ lên đầu đọc.");
        }
    }

    private void checkSw(ResponseAPDU r) {
        int sw = r.getSW();
        if (sw == 0x9000) {
            return;
        }
        if ((sw & 0xFFF0) == 0x63C0) {
            int remaining = sw & 0x0F;
            throw new IllegalArgumentException("Mã PIN hoặc mã mở khóa không đúng. Còn lại " + remaining + " lần thử.");
        }
        switch (sw) {
            case 0x6982 -> throw new IllegalStateException("Vui lòng xác thực mã PIN trước khi thực hiện thao tác này.");
            case 0x6983 -> throw new IllegalStateException("Thẻ đã bị khóa do nhập sai mã PIN quá số lần quy định. Vui lòng liên hệ nhân viên quầy để mở khóa.");
            case 0x6985 -> throw new IllegalStateException("Trạng thái thẻ hiện tại không cho phép thực hiện thao tác này.");
            case 0x6988 -> throw new IllegalStateException("Số dư ví trên thẻ không đủ để thực hiện giao dịch này. Vui lòng nạp thêm tiền tại Quầy Nhân viên.");
            case 0x6989 -> throw new IllegalArgumentException("Số dư ví vượt quá hạn mức tối đa 100.000.000₫ trên thẻ.");
            case 0x6A80 -> throw new IllegalArgumentException("Dữ liệu gửi lên thẻ không hợp lệ.");
            case 0x6A84 -> throw new IllegalArgumentException("Dữ liệu vượt quá dung lượng lưu trữ cho phép trên thẻ.");
            case 0x6A88 -> throw new IllegalStateException("Chưa có thông tin cá nhân lưu trên thẻ.");
            default -> throw new IllegalStateException("Không thể xử lý yêu cầu trên thẻ. Vui lòng thử lại.");
        }
    }

    public synchronized Map<String, Object> getCardStatus(String side) {
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x01, 0, 0, 256));
        checkSw(r);
        byte[] d = r.getData();
        boolean isIssued = d[0] != 0;
        boolean hasPin = d[1] != 0;
        int pinTries = d[2] & 0xFF;
        boolean validated = d[3] != 0;
        boolean hasInfo = d[4] != 0;
        int tier = d[5] & 0xFF;
        int rentalStatus = d[6] & 0xFF;
        boolean hasIssuerKey = d[7] != 0;
        String cardUid = isIssued ? decodeCardUid(d, 8, d.length - 8) : "";
        boolean hasAvatar = isIssued && (!hasPin || validated) && getAvatarLength(side) > 0;
        long walletBalance = 0L;
        long txCounter = 0L;
        long ecoPoints = 0L;
        if (isIssued) {
            long[] wallet = readWalletRaw(side);
            walletBalance = wallet[0];
            txCounter = wallet[1];
            ecoPoints = wallet[2];
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("isIssued", isIssued);
        m.put("hasPin", hasPin);
        m.put("pinTries", pinTries);
        m.put("pinLocked", isIssued && hasPin && pinTries == 0);
        m.put("hasIssuerKey", hasIssuerKey);
        m.put("authenticated", validated);
        m.put("hasInfo", hasInfo);
        m.put("hasAvatar", hasAvatar);
        m.put("walletBalance", walletBalance);
        m.put("txCounter", txCounter);
        m.put("ecoPoints", ecoPoints);
        m.put("tier", tier);
        m.put("tierName", tierName(tier));
        m.put("discountPercent", tierDiscount(tier));
        m.put("rentalStatus", rentalStatus);
        m.put("renting", rentalStatus == 1);
        m.put("cardUid", cardUid);
        return m;
    }

    private byte[] getAdminChallenge(String side) {
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x06, 0, 0, 256));
        checkSw(r);
        byte[] nonce = r.getData();
        if (nonce.length != 16) {
            throw new IllegalStateException("Không thể xác thực kết nối với thẻ. Vui lòng thử lại.");
        }
        return nonce;
    }

    private byte[] readCurrentCardUidBytes(String side) {
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x01, 0, 0, 256));
        checkSw(r);
        byte[] d = r.getData();
        if (d.length < 24 || d[0] == 0) {
            throw new IllegalStateException("Thẻ chưa được phát hành.");
        }
        return Arrays.copyOfRange(d, 8, 24);
    }

    public synchronized String issueCard(
            String side,
            int tier,
            String customerId,
            String fullName,
            String dob,
            String idNumber,
            String explicitCardUid
    ) {
        if (tier < 0 || tier > 2) {
            throw new IllegalArgumentException("Hạng thẻ không hợp lệ.");
        }
        byte[] infoBytes = packInfoFields(customerId, fullName, dob, idNumber);

        // Bước 1: Nạp Issuer RSA-1024 Public Key xuống thẻ trắng (INS 0x07) — không lưu PUK trên thẻ
        ResponseAPDU keyResp = send(side, new CommandAPDU(0x80, 0x07, 0, 0, issuerKeyService.getPublicKeyApduPayload()));
        checkSw(keyResp);

        // Bước 2: Phát hành thẻ (INS 0x02)
        int p1 = 0;
        byte[] uidOrSeed = new byte[16];
        if (explicitCardUid != null && !explicitCardUid.isBlank()) {
            byte[] uidBytes = explicitCardUid.trim().getBytes(StandardCharsets.US_ASCII);
            if (uidBytes.length != 16) {
                throw new IllegalArgumentException("Mã thẻ phải gồm đúng 16 ký tự.");
            }
            p1 = 1;
            System.arraycopy(uidBytes, 0, uidOrSeed, 0, 16);
        } else {
            SECURE_RANDOM.nextBytes(uidOrSeed);
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tier);
        out.write(infoBytes, 0, infoBytes.length);
        out.write(uidOrSeed, 0, uidOrSeed.length);

        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x02, p1, 0, out.toByteArray(), 256));
        checkSw(r);
        byte[] d = r.getData();
        String uid = decodeCardUid(d, 0, d.length);
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode) && ctx.selectedSlot != null) {
            ctx.selectedSlot.cardUid = uid;
            ctx.selectedSlot.ownerName = fullName == null ? "" : fullName.trim();
            ctx.selectedSlot.tierName = tierName(tier);
        }
        return uid;
    }

    public synchronized String overwriteCard(
            String side,
            int tier,
            String customerId,
            String fullName,
            String dob,
            String idNumber,
            String explicitCardUid16
    ) {
        if (tier < 0 || tier > 2) {
            throw new IllegalArgumentException("Hạng thẻ không hợp lệ.");
        }
        if (explicitCardUid16 == null || explicitCardUid16.trim().getBytes(StandardCharsets.US_ASCII).length != 16) {
            throw new IllegalArgumentException("Mã thẻ cấp lại phải gồm đúng 16 ký tự.");
        }
        byte[] oldUidBytes = readCurrentCardUidBytes(side);
        byte[] cardNonce = getAdminChallenge(side);
        byte[] wipeSig = issuerKeyService.signAdminCommand(oldUidBytes, (byte) 0x08, null, cardNonce);

        // Bước 1: Xóa trắng thẻ cũ bằng chữ ký RSA của Issuer (INS 0x08 — giữ nguyên Issuer Public Key)
        ResponseAPDU wipeResp = send(side, new CommandAPDU(0x80, 0x08, 0, 0, wipeSig));
        checkSw(wipeResp);

        // Bước 2: Phát hành thẻ mới (INS 0x02, P1=0x01)
        byte[] infoBytes = packInfoFields(customerId, fullName, dob, idNumber);
        byte[] uidBytes = explicitCardUid16.trim().getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tier);
        out.write(infoBytes, 0, infoBytes.length);
        out.write(uidBytes, 0, uidBytes.length);

        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x02, 0x01, 0, out.toByteArray(), 256));
        checkSw(r);
        byte[] d = r.getData();
        String uid = decodeCardUid(d, 0, d.length);
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode) && ctx.selectedSlot != null) {
            ctx.selectedSlot.cardUid = uid;
            ctx.selectedSlot.ownerName = fullName == null ? "" : fullName.trim();
            ctx.selectedSlot.tierName = tierName(tier);
        }
        return uid;
    }

    public synchronized String getCardPublicKeyBase64(String side) {
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x04, 0, 0, 256));
        checkSw(r);
        byte[] data = r.getData();
        if (data.length < 6) {
            throw new IllegalStateException("Không thể đọc thông tin xác thực từ thẻ.");
        }
        try {
            int modLen = ((data[0] & 0xFF) << 8) | (data[1] & 0xFF);
            byte[] modBytes = Arrays.copyOfRange(data, 2, 2 + modLen);
            int expOff = 2 + modLen;
            int expLen = ((data[expOff] & 0xFF) << 8) | (data[expOff + 1] & 0xFF);
            byte[] expBytes = Arrays.copyOfRange(data, expOff + 2, expOff + 2 + expLen);

            RSAPublicKeySpec spec = new RSAPublicKeySpec(new BigInteger(1, modBytes), new BigInteger(1, expBytes));
            PublicKey pubKey = KeyFactory.getInstance("RSA").generatePublic(spec);
            return Base64.getEncoder().encodeToString(pubKey.getEncoded());
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể xác thực dữ liệu bảo mật của thẻ.", ex);
        }
    }

    public synchronized void verifyCardChallenge(String side, String expectedPublicKeyBase64) {
        if (expectedPublicKeyBase64 == null || expectedPublicKeyBase64.isBlank()) {
            return;
        }
        byte[] challenge = new byte[32];
        SECURE_RANDOM.nextBytes(challenge);

        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x05, 0, 0, challenge, 256));
        checkSw(r);
        byte[] sigBytes = r.getData();

        try {
            byte[] keyBytes = Base64.getDecoder().decode(expectedPublicKeyBase64);
            PublicKey pubKey = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(keyBytes));
            Signature verifier = Signature.getInstance("SHA1withRSA");
            verifier.initVerify(pubKey);
            verifier.update(challenge);
            if (!verifier.verify(sigBytes)) {
                throw new IllegalStateException(
                        "Xác thực thẻ thất bại! Thẻ không hợp lệ hoặc có dấu hiệu giả mạo.");
            }
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException(
                    "Xác thực thẻ thất bại! Vui lòng kiểm tra lại thẻ.", ex);
        }
    }

    private static String decodeCardUid(byte[] data, int off, int len) {
        if (data == null || len <= 0 || off + len > data.length) {
            return "";
        }
        boolean allAsciiCode = true;
        for (int i = 0; i < len; i++) {
            int b = data[off + i] & 0xFF;
            boolean ok = (b >= 'A' && b <= 'Z')
                    || (b >= '0' && b <= '9')
                    || b == '-'
                    || b == '_';
            if (!ok) {
                allAsciiCode = false;
                break;
            }
        }
        if (allAsciiCode) {
            return new String(data, off, len, StandardCharsets.US_ASCII);
        }
        return toCompactHex(data, off, len);
    }

    public synchronized void createPin(String side, String pin) {
        validatePin(pin);
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x10, 0, 0, pin.getBytes(StandardCharsets.US_ASCII)));
        checkSw(r);
    }

    public synchronized void verifyPin(String side, String pin) {
        validatePin(pin);
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x11, 0, 0, pin.getBytes(StandardCharsets.US_ASCII)));
        checkSw(r);
    }

    public synchronized void changePin(String side, String oldPin, String newPin) {
        validatePin(oldPin);
        validatePin(newPin);
        if (oldPin.equals(newPin)) {
            throw new IllegalArgumentException("Mã PIN mới không được trùng với mã PIN hiện tại.");
        }
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x12, 0, 0, packTwo(oldPin, newPin)));
        checkSw(r);
    }

    public synchronized void unblockPin(String side) {
        byte[] uidBytes = readCurrentCardUidBytes(side);
        byte[] cardNonce = getAdminChallenge(side);
        byte[] sig = issuerKeyService.signAdminCommand(uidBytes, (byte) 0x13, null, cardNonce);
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x13, 0, 0, sig));
        checkSw(r);
    }

    public synchronized void logout(String side) {
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x03, 0, 0));
        checkSw(r);
    }

    public synchronized void saveInfo(String side, String customerId, String fullName, String dob, String idNumber) {
        byte[] infoBytes = packInfoFields(customerId, fullName, dob, idNumber);
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x20, 0, 0, infoBytes));
        checkSw(r);
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode) && ctx.selectedSlot != null) {
            ctx.selectedSlot.ownerName = fullName == null ? "" : fullName.trim();
        }
    }

    public synchronized Map<String, Object> readInfo(String side) {
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x21, 0, 0, 256));
        checkSw(r);
        byte[] d = r.getData();
        int p = 0;
        int tier = d[p++] & 0xFF;
        int idLen = d[p++] & 0xFF;
        String cid = new String(d, p, idLen, StandardCharsets.UTF_8);
        p += idLen;
        int nameLen = d[p++] & 0xFF;
        String name = new String(d, p, nameLen, StandardCharsets.UTF_8);
        p += nameLen;
        int dobLen = d[p++] & 0xFF;
        String dob = new String(d, p, dobLen, StandardCharsets.UTF_8);
        p += dobLen;
        int cccdLen = d[p++] & 0xFF;
        String cccd = new String(d, p, cccdLen, StandardCharsets.UTF_8);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tier", tier);
        m.put("tierName", tierName(tier));
        m.put("discountPercent", tierDiscount(tier));
        m.put("customerId", cid);
        m.put("fullName", name);
        m.put("dob", dob);
        m.put("idNumber", cccd);
        return m;
    }

    public synchronized void setTier(String side, int tier) {
        if (tier < 0 || tier > 2) {
            throw new IllegalArgumentException("Hạng thẻ không hợp lệ.");
        }
        byte[] uidBytes = readCurrentCardUidBytes(side);
        byte[] cardNonce = getAdminChallenge(side);
        byte[] tierByte = new byte[] { (byte) tier };
        byte[] sig = issuerKeyService.signAdminCommand(uidBytes, (byte) 0x22, tierByte, cardNonce);
        byte[] payload = new byte[1 + sig.length];
        payload[0] = (byte) tier;
        System.arraycopy(sig, 0, payload, 1, sig.length);

        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x22, 0, 0, payload));
        checkSw(r);
        ReaderContext ctx = ctxOf(side);
        if ("sim".equals(ctx.mode) && ctx.selectedSlot != null) {
            ctx.selectedSlot.tierName = tierName(tier);
        }
    }

    public synchronized void setAvatar(String side, byte[] jpegBytes) {
        if (jpegBytes == null || jpegBytes.length == 0) {
            ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x23, 0x03, 0x00));
            checkSw(r);
            return;
        }
        if (jpegBytes.length > AvatarImageService.MAX_CHIP_AVATAR_BYTES) {
            throw new IllegalArgumentException("Ảnh đại diện vượt quá dung lượng lưu trữ cho phép trên thẻ.");
        }
        int offset = 0;
        while (offset < jpegBytes.length) {
            int len = Math.min(AVATAR_CHUNK_SIZE, jpegBytes.length - offset);
            int p1 = 0;
            if (offset == 0) {
                p1 |= 0x01;
            }
            if (offset + len >= jpegBytes.length) {
                p1 |= 0x02;
            }
            byte[] chunk = new byte[len];
            System.arraycopy(jpegBytes, offset, chunk, 0, len);
            ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x23, p1, 0x00, chunk));
            checkSw(r);
            offset += len;
        }
    }

    public synchronized int getAvatarLength(String side) {
        ResponseAPDU lenResp = send(side, new CommandAPDU(0x80, 0x24, 0xFF, 0xFF, 256));
        checkSw(lenResp);
        byte[] lenData = lenResp.getData();
        if (lenData.length < 2) {
            return 0;
        }
        return ((lenData[0] & 0xFF) << 8) | (lenData[1] & 0xFF);
    }

    public synchronized byte[] getAvatar(String side) {
        int totalLen = getAvatarLength(side);
        if (totalLen == 0) {
            return new byte[0];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(totalLen);
        int offset = 0;
        while (offset < totalLen) {
            int p1 = (offset >> 8) & 0xFF;
            int p2 = offset & 0xFF;
            ResponseAPDU chunkResp = send(side, new CommandAPDU(0x80, 0x24, p1, p2, 256));
            checkSw(chunkResp);
            byte[] chunk = chunkResp.getData();
            if (chunk.length == 0) {
                break;
            }
            out.write(chunk, 0, chunk.length);
            offset += chunk.length;
        }
        return out.toByteArray();
    }

    public synchronized Map<String, Object> getRentalState(String side) {
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x30, 0, 0, 256));
        checkSw(r);
        byte[] d = r.getData();
        int p = 0;
        int status = d[p++] & 0xFF;
        long checkoutTs = readUint32(d, p);
        p += 4;
        int vehLen = d[p++] & 0xFF;
        String vehId = new String(d, p, vehLen, StandardCharsets.UTF_8);
        p += vehLen;
        int batLen = d[p++] & 0xFF;
        String batSerial = new String(d, p, batLen, StandardCharsets.UTF_8);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", status);
        m.put("renting", status == 1);
        m.put("checkoutTs", checkoutTs);
        m.put("vehicleId", vehId);
        m.put("batterySerial", batSerial);
        return m;
    }

    public synchronized void rentVehicle(String side, String vehicleId, String batterySerial, long checkoutTs) {
        byte[] vehB = (vehicleId == null ? "" : vehicleId.trim()).getBytes(StandardCharsets.UTF_8);
        byte[] batB = (batterySerial == null ? "" : batterySerial.trim()).getBytes(StandardCharsets.UTF_8);
        if (vehB.length == 0 || vehB.length > 20) {
            throw new IllegalArgumentException("Mã xe không hợp lệ.");
        }
        if (batB.length == 0 || batB.length > 20) {
            throw new IllegalArgumentException("Mã seri pin không hợp lệ.");
        }
        if (checkoutTs < 0 || checkoutTs > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("Thời gian nhận xe không hợp lệ.");
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUint32(out, checkoutTs);
        out.write(vehB.length);
        out.write(vehB, 0, vehB.length);
        out.write(batB.length);
        out.write(batB, 0, batB.length);

        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x31, 0, 0, out.toByteArray()));
        checkSw(r);
    }

    public synchronized long[] readWalletRaw(String side) {
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x40, 0, 0, 256));
        checkSw(r);
        byte[] d = r.getData();
        if (d.length < 8) {
            return new long[] { 0L, 0L, 0L };
        }
        long ecoPoints = d.length >= 12 ? readUint32(d, 8) : 0L;
        return new long[] { readUint32(d, 0), readUint32(d, 4), ecoPoints };
    }

    public synchronized Map<String, Object> swapBattery(
            String side,
            String oldBatterySerial,
            String newBatterySerial,
            int returnedSoc
    ) {
        return swapBattery(side, oldBatterySerial, newBatterySerial, returnedSoc, true);
    }

    public synchronized Map<String, Object> swapBattery(
            String side,
            String oldBatterySerial,
            String newBatterySerial,
            int returnedSoc,
            boolean allowReward
    ) {
        byte[] oldB = (oldBatterySerial == null ? "" : oldBatterySerial.trim()).getBytes(StandardCharsets.UTF_8);
        byte[] newB = (newBatterySerial == null ? "" : newBatterySerial.trim()).getBytes(StandardCharsets.UTF_8);
        if (oldB.length == 0 || oldB.length > 20) {
            throw new IllegalArgumentException("Mã seri pin cũ không hợp lệ.");
        }
        if (newB.length == 0 || newB.length > 20) {
            throw new IllegalArgumentException("Mã seri pin mới không hợp lệ.");
        }
        if (Arrays.equals(oldB, newB)) {
            throw new IllegalArgumentException("Mã seri pin mới không được trùng với pin cũ.");
        }
        if (returnedSoc < 0 || returnedSoc > 100) {
            throw new IllegalArgumentException("Dung lượng pin trả lại phải nằm trong khoảng 0% - 100%.");
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(oldB.length);
        out.write(oldB, 0, oldB.length);
        out.write(newB.length);
        out.write(newB, 0, newB.length);
        out.write(returnedSoc);

        int p1 = allowReward ? 0 : 1;
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x32, p1, 0, out.toByteArray(), 256));
        checkSw(r);
        byte[] d = r.getData();
        if (d.length < 8) {
            throw new IllegalStateException("Phản hồi đổi pin từ thẻ không hợp lệ.");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("earnedPoints", readUint32(d, 0));
        m.put("ecoPoints", readUint32(d, 4));
        return m;
    }

    public synchronized Map<String, Object> redeemEcoPoints(
            String side,
            long points,
            long timestampSec,
            byte[] serverNonce8
    ) {
        if (points <= 0 || points > 200_000L) {
            throw new IllegalArgumentException("Số Eco-Points quy đổi không hợp lệ.");
        }
        if (timestampSec < 0 || timestampSec > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("Thời gian giao dịch không hợp lệ.");
        }
        if (serverNonce8 == null || serverNonce8.length != 8) {
            throw new IllegalArgumentException("Phiên giao dịch không hợp lệ, vui lòng thử lại.");
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(16);
        writeUint32(out, points);
        writeUint32(out, timestampSec);
        out.write(serverNonce8, 0, 8);

        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x42, 0, 0, out.toByteArray(), 256));
        checkSw(r);
        byte[] d = r.getData();
        if (d.length < 140) {
            throw new IllegalStateException("Không thể xác thực giao dịch quy đổi Eco-Points từ thẻ.");
        }
        long txCounter = readUint32(d, 0);
        long newBalance = readUint32(d, 4);
        long remainingPoints = readUint32(d, 8);
        byte[] sigBytes = Arrays.copyOfRange(d, 12, d.length);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("txCounter", txCounter);
        m.put("newBalance", newBalance);
        m.put("remainingPoints", remainingPoints);
        m.put("creditedVnd", points * 500L);
        m.put("signatureBytes", sigBytes);
        m.put("signatureBase64", Base64.getEncoder().encodeToString(sigBytes));
        return m;
    }

    public synchronized List<Map<String, Object>> getOnCardTxLogs(String side) {
        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x43, 0, 0, 256));
        checkSw(r);
        byte[] d = r.getData();
        if (d.length < 1) {
            return Collections.emptyList();
        }
        int count = d[0] & 0xFF;
        List<Map<String, Object>> out = new ArrayList<>(count);
        int off = 1;
        for (int i = 0; i < count && off + 17 <= d.length; i++) {
            int typeCode = d[off] & 0xFF;
            long txCounter = readUint32(d, off + 1);
            long amount = readUint32(d, off + 5);
            long balanceAfter = readUint32(d, off + 9);
            long timestamp = readUint32(d, off + 13);
            off += 17;

            String txType = switch (typeCode) {
                case 0x01 -> "TOPUP";
                case 0x02 -> "PAY_RENTAL";
                case 0x03 -> "REDEEM_ECO";
                default -> "UNKNOWN";
            };
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("txType", txType);
            row.put("txCounter", txCounter);
            row.put("amount", amount);
            row.put("balanceAfter", balanceAfter);
            row.put("timestamp", timestamp);
            out.add(row);
        }
        return out;
    }

    public static byte[] generateNonce8() {
        byte[] nonce = new byte[8];
        SECURE_RANDOM.nextBytes(nonce);
        return nonce;
    }

    public synchronized Map<String, Object> topUp(
            String side,
            long amount,
            long timestampSec,
            byte[] serverNonce8
    ) {
        if (amount <= 0 || amount > 100_000_000L) {
            throw new IllegalArgumentException("Số tiền nạp không hợp lệ.");
        }
        if (serverNonce8 == null || serverNonce8.length != 8) {
            throw new IllegalArgumentException("Phiên giao dịch không hợp lệ, vui lòng thử lại.");
        }
        byte[] uidBytes = readCurrentCardUidBytes(side);
        byte[] cardNonce = getAdminChallenge(side);

        ByteArrayOutputStream cmdData = new ByteArrayOutputStream(16);
        writeUint32(cmdData, amount);
        writeUint32(cmdData, timestampSec);
        cmdData.write(serverNonce8, 0, 8);
        byte[] cmdDataBytes = cmdData.toByteArray();
        byte[] issuerSig = issuerKeyService.signAdminCommand(uidBytes, (byte) 0x41, cmdDataBytes, cardNonce);

        ByteArrayOutputStream out = new ByteArrayOutputStream(144);
        out.write(cmdDataBytes, 0, 16);
        out.write(issuerSig, 0, issuerSig.length);

        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x41, 0, 0, out.toByteArray(), 256));
        checkSw(r);
        byte[] d = r.getData();
        if (d.length < 136) {
            throw new IllegalStateException("Phản hồi nạp tiền từ thẻ không hợp lệ.");
        }
        long txCounter = readUint32(d, 0);
        long newBalance = readUint32(d, 4);
        byte[] sigBytes = Arrays.copyOfRange(d, 8, d.length);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("txCounter", txCounter);
        m.put("newBalance", newBalance);
        m.put("signatureBytes", sigBytes);
        m.put("signatureBase64", Base64.getEncoder().encodeToString(sigBytes));
        return m;
    }

    public synchronized Map<String, Object> returnVehicle(String side, long returnTs, byte[] serverNonce8) {
        if (returnTs < 0 || returnTs > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("Thời gian trả xe không hợp lệ.");
        }
        byte[] nonce = (serverNonce8 != null && serverNonce8.length == 8) ? serverNonce8 : generateNonce8();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUint32(out, returnTs);
        out.write(nonce, 0, 8);

        ResponseAPDU r = send(side, new CommandAPDU(0x80, 0x33, 0, 0, out.toByteArray(), 256));
        checkSw(r);
        byte[] d = r.getData();
        if (d.length < 158) {
            throw new IllegalStateException("Không thể xác thực biên lai trả xe từ thẻ.");
        }
        int p = 0;
        long durationSec = readUint32(d, p);
        p += 4;
        long billedMinutes = readUint32(d, p);
        p += 4;
        int tier = d[p++] & 0xFF;
        int discountPct = d[p++] & 0xFF;
        long grossFee = readUint32(d, p);
        p += 4;
        long discountAmt = readUint32(d, p);
        p += 4;
        long finalFee = readUint32(d, p);
        p += 4;
        long newBalance = readUint32(d, p);
        p += 4;
        long txCounter = readUint32(d, p);
        p += 4;
        byte[] sigBytes = Arrays.copyOfRange(d, p, d.length);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("durationSec", durationSec);
        m.put("billedMinutes", billedMinutes);
        m.put("tier", tier);
        m.put("tierName", tierName(tier));
        m.put("discountPercent", discountPct);
        m.put("grossFee", grossFee);
        m.put("discountAmount", discountAmt);
        m.put("finalFee", finalFee);
        m.put("newBalance", newBalance);
        m.put("txCounter", txCounter);
        m.put("signatureBytes", sigBytes);
        m.put("rsaSignature", Base64.getEncoder().encodeToString(sigBytes));
        m.put("returnTs", returnTs);
        return m;
    }

    public boolean verifyTransactionSignature(
            String expectedPublicKeyBase64,
            String cardUid,
            byte txType,
            long txCounter,
            long amount,
            long newBalance,
            long timestampSec,
            byte[] serverNonce8,
            byte[] signatureBytes
    ) {
        if (expectedPublicKeyBase64 == null || expectedPublicKeyBase64.isBlank()) {
            return false;
        }
        try {
            byte[] uid16 = encodeCardUid16(cardUid);
            ByteArrayOutputStream payload = new ByteArrayOutputStream(41);
            payload.write(uid16, 0, 16);
            payload.write(txType);
            writeUint32(payload, txCounter);
            writeUint32(payload, amount);
            writeUint32(payload, newBalance);
            writeUint32(payload, timestampSec);
            payload.write(serverNonce8, 0, 8);

            PublicKey pubKey = KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(expectedPublicKeyBase64)));
            Signature verifier = Signature.getInstance("SHA1withRSA");
            verifier.initVerify(pubKey);
            verifier.update(payload.toByteArray());
            return verifier.verify(signatureBytes);
        } catch (Exception ex) {
            return false;
        }
    }

    private static byte[] encodeCardUid16(String cardUid) {
        if (cardUid == null) {
            throw new IllegalArgumentException("Mã thẻ không hợp lệ.");
        }
        String trimmed = cardUid.trim();
        if (trimmed.length() == 16) {
            return trimmed.getBytes(StandardCharsets.US_ASCII);
        }
        if (trimmed.length() == 32 && trimmed.matches("^[0-9A-Fa-f]{32}$")) {
            byte[] out = new byte[16];
            for (int i = 0; i < 16; i++) {
                out[i] = (byte) Integer.parseInt(trimmed.substring(i * 2, i * 2 + 2), 16);
            }
            return out;
        }
        throw new IllegalArgumentException("Định dạng mã thẻ không hợp lệ (cần đúng 16 ký tự).");
    }

    public static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        return sb.toString();
    }

    private static byte[] packInfoFields(String customerId, String fullName, String dob, String idNumber) {
        byte[] idB = (customerId == null ? "" : customerId).getBytes(StandardCharsets.UTF_8);
        byte[] nameB = (fullName == null ? "" : fullName).getBytes(StandardCharsets.UTF_8);
        byte[] dobB = (dob == null ? "" : dob).getBytes(StandardCharsets.UTF_8);
        byte[] cccdB = (idNumber == null ? "" : idNumber).getBytes(StandardCharsets.UTF_8);

        if (idB.length == 0 || idB.length > 20) {
            throw new IllegalArgumentException("Mã khách hàng không hợp lệ hoặc quá dài để lưu trên thẻ.");
        }
        if (nameB.length == 0 || nameB.length > 64) {
            throw new IllegalArgumentException("Họ tên quá dài để lưu trên thẻ.");
        }
        if (dobB.length == 0 || dobB.length > 12) {
            throw new IllegalArgumentException("Ngày sinh không hợp lệ.");
        }
        if (cccdB.length == 0 || cccdB.length > 20) {
            throw new IllegalArgumentException("Số CCCD / GPLX không hợp lệ.");
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(idB.length);
        out.write(idB, 0, idB.length);
        out.write(nameB.length);
        out.write(nameB, 0, nameB.length);
        out.write(dobB.length);
        out.write(dobB, 0, dobB.length);
        out.write(cccdB.length);
        out.write(cccdB, 0, cccdB.length);
        return out.toByteArray();
    }

    private static void validatePin(String pin) {
        if (pin == null || !pin.matches("\\d{4,8}")) {
            throw new IllegalArgumentException("Mã PIN phải gồm 4 đến 8 chữ số.");
        }
    }

    private static void validatePuk(String puk) {
        if (puk == null || !puk.matches("\\d{8}")) {
            throw new IllegalArgumentException("Mã mở khóa (PUK) phải gồm đúng 8 chữ số.");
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
        if (t == 1) {
            return "Vé tháng";
        }
        if (t == 2) {
            return "VIP";
        }
        return "Thường";
    }

    public static int tierDiscount(int t) {
        if (t == 1) {
            return 20;
        }
        if (t == 2) {
            return 40;
        }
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
}
