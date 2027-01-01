package com.xanhsm.service;

import com.xanhsm.common.FieldValidationException;
import com.xanhsm.common.ValidationRules;
import com.xanhsm.dto.CardConnectRequest;
import com.xanhsm.dto.CardModeRequest;
import com.xanhsm.dto.ChangePinRequest;
import com.xanhsm.dto.PinRequest;
import com.xanhsm.dto.RedeemPointsRequest;
import com.xanhsm.dto.RentRequest;
import com.xanhsm.dto.ReturnRequest;
import com.xanhsm.dto.SelectSimRequest;
import com.xanhsm.dto.SwapBatteryRequest;
import com.xanhsm.dto.UpdateInfoRequest;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.RentalSession;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.entity.WalletTransaction;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class KioskService {

    private final CardGatewayService cardGateway;
    private final AvatarImageService avatarImageService;
    private final AvatarStorageService avatarStorageService;
    private final BatteryService batteryService;
    private final StationRepository stationRepository;
    private final CustomerRepository customerRepository;
    private final CardRepository cardRepository;
    private final VehicleRepository vehicleRepository;
    private final RentalSessionRepository rentalSessionRepository;
    private final CardAuditLogRepository auditLogRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final ReconciliationService reconciliationService;
    private final PiiCryptoService piiCrypto;
    private final String defaultStationCode;
    private final Long kioskStationId;

    public KioskService(
            CardGatewayService cardGateway,
            AvatarImageService avatarImageService,
            AvatarStorageService avatarStorageService,
            BatteryService batteryService,
            StationRepository stationRepository,
            CustomerRepository customerRepository,
            CardRepository cardRepository,
            VehicleRepository vehicleRepository,
            RentalSessionRepository rentalSessionRepository,
            CardAuditLogRepository auditLogRepository,
            WalletTransactionRepository walletTransactionRepository,
            ReconciliationService reconciliationService,
            PiiCryptoService piiCrypto,
            @Value("${xanhsm.station.code:ST-HN-01}") String defaultStationCode,
            @Value("${xanhsm.kiosk.station-id:}") String kioskStationId
    ) {
        this.cardGateway = cardGateway;
        this.avatarImageService = avatarImageService;
        this.avatarStorageService = avatarStorageService;
        this.batteryService = batteryService;
        this.stationRepository = stationRepository;
        this.customerRepository = customerRepository;
        this.cardRepository = cardRepository;
        this.vehicleRepository = vehicleRepository;
        this.rentalSessionRepository = rentalSessionRepository;
        this.auditLogRepository = auditLogRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.reconciliationService = reconciliationService;
        this.piiCrypto = piiCrypto;
        this.defaultStationCode = defaultStationCode;
        this.kioskStationId = (kioskStationId == null || kioskStationId.isBlank())
                ? null : Long.valueOf(kioskStationId.trim());
    }

    public static final String ERR_NO_PUBLIC_KEY = "Thẻ chưa đăng ký khóa công khai — cần phát hành lại";
    /** Ngưỡng SoC trả lại & số điểm thưởng Eco-Points (khớp hằng số trong applet). */
    public static final int ECO_MIN_SOC_PERCENT = 15;
    public static final int ECO_MAX_SOC_PERCENT = 50;
    public static final long ECO_REWARD_POINTS = 10L;
    /** R2-2: loại giao dịch DB cho biên lai đổi pin (TX type 0x04 trên thẻ); amount/balance_* tính bằng Eco-Points. */
    public static final String TX_TYPE_ECO_REWARD = "ECO_REWARD";
    /** Cooldown duy nhất giữa 2 lần đổi pin liên tiếp trên cùng một thẻ (khớp Kiosk UI). */
    public static final java.time.Duration SWAP_COOLDOWN = java.time.Duration.ofMinutes(5);
    /** Giới hạn số lần nhận thưởng Eco-Points (+10 điểm) tối đa trong ngày (giờ Việt Nam). */
    public static final long MAX_DAILY_ECO_REWARDS = 3L;

    @Transactional(readOnly = true)
    public Map<String, Object> buildState(String side) {
        String resolvedSide = CardGatewayService.resolveSide(side);
        boolean connected = cardGateway.isConnected(resolvedSide);

        Map<String, Object> state = new LinkedHashMap<>();
        state.put("side", resolvedSide);
        state.put("mode", cardGateway.getMode(resolvedSide));
        state.put("connected", connected);
        state.put("blockedBy", cardGateway.getSelectedSlotBusyBy(resolvedSide));
        state.put("readers", cardGateway.listReaders(resolvedSide));
        boolean staffSide = "admin".equals(resolvedSide);
        List<Map<String, Object>> simCards = cardGateway.listVirtualCards(resolvedSide);
        if (!staffSide) {
            simCards = maskSimCards(simCards);
        }
        state.put("simCards", simCards);
        state.put("activeSlotId", cardGateway.getActiveSlotId(resolvedSide));
        state.put("fleet", buildFleetList(staffSide));
        Long kioskStation = findKioskStation().map(Station::getId).orElse(null);
        state.put("availableBatteries", batteryService.listAvailableAtStation(kioskStation));

        Map<String, Object> cardStatus = null;
        Map<String, Object> info = null;
        Map<String, Object> rental = null;
        List<Map<String, Object>> chipTxLogs = List.of();

        if (connected) {
            Map<String, Object> fetchedStatus = cardGateway.getCardStatus(resolvedSide);
            String connectedUid = String.valueOf(fetchedStatus.getOrDefault("cardUid", ""));
            if (!connectedUid.isEmpty()) {
                cardRepository.findByCardUid(connectedUid).ifPresent(c -> {
                    fetchedStatus.put("dbStatus", c.getStatus());
                    // Ví/điểm chỉ đọc được từ chip trong phiên PIN; phía Quầy (không có PIN khách) hiển thị bản sao CSDL
                    // (được cập nhật từ biên lai đã ký của chip ở mỗi giao dịch).
                    if (staffSide && !Boolean.TRUE.equals(fetchedStatus.get("walletReadable"))) {
                        fetchedStatus.put("walletBalance", c.getWalletBalance());
                        fetchedStatus.put("txCounter", c.getTxCounter());
                        fetchedStatus.put("ecoPoints", c.getEcoPoints());
                        fetchedStatus.put("walletSource", "DB_MIRROR");
                    }
                    fetchedStatus.put("hasPublicKey", c.getPublicKey() != null && !c.getPublicKey().isBlank());
                    String customerAvatarUrl = c.getCustomer() != null ? c.getCustomer().getAvatarUrl() : null;
                    fetchedStatus.put("avatarUrl", customerAvatarUrl);
                    if (!Boolean.TRUE.equals(fetchedStatus.get("authenticated"))
                            && (c.isHasAvatar() || (customerAvatarUrl != null && !customerAvatarUrl.isBlank()))) {
                        fetchedStatus.put("hasAvatar", true);
                    }
                });
            }
            fetchedStatus.put("cryptoMode", "AES-128-CBC + RSA-1024");
            cardStatus = fetchedStatus;
            boolean authenticated = Boolean.TRUE.equals(fetchedStatus.get("authenticated"));
            boolean hasInfo = Boolean.TRUE.equals(fetchedStatus.get("hasInfo"));
            if (authenticated && hasInfo) {
                info = cardGateway.readInfo(resolvedSide);
            }
            if (authenticated) {
                rental = cardGateway.getRentalState(resolvedSide);
                chipTxLogs = cardGateway.getOnCardTxLogs(resolvedSide);
            }
        }

        state.put("card", cardStatus);
        state.put("info", info);
        state.put("rental", rental);
        state.put("chipTxLogs", chipTxLogs);
        return state;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> setMode(String side, CardModeRequest req) {
        String mode = req != null ? req.mode() : "sim";
        cardGateway.setMode(side, mode);
        return buildState(side);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> connect(String side, CardConnectRequest req) {
        String reader = req != null ? req.reader() : null;
        cardGateway.connect(side, reader);
        return buildState(side);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> disconnect(String side) {
        cardGateway.disconnect(side);
        return buildState(side);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> selectSim(String side, SelectSimRequest req) {
        String target = req != null ? req.resolvedTarget() : "";
        cardGateway.selectVirtualCard(side, target);
        return buildState(side);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> resetBlankCard(String side) {
        cardGateway.resetBlankCard(side);
        return buildState(side);
    }

    @Transactional
    public Map<String, Object> createPin(String side, PinRequest req) {
        assertCardActiveAndAuthentic(side);
        String pin = req != null ? req.pin() : null;
        ValidationRules.validatePin(pin);
        cardGateway.createPin(side, pin);

        // Applet: CREATE_PIN để phiên ở trạng thái chưa đăng nhập & thẻ chưa có hồ sơ/ảnh (ISSUE không mang hồ sơ,
        // UNBLOCK xóa hồ sơ). Backend VERIFY_PIN bằng chính PIN vừa tạo, đẩy hồ sơ + ảnh từ CSDL (mã hóa bằng
        // Master Key mới) rồi LOGOUT — khách đăng nhập lại bằng PIN mới như trước.
        String cardUid = String.valueOf(cardGateway.getCardStatus(side).getOrDefault("cardUid", ""));
        Optional<Card> dbCard = cardUid.isEmpty() ? Optional.empty() : cardRepository.findByCardUid(cardUid);
        if (dbCard.isPresent()) {
            try {
                cardGateway.verifyPin(side, pin);
                pushProfileFromDb(side, dbCard.get());
            } catch (RuntimeException ex) {
                // PIN đã được tạo trên chip; lần VERIFY_PIN kế tiếp sẽ tự đồng bộ lại (xem verifyPin)
                logCustomerAction(cardUid, "PROFILE_PUSH_FAILED",
                        "Không thể ghi hồ sơ/ảnh từ CSDL xuống chip sau khi tạo PIN: " + ex.getMessage());
            } finally {
                if (cardGateway.isConnected(side)) {
                    cardGateway.logout(side);
                }
            }
        }

        cardUid = syncCardPinState(side);
        logCustomerAction(cardUid, "CREATE_PIN", "Thiết lập mã PIN mới cho thẻ");
        return buildState(side);
    }

    @Transactional(noRollbackFor = { IllegalArgumentException.class, IllegalStateException.class })
    public Map<String, Object> verifyPin(String side, PinRequest req) {
        assertCardActiveAndAuthentic(side);
        String pin = req != null ? req.pin() : null;
        ValidationRules.validatePin(pin);
        try {
            cardGateway.verifyPin(side, pin);
        } finally {
            if (cardGateway.isConnected(side)) {
                syncCardPinState(side);
            }
        }
        // Tự phục hồi & đồng bộ DB -> Chip:
        // - Thẻ chưa có hồ sơ (ví dụ lần đẩy sau CREATE_PIN bị gián đoạn): đẩy toàn bộ từ CSDL.
        // - Thẻ đã có hồ sơ: so sánh hồ sơ & ảnh giữa CSDL (vừa cập nhật trên Mobile App / Quầy) với chip,
        //   nếu có khác biệt thì tự động ghi xuống chip ngay trong phiên PIN này.
        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
        if (Boolean.TRUE.equals(status.get("authenticated")) && !cardUid.isEmpty()) {
            boolean hasInfo = Boolean.TRUE.equals(status.get("hasInfo"));
            cardRepository.findByCardUid(cardUid)
                    .filter(c -> !"DELETED".equalsIgnoreCase(c.getStatus()))
                    .ifPresent(c -> {
                        if (!hasInfo) {
                            pushProfileFromDb(side, c);
                        } else {
                            syncProfileDiffFromDb(side, c);
                        }
                    });
        }
        return buildState(side);
    }

    @Transactional(noRollbackFor = { IllegalArgumentException.class, IllegalStateException.class })
    public Map<String, Object> changePin(String side, ChangePinRequest req) {
        assertCardActiveAndAuthentic(side);
        String oldPin = req != null ? req.oldPin() : null;
        String newPin = req != null ? req.newPin() : null;

        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validatePin("oldPin", oldPin, errors);
        ValidationRules.validatePin("newPin", newPin, errors);
        if (errors.isEmpty() && oldPin.equals(newPin)) {
            errors.put("newPin", "Mã PIN mới không được trùng với mã PIN hiện tại.");
        }
        ValidationRules.throwIfErrors(errors);

        String cardUid;
        try {
            cardGateway.changePin(side, oldPin, newPin);
            cardUid = syncCardPinState(side);
        } catch (RuntimeException ex) {
            if (cardGateway.isConnected(side)) {
                syncCardPinState(side);
            }
            throw ex;
        }
        logCustomerAction(cardUid, "CHANGE_PIN", "Đổi mã PIN thẻ");
        return buildState(side);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> logout(String side) {
        cardGateway.logout(side);
        return buildState(side);
    }

    public Map<String, Object> getInfo(String side) {
        assertCardActiveAndAuthentic(side);
        return cardGateway.readInfo(side);
    }

    @Transactional
    public Map<String, Object> saveInfo(String side, UpdateInfoRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập thông tin cần cập nhật.");
        }

        Map<String, String> errors = new LinkedHashMap<>();
        String customerId = req.customerId() != null ? req.customerId().trim() : "";
        if (!customerId.isEmpty()) {
            ValidationRules.validateCustomerCode("customerId", customerId, errors);
        }
        ValidationRules.validateFullName("fullName", req.fullName(), errors);
        ValidationRules.validateDob("dob", req.dob(), errors);
        ValidationRules.validateIdNumber("idNumber", req.idNumber(), errors);
        ValidationRules.throwIfErrors(errors);

        String fullName = req.fullName().trim();
        String dob = req.dob().trim();
        String idNumber = req.idNumber().trim();

        // R2-4: kiểm tra định dạng dữ liệu (thuần đầu vào) trước, rồi mới chạm thẻ: thẻ phải có trong CSDL + AUTH
        assertCardActiveAndAuthentic(side);
        Map<String, Object> status = cardGateway.getCardStatus(side);
        requireCustomerPinSession(status);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
        Optional<Card> cardOpt = cardUid.isEmpty() ? Optional.empty() : cardRepository.findByCardUid(cardUid);

        if (customerId.isEmpty()) {
            if (Boolean.TRUE.equals(status.get("hasInfo"))) {
                customerId = String.valueOf(cardGateway.readInfo(side).get("customerId"));
            } else if (cardOpt.isPresent()) {
                customerId = cardOpt.get().getCustomer().getCustomerCode();
            } else {
                throw new FieldValidationException("customerId", "Vui lòng nhập mã khách hàng.");
            }
        }

        if (cardOpt.isPresent()) {
            Customer currentCustomer = cardOpt.get().getCustomer();

            Optional<Customer> byIdNumber = customerRepository.findByIdNumberHmac(piiCrypto.blindIndex(idNumber));
            if (byIdNumber.isPresent() && !byIdNumber.get().getId().equals(currentCustomer.getId())) {
                throw new FieldValidationException("idNumber", "Số CCCD / GPLX này đã được đăng ký cho khách hàng khác.");
            }

            Optional<Customer> byCode = customerRepository.findByCustomerCode(customerId);
            if (byCode.isPresent() && !byCode.get().getId().equals(currentCustomer.getId())) {
                throw new FieldValidationException("customerId", "Mã khách hàng này đã tồn tại trong hệ thống.");
            }

            cardGateway.saveInfo(side, customerId, fullName, dob, idNumber);

            currentCustomer.setCustomerCode(customerId);
            currentCustomer.setFullName(fullName);
            currentCustomer.setDob(dob);
            currentCustomer.setIdNumber(idNumber);
            customerRepository.save(currentCustomer);
        } else {
            cardGateway.saveInfo(side, customerId, fullName, dob, idNumber);
        }

        logCustomerAction(cardUid, "UPDATE_INFO", "Cập nhật thông tin cá nhân: " + fullName);
        return buildState(side);
    }

    @Transactional
    public Map<String, Object> uploadAvatar(String side, MultipartFile file) {
        assertCardActiveAndAuthentic(side);
        AvatarImageService.ProcessedAvatar processed = avatarImageService.processForChipAndCloud(file);
        Map<String, Object> status = cardGateway.getCardStatus(side);
        requireCustomerPinSession(status);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));

        Card card = !cardUid.isEmpty() ? cardRepository.findByCardUid(cardUid).orElse(null) : null;
        Customer customer = card != null ? card.getCustomer() : null;
        String oldAvatarUrl = customer != null ? customer.getAvatarUrl() : null;

        String newAvatarUrl = null;
        if (customer != null && avatarStorageService.isEnabled()) {
            newAvatarUrl = avatarStorageService.uploadAvatar(
                    "avatars/customers/" + customer.getId(),
                    processed.cloudBytes()
            );
        }

        try {
            cardGateway.setAvatar(side, processed.chipBytes());

            if (card != null && customer != null) {
                customer.setAvatarBytes(processed.chipBytes());
                customer.setAvatarUrl(newAvatarUrl);
                customerRepository.save(customer);

                card.setHasAvatar(true);
                cardRepository.save(card);
            }
        } catch (RuntimeException ex) {
            if (newAvatarUrl != null) {
                avatarStorageService.deleteByUrl(newAvatarUrl);
            }
            throw ex;
        }

        if (oldAvatarUrl != null && !oldAvatarUrl.equals(newAvatarUrl)) {
            avatarStorageService.deleteByUrl(oldAvatarUrl);
        }

        logCustomerAction(cardUid, "UPDATE_AVATAR", "Cập nhật ảnh đại diện trên thẻ");
        return buildState(side);
    }

    public byte[] getChipAvatar(String side) {
        if (!cardGateway.isConnected(side)) {
            return null;
        }
        Map<String, Object> status = cardGateway.getCardStatus(side);
        if (!Boolean.TRUE.equals(status.get("isIssued")) || !Boolean.TRUE.equals(status.get("authenticated"))) {
            return null;
        }
        try {
            assertCardActiveAndAuthentic(side);
        } catch (RuntimeException ex) {
            return null; // R2-4: thẻ lạ / bị khóa / không qua AUTH -> không trả ảnh
        }
        byte[] bytes = cardGateway.getAvatar(side);
        return (bytes == null || bytes.length == 0) ? null : bytes;
    }

    public Map<String, Object> getRental(String side) {
        assertCardActiveAndAuthentic(side, true);
        return cardGateway.getRentalState(side);
    }

    @Transactional
    public Map<String, Object> rentVehicle(String side, RentRequest req) {
        if (req == null || req.vehicleId() == null || req.vehicleId().isBlank()) {
            throw new FieldValidationException("vehicleId", "Vui lòng chọn xe điện cần thuê.");
        }
        Card card = requireValueCard(side, false);
        String cardUid = card.getCardUid();
        String vehicleId = req.vehicleId().trim();
        Station kioskStation = getKioskStation();

        Vehicle vehicle = vehicleRepository.findByIdForUpdate(vehicleId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy xe điện này tại trạm."));

        // B1-6: chỉ cho thuê xe đang đỗ tại đúng trạm của Kiosk này
        Long vehicleStationId = vehicle.getStation() != null ? vehicle.getStation().getId() : null;
        if (!kioskStation.getId().equals(vehicleStationId)) {
            throw new IllegalStateException("Xe điện này không thuộc trạm hiện tại, không thể thuê tại Kiosk này.");
        }
        if (!"AVAILABLE".equalsIgnoreCase(vehicle.getStatus())) {
            throw new IllegalStateException("Xe điện này hiện không sẵn sàng để thuê.");
        }

        if (req.batterySerial() != null && !req.batterySerial().isBlank()
                && !vehicle.getBatterySerial().equals(req.batterySerial().trim())) {
            throw new IllegalArgumentException("Mã seri pin không khớp với xe điện đã chọn.");
        }

        long nowSec = Instant.now().getEpochSecond();
        Instant checkoutAt = Instant.ofEpochSecond(nowSec);

        // Lưu & flush DB trước khi ghi chip để mọi lỗi khóa/ràng buộc hủy trước khi làm thay đổi chip
        vehicle.setStatus("RENTED");
        vehicle.setCurrentCardUid(cardUid);
        vehicle.setRentedAt(checkoutAt);
        vehicleRepository.saveAndFlush(vehicle);

        RentalSession session = new RentalSession();
        session.setCustomerId(card.getCustomer().getId());
        session.setCardUid(cardUid);
        session.setVehicleId(vehicle.getVehicleId());
        session.setBatterySerial(vehicle.getBatterySerial());
        session.setStartStationId(kioskStation.getId());
        session.setCheckoutAt(checkoutAt);
        session.setStatus("ACTIVE");
        rentalSessionRepository.saveAndFlush(session);

        // Nếu ghi chip thất bại, @Transactional tự động rollback toàn bộ DB trên
        cardGateway.rentVehicle(side, vehicle.getVehicleId(), vehicle.getBatterySerial(), nowSec);

        logCustomerAction(cardUid, "RENT", "Nhận xe điện " + vehicle.getVehicleId() + " tại " + kioskStation.getName());
        return buildState(side);
    }

    @Transactional
    public Map<String, Object> returnVehicle(String side, ReturnRequest req) {
        // Cho phép trả xe kể cả khi thẻ đang bị khóa (để thu hồi xe), nhưng thẻ phải có trong CSDL và có khóa công khai
        Card cardEntity = requireValueCard(side, true);
        String cardUid = cardEntity.getCardUid();
        if (req == null || !Boolean.TRUE.equals(req.dockLocked())) {
            throw new IllegalStateException("Vui lòng khóa xe chắc chắn vào trạm sạc trước khi trả xe.");
        }

        Map<String, Object> rental = cardGateway.getRentalState(side);
        if (!Boolean.TRUE.equals(rental.get("renting"))) {
            throw new IllegalStateException("Thẻ hiện không có giao dịch thuê xe nào đang hoạt động.");
        }

        String expectedBat = String.valueOf(rental.getOrDefault("batterySerial", ""));
        String actualBat = req.dockBatterySerial() != null ? req.dockBatterySerial().trim() : "";
        if (!expectedBat.equals(actualBat)) {
            throw new IllegalArgumentException("Mã pin trên xe không khớp với pin lúc nhận xe. Vui lòng kiểm tra lại.");
        }

        String vehicleId = String.valueOf(rental.getOrDefault("vehicleId", ""));
        long checkoutTs = ((Number) rental.getOrDefault("checkoutTs", 0L)).longValue();
        long returnTs = Math.max(Instant.now().getEpochSecond(), checkoutTs);
        Station endStation = getKioskStation();

        Map<String, Object> status = cardGateway.getCardStatus(side);
        long balanceBefore = ((Number) status.getOrDefault("walletBalance", 0L)).longValue();
        int cardTier = ((Number) status.getOrDefault("tier", 0)).intValue();

        long durSec = Math.max(0L, returnTs - checkoutTs);
        long estMinutes = durSec == 0L ? 1L : (durSec + 59L) / 60L;
        long estGross = estMinutes * 400L;
        int discPct = CardGatewayService.tierDiscount(cardTier);
        long estFinal = estGross - (estGross * discPct / 100L);
        if (balanceBefore < estFinal) {
            long missing = estFinal - balanceBefore;
            throw new IllegalStateException(
                    "Số dư ví không đủ để thanh toán cước (Cước: " + estFinal + "₫, Số dư: "
                            + balanceBefore + "₫, Còn thiếu: " + missing
                            + "₫). Vui lòng sang Quầy Nhân viên nạp thêm tiền rồi quẹt trả xe lại."
            );
        }

        byte[] nonce = CardGatewayService.generateNonce8();
        Map<String, Object> receipt = cardGateway.returnVehicle(side, returnTs, nonce);
        byte[] sigBytes = (byte[]) receipt.remove("signatureBytes");
        String sigBase64 = String.valueOf(receipt.getOrDefault("rsaSignature", ""));
        long finalFee = ((Number) receipt.get("finalFee")).longValue();
        long newBalance = ((Number) receipt.get("newBalance")).longValue();
        long txCounter = ((Number) receipt.get("txCounter")).longValue();
        // Số dư trước giao dịch suy ra từ biên lai đã ký (newBalance + finalFee)
        balanceBefore = newBalance + finalFee;

        // B1-9: chip đã trừ tiền — mọi lỗi từ đây trở đi phải để lại dấu vết đối soát
        ReconciliationService.ArmHandle recon = reconciliationService.armAfterChipCommit(
                new ReconciliationService.ChipCommit(cardUid, "PAY_RENTAL", txCounter, finalFee, balanceBefore,
                        newBalance, null, Instant.ofEpochSecond(returnTs), CardGatewayService.toHex(nonce), sigBase64,
                        endStation.getId(), null, "CUSTOMER"));

        boolean verified = cardGateway.verifyTransactionSignature(
                cardEntity.getPublicKey(), cardUid, (byte) 0x02, txCounter, finalFee, newBalance, returnTs, nonce, sigBytes
        );
        if (!verified) {
            recon.setReason("Xác thực biên lai thanh toán thất bại");
            throw new IllegalStateException("Xác thực giao dịch thanh toán thất bại!");
        }
        recon.markSignatureVerified();
        receipt.put("signatureVerified", true);
        receipt.put("vehicleId", vehicleId);
        receipt.put("batterySerial", expectedBat);
        receipt.put("checkoutTs", checkoutTs);

        // B1-6: xe (và pin đang gắn) chuyển về trạm trả xe
        vehicleRepository.findById(vehicleId).ifPresent(vehicle -> {
            vehicle.setStatus("AVAILABLE");
            vehicle.setCurrentCardUid(null);
            vehicle.setRentedAt(null);
            vehicle.setStation(endStation);
            vehicleRepository.save(vehicle);
            if (vehicle.getBatterySerial() != null) {
                batteryService.relocateAttachedBattery(vehicle.getBatterySerial(), endStation);
            }
        });

        Long completedSessionId = null;
        Optional<RentalSession> activeSessionOpt =
                rentalSessionRepository.findFirstByVehicleIdAndStatusOrderByCheckoutAtDesc(vehicleId, "ACTIVE");
        if (activeSessionOpt.isPresent()) {
            RentalSession session = activeSessionOpt.get();
            session.setEndStationId(endStation.getId());
            session.setReturnAt(Instant.ofEpochSecond(returnTs));
            session.setDurationSec(((Number) receipt.get("durationSec")).intValue());
            session.setBilledMinutes(((Number) receipt.get("billedMinutes")).intValue());
            session.setTierAtReturn(((Number) receipt.get("tier")).shortValue());
            session.setDiscountPercent(((Number) receipt.get("discountPercent")).shortValue());
            session.setGrossFee(((Number) receipt.get("grossFee")).intValue());
            session.setDiscountAmount(((Number) receipt.get("discountAmount")).intValue());
            session.setFinalFee((int) finalFee);
            session.setStatus("COMPLETED");
            session = rentalSessionRepository.save(session);
            completedSessionId = session.getId();
        }

        cardEntity.setWalletBalance(newBalance);
        cardEntity.setTxCounter(txCounter);
        cardRepository.save(cardEntity);

        WalletTransaction tx = new WalletTransaction();
        tx.setCardUid(cardUid);
        tx.setCustomerId(cardEntity.getCustomer().getId());
        tx.setStationId(endStation.getId());
        tx.setRentalSessionId(completedSessionId);
        tx.setTxType("PAY_RENTAL");
        tx.setTxCounter(txCounter);
        tx.setAmount((int) finalFee);
        tx.setBalanceBefore(balanceBefore);
        tx.setBalanceAfter(newBalance);
        tx.setTxTimestamp(Instant.ofEpochSecond(returnTs));
        tx.setServerNonceHex(CardGatewayService.toHex(nonce));
        tx.setRsaSignatureBase64(sigBase64);
        tx.setSignatureVerified(true);
        tx.setStatus(ReconciliationService.STATUS_COMPLETED);
        walletTransactionRepository.save(tx);

        logCustomerAction(cardUid, "RETURN",
                "Trả xe điện " + vehicleId + " tại " + endStation.getName() + " - Thanh toán: " + finalFee
                        + " VND (Số dư còn: " + newBalance + " VND, Mã GD #" + txCounter + ")");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("receipt", receipt);
        result.put("state", buildState(side));
        return result;
    }

    @Transactional
    public Map<String, Object> swapBattery(String side, SwapBatteryRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập thông tin đổi pin.");
        }
        String oldBat = req.oldBatterySerial() != null ? req.oldBatterySerial().trim() : "";
        String newBat = req.newBatterySerial() != null ? req.newBatterySerial().trim() : "";
        if (oldBat.isEmpty() || oldBat.length() > 20) {
            throw new FieldValidationException("oldBatterySerial", "Mã seri pin cũ không hợp lệ (1–20 ký tự).");
        }
        if (newBat.isEmpty() || newBat.length() > 20) {
            throw new FieldValidationException("newBatterySerial", "Mã seri pin mới không hợp lệ (1–20 ký tự).");
        }
        if (oldBat.equals(newBat)) {
            throw new FieldValidationException("newBatterySerial", "Mã seri pin mới không được trùng với pin cũ.");
        }
        if (req.returnedSoc() == null || req.returnedSoc() < 0 || req.returnedSoc() > 100) {
            throw new FieldValidationException("returnedSoc", "Dung lượng pin trả lại phải từ 0% đến 100%.");
        }
        int returnedSoc = req.returnedSoc();
        if (returnedSoc > 80) {
            throw new FieldValidationException("returnedSoc", "Pin hiện tại vẫn còn trên 80%, chưa cần đổi pin.");
        }
        Card card = requireValueCard(side, false);
        String cardUid = card.getCardUid();

        Map<String, Object> rental = cardGateway.getRentalState(side);
        if (!Boolean.TRUE.equals(rental.get("renting"))) {
            throw new IllegalStateException("Thẻ hiện không có giao dịch thuê xe nào đang hoạt động để đổi pin.");
        }
        String chipBat = String.valueOf(rental.getOrDefault("batterySerial", ""));
        if (!chipBat.equals(oldBat)) {
            throw new FieldValidationException("oldBatterySerial", "Mã seri pin cũ không khớp với pin đang gắn trên xe.");
        }

        final long swapCooldownSeconds = SWAP_COOLDOWN.toSeconds();
        Instant now = Instant.now();
        auditLogRepository.findFirstByCardUidAndActionOrderByCreatedAtDesc(cardUid, "SWAP_BATTERY")
                .ifPresent(lastSwap -> {
                    long elapsedSec = java.time.Duration.between(lastSwap.getCreatedAt(), now).getSeconds();
                    if (elapsedSec >= 0 && elapsedSec < swapCooldownSeconds) {
                        long remainSec = swapCooldownSeconds - elapsedSec;
                        long mins = remainSec / 60;
                        long secs = remainSec % 60;
                        String waitStr = mins > 0
                                ? (mins + " phút " + (secs > 0 ? secs + " giây" : "")).trim()
                                : (secs + " giây");
                        throw new org.springframework.web.server.ResponseStatusException(
                                org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,
                                "Bạn vừa đổi pin gần đây. Vui lòng chờ thêm " + waitStr + " trước khi đổi pin tiếp.");
                    }
                });
        Instant startOfDayVn = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .atStartOfDay(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .toInstant();
        long ecoRewardsToday = walletTransactionRepository.countEcoRewardsSince(cardUid, startOfDayVn);
        boolean allowReward = ecoRewardsToday < MAX_DAILY_ECO_REWARDS;

        String vehicleId = String.valueOf(rental.getOrDefault("vehicleId", ""));
        Vehicle vehicle = vehicleRepository.findByIdForUpdate(vehicleId)
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy xe điện đang thuê trong hệ thống."));
        // B1-10: pin cũ phải đúng là pin hệ thống ghi nhận đang gắn trên xe; xe phải đang được thuê bởi thẻ này
        if (!cardUid.equals(vehicle.getCurrentCardUid())) {
            throw new IllegalStateException("Xe điện này không được ghi nhận đang thuê bởi thẻ hiện tại.");
        }
        if (!oldBat.equals(vehicle.getBatterySerial())) {
            throw new FieldValidationException("oldBatterySerial", "Mã seri pin cũ không khớp với pin hệ thống ghi nhận trên xe.");
        }
        int handoutSoc = batteryService.getHandoutSoc(oldBat, vehicle);
        if (returnedSoc > handoutSoc) {
            throw new FieldValidationException("returnedSoc",
                    "Dung lượng pin trả lại (" + returnedSoc + "%) không thể cao hơn lúc nhận pin (" + handoutSoc + "%).");
        }

        Station swapStation = getKioskStation();
        batteryService.validateCabinetBatteryForSwap(newBat, vehicleId, swapStation.getId());

        boolean rewardBearing = allowReward && returnedSoc >= ECO_MIN_SOC_PERCENT && returnedSoc <= ECO_MAX_SOC_PERCENT;

        // R2-2: SWAP mang ts ‖ nonce8 của Server; thẻ trả biên lai miền TX loại 0x04 (ECO_REWARD) có chữ ký
        byte[] nonce = CardGatewayService.generateNonce8();
        long tsSec = now.getEpochSecond();
        Map<String, Object> swapRes = allowReward
                ? cardGateway.swapBattery(side, oldBat, newBat, returnedSoc, tsSec, nonce)
                : cardGateway.swapBattery(side, oldBat, newBat, returnedSoc, tsSec, nonce, false);
        long earnedPoints = ((Number) swapRes.get("earnedPoints")).longValue();
        long ecoPoints = ((Number) swapRes.get("ecoPoints")).longValue();
        long txCounter = ((Number) swapRes.get("txCounter")).longValue();
        byte[] sigBytes = (byte[]) swapRes.remove("signatureBytes");
        String sigBase64 = String.valueOf(swapRes.getOrDefault("signatureBase64", ""));
        long pointsBefore = ecoPoints - earnedPoints;

        // Chip đã đổi pin + cộng điểm + tăng txCounter — lỗi phía sau (chữ ký sai, ghi DB lỗi) phải được đối soát.
        // Với ECO_REWARD, cột balance_* của wallet_transactions là Eco-Points (khớp trường newBalance đã ký).
        ReconciliationService.ArmHandle recon = reconciliationService.armAfterChipCommit(
                new ReconciliationService.ChipCommit(cardUid, TX_TYPE_ECO_REWARD, txCounter, earnedPoints, pointsBefore,
                        ecoPoints, ecoPoints, Instant.ofEpochSecond(tsSec), CardGatewayService.toHex(nonce),
                        sigBase64, swapStation.getId(), null, "CUSTOMER"));

        boolean verified = cardGateway.verifyTransactionSignature(
                card.getPublicKey(), cardUid, (byte) 0x04, txCounter, earnedPoints, ecoPoints, tsSec, nonce, sigBytes);
        if (!verified) {
            recon.setReason("Chữ ký RSA của biên lai đổi pin / thưởng Eco-Points không hợp lệ");
            throw new IllegalStateException("Chữ ký số RSA-1024 của biên lai đổi pin (thưởng Eco-Points) không hợp lệ!");
        }
        recon.markSignatureVerified();
        long expectedEarned = rewardBearing ? ECO_REWARD_POINTS : 0L;
        if (!allowReward && earnedPoints > 0) {
            recon.setReason("Thẻ cộng thưởng Eco-Points trái quy định khi đã vượt giới hạn thưởng trong ngày");
            throw new IllegalStateException(
                    "Biên lai đổi pin không khớp chính sách thưởng Eco-Points! Thẻ đã được khóa để đối soát.");
        }
        if (earnedPoints != expectedEarned) {
            recon.setReason("Số điểm thưởng Eco-Points trên biên lai (" + earnedPoints
                    + ") không khớp quy định (" + expectedEarned + ")");
            throw new IllegalStateException(
                    "Số điểm thưởng Eco-Points từ thẻ không hợp lệ! Thẻ đã được khóa để đối soát.");
        }

        short newBatSoc = batteryService.completeSwapInDb(oldBat, newBat, returnedSoc, vehicle, swapStation);
        vehicle.setBatterySerial(newBat);
        vehicle.setBatterySoc(newBatSoc);
        vehicleRepository.save(vehicle);
        rentalSessionRepository.findFirstByVehicleIdAndStatusOrderByCheckoutAtDesc(vehicleId, "ACTIVE")
                .ifPresent(session -> {
                    session.setBatterySerial(newBat);
                    rentalSessionRepository.save(session);
                });
        card.setEcoPoints(ecoPoints);
        card.setTxCounter(txCounter);
        if (earnedPoints > 0) {
            card.setLastEcoRewardAt(now);
        }
        cardRepository.save(card);

        WalletTransaction ecoTx = new WalletTransaction();
        ecoTx.setCardUid(cardUid);
        ecoTx.setCustomerId(card.getCustomer().getId());
        ecoTx.setStationId(swapStation.getId());
        rentalSessionRepository.findFirstByVehicleIdAndStatusOrderByCheckoutAtDesc(vehicleId, "ACTIVE")
                .ifPresent(session -> ecoTx.setRentalSessionId(session.getId()));
        ecoTx.setTxType(TX_TYPE_ECO_REWARD);
        ecoTx.setTxCounter(txCounter);
        ecoTx.setAmount((int) earnedPoints);
        ecoTx.setBalanceBefore(pointsBefore);
        ecoTx.setBalanceAfter(ecoPoints);
        ecoTx.setTxTimestamp(Instant.ofEpochSecond(tsSec));
        ecoTx.setServerNonceHex(CardGatewayService.toHex(nonce));
        ecoTx.setRsaSignatureBase64(sigBase64);
        ecoTx.setSignatureVerified(true);
        ecoTx.setStatus(ReconciliationService.STATUS_COMPLETED);
        walletTransactionRepository.save(ecoTx);

        logCustomerAction(cardUid, "SWAP_BATTERY",
                "Đổi pin xe " + vehicleId + " tại " + swapStation.getName() + " (" + oldBat + " -> " + newBat
                        + ", Pin trả lại: " + returnedSoc + "%, +" + earnedPoints + " Eco-Points)");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("earnedPoints", earnedPoints);
        result.put("ecoPoints", ecoPoints);
        result.put("txCounter", txCounter);
        result.put("rsaSignature", sigBase64);
        result.put("signatureVerified", true);
        result.put("oldBatterySerial", oldBat);
        result.put("newBatterySerial", newBat);
        result.put("returnedSoc", returnedSoc);
        result.put("dailyLimitReached", !allowReward);
        result.put("state", buildState(side));
        return result;
    }

    @Transactional
    public Map<String, Object> redeemEcoPoints(String side, RedeemPointsRequest req) {
        if (req == null || req.points() == null || req.points() <= 0 || req.points() > 200_000L) {
            throw new FieldValidationException("points", "Số Eco-Points quy đổi phải lớn hơn 0.");
        }
        long points = req.points();
        Card cardEntity = requireValueCard(side, false);
        String cardUid = cardEntity.getCardUid();
        Station station = getKioskStation();

        Map<String, Object> status = cardGateway.getCardStatus(side);
        long balanceBefore = ((Number) status.getOrDefault("walletBalance", 0L)).longValue();
        long currentEcoPoints = ((Number) status.getOrDefault("ecoPoints", 0L)).longValue();
        if (points > currentEcoPoints) {
            throw new FieldValidationException(
                    "points",
                    "Số Eco-Points trên thẻ không đủ (hiện có " + currentEcoPoints + " điểm)."
            );
        }

        byte[] nonce = CardGatewayService.generateNonce8();
        long tsSec = Instant.now().getEpochSecond();
        Map<String, Object> res = cardGateway.redeemEcoPoints(side, points, tsSec, nonce);
        byte[] sigBytes = (byte[]) res.remove("signatureBytes");
        String sigBase64 = String.valueOf(res.getOrDefault("signatureBase64", ""));
        long txCounter = ((Number) res.get("txCounter")).longValue();
        long newBalance = ((Number) res.get("newBalance")).longValue();
        long remainingPoints = ((Number) res.get("remainingPoints")).longValue();
        long creditedVnd = ((Number) res.get("creditedVnd")).longValue();
        balanceBefore = newBalance - creditedVnd;

        // B1-9: chip đã cộng tiền / trừ điểm — lỗi phía sau phải được ghi nhận đối soát
        ReconciliationService.ArmHandle recon = reconciliationService.armAfterChipCommit(
                new ReconciliationService.ChipCommit(cardUid, "REDEEM_ECO", txCounter, creditedVnd, balanceBefore,
                        newBalance, remainingPoints, Instant.ofEpochSecond(tsSec), CardGatewayService.toHex(nonce),
                        sigBase64, station.getId(), null, "CUSTOMER"));

        boolean verified = cardGateway.verifyTransactionSignature(
                cardEntity.getPublicKey(), cardUid, (byte) 0x03, txCounter, creditedVnd, newBalance, tsSec, nonce, sigBytes
        );
        if (!verified) {
            recon.setReason("Xác thực giao dịch quy đổi điểm thưởng thất bại");
            throw new IllegalStateException("Xác thực giao dịch quy đổi điểm thưởng thất bại!");
        }
        recon.markSignatureVerified();

        cardEntity.setWalletBalance(newBalance);
        cardEntity.setTxCounter(txCounter);
        cardEntity.setEcoPoints(remainingPoints);
        cardRepository.save(cardEntity);

        WalletTransaction tx = new WalletTransaction();
        tx.setCardUid(cardUid);
        tx.setCustomerId(cardEntity.getCustomer().getId());
        tx.setStationId(station.getId());
        tx.setTxType("REDEEM_ECO");
        tx.setTxCounter(txCounter);
        tx.setAmount((int) creditedVnd);
        tx.setBalanceBefore(balanceBefore);
        tx.setBalanceAfter(newBalance);
        tx.setTxTimestamp(Instant.ofEpochSecond(tsSec));
        tx.setServerNonceHex(CardGatewayService.toHex(nonce));
        tx.setRsaSignatureBase64(sigBase64);
        tx.setSignatureVerified(true);
        tx.setStatus(ReconciliationService.STATUS_COMPLETED);
        walletTransactionRepository.save(tx);

        logCustomerAction(cardUid, "REDEEM_ECO",
                "Đổi " + points + " Eco-Points sang +" + creditedVnd + " VND (Số dư mới: "
                        + newBalance + " VND, còn " + remainingPoints + " điểm, Mã GD #" + txCounter + ")");

        Map<String, Object> txDto = new LinkedHashMap<>();
        txDto.put("txType", "REDEEM_ECO");
        txDto.put("pointsRedeemed", points);
        txDto.put("creditedVnd", creditedVnd);
        txDto.put("balanceBefore", balanceBefore);
        txDto.put("newBalance", newBalance);
        txDto.put("remainingPoints", remainingPoints);
        txDto.put("txCounter", txCounter);
        txDto.put("rsaSignature", sigBase64);
        txDto.put("signatureVerified", verified);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("transaction", txDto);
        result.put("state", buildState(side));
        return result;
    }

    private List<Map<String, Object>> buildFleetList(boolean includeRenterInfo) {
        Optional<Station> stationOpt = findKioskStation();
        List<Vehicle> vehicles = stationOpt
                .map(s -> vehicleRepository.findByStationIdOrderByVehicleIdAsc(s.getId()))
                .orElseGet(vehicleRepository::findAllByOrderByVehicleIdAsc);

        List<String> rentedUids = new ArrayList<>();
        for (Vehicle v : vehicles) {
            if (v.getCurrentCardUid() != null && !v.getCurrentCardUid().isBlank()) {
                rentedUids.add(v.getCurrentCardUid());
            }
        }
        Map<String, String> ownerByUid = new LinkedHashMap<>();
        if (includeRenterInfo && !rentedUids.isEmpty()) {
            for (Card c : cardRepository.findByCardUidInWithCustomer(rentedUids)) {
                ownerByUid.put(c.getCardUid(), c.getCustomer().getFullName());
            }
        }

        List<Map<String, Object>> out = new ArrayList<>(vehicles.size());
        for (Vehicle v : vehicles) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("vehicleId", v.getVehicleId());
            m.put("model", v.getModel());
            m.put("batterySerial", v.getBatterySerial());
            m.put("batterySoc", v.getBatterySoc());
            m.put("status", v.getStatus());
            // B1-2: màn hình Kiosk khách hàng (công khai) không hiển thị ai đang thuê xe
            if (includeRenterInfo) {
                m.put("rentedByUid", v.getCurrentCardUid());
                String rentedByName = (v.getCurrentCardUid() != null && !v.getCurrentCardUid().isBlank())
                        ? ownerByUid.get(v.getCurrentCardUid())
                        : null;
                m.put("rentedByName", rentedByName);
            }
            m.put("rentedAt", v.getRentedAt() != null ? v.getRentedAt().toString() : null);
            out.add(m);
        }
        return out;
    }

    /**
     * Đẩy hồ sơ (SET_INFO) và ảnh đại diện (SET_AVATAR, mảnh 192B) của khách từ CSDL xuống chip.
     * Yêu cầu phiên PIN đã xác minh. Dùng sau CREATE_PIN (thẻ mới phát hành / ghi đè / sau UNBLOCK).
     */
    private void pushProfileFromDb(String side, Card card) {
        Customer customer = card.getCustomer();
        cardGateway.saveInfo(side, customer.getCustomerCode(), customer.getFullName(), customer.getDob(),
                customer.getIdNumber());
        byte[] avatarBytes = customer.getAvatarBytes();
        boolean avatarOnChip = false;
        if (avatarBytes != null && avatarBytes.length > 0) {
            try {
                cardGateway.setAvatar(side, avatarBytes);
                avatarOnChip = true;
            } catch (RuntimeException ex) {
                logCustomerAction(card.getCardUid(), "AVATAR_PUSH_FAILED",
                        "Không thể ghi ảnh đại diện từ CSDL xuống chip: " + ex.getMessage());
            }
        }
        card.setHasAvatar(avatarOnChip);
        cardRepository.save(card);
        logCustomerAction(card.getCardUid(), "PROFILE_PUSHED",
                "Đồng bộ hồ sơ" + (avatarOnChip ? " & ảnh đại diện" : "") + " từ CSDL xuống chip (AES-128 Master Key mới)");
    }

    /**
     * Đối chiếu hồ sơ và ảnh đại diện trong CSDL với dữ liệu đang lưu trên chip.
     * Nếu khách đã sửa thông tin hoặc đổi ảnh trên Mobile App / Quầy thì tự động đẩy phần thay đổi xuống chip
     * trong phiên PIN đã xác minh.
     */
    private void syncProfileDiffFromDb(String side, Card card) {
        Customer customer = card.getCustomer();
        Map<String, Object> chipInfo = cardGateway.readInfo(side);
        String chipCustomerId = stringOrEmpty(chipInfo.get("customerId"));
        String chipFullName = stringOrEmpty(chipInfo.get("fullName"));
        String chipDob = stringOrEmpty(chipInfo.get("dob"));
        String chipIdNumber = stringOrEmpty(chipInfo.get("idNumber"));

        String dbCustomerId = firstNonBlank(customer.getCustomerCode(), chipCustomerId);
        String dbFullName = firstNonBlank(customer.getFullName(), chipFullName);
        String dbDob = firstNonBlank(customer.getDob(), chipDob);
        String dbIdNumber = firstNonBlank(customer.getIdNumber(), chipIdNumber);

        boolean infoChanged = !dbCustomerId.equals(chipCustomerId)
                || !dbFullName.equals(chipFullName)
                || !dbDob.equals(chipDob)
                || !dbIdNumber.equals(chipIdNumber);
        boolean infoSynced = false;
        if (infoChanged && !dbCustomerId.isEmpty() && !dbFullName.isEmpty() && !dbDob.isEmpty() && !dbIdNumber.isEmpty()) {
            cardGateway.saveInfo(side, dbCustomerId, dbFullName, dbDob, dbIdNumber);
            infoSynced = true;
        }

        boolean avatarSynced = false;
        byte[] dbAvatar = customer.getAvatarBytes();
        if (dbAvatar != null && dbAvatar.length > 0) {
            byte[] chipAvatar = null;
            try {
                chipAvatar = cardGateway.getAvatar(side);
            } catch (RuntimeException ignored) {
                // Nếu chip chưa có ảnh hoặc đọc lỗi thì vẫn thử đẩy ảnh mới từ CSDL xuống
            }
            if (chipAvatar == null || !Arrays.equals(chipAvatar, dbAvatar)) {
                try {
                    cardGateway.setAvatar(side, dbAvatar);
                    avatarSynced = true;
                    if (!card.isHasAvatar()) {
                        card.setHasAvatar(true);
                        cardRepository.save(card);
                    }
                } catch (RuntimeException ex) {
                    logCustomerAction(card.getCardUid(), "AVATAR_PUSH_FAILED",
                            "Không thể đồng bộ ảnh đại diện từ CSDL xuống chip: " + ex.getMessage());
                }
            } else if (!card.isHasAvatar()) {
                card.setHasAvatar(true);
                cardRepository.save(card);
            }
        }

        if (infoSynced || avatarSynced) {
            String detail = infoSynced && avatarSynced
                    ? "Tự động đồng bộ hồ sơ & ảnh đại diện mới từ CSDL xuống chip khi đăng nhập PIN"
                    : infoSynced
                            ? "Tự động đồng bộ hồ sơ mới từ CSDL xuống chip khi đăng nhập PIN"
                            : "Tự động đồng bộ ảnh đại diện mới từ CSDL xuống chip khi đăng nhập PIN";
            logCustomerAction(card.getCardUid(), "PROFILE_SYNCED", detail);
        }
    }

    private static String stringOrEmpty(Object val) {
        return val == null ? "" : String.valueOf(val).trim();
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        return fallback != null ? fallback.trim() : "";
    }

    /** Hồ sơ/ảnh trên chip chỉ ghi được trong phiên PIN đã xác minh (applet: 6985 nếu chưa có PIN, 6982 nếu chưa xác minh). */
    private static void requireCustomerPinSession(Map<String, Object> status) {
        if (!Boolean.TRUE.equals(status.get("isIssued"))) {
            throw new IllegalStateException("Thẻ chưa được phát hành.");
        }
        if (!Boolean.TRUE.equals(status.get("hasPin"))) {
            throw new IllegalStateException("Vui lòng tạo mã PIN cho thẻ trước khi cập nhật hồ sơ hoặc ảnh đại diện.");
        }
        if (!Boolean.TRUE.equals(status.get("authenticated"))) {
            throw new IllegalStateException("Vui lòng xác thực mã PIN trước khi thực hiện thao tác này.");
        }
    }

    private String syncCardPinState(String side) {
        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
        if (!cardUid.isEmpty()) {
            boolean hasPin = Boolean.TRUE.equals(status.get("hasPin"));
            boolean pinLocked = Boolean.TRUE.equals(status.get("pinLocked"));
            short pinTries = ((Number) status.getOrDefault("pinTries", 0)).shortValue();

            cardRepository.findByCardUid(cardUid).ifPresent(card -> {
                card.setHasPin(hasPin);
                card.setPinLocked(pinLocked);
                card.setPinTries(pinTries);
                cardRepository.save(card);
            });
        }
        return cardUid;
    }

    public static final String ERR_CARD_NOT_REGISTERED =
            "Thẻ chưa được đăng ký trong hệ thống. Vui lòng liên hệ quầy nhân viên để phát hành thẻ.";

    /**
     * R2-4: Mọi thao tác thẻ tại Kiosk (tạo/xác minh/đổi PIN, đọc/ghi hồ sơ & ảnh, thuê xe) đều fail-closed:
     * thẻ phải được cắm, đã phát hành, có bản ghi CSDL ở trạng thái ACTIVE, đã đăng ký khóa công khai RSA
     * và vượt qua thử thách AUTH (0x05) gắn với UID trong CSDL. Kiểm tra chạy TRƯỚC mọi APDU PIN nên
     * thẻ lạ/thẻ giả không bị trừ lượt PIN và không bị dùng làm "máy thử PIN". Chỉ /api/state được bỏ qua.
     */
    private Card assertCardActiveAndAuthentic(String side) {
        return assertCardActiveAndAuthentic(side, false);
    }

    /** {@code allowLocked}: chỉ cho đọc trạng thái thuê của thẻ LOCKED (để vẫn trả được xe đang thuê). */
    private Card assertCardActiveAndAuthentic(String side, boolean allowLocked) {
        if (!cardGateway.isConnected(side)) {
            throw new IllegalStateException("Vui lòng cắm thẻ vào đầu đọc trước khi thực hiện thao tác.");
        }
        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
        if (!Boolean.TRUE.equals(status.get("isIssued")) || cardUid.isEmpty()) {
            throw new IllegalStateException("Thẻ chưa được phát hành. Vui lòng liên hệ quầy nhân viên.");
        }
        Card card = cardRepository.findByCardUid(cardUid)
                .orElseThrow(() -> new IllegalStateException(ERR_CARD_NOT_REGISTERED));
        boolean locked = "LOCKED".equalsIgnoreCase(card.getStatus());
        if (locked && !allowLocked) {
            throw new IllegalStateException(
                    "Thẻ đã bị khóa bởi quầy nhân viên. Vui lòng liên hệ nhân viên để được hỗ trợ.");
        }
        if ("DELETED".equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ này đã bị thu hồi/xóa khỏi hệ thống.");
        }
        if (!locked && !"ACTIVE".equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ không ở trạng thái hoạt động. Vui lòng liên hệ quầy nhân viên.");
        }
        if (card.getPublicKey() == null || card.getPublicKey().isBlank()) {
            throw new IllegalStateException(ERR_NO_PUBLIC_KEY);
        }
        cardGateway.verifyCardChallenge(side, card.getCardUid(), card.getPublicKey());
        return card;
    }

    /**
     * B1-6: Trạm của Kiosk này — xanhsm.kiosk.station-id (KIOSK_STATION_ID) nếu cấu hình,
     * ngược lại xanhsm.station.code (KIOSK_STATION_CODE, mặc định ST-HN-01) như trước đây.
     */
    public Optional<Station> findKioskStation() {
        if (kioskStationId != null) {
            return stationRepository.findById(kioskStationId);
        }
        return stationRepository.findByCode(defaultStationCode);
    }

    public Station getKioskStation() {
        return findKioskStation()
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy cấu hình trạm của Kiosk."));
    }

    /**
     * B1-8: Điều kiện chung cho mọi thao tác thay đổi giá trị (thuê/trả/đổi pin/quy đổi điểm):
     * thẻ phải được cắm, có hồ sơ trong CSDL, chưa bị xóa (và chưa bị khóa nếu {@code allowLocked=false}),
     * ĐÃ đăng ký khóa công khai RSA và vượt qua thử thách chữ ký (chống thẻ giả). Không bao giờ bỏ qua xác minh.
     */
    private Card requireValueCard(String side, boolean allowLocked) {
        if (!cardGateway.isConnected(side)) {
            throw new IllegalStateException("Vui lòng cắm thẻ vào đầu đọc trước khi thực hiện giao dịch.");
        }
        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
        if (cardUid.isEmpty()) {
            throw new IllegalStateException("Thẻ chưa được phát hành hoặc không hợp lệ.");
        }
        Card card = cardRepository.findByCardUid(cardUid)
                .orElseThrow(() -> new IllegalStateException("Thẻ chưa được đăng ký trong hệ thống."));
        if ("DELETED".equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ này đã bị thu hồi/xóa khỏi hệ thống.");
        }
        if (!allowLocked && "LOCKED".equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException(
                    "Thẻ đã bị khóa bởi quầy nhân viên. Vui lòng liên hệ nhân viên để được hỗ trợ.");
        }
        if (card.getPublicKey() == null || card.getPublicKey().isBlank()) {
            throw new IllegalStateException(ERR_NO_PUBLIC_KEY);
        }
        cardGateway.verifyCardChallenge(side, card.getCardUid(), card.getPublicKey());
        // Applet: RENT/SWAP/RETURN/REDEEM yêu cầu phiên PIN đã xác minh
        if (!Boolean.TRUE.equals(status.get("authenticated"))) {
            throw new IllegalStateException("Vui lòng xác thực mã PIN trước khi thực hiện thao tác này.");
        }
        return card;
    }

    /** B1-2: phía khách hàng chỉ thấy UID đã che, không thấy tên chủ thẻ. */
    private static List<Map<String, Object>> maskSimCards(List<Map<String, Object>> simCards) {
        List<Map<String, Object>> out = new ArrayList<>(simCards.size());
        for (Map<String, Object> original : simCards) {
            Map<String, Object> m = new LinkedHashMap<>(original);
            String uid = String.valueOf(original.getOrDefault("cardUid", ""));
            String masked = maskUid(uid);
            String label = original.get("slotId") + " · " + (uid.isEmpty() ? "Phôi trắng" : masked);
            if (Boolean.TRUE.equals(original.get("busyByOther"))) {
                label = label + " (Đang cắm ở " + ("admin".equals(original.get("holderSide"))
                        ? "Quầy Nhân viên" : "Trạm Khách hàng") + ")";
            }
            m.put("cardUid", masked);
            m.put("label", label);
            out.add(m);
        }
        return out;
    }

    public static String maskUid(String uid) {
        if (uid == null || uid.isEmpty()) {
            return "";
        }
        if (uid.length() <= 8) {
            return uid.substring(0, Math.min(2, uid.length())) + "****";
        }
        return uid.substring(0, 4) + "****" + uid.substring(uid.length() - 4);
    }

    private void logCustomerAction(String cardUid, String action, String details) {
        CardAuditLog log = new CardAuditLog();
        log.setCardUid(cardUid != null && !cardUid.isEmpty() ? cardUid : null);
        log.setActorRole("CUSTOMER");
        log.setAction(action);
        log.setDetails(details);
        auditLogRepository.save(log);
    }
}
