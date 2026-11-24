package com.emobility.kiosk.client;

import com.emobility.applet.ApduConstants;
import com.emobility.kiosk.store.StationStore;
import com.emobility.kiosk.transport.CardTransport;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

/**
 * Host-side APDU protocol client for EMobilityApplet with RSA-1024 receipt verification,
 * chunked avatar transfer, UTF-8 validation, and live APDU trace recording.
 */
public class EMobilityCardClient {
    public static final class CardApduException extends Exception {
        public final int sw;

        public CardApduException(int sw, String message) {
            super(message);
            this.sw = sw;
        }
    }

    private static final int MAX_TRACES = 60;

    private CardTransport transport;
    private final StationStore store;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Deque<ApduTrace> traces = new ArrayDeque<ApduTrace>();

    public EMobilityCardClient(CardTransport transport, StationStore store) {
        this.transport = transport;
        this.store = store;
    }

    public synchronized void setTransport(CardTransport transport) {
        this.transport = transport;
    }

    public synchronized CardTransport getTransport() {
        return transport;
    }

    public synchronized List<Map<String, Object>> getTraces() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (ApduTrace t : traces) {
            out.add(t.toMap());
        }
        return out;
    }

    public synchronized void clearTraces() {
        traces.clear();
    }

    private ResponseAPDU send(String name, CommandAPDU cmd, String rsaStatus) throws Exception {
        long t0 = System.nanoTime();
        ResponseAPDU resp = transport.transmit(cmd);
        long ms = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
        recordTrace(name, cmd, resp, ms, rsaStatus);
        return resp;
    }

    private void recordTrace(String name, CommandAPDU cmd, ResponseAPDU resp, long ms, String rsaStatus) {
        String cmdHex = toHexPreview(cmd.getBytes(), 40);
        String respHex = toHexPreview(resp.getData(), 40);
        String swHex = String.format("%04X", resp.getSW());
        traces.addFirst(new ApduTrace(System.currentTimeMillis(), name, cmdHex, respHex, swHex, ms, rsaStatus));
        while (traces.size() > MAX_TRACES) {
            traces.removeLast();
        }
    }

    private void updateLatestTraceRsa(String rsaStatus) {
        ApduTrace first = traces.pollFirst();
        if (first != null) {
            traces.addFirst(new ApduTrace(first.timestampMs, first.name, first.commandHex,
                    first.responseHex, first.swHex, first.durationMs, rsaStatus));
        }
    }

    private void requireOk(ResponseAPDU resp, String op) throws CardApduException {
        int sw = resp.getSW();
        if (sw != 0x9000) {
            throw new CardApduException(sw, translateSw(sw, op));
        }
    }

    public static String translateSw(int sw, String op) {
        if ((sw & 0xFFF0) == 0x63C0) {
            int rem = sw & 0x0F;
            return "Sai mã PIN/PUK! Còn lại " + rem + " lần thử.";
        }
        switch (sw) {
            case 0x6982: return "Chưa xác thực quyền truy cập (" + op + ").";
            case 0x6983: return "Thẻ đã bị KHÓA do nhập sai mã PIN quá số lần quy định. Hãy liên hệ Quản trị viên để mở khóa bằng PUK.";
            case 0x6985: return "Trạng thái thẻ không hợp lệ cho thao tác " + op + ".";
            case 0x6A80: return "Dữ liệu đầu vào không hợp lệ (" + op + ").";
            case 0x6A84: return "Vượt giới hạn bộ nhớ hoặc hạn mức tối đa trên thẻ (" + op + ").";
            case 0x6A88: return "Chưa có dữ liệu lưu trên thẻ (" + op + ").";
            case 0x6A90: return "Số dư ví trên thẻ không đủ để thực hiện giao dịch.";
            case 0x6A91: return "CẢNH BÁO: Mã seri pin mang trả KHÔNG KHỚP với mã seri pin lưu trên chip!";
            case 0x6A92: return "Số điểm Eco-Points không đủ để quy đổi.";
            case 0x6F01: return "Giao dịch nguyên tử (Atomic Transaction) đã bị ngắt và HOÀN TÁC (Rollback) an toàn — số dư & trạng thái không thay đổi.";
            default: return "Lỗi thẻ ở lệnh " + op + " (SW=" + String.format("%04X", sw) + ").";
        }
    }

    public synchronized Map<String, Object> getCardStatus() throws Exception {
        ResponseAPDU r = send("GET_CARD_STATUS", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CARD_STATUS & 0xFF, 0, 0, 256), null);
        requireOk(r, "GET_CARD_STATUS");
        byte[] d = r.getData();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        boolean issued = d[0] != 0;
        String uidHex = toHex(Arrays.copyOfRange(d, 1, 9));
        int pinTries = d[9] & 0xFF;
        int pukTries = d[10] & 0xFF;
        int authFlags = d[11] & 0xFF;
        int tier = d[12] & 0xFF;
        int rentalStatus = d[13] & 0xFF;
        long balance = readU32(d, 14);
        long ecoPoints = readU32(d, 18);
        long txSeq = readU32(d, 22);
        boolean hasProfile = d[26] != 0;
        int avatarLen = ((d[27] & 0xFF) << 8) | (d[28] & 0xFF);

        out.put("isIssued", Boolean.valueOf(issued));
        out.put("cardUid", uidHex);
        out.put("pinTries", Long.valueOf(pinTries));
        out.put("pukTries", Long.valueOf(pukTries));
        out.put("pinLocked", Boolean.valueOf(issued && pinTries == 0));
        out.put("authFlags", Long.valueOf(authFlags));
        out.put("userAuthenticated", Boolean.valueOf((authFlags & ApduConstants.AUTH_USER_PIN) != 0));
        out.put("adminAuthenticated", Boolean.valueOf((authFlags & ApduConstants.AUTH_ADMIN_PUK) != 0));
        out.put("mkUnlocked", Boolean.valueOf((authFlags & ApduConstants.AUTH_MK_UNLOCKED) != 0));
        out.put("tier", Long.valueOf(tier));
        out.put("tierName", tierName(tier));
        out.put("discountPercent", Long.valueOf(tierDiscount(tier)));
        out.put("rentalStatus", rentalStatus == 1 ? "RENTING" : "IDLE");
        out.put("balance", Long.valueOf(balance));
        out.put("ecoPoints", Long.valueOf(ecoPoints));
        out.put("txSeq", Long.valueOf(txSeq));
        out.put("hasProfile", Boolean.valueOf(hasProfile));
        out.put("avatarPlainLen", Long.valueOf(avatarLen));
        out.put("publicKeyRegistered", Boolean.valueOf(issued && store.getPublicKey(uidHex) != null));
        return out;
    }

    public synchronized Map<String, Object> issueCard(int tier, String pin, String puk,
                                                      String customerId, String fullName, String dob, String idNumber,
                                                      byte[] avatarJpeg) throws Exception {
        validateTierValue(tier);
        validatePinFormat(pin);
        validatePukFormat(puk);
        boolean hasAnyProfile = (customerId != null && !customerId.isEmpty())
                || (fullName != null && !fullName.isEmpty())
                || (dob != null && !dob.isEmpty())
                || (idNumber != null && !idNumber.isEmpty());
        if (hasAnyProfile) {
            validateProfileBytes(customerId, fullName, dob, idNumber);
        }
        if (avatarJpeg != null && avatarJpeg.length > ApduConstants.AVATAR_MAX_PLAIN_LEN) {
            throw new IllegalArgumentException("Ảnh chân dung vượt quá giới hạn " + ApduConstants.AVATAR_MAX_PLAIN_LEN + " byte của chip");
        }

        byte[] data = packTwoSecrets(pin, puk);
        ResponseAPDU r = send("ISSUE_CARD", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_ISSUE_CARD & 0xFF, tier & 0xFF, 0, data, 256), null);
        requireOk(r, "ISSUE_CARD");
        String cardUidHex = toHex(r.getData());

        // Export RSA-1024 Public Key and register in Kiosk StationStore
        ResponseAPDU modR = send("GET_PUBLIC_KEY(MOD)", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_PUBLIC_KEY & 0xFF, 0x00, 0x00, 256), null);
        requireOk(modR, "GET_PUBLIC_KEY(MOD)");
        ResponseAPDU expR = send("GET_PUBLIC_KEY(EXP)", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_PUBLIC_KEY & 0xFF, 0x01, 0x00, 256), null);
        requireOk(expR, "GET_PUBLIC_KEY(EXP)");
        store.savePublicKey(cardUidHex, toHex(modR.getData()), toHex(expR.getData()),
                (fullName != null && !fullName.isEmpty()) ? fullName : cardUidHex);

        // During issuance session adminPuk & transientMk are unlocked, so we can immediately encrypt & write profile + avatar
        if (hasAnyProfile) {
            setProfile(customerId, fullName, dob, idNumber);
        }
        if (avatarJpeg != null && avatarJpeg.length > 0) {
            uploadAvatar(avatarJpeg);
        }

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("cardUid", cardUidHex);
        out.put("tier", Long.valueOf(tier));
        out.put("tierName", tierName(tier));
        out.put("rsaModulusBits", Long.valueOf(modR.getData().length * 8L));
        return out;
    }

    public synchronized Map<String, Object> issueQuickSampleCard(int tier) throws Exception {
        transport.resetCard();
        store.resetDemoInventory();
        byte[] sampleAvatar = generateSamplePortraitJpeg("KH-2026-001");
        Map<String, Object> issued = issueCard(
                tier, "123456", "87654321",
                "KH-2026-001", "Phạm Viết Hùng", "15/07/2004", "022204001234",
                sampleAvatar);
        verifyPin("123456");
        Map<String, Object> topup = topUp(200_000L, false);
        issued.put("initialBalance", topup.get("newBalance"));
        issued.put("rsaVerified", topup.get("rsaVerified"));
        issued.put("verificationStatus", topup.get("verificationStatus"));
        issued.put("defaultPin", "123456");
        issued.put("defaultPuk", "87654321");
        return issued;
    }

    public synchronized void verifyPin(String pin) throws Exception {
        validatePinFormat(pin);
        ResponseAPDU r = send("VERIFY_PIN", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_VERIFY_PIN & 0xFF, 0, 0,
                pin.getBytes(StandardCharsets.US_ASCII)), null);
        requireOk(r, "VERIFY_PIN");
    }

    public synchronized void verifyPuk(String puk) throws Exception {
        validatePukFormat(puk);
        ResponseAPDU r = send("VERIFY_PUK", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_VERIFY_PUK & 0xFF, 0, 0,
                puk.getBytes(StandardCharsets.US_ASCII)), null);
        requireOk(r, "VERIFY_PUK");
    }

    public synchronized Map<String, Object> changePin(String oldPin, String newPin) throws Exception {
        validatePinFormat(oldPin);
        validatePinFormat(newPin);
        Map<String, Object> proofBefore = getCryptoProof();
        ResponseAPDU r = send("CHANGE_PIN", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_CHANGE_PIN & 0xFF, 0, 0,
                packTwoSecrets(oldPin, newPin)), null);
        requireOk(r, "CHANGE_PIN");
        Map<String, Object> proofAfter = getCryptoProof();

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("before", proofBefore);
        out.put("after", proofAfter);
        out.put("wrappedMkChanged", Boolean.valueOf(!proofBefore.get("wrappedMkByPin").equals(proofAfter.get("wrappedMkByPin"))));
        out.put("profileCipherUnchanged", Boolean.valueOf(
                proofBefore.get("profileIv").equals(proofAfter.get("profileIv"))
                && proofBefore.get("profileCipherPrefix").equals(proofAfter.get("profileCipherPrefix"))));
        out.put("avatarCipherUnchanged", Boolean.valueOf(
                proofBefore.get("avatarIv").equals(proofAfter.get("avatarIv"))
                && proofBefore.get("avatarCipherPrefix").equals(proofAfter.get("avatarCipherPrefix"))));
        return out;
    }

    public synchronized void unblockPuk(String puk, String newPin) throws Exception {
        validatePukFormat(puk);
        validatePinFormat(newPin);
        ResponseAPDU r = send("UNBLOCK_PUK", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_UNBLOCK_PUK & 0xFF, 0, 0,
                packTwoSecrets(puk, newPin)), null);
        requireOk(r, "UNBLOCK_PUK");
    }

    public synchronized void logout() throws Exception {
        ResponseAPDU r = send("LOGOUT", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_LOGOUT & 0xFF, 0, 0), null);
        requireOk(r, "LOGOUT");
    }

    public synchronized void setTier(int tier) throws Exception {
        validateTierValue(tier);
        ResponseAPDU r = send("SET_TIER", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_TIER & 0xFF, tier & 0xFF, 0), null);
        requireOk(r, "SET_TIER");
    }

    public synchronized Map<String, Object> getCryptoProof() throws Exception {
        ResponseAPDU r = send("GET_CRYPTO_PROOF", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_CRYPTO_PROOF & 0xFF, 0, 0, 256), null);
        requireOk(r, "GET_CRYPTO_PROOF");
        byte[] d = r.getData();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("wrappedMkByPin", toHex(Arrays.copyOfRange(d, 0, 16)));
        out.put("profileIv", toHex(Arrays.copyOfRange(d, 16, 32)));
        out.put("profileCipherPrefix", toHex(Arrays.copyOfRange(d, 32, 48)));
        out.put("avatarIv", toHex(Arrays.copyOfRange(d, 48, 64)));
        out.put("avatarCipherPrefix", toHex(Arrays.copyOfRange(d, 64, 80)));
        return out;
    }

    private void validateProfileBytes(String customerId, String fullName, String dob, String idNumber) {
        if (customerId == null || fullName == null || dob == null || idNumber == null) {
            throw new IllegalArgumentException("Thiếu trường thông tin hồ sơ cá nhân");
        }
        if (customerId.getBytes(StandardCharsets.UTF_8).length > ApduConstants.MAX_CUSTOMER_ID_LEN) {
            throw new IllegalArgumentException("Mã KH vượt quá " + ApduConstants.MAX_CUSTOMER_ID_LEN + " byte UTF-8");
        }
        if (fullName.getBytes(StandardCharsets.UTF_8).length > ApduConstants.MAX_FULL_NAME_LEN) {
            throw new IllegalArgumentException("Họ tên vượt quá " + ApduConstants.MAX_FULL_NAME_LEN + " byte UTF-8");
        }
        if (dob.getBytes(StandardCharsets.UTF_8).length > ApduConstants.MAX_DOB_LEN) {
            throw new IllegalArgumentException("Ngày sinh vượt quá " + ApduConstants.MAX_DOB_LEN + " byte UTF-8");
        }
        if (idNumber.getBytes(StandardCharsets.UTF_8).length > ApduConstants.MAX_ID_NUMBER_LEN) {
            throw new IllegalArgumentException("CCCD/GPLX vượt quá " + ApduConstants.MAX_ID_NUMBER_LEN + " byte UTF-8");
        }
    }

    public synchronized void setProfile(String customerId, String fullName, String dob, String idNumber) throws Exception {
        validateProfileBytes(customerId, fullName, dob, idNumber);
        byte[] idB = customerId.getBytes(StandardCharsets.UTF_8);
        byte[] nameB = fullName.getBytes(StandardCharsets.UTF_8);
        byte[] dobB = dob.getBytes(StandardCharsets.UTF_8);
        byte[] cccdB = idNumber.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(idB.length);
        out.write(idB, 0, idB.length);
        out.write(nameB.length);
        out.write(nameB, 0, nameB.length);
        out.write(dobB.length);
        out.write(dobB, 0, dobB.length);
        out.write(cccdB.length);
        out.write(cccdB, 0, cccdB.length);

        ResponseAPDU r = send("SET_PROFILE", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_SET_PROFILE & 0xFF, 0, 0, out.toByteArray()), null);
        requireOk(r, "SET_PROFILE");
    }

    public synchronized Map<String, Object> getProfile() throws Exception {
        ResponseAPDU r = send("GET_PROFILE", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_PROFILE & 0xFF, 0, 0, 256), null);
        requireOk(r, "GET_PROFILE");
        byte[] d = r.getData();
        int pos = 0;
        int idLen = d[pos++] & 0xFF;
        String id = new String(d, pos, idLen, StandardCharsets.UTF_8); pos += idLen;
        int nameLen = d[pos++] & 0xFF;
        String name = new String(d, pos, nameLen, StandardCharsets.UTF_8); pos += nameLen;
        int dobLen = d[pos++] & 0xFF;
        String dob = new String(d, pos, dobLen, StandardCharsets.UTF_8); pos += dobLen;
        int cccdLen = d[pos++] & 0xFF;
        String cccd = new String(d, pos, cccdLen, StandardCharsets.UTF_8);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("customerId", id);
        out.put("fullName", name);
        out.put("dob", dob);
        out.put("idNumber", cccd);
        return out;
    }

    public synchronized void uploadAvatar(byte[] jpegBytes) throws Exception {
        if (jpegBytes == null || jpegBytes.length < 1 || jpegBytes.length > ApduConstants.AVATAR_MAX_PLAIN_LEN) {
            throw new IllegalArgumentException("Ảnh chân dung phải có kích thước 1.." + ApduConstants.AVATAR_MAX_PLAIN_LEN + " byte");
        }
        byte[] initPayload = new byte[] {
            (byte) ((jpegBytes.length >>> 8) & 0xFF),
            (byte) (jpegBytes.length & 0xFF)
        };
        ResponseAPDU initR = send("AVATAR_UPLOAD_INIT", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_AVATAR_UPLOAD_INIT & 0xFF, 0, 0, initPayload), null);
        requireOk(initR, "AVATAR_UPLOAD_INIT");

        int chunkSize = ApduConstants.AVATAR_CHUNK_SIZE;
        int totalChunks = (jpegBytes.length + chunkSize - 1) / chunkSize;
        for (int idx = 0; idx < totalChunks; idx++) {
            int off = idx * chunkSize;
            int len = Math.min(chunkSize, jpegBytes.length - off);
            int isLast = (idx == totalChunks - 1) ? 1 : 0;
            byte[] chunk = Arrays.copyOfRange(jpegBytes, off, off + len);
            ResponseAPDU r = send("AVATAR_UPLOAD_CHUNK #" + idx + (isLast == 1 ? " (LAST)" : ""),
                    new CommandAPDU(ApduConstants.CLA & 0xFF, ApduConstants.INS_AVATAR_UPLOAD_CHUNK & 0xFF,
                            idx, isLast, chunk), null);
            requireOk(r, "AVATAR_UPLOAD_CHUNK");
        }
    }

    public synchronized byte[] downloadAvatar() throws Exception {
        ResponseAPDU infoR = send("AVATAR_INFO", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_AVATAR_INFO & 0xFF, 0, 0, 256), null);
        requireOk(infoR, "AVATAR_INFO");
        byte[] info = infoR.getData();
        int plainLen = ((info[0] & 0xFF) << 8) | (info[1] & 0xFF);
        int chunkSize = ((info[4] & 0xFF) << 8) | (info[5] & 0xFF);
        if (plainLen == 0) {
            return new byte[0];
        }
        int totalChunks = (plainLen + chunkSize - 1) / chunkSize;
        ByteArrayOutputStream out = new ByteArrayOutputStream(plainLen);
        for (int idx = 0; idx < totalChunks; idx++) {
            ResponseAPDU r = send("AVATAR_DOWNLOAD_CHUNK #" + idx, new CommandAPDU(
                    ApduConstants.CLA & 0xFF, ApduConstants.INS_AVATAR_DOWNLOAD_CHUNK & 0xFF, idx, 0, 256), null);
            requireOk(r, "AVATAR_DOWNLOAD_CHUNK");
            byte[] part = r.getData();
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    public synchronized Map<String, Object> getRentalState() throws Exception {
        ResponseAPDU r = send("GET_RENTAL_STATE", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_RENTAL_STATE & 0xFF, 0, 0, 256), null);
        requireOk(r, "GET_RENTAL_STATE");
        byte[] d = r.getData();
        int status = d[0] & 0xFF;
        long checkoutTs = readU32(d, 1);
        int vLen = d[5] & 0xFF;
        String vehId = new String(d, 6, vLen, StandardCharsets.US_ASCII);
        int bLen = d[6 + vLen] & 0xFF;
        String batSer = new String(d, 7 + vLen, bLen, StandardCharsets.US_ASCII);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("status", status == 1 ? "RENTING" : "IDLE");
        out.put("checkoutTs", Long.valueOf(checkoutTs));
        out.put("vehicleId", vehId);
        out.put("batterySerial", batSer);
        return out;
    }

    public synchronized Map<String, Object> topUp(long amountVnd, boolean simulateAbort) throws Exception {
        if (amountVnd <= 0L || amountVnd > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("Số tiền nạp không hợp lệ (1 .. 50.000.000 VND)");
        }
        String uidHex = (String) getCardStatus().get("cardUid");
        byte[] uidBytes = fromHex(uidHex);
        long ts = System.currentTimeMillis() / 1000L;
        byte[] chal = randomChallenge();

        ByteArrayOutputStream in = new ByteArrayOutputStream();
        writeU32(in, amountVnd);
        writeU32(in, ts);
        in.write(chal, 0, 16);
        int p1 = simulateAbort ? (ApduConstants.P1_SIMULATE_ABORT & 0xFF) : 0x00;

        ResponseAPDU r = send(simulateAbort ? "TOP_UP (SIMULATE_ABORT)" : "TOP_UP",
                new CommandAPDU(ApduConstants.CLA & 0xFF, ApduConstants.INS_TOP_UP & 0xFF, p1, 0, in.toByteArray(), 256), null);
        requireOk(r, "TOP_UP");

        byte[] d = r.getData();
        long txSeq = readU32(d, 0);
        long newBal = readU32(d, 4);
        byte[] sig = Arrays.copyOfRange(d, 8, 136);

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        msg.write(uidBytes);
        writeU32(msg, txSeq);
        msg.write(ApduConstants.TX_TOP_UP);
        writeU32(msg, ts);
        writeU32(msg, amountVnd);
        writeU32(msg, newBal);
        msg.write(chal);

        String vStatus = verifyReceipt(uidHex, msg.toByteArray(), sig);
        updateLatestTraceRsa(vStatus);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("txSeq", Long.valueOf(txSeq));
        out.put("amount", Long.valueOf(amountVnd));
        out.put("newBalance", Long.valueOf(newBal));
        out.put("timestamp", Long.valueOf(ts));
        out.put("signatureHex", toHex(sig));
        out.put("verificationStatus", vStatus);
        out.put("rsaVerified", Boolean.valueOf("VERIFIED".equals(vStatus)));
        return out;
    }

    public synchronized Map<String, Object> rentVehicle(String vehicleId, String batterySerial) throws Exception {
        if (vehicleId == null || vehicleId.isEmpty() || batterySerial == null || batterySerial.isEmpty()) {
            throw new IllegalArgumentException("Thiếu mã xe hoặc mã seri pin");
        }
        String uidHex = (String) getCardStatus().get("cardUid");
        byte[] uidBytes = fromHex(uidHex);
        long ts = System.currentTimeMillis() / 1000L;
        byte[] chal = randomChallenge();
        byte[] vBytes = vehicleId.getBytes(StandardCharsets.US_ASCII);
        byte[] bBytes = batterySerial.getBytes(StandardCharsets.US_ASCII);

        ByteArrayOutputStream in = new ByteArrayOutputStream();
        writeU32(in, ts);
        in.write(vBytes.length);
        in.write(vBytes);
        in.write(bBytes.length);
        in.write(bBytes);
        in.write(chal);

        ResponseAPDU r = send("RENT_VEHICLE", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_RENT_VEHICLE & 0xFF, 0, 0, in.toByteArray(), 256), null);
        requireOk(r, "RENT_VEHICLE");

        byte[] d = r.getData();
        long txSeq = readU32(d, 0);
        long bal = readU32(d, 4);
        byte[] sig = Arrays.copyOfRange(d, 8, 136);

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        msg.write(uidBytes);
        writeU32(msg, txSeq);
        msg.write(ApduConstants.TX_RENT_VEHICLE);
        writeU32(msg, ts);
        msg.write(vBytes.length);
        msg.write(vBytes);
        msg.write(bBytes.length);
        msg.write(bBytes);
        writeU32(msg, bal);
        msg.write(chal);

        String vStatus = verifyReceipt(uidHex, msg.toByteArray(), sig);
        updateLatestTraceRsa(vStatus);
        store.markVehicleRented(vehicleId, uidHex);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("txSeq", Long.valueOf(txSeq));
        out.put("vehicleId", vehicleId);
        out.put("batterySerial", batterySerial);
        out.put("checkoutTs", Long.valueOf(ts));
        out.put("balance", Long.valueOf(bal));
        out.put("signatureHex", toHex(sig));
        out.put("verificationStatus", vStatus);
        out.put("rsaVerified", Boolean.valueOf("VERIFIED".equals(vStatus)));
        return out;
    }

    public synchronized Map<String, Object> swapBattery(String returnedSerial, int returnedSoc, String newSerial) throws Exception {
        if (returnedSerial == null || returnedSerial.isEmpty() || newSerial == null || newSerial.isEmpty()) {
            throw new IllegalArgumentException("Thiếu mã seri pin cũ hoặc pin mới");
        }
        if (returnedSoc < 0 || returnedSoc > 100) {
            throw new IllegalArgumentException("Dung lượng pin trả lại (SoC) phải nằm trong 0..100%");
        }
        String uidHex = (String) getCardStatus().get("cardUid");
        byte[] uidBytes = fromHex(uidHex);
        String activeVehId = (String) getRentalState().get("vehicleId");
        long ts = System.currentTimeMillis() / 1000L;
        byte[] chal = randomChallenge();
        byte[] oldB = returnedSerial.getBytes(StandardCharsets.US_ASCII);
        byte[] newB = newSerial.getBytes(StandardCharsets.US_ASCII);

        ByteArrayOutputStream in = new ByteArrayOutputStream();
        writeU32(in, ts);
        in.write(returnedSoc & 0xFF);
        in.write(oldB.length);
        in.write(oldB);
        in.write(newB.length);
        in.write(newB);
        in.write(chal);

        ResponseAPDU r = send("SWAP_BATTERY", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_SWAP_BATTERY & 0xFF, 0, 0, in.toByteArray(), 256), null);
        requireOk(r, "SWAP_BATTERY");

        byte[] d = r.getData();
        long txSeq = readU32(d, 0);
        int ptsAwarded = d[4] & 0xFF;
        long totalPts = readU32(d, 5);
        byte[] sig = Arrays.copyOfRange(d, 9, 137);

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        msg.write(uidBytes);
        writeU32(msg, txSeq);
        msg.write(ApduConstants.TX_BATTERY_SWAP);
        writeU32(msg, ts);
        msg.write(returnedSoc & 0xFF);
        msg.write(ptsAwarded & 0xFF);
        msg.write(newB.length);
        msg.write(newB);
        writeU32(msg, totalPts);
        msg.write(chal);

        String vStatus = verifyReceipt(uidHex, msg.toByteArray(), sig);
        updateLatestTraceRsa(vStatus);
        store.swapCabinetBattery(activeVehId, returnedSerial, returnedSoc, newSerial);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("txSeq", Long.valueOf(txSeq));
        out.put("returnedSerial", returnedSerial);
        out.put("returnedSoc", Long.valueOf(returnedSoc));
        out.put("newSerial", newSerial);
        out.put("pointsAwarded", Long.valueOf(ptsAwarded));
        out.put("totalEcoPoints", Long.valueOf(totalPts));
        out.put("timestamp", Long.valueOf(ts));
        out.put("signatureHex", toHex(sig));
        out.put("verificationStatus", vStatus);
        out.put("rsaVerified", Boolean.valueOf("VERIFIED".equals(vStatus)));
        return out;
    }

    public synchronized Map<String, Object> returnVehicle(long simulatedDurationSec, boolean simulateAbort) throws Exception {
        Map<String, Object> status = getCardStatus();
        String uidHex = (String) status.get("cardUid");
        byte[] uidBytes = fromHex(uidHex);
        Map<String, Object> rental = getRentalState();
        long checkoutTs = ((Number) rental.get("checkoutTs")).longValue();
        String activeVehId = (String) rental.get("vehicleId");
        String activeBat = (String) rental.get("batterySerial");

        long nowTs = System.currentTimeMillis() / 1000L;
        long returnTs = (simulatedDurationSec >= 0) ? (checkoutTs + simulatedDurationSec) : Math.max(nowTs, checkoutTs);
        if (returnTs < checkoutTs || returnTs > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("Mốc thời gian trả xe vượt quá giới hạn 32-bit unsigned");
        }
        byte[] chal = randomChallenge();

        ByteArrayOutputStream in = new ByteArrayOutputStream();
        writeU32(in, returnTs);
        in.write(chal);
        int p1 = simulateAbort ? (ApduConstants.P1_SIMULATE_ABORT & 0xFF) : 0x00;

        ResponseAPDU r = send(simulateAbort ? "RETURN_VEHICLE (SIMULATE_ABORT)" : "RETURN_VEHICLE",
                new CommandAPDU(ApduConstants.CLA & 0xFF, ApduConstants.INS_RETURN_VEHICLE & 0xFF, p1, 0, in.toByteArray(), 256), null);
        requireOk(r, "RETURN_VEHICLE");

        byte[] d = r.getData();
        long txSeq = readU32(d, 0);
        long dur = readU32(d, 4);
        long gross = readU32(d, 8);
        long finalFee = readU32(d, 12);
        long newBal = readU32(d, 16);
        byte[] sig = Arrays.copyOfRange(d, 20, 148);

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        msg.write(uidBytes);
        writeU32(msg, txSeq);
        msg.write(ApduConstants.TX_RENTAL_PAY);
        writeU32(msg, returnTs);
        writeU32(msg, dur);
        writeU32(msg, gross);
        writeU32(msg, finalFee);
        writeU32(msg, newBal);
        msg.write(chal);

        String vStatus = verifyReceipt(uidHex, msg.toByteArray(), sig);
        updateLatestTraceRsa(vStatus);
        store.markVehicleReturned(activeVehId, activeBat);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("txSeq", Long.valueOf(txSeq));
        out.put("vehicleId", activeVehId);
        out.put("durationSec", Long.valueOf(dur));
        out.put("grossFee", Long.valueOf(gross));
        out.put("discountVnd", Long.valueOf(gross - finalFee));
        out.put("finalFee", Long.valueOf(finalFee));
        out.put("newBalance", Long.valueOf(newBal));
        out.put("returnTs", Long.valueOf(returnTs));
        out.put("signatureHex", toHex(sig));
        out.put("verificationStatus", vStatus);
        out.put("rsaVerified", Boolean.valueOf("VERIFIED".equals(vStatus)));
        return out;
    }

    public synchronized Map<String, Object> redeemPoints(long points) throws Exception {
        if (points <= 0L || points > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("Số điểm quy đổi không hợp lệ");
        }
        String uidHex = (String) getCardStatus().get("cardUid");
        byte[] uidBytes = fromHex(uidHex);
        long ts = System.currentTimeMillis() / 1000L;
        byte[] chal = randomChallenge();

        ByteArrayOutputStream in = new ByteArrayOutputStream();
        writeU32(in, points);
        writeU32(in, ts);
        in.write(chal);

        ResponseAPDU r = send("REDEEM_POINTS", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_REDEEM_POINTS & 0xFF, 0, 0, in.toByteArray(), 256), null);
        requireOk(r, "REDEEM_POINTS");

        byte[] d = r.getData();
        long txSeq = readU32(d, 0);
        long vndAdded = readU32(d, 4);
        long newBal = readU32(d, 8);
        long remainPts = readU32(d, 12);
        byte[] sig = Arrays.copyOfRange(d, 16, 144);

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        msg.write(uidBytes);
        writeU32(msg, txSeq);
        msg.write(ApduConstants.TX_REDEEM_POINTS);
        writeU32(msg, ts);
        writeU32(msg, vndAdded);
        writeU32(msg, newBal);
        writeU32(msg, remainPts);
        msg.write(chal);

        String vStatus = verifyReceipt(uidHex, msg.toByteArray(), sig);
        updateLatestTraceRsa(vStatus);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("txSeq", Long.valueOf(txSeq));
        out.put("pointsRedeemed", Long.valueOf(points));
        out.put("vndAdded", Long.valueOf(vndAdded));
        out.put("newBalance", Long.valueOf(newBal));
        out.put("remainingPoints", Long.valueOf(remainPts));
        out.put("timestamp", Long.valueOf(ts));
        out.put("signatureHex", toHex(sig));
        out.put("verificationStatus", vStatus);
        out.put("rsaVerified", Boolean.valueOf("VERIFIED".equals(vStatus)));
        return out;
    }

    public synchronized List<Map<String, Object>> getTxLogs() throws Exception {
        ResponseAPDU r = send("GET_TX_LOGS", new CommandAPDU(
                ApduConstants.CLA & 0xFF, ApduConstants.INS_GET_TX_LOGS & 0xFF, 0, 0, 256), null);
        requireOk(r, "GET_TX_LOGS");
        byte[] d = r.getData();
        int count = d[0] & 0xFF;
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < count; i++) {
            int off = 5 + i * 13;
            int type = d[off] & 0xFF;
            long amt = readU32(d, off + 1);
            long bal = readU32(d, off + 5);
            long ts = readU32(d, off + 9);
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("typeCode", Long.valueOf(type));
            row.put("typeName", txTypeName(type));
            row.put("amount", Long.valueOf(amt));
            row.put("balanceAfter", Long.valueOf(bal));
            row.put("timestamp", Long.valueOf(ts));
            list.add(row);
        }
        return list;
    }

    private String verifyReceipt(String cardUidHex, byte[] payload, byte[] signatureBytes) {
        RSAPublicKey pub = store.getPublicKey(cardUidHex);
        if (pub == null) {
            return "UNREGISTERED_CARD";
        }
        try {
            Signature sig = Signature.getInstance("SHA1withRSA");
            sig.initVerify(pub);
            sig.update(payload);
            return sig.verify(signatureBytes) ? "VERIFIED" : "INVALID_SIGNATURE";
        } catch (Exception e) {
            return "INVALID_SIGNATURE";
        }
    }

    public static byte[] generateSamplePortraitJpeg(String badgeText) throws Exception {
        BufferedImage img = new BufferedImage(160, 160, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(15, 118, 110), 160, 160, new Color(30, 58, 138)));
        g.fillRect(0, 0, 160, 160);
        // Stylized portrait silhouette
        g.setColor(new Color(226, 232, 240));
        g.fillOval(50, 26, 60, 60);
        g.fillArc(25, 92, 110, 96, 0, 180);
        // Badge banner
        g.setColor(new Color(15, 23, 42, 210));
        g.fillRoundRect(16, 126, 128, 24, 10, 10);
        g.setColor(new Color(52, 211, 153));
        g.setFont(new Font("SansSerif", Font.BOLD, 12));
        g.drawString("E-MOBILITY " + (badgeText != null ? badgeText.substring(Math.max(0, badgeText.length() - 3)) : "001"), 26, 143);
        g.dispose();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", baos);
        return baos.toByteArray();
    }

    private byte[] randomChallenge() {
        byte[] c = new byte[16];
        secureRandom.nextBytes(c);
        return c;
    }

    private static void validateTierValue(int tier) {
        if (tier < 0 || tier > 2) {
            throw new IllegalArgumentException("Phân hạng thẻ không hợp lệ (chỉ nhận 0=Thường, 1=Vé tháng, 2=VIP)");
        }
    }

    private static void validatePinFormat(String pin) {
        if (pin == null || !pin.matches("\\d{4,8}")) {
            throw new IllegalArgumentException("Mã PIN phải gồm 4 đến 8 chữ số (0-9)");
        }
    }

    private static void validatePukFormat(String puk) {
        if (puk == null || !puk.matches("\\d{8}")) {
            throw new IllegalArgumentException("Mã PUK quản trị phải gồm đúng 8 chữ số (0-9)");
        }
    }

    private static byte[] packTwoSecrets(String a, String b) {
        byte[] aB = a.getBytes(StandardCharsets.US_ASCII);
        byte[] bB = b.getBytes(StandardCharsets.US_ASCII);
        byte[] out = new byte[2 + aB.length + bB.length];
        out[0] = (byte) aB.length;
        System.arraycopy(aB, 0, out, 1, aB.length);
        out[1 + aB.length] = (byte) bB.length;
        System.arraycopy(bB, 0, out, 2 + aB.length, bB.length);
        return out;
    }

    private static void writeU32(ByteArrayOutputStream out, long v) {
        out.write((int) ((v >>> 24) & 0xFF));
        out.write((int) ((v >>> 16) & 0xFF));
        out.write((int) ((v >>> 8) & 0xFF));
        out.write((int) (v & 0xFF));
    }

    private static long readU32(byte[] buf, int off) {
        return (((long) (buf[off] & 0xFF)) << 24)
                | (((long) (buf[off + 1] & 0xFF)) << 16)
                | (((long) (buf[off + 2] & 0xFF)) << 8)
                | ((long) (buf[off + 3] & 0xFF));
    }

    private static String tierName(int tier) {
        switch (tier) {
            case 1: return "Vé tháng";
            case 2: return "VIP";
            default: return "Thường";
        }
    }

    private static int tierDiscount(int tier) {
        switch (tier) {
            case 1: return 20;
            case 2: return 40;
            default: return 0;
        }
    }

    private static String txTypeName(int type) {
        switch (type) {
            case 1: return "Nạp tiền ví";
            case 2: return "Thanh toán thuê xe";
            case 3: return "Đổi pin nhanh";
            case 4: return "Đổi Eco-Points";
            default: return "Khác (" + type + ")";
        }
    }

    public static String toHex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format("%02X", b & 0xFF));
        }
        return sb.toString();
    }

    private static String toHexPreview(byte[] data, int maxBytes) {
        if (data == null || data.length == 0) return "";
        int limit = Math.min(data.length, maxBytes);
        StringBuilder sb = new StringBuilder(limit * 3 + 12);
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format("%02X", data[i] & 0xFF));
        }
        if (data.length > maxBytes) {
            sb.append(" ... (").append(data.length).append("B)");
        }
        return sb.toString();
    }

    public static byte[] fromHex(String hex) {
        int len = hex.length();
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            out[i / 2] = (byte) Integer.parseInt(hex.substring(i, i + 2), 16);
        }
        return out;
    }
}
