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
    private final String defaultStationCode;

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
            @Value("${xanhsm.station.code:ST-HN-01}") String defaultStationCode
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
        this.defaultStationCode = defaultStationCode;
    }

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
        state.put("simCards", cardGateway.listVirtualCards(resolvedSide));
        state.put("activeSlotId", cardGateway.getActiveSlotId(resolvedSide));
        state.put("fleet", buildFleetList());
        Long defaultStationId = stationRepository.findByCode(defaultStationCode).map(Station::getId).orElse(null);
        state.put("availableBatteries", batteryService.listAvailableAtStation(defaultStationId));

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

        // Nếu tạo lại PIN sau khi Admin mở khóa PUK (chip đã xóa dữ liệu mã hóa cũ theo Phương án 1),
        // tự động đồng bộ lại hồ sơ & ảnh đại diện từ CSDL xuống chip để mã hóa bằng Master Key mới.
        Map<String, Object> postStatus = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(postStatus.getOrDefault("cardUid", ""));
        if (!Boolean.TRUE.equals(postStatus.get("hasInfo")) && !cardUid.isEmpty()) {
            cardRepository.findByCardUid(cardUid).ifPresent(card -> {
                Customer customer = card.getCustomer();
                cardGateway.verifyPin(side, pin);
                try {
                    cardGateway.saveInfo(
                            side,
                            customer.getCustomerCode(),
                            customer.getFullName(),
                            customer.getDob(),
                            customer.getIdNumber()
                    );
                    byte[] avatarBytes = customer.getAvatarBytes();
                    if (avatarBytes != null && avatarBytes.length > 0) {
                        cardGateway.setAvatar(side, avatarBytes);
                    }
                } finally {
                    cardGateway.logout(side);
                }
            });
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
        return cardGateway.readInfo(side);
    }

    @Transactional
    public Map<String, Object> saveInfo(String side, UpdateInfoRequest req) {
        assertCardActiveAndAuthentic(side);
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

        Map<String, Object> currentInfo = cardGateway.readInfo(side);
        if (customerId.isEmpty()) {
            customerId = String.valueOf(currentInfo.get("customerId"));
        }

        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));

        Optional<Card> cardOpt = cardUid.isEmpty() ? Optional.empty() : cardRepository.findByCardUid(cardUid);
        if (cardOpt.isPresent()) {
            Customer currentCustomer = cardOpt.get().getCustomer();

            Optional<Customer> byIdNumber = customerRepository.findByIdNumber(idNumber);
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
        if (!Boolean.TRUE.equals(status.get("isIssued"))) {
            return null;
        }
        byte[] bytes = cardGateway.getAvatar(side);
        return (bytes == null || bytes.length == 0) ? null : bytes;
    }

    public Map<String, Object> getRental(String side) {
        return cardGateway.getRentalState(side);
    }

    @Transactional
    public Map<String, Object> rentVehicle(String side, RentRequest req) {
        assertCardActiveAndAuthentic(side);
        if (req == null || req.vehicleId() == null || req.vehicleId().isBlank()) {
            throw new FieldValidationException("vehicleId", "Vui lòng chọn xe điện cần thuê.");
        }
        String vehicleId = req.vehicleId().trim();
        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
        if (cardUid.isEmpty()) {
            throw new IllegalStateException("Thẻ chưa được phát hành hoặc không hợp lệ.");
        }
        Card card = cardRepository.findByCardUid(cardUid)
                .orElseThrow(() -> new IllegalStateException("Thẻ chưa được đăng ký trong hệ thống."));

        Vehicle vehicle = vehicleRepository.findByIdForUpdate(vehicleId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy xe điện này tại trạm."));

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

        Station startStation = vehicle.getStation() != null ? vehicle.getStation() : getDefaultStation();
        RentalSession session = new RentalSession();
        session.setCustomerId(card.getCustomer().getId());
        session.setCardUid(cardUid);
        session.setVehicleId(vehicle.getVehicleId());
        session.setBatterySerial(vehicle.getBatterySerial());
        session.setStartStationId(startStation.getId());
        session.setCheckoutAt(checkoutAt);
        session.setStatus("ACTIVE");
        rentalSessionRepository.saveAndFlush(session);

        // Nếu ghi chip thất bại, @Transactional tự động rollback toàn bộ DB trên
        cardGateway.rentVehicle(side, vehicle.getVehicleId(), vehicle.getBatterySerial(), nowSec);

        logCustomerAction(cardUid, "RENT", "Nhận xe điện " + vehicle.getVehicleId());
        return buildState(side);
    }

    @Transactional
    public Map<String, Object> returnVehicle(String side, ReturnRequest req) {
        verifyCardAuthenticityOnly(side);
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

        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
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

        Card cardEntity = cardUid.isEmpty() ? null : cardRepository.findByCardUid(cardUid).orElse(null);
        boolean verified = true;
        if (cardEntity != null && cardEntity.getPublicKey() != null && !cardEntity.getPublicKey().isBlank()) {
            verified = cardGateway.verifyTransactionSignature(
                    cardEntity.getPublicKey(), cardUid, (byte) 0x02, txCounter, finalFee, newBalance, returnTs, nonce, sigBytes
            );
            if (!verified) {
                throw new IllegalStateException("Xác thực giao dịch thanh toán thất bại!");
            }
        }
        receipt.put("signatureVerified", verified);
        receipt.put("vehicleId", vehicleId);
        receipt.put("batterySerial", expectedBat);
        receipt.put("checkoutTs", checkoutTs);

        vehicleRepository.findById(vehicleId).ifPresent(vehicle -> {
            vehicle.setStatus("AVAILABLE");
            vehicle.setCurrentCardUid(null);
            vehicle.setRentedAt(null);
            vehicleRepository.save(vehicle);
        });

        Station endStation = getDefaultStation();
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

        if (cardEntity != null) {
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
            tx.setSignatureVerified(verified);
            walletTransactionRepository.save(tx);
        }

        logCustomerAction(cardUid, "RETURN",
                "Trả xe điện " + vehicleId + " - Thanh toán: " + finalFee + " VND (Số dư còn: " + newBalance + " VND, Mã GD #" + txCounter + ")");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("receipt", receipt);
        result.put("state", buildState(side));
        return result;
    }

    @Transactional
    public Map<String, Object> swapBattery(String side, SwapBatteryRequest req) {
        assertCardActiveAndAuthentic(side);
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

        Map<String, Object> rental = cardGateway.getRentalState(side);
        if (!Boolean.TRUE.equals(rental.get("renting"))) {
            throw new IllegalStateException("Thẻ hiện không có giao dịch thuê xe nào đang hoạt động để đổi pin.");
        }
        String chipBat = String.valueOf(rental.getOrDefault("batterySerial", ""));
        if (!chipBat.equals(oldBat)) {
            throw new FieldValidationException("oldBatterySerial", "Mã seri pin cũ không khớp với pin đang gắn trên xe.");
        }

        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));

        final long swapCooldownSeconds = 300L;
        final long maxDailyEcoRewards = 3L;
        boolean allowReward = true;
        if (!cardUid.isEmpty()) {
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
                            throw new IllegalStateException(
                                    "Bạn vừa đổi pin gần đây. Vui lòng chờ thêm " + waitStr + " trước khi đổi pin tiếp.");
                        }
                    });
            Instant startOfDayVn = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                    .atStartOfDay(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                    .toInstant();
            long swapsToday = auditLogRepository.countByCardUidAndActionAndCreatedAtGreaterThanEqual(
                    cardUid, "SWAP_BATTERY", startOfDayVn);
            allowReward = swapsToday < maxDailyEcoRewards;
        }

        String vehicleId = String.valueOf(rental.getOrDefault("vehicleId", ""));
        Station swapStation = getDefaultStation();
        batteryService.validateCabinetBatteryForSwap(newBat, vehicleId, swapStation != null ? swapStation.getId() : null);

        Map<String, Object> swapRes = cardGateway.swapBattery(side, oldBat, newBat, returnedSoc, allowReward);
        long earnedPoints = ((Number) swapRes.get("earnedPoints")).longValue();
        long ecoPoints = ((Number) swapRes.get("ecoPoints")).longValue();

        vehicleRepository.findById(vehicleId).ifPresent(vehicle -> {
            short newBatSoc = batteryService.completeSwapInDb(oldBat, newBat, returnedSoc, vehicle, swapStation);
            vehicle.setBatterySerial(newBat);
            vehicle.setBatterySoc(newBatSoc);
            vehicleRepository.save(vehicle);
        });
        rentalSessionRepository.findFirstByVehicleIdAndStatusOrderByCheckoutAtDesc(vehicleId, "ACTIVE")
                .ifPresent(session -> {
                    session.setBatterySerial(newBat);
                    rentalSessionRepository.save(session);
                });
        if (!cardUid.isEmpty()) {
            cardRepository.findByCardUid(cardUid).ifPresent(card -> {
                card.setEcoPoints(ecoPoints);
                cardRepository.save(card);
            });
        }

        logCustomerAction(cardUid, "SWAP_BATTERY",
                "Đổi pin xe " + vehicleId + " (" + oldBat + " -> " + newBat
                        + ", Pin trả lại: " + returnedSoc + "%, +" + earnedPoints + " Eco-Points)");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("earnedPoints", earnedPoints);
        result.put("ecoPoints", ecoPoints);
        result.put("oldBatterySerial", oldBat);
        result.put("newBatterySerial", newBat);
        result.put("returnedSoc", returnedSoc);
        result.put("dailyLimitReached", !allowReward);
        result.put("state", buildState(side));
        return result;
    }

    @Transactional
    public Map<String, Object> redeemEcoPoints(String side, RedeemPointsRequest req) {
        assertCardActiveAndAuthentic(side);
        if (req == null || req.points() == null || req.points() <= 0 || req.points() > 200_000L) {
            throw new FieldValidationException("points", "Số Eco-Points quy đổi phải lớn hơn 0.");
        }
        long points = req.points();

        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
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

        Card cardEntity = cardUid.isEmpty() ? null : cardRepository.findByCardUid(cardUid).orElse(null);
        boolean verified = true;
        if (cardEntity != null && cardEntity.getPublicKey() != null && !cardEntity.getPublicKey().isBlank()) {
            verified = cardGateway.verifyTransactionSignature(
                    cardEntity.getPublicKey(), cardUid, (byte) 0x03, txCounter, creditedVnd, newBalance, tsSec, nonce, sigBytes
            );
            if (!verified) {
                throw new IllegalStateException("Xác thực giao dịch quy đổi điểm thưởng thất bại!");
            }
        }

        Station station = getDefaultStation();
        if (cardEntity != null) {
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
            tx.setSignatureVerified(verified);
            walletTransactionRepository.save(tx);
        }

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

    private List<Map<String, Object>> buildFleetList() {
        Optional<Station> stationOpt = stationRepository.findByCode(defaultStationCode);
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
        if (!rentedUids.isEmpty()) {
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
            m.put("rentedByUid", v.getCurrentCardUid());
            String rentedByName = (v.getCurrentCardUid() != null && !v.getCurrentCardUid().isBlank())
                    ? ownerByUid.get(v.getCurrentCardUid())
                    : null;
            m.put("rentedByName", rentedByName);
            m.put("rentedAt", v.getRentedAt() != null ? v.getRentedAt().toString() : null);
            out.add(m);
        }
        return out;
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

    private void assertCardActiveAndAuthentic(String side) {
        if (!cardGateway.isConnected(side)) {
            return;
        }
        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
        if (cardUid.isEmpty()) {
            return;
        }
        cardRepository.findByCardUid(cardUid).ifPresent(card -> {
            if ("LOCKED".equalsIgnoreCase(card.getStatus())) {
                throw new IllegalStateException(
                        "Thẻ đã bị khóa bởi quầy nhân viên. Vui lòng liên hệ nhân viên để được hỗ trợ.");
            }
            if ("DELETED".equalsIgnoreCase(card.getStatus())) {
                throw new IllegalStateException("Thẻ này đã bị thu hồi/xóa khỏi hệ thống.");
            }
            if (card.getPublicKey() != null && !card.getPublicKey().isBlank()) {
                cardGateway.verifyCardChallenge(side, card.getPublicKey());
            }
        });
    }

    private void verifyCardAuthenticityOnly(String side) {
        if (!cardGateway.isConnected(side)) {
            return;
        }
        Map<String, Object> status = cardGateway.getCardStatus(side);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
        if (cardUid.isEmpty()) {
            return;
        }
        cardRepository.findByCardUid(cardUid).ifPresent(card -> {
            if (card.getPublicKey() != null && !card.getPublicKey().isBlank()) {
                cardGateway.verifyCardChallenge(side, card.getPublicKey());
            }
        });
    }

    private Station getDefaultStation() {
        return stationRepository.findByCode(defaultStationCode)
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy cấu hình trạm mặc định."));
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
