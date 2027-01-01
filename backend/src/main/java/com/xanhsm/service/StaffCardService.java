package com.xanhsm.service;

import com.xanhsm.common.FieldValidationException;
import com.xanhsm.common.ValidationRules;
import com.xanhsm.dto.IssueCardRequest;
import com.xanhsm.dto.OverwriteCardRequest;
import com.xanhsm.dto.ResetPukRequest;
import com.xanhsm.dto.RestoreVirtualCardRequest;
import com.xanhsm.dto.TopUpRequest;
import com.xanhsm.dto.UnblockRequest;
import com.xanhsm.dto.UpdateTierRequest;
import com.xanhsm.dto.UpsertVehicleRequest;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.entity.WalletTransaction;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import com.xanhsm.security.PukUnblockThrottleService;
import com.xanhsm.security.StaffPrincipal;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class StaffCardService {

    private static final String ADMIN_SIDE = "admin";
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter UID_DATE_FMT = DateTimeFormatter.ofPattern("yyMMdd");
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String STATUS_LOCKED = "LOCKED";
    private static final String STATUS_DELETED = "DELETED";
    private static final String ERR_DUPLICATE_CONFLICT =
            "Mã khách hàng hoặc CCCD/GPLX đã thuộc về khách hàng khác.";
    private static final String ERR_INVALID_TIER =
            "Hạng thẻ không hợp lệ (chọn Thường, Vé tháng hoặc VIP).";

    private final CardGatewayService cardGateway;
    private final KioskService kioskService;
    private final AdminService adminService;
    private final PasswordEncoder passwordEncoder;
    private final StaffAccountRepository staffAccountRepository;
    private final StationRepository stationRepository;
    private final CustomerRepository customerRepository;
    private final CardRepository cardRepository;
    private final VehicleRepository vehicleRepository;
    private final RentalSessionRepository rentalSessionRepository;
    private final CardAuditLogRepository auditLogRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final PasswordEncoder secretCodeEncoder;
    private final ActivationCodeService activationCodeService;
    private final ReconciliationService reconciliationService;
    private final SecurityAuditService securityAuditService;
    private final PukUnblockThrottleService pukThrottle;
    private final PiiCryptoService piiCrypto;
    private final AvatarImageService avatarImageService;
    private final AvatarStorageService avatarStorageService;
    private final long staffMaxTopUpPerTx;
    private final long staffMaxTopUpPerDay;
    private final long adminMaxTopUpPerTx;

    public StaffCardService(
            CardGatewayService cardGateway,
            KioskService kioskService,
            AdminService adminService,
            PasswordEncoder passwordEncoder,
            StaffAccountRepository staffAccountRepository,
            StationRepository stationRepository,
            CustomerRepository customerRepository,
            CardRepository cardRepository,
            VehicleRepository vehicleRepository,
            RentalSessionRepository rentalSessionRepository,
            CardAuditLogRepository auditLogRepository,
            WalletTransactionRepository walletTransactionRepository,
            @Qualifier("secretCodeEncoder") PasswordEncoder secretCodeEncoder,
            ActivationCodeService activationCodeService,
            ReconciliationService reconciliationService,
            SecurityAuditService securityAuditService,
            PukUnblockThrottleService pukThrottle,
            PiiCryptoService piiCrypto,
            AvatarImageService avatarImageService,
            AvatarStorageService avatarStorageService,
            @Value("${xanhsm.topup.staff-max-per-tx:5000000}") long staffMaxTopUpPerTx,
            @Value("${xanhsm.topup.staff-max-per-day:20000000}") long staffMaxTopUpPerDay,
            @Value("${xanhsm.topup.admin-max-per-tx:50000000}") long adminMaxTopUpPerTx
    ) {
        this.cardGateway = cardGateway;
        this.kioskService = kioskService;
        this.adminService = adminService;
        this.passwordEncoder = passwordEncoder;
        this.staffAccountRepository = staffAccountRepository;
        this.stationRepository = stationRepository;
        this.customerRepository = customerRepository;
        this.cardRepository = cardRepository;
        this.vehicleRepository = vehicleRepository;
        this.rentalSessionRepository = rentalSessionRepository;
        this.auditLogRepository = auditLogRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.secretCodeEncoder = secretCodeEncoder;
        this.activationCodeService = activationCodeService;
        this.reconciliationService = reconciliationService;
        this.securityAuditService = securityAuditService;
        this.pukThrottle = pukThrottle;
        this.piiCrypto = piiCrypto;
        this.avatarImageService = avatarImageService;
        this.avatarStorageService = avatarStorageService;
        this.staffMaxTopUpPerTx = staffMaxTopUpPerTx;
        this.staffMaxTopUpPerDay = staffMaxTopUpPerDay;
        this.adminMaxTopUpPerTx = adminMaxTopUpPerTx;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getStaffSnapshot(StaffPrincipal principal) {
        String blockedBy = cardGateway.getSelectedSlotBusyBy(ADMIN_SIDE);
        String currentUid = "";
        if (cardGateway.isConnected(ADMIN_SIDE)) {
            Map<String, Object> status = cardGateway.getCardStatus(ADMIN_SIDE);
            if (Boolean.TRUE.equals(status.get("isIssued"))) {
                currentUid = String.valueOf(status.getOrDefault("cardUid", ""));
            }
        }

        Long staffStationId = principal != null ? principal.stationId() : null;
        String staffStationName = null;
        if (staffStationId != null) {
            staffStationName = stationRepository.findById(staffStationId)
                    .map(Station::getName)
                    .orElse(null);
        }

        List<Card> visibleCards = (staffStationId != null)
                ? cardRepository.findByStationIdAndStatusNotOrderByIssuedAtDesc(staffStationId, STATUS_DELETED)
                : cardRepository.findByStatusNotOrderByIssuedAtDesc(STATUS_DELETED);

        List<Map<String, Object>> cardDtos = new ArrayList<>(visibleCards.size());
        Map<String, Object> currentCardRecord = null;
        Map<String, String> ownerNameByUid = new LinkedHashMap<>();

        for (Card card : visibleCards) {
            Map<String, Object> dto = mapCard(card);
            cardDtos.add(dto);
            ownerNameByUid.put(card.getCardUid(), card.getCustomer().getFullName());
            if (!currentUid.isEmpty() && currentUid.equals(card.getCardUid())) {
                currentCardRecord = dto;
            }
        }

        List<Vehicle> vehicles = (staffStationId != null)
                ? vehicleRepository.findByStationIdOrderByVehicleIdAsc(staffStationId)
                : vehicleRepository.findAllByOrderByVehicleIdAsc();

        List<Map<String, Object>> fleet = new ArrayList<>(vehicles.size());
        for (Vehicle v : vehicles) {
            String rentedByName = null;
            if (v.getCurrentCardUid() != null && !v.getCurrentCardUid().isBlank()) {
                rentedByName = ownerNameByUid.get(v.getCurrentCardUid());
                if (rentedByName == null) {
                    rentedByName = cardRepository.findByCardUid(v.getCurrentCardUid())
                            .map(c -> c.getCustomer().getFullName())
                            .orElse(null);
                }
            }
            Map<String, Object> vm = new LinkedHashMap<>();
            vm.put("vehicleId", v.getVehicleId());
            vm.put("stationId", v.getStation() != null ? v.getStation().getId() : null);
            vm.put("stationName", v.getStation() != null ? v.getStation().getName() : null);
            vm.put("model", v.getModel());
            vm.put("batterySerial", v.getBatterySerial());
            vm.put("batterySoc", v.getBatterySoc());
            vm.put("status", v.getStatus());
            vm.put("currentCardUid", v.getCurrentCardUid());
            vm.put("rentedByUid", v.getCurrentCardUid());
            vm.put("rentedByName", rentedByName);
            vm.put("rentedAt", v.getRentedAt() != null ? v.getRentedAt().toString() : null);
            fleet.add(vm);
        }

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("stationId", staffStationId);
        snapshot.put("stationName", staffStationName);
        snapshot.put("blockedBy", blockedBy);
        snapshot.put("currentUid", currentUid);
        snapshot.put("currentCardRecord", currentCardRecord);
        snapshot.put("cards", cardDtos);
        snapshot.put("fleet", fleet);
        return snapshot;
    }

    @Transactional(readOnly = true)
    public byte[] getCardAvatar(StaffPrincipal principal, String cardUid) {
        if (cardUid == null || cardUid.isBlank()) {
            return null;
        }
        Optional<Card> cardOpt = cardRepository.findByCardUid(cardUid.trim());
        if (cardOpt.isEmpty()) {
            return null;
        }
        Card card = cardOpt.get();
        assertCardInStaffScope(principal, card);
        byte[] bytes = card.getCustomer().getAvatarBytes();
        return (bytes == null || bytes.length == 0) ? null : bytes;
    }

    @Transactional
    public Map<String, Object> uploadCardAvatar(StaffPrincipal principal, String cardUid, MultipartFile file) {
        Card card = findCardForStaff(principal, cardUid);
        if (STATUS_DELETED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ đã bị thu hồi/xóa, không thể cập nhật ảnh đại diện.");
        }

        AvatarImageService.ProcessedAvatar processed = avatarImageService.processForChipAndCloud(file);
        Customer customer = card.getCustomer();
        String oldAvatarUrl = customer.getAvatarUrl();

        String newAvatarUrl = null;
        if (avatarStorageService.isEnabled()) {
            newAvatarUrl = avatarStorageService.uploadAvatar(
                    "avatars/customers/" + customer.getId(),
                    processed.cloudBytes()
            );
        }

        try {
            customer.setAvatarBytes(processed.chipBytes());
            customer.setAvatarUrl(newAvatarUrl);
            customer.setUpdatedAt(Instant.now());
            customerRepository.saveAndFlush(customer);
        } catch (RuntimeException ex) {
            if (newAvatarUrl != null) {
                avatarStorageService.deleteByUrl(newAvatarUrl);
            }
            throw ex;
        }

        if (oldAvatarUrl != null && !oldAvatarUrl.equals(newAvatarUrl)) {
            avatarStorageService.deleteByUrl(oldAvatarUrl);
        }

        writeAuditLog(
                card.getCardUid(),
                principal,
                "UPDATE_AVATAR",
                "Cập nhật ảnh đại diện hồ sơ cho thẻ " + card.getCardUid()
                        + " (tự đồng bộ xuống chip khi khách tạo PIN)"
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> restoreVirtualCard(
            StaffPrincipal principal,
            String cardUid,
            RestoreVirtualCardRequest req
    ) {
        Card card = findCardForStaff(principal, cardUid);
        if (STATUS_DELETED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ đã bị thu hồi/xóa, không thể khôi phục phôi thẻ ảo.");
        }
        if (cardGateway.isUidInTray(card.getCardUid())) {
            throw new IllegalStateException("Thẻ " + card.getCardUid() + " đã có sẵn trong khay thẻ ảo.");
        }

        // Mặc định đặt PIN tạm 123456 nếu không truyền pin; nếu truyền chuỗi rỗng "" thì để khách tự tạo PIN mới
        String tempPin = (req == null || req.pin() == null) ? "123456" : req.pin().trim();
        if (!tempPin.isEmpty()) {
            Map<String, String> errors = new LinkedHashMap<>();
            ValidationRules.validatePin("pin", tempPin, errors);
            ValidationRules.throwIfErrors(errors);
        }

        Customer customer = card.getCustomer();
        Optional<com.xanhsm.entity.RentalSession> activeRentalOpt =
                rentalSessionRepository.findFirstByCardUidAndStatusOrderByCheckoutAtDesc(card.getCardUid(), "ACTIVE");
        String activeVehicleId = activeRentalOpt.map(com.xanhsm.entity.RentalSession::getVehicleId).orElse(null);
        String activeBatterySerial = activeRentalOpt.map(com.xanhsm.entity.RentalSession::getBatterySerial).orElse(null);
        Long activeCheckoutEpochSec = activeRentalOpt
                .map(com.xanhsm.entity.RentalSession::getCheckoutAt)
                .map(Instant::getEpochSecond)
                .orElse(null);

        CardGatewayService.RestoreVirtualSlotResult restored = cardGateway.restoreVirtualCard(
                card.getCardUid(),
                card.getTier(),
                customer.getCustomerCode(),
                customer.getFullName(),
                customer.getDob(),
                customer.getIdNumber(),
                customer.getAvatarBytes(),
                card.getWalletBalance(),
                tempPin,
                activeVehicleId,
                activeBatterySerial,
                activeCheckoutEpochSec
        );

        card.setPublicKey(restored.publicKeyBase64());
        card.setHasPin(restored.hasPin());
        card.setPinLocked(false);
        card.setPinTries((short) 3);
        card.setHasAvatar(restored.hasAvatar());
        card.setTxCounter(restored.chipTxCounter());
        card = cardRepository.save(card);

        writeAuditLog(
                card.getCardUid(),
                principal,
                "RESTORE_VIRTUAL_CARD",
                "Khôi phục phôi thẻ ảo " + card.getCardUid() + " (" + restored.slotId() + ") từ CSDL — Số dư "
                        + String.format("%,d", card.getWalletBalance()).replace(',', '.') + "đ"
                        + (restored.hasPin() ? ", đã đặt PIN tạm & nạp hồ sơ lên chip" : ", chờ khách tạo PIN mới tại Kiosk")
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("card", mapCard(card));
        result.put("slotId", restored.slotId());
        result.put("pinConfigured", restored.hasPin());
        result.put("tempPin", restored.hasPin() ? tempPin : null);
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> issueCard(StaffPrincipal principal, IssueCardRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ thông tin phát hành thẻ.");
        }

        String code = req.customerId() != null ? req.customerId().trim() : "";
        String fullName = req.fullName() != null ? req.fullName().trim() : null;
        String dob = req.dob() != null ? req.dob().trim() : null;
        String idNumber = req.idNumber() != null ? req.idNumber().trim() : null;
        String rawPuk = req.puk() != null ? req.puk().trim() : "";

        Map<String, String> errors = new LinkedHashMap<>();
        if (!code.isEmpty()) {
            ValidationRules.validateCustomerCode("customerId", code, errors);
        }
        ValidationRules.validateFullName("fullName", fullName, errors);
        ValidationRules.validateDob("dob", dob, errors);
        ValidationRules.validateIdNumber("idNumber", idNumber, errors);
        if (req.tier() == null || req.tier() < 0 || req.tier() > 2) {
            errors.put("tier", ERR_INVALID_TIER);
        }
        String resolvedPuk;
        if (rawPuk.isEmpty()) {
            resolvedPuk = CardGatewayService.generateRandomPuk();
        } else {
            ValidationRules.validatePuk("puk", rawPuk, errors);
            resolvedPuk = rawPuk;
        }
        ValidationRules.throwIfErrors(errors);

        int tier = req.tier();
        Station issuingStation = resolveIssuingStation(principal);
        Customer customer = resolveOrCreateCustomer(code, fullName, dob, idNumber, issuingStation);
        if (customer.getId() != null && cardRepository.existsByCustomerIdAndStatus(customer.getId(), STATUS_ACTIVE)) {
            throw new FieldValidationException(
                    "idNumber",
                    "Khách hàng này đang có thẻ hoạt động. Vui lòng thu hồi/xóa hoặc ghi đè thẻ cũ trước khi cấp thẻ mới."
            );
        }
        String resolvedCode = customer.getCustomerCode();
        // B1-11: mã kích hoạt ứng dụng dùng 1 lần (null nếu khách đã có tài khoản ứng dụng)
        String activationCode = activationCodeService.issueFor(customer);

        String nextCardUid = generateStructuredCardUid(issuingStation);
        String cardUid = cardGateway.issueCard(ADMIN_SIDE, tier, nextCardUid, fullName);
        // Hồ sơ/ảnh không ghi ở bước phát hành: được đẩy từ CSDL sau khi khách tạo PIN (KioskService.createPin)
        String publicKeyBase64 = cardGateway.getCardPublicKeyBase64(ADMIN_SIDE);

        Customer savedCustomer = customerRepository.save(customer);

        Card card = new Card();
        card.setCardUid(cardUid);
        card.setCustomer(savedCustomer);
        card.setStation(issuingStation);
        card.setTier((short) tier);
        card.setPukCode(secretCodeEncoder.encode(resolvedPuk));
        card.setPublicKey(publicKeyBase64);
        card.setHasPin(false);
        card.setPinLocked(false);
        card.setPinTries((short) 3);
        card.setHasAvatar(false);
        card.setStatus(STATUS_ACTIVE);
        card.setIssuedBy(principal != null ? principal.id() : null);
        card = cardRepository.save(card);

        writeAuditLog(
                cardUid,
                principal,
                "ISSUE_CARD",
                "Phát hành thẻ " + cardUid + " cho " + fullName + " (" + resolvedCode + ") - Hạng " + CardGatewayService.tierName(tier)
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("issued", mapCard(card));
        result.put("issuedPukOnce", resolvedPuk);
        result.put("issuedActivationCodeOnce", activationCode);
        result.put("activationCodeExpiresAt", activationCode != null && savedCustomer.getActivationCodeExpiresAt() != null
                ? savedCustomer.getActivationCodeExpiresAt().toString() : null);
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> overwriteCard(StaffPrincipal principal, OverwriteCardRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ thông tin ghi đè thẻ.");
        }
        if (!cardGateway.isConnected(ADMIN_SIDE)) {
            throw new IllegalStateException("Vui lòng cắm thẻ cần ghi đè tại Quầy Nhân viên.");
        }

        Map<String, Object> preStatus = cardGateway.getCardStatus(ADMIN_SIDE);
        if (!Boolean.TRUE.equals(preStatus.get("isIssued"))) {
            throw new IllegalStateException("Thẻ hiện tại là thẻ trắng. Vui lòng dùng chức năng Phát hành thẻ mới.");
        }
        if (Boolean.TRUE.equals(preStatus.get("renting"))) {
            throw new IllegalStateException("Không thể ghi đè thẻ đang có giao dịch thuê xe chưa hoàn tất.");
        }

        String oldCardUid = String.valueOf(preStatus.getOrDefault("cardUid", ""));
        Optional<Card> oldCardOpt = oldCardUid.isEmpty() ? Optional.empty() : cardRepository.findByCardUid(oldCardUid);
        if (oldCardOpt.isEmpty() && !isAdmin(principal)) {
            // B1-7: thẻ không có hồ sơ trong CSDL (không rõ nguồn gốc/trạm) chỉ Quản trị viên được ghi đè
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Thẻ này chưa có hồ sơ trong hệ thống. Chỉ Quản trị viên mới được ghi đè thẻ không rõ nguồn gốc.");
        }
        if (oldCardOpt.isPresent()) {
            Card oldCard = oldCardOpt.get();
            assertCardInStaffScope(principal, oldCard);
            if (rentalSessionRepository.existsByCardUidAndStatus(oldCardUid, "ACTIVE")
                    || vehicleRepository.existsByCurrentCardUid(oldCardUid)) {
                throw new IllegalStateException("Không thể ghi đè thẻ đang có giao dịch thuê xe chưa hoàn tất.");
            }
            // WIPE xóa ví/Eco-Points trên chip: không cho ghi đè khi thẻ còn giá trị (tránh khách mất tiền)
            if (oldCard.getWalletBalance() > 0 || oldCard.getEcoPoints() > 0) {
                throw new IllegalStateException(String.format(
                        "Thẻ còn số dư %,d đ và %,d điểm Eco-Points. Cần tất toán/hoàn tiền cho khách trước khi ghi đè thẻ.",
                        oldCard.getWalletBalance(), oldCard.getEcoPoints()));
            }
            if (walletTransactionRepository.existsByCardUidAndStatus(oldCardUid, ReconciliationService.STATUS_PENDING)) {
                throw new IllegalStateException("Thẻ còn giao dịch chờ đối soát. Cần xử lý đối soát trước khi ghi đè thẻ.");
            }
        }

        String code = req.customerId() != null ? req.customerId().trim() : "";
        String fullName = req.fullName() != null ? req.fullName().trim() : null;
        String dob = req.dob() != null ? req.dob().trim() : null;
        String idNumber = req.idNumber() != null ? req.idNumber().trim() : null;
        String rawNewPuk = req.puk() != null ? req.puk().trim() : "";

        Map<String, String> errors = new LinkedHashMap<>();
        if (!code.isEmpty()) {
            ValidationRules.validateCustomerCode("customerId", code, errors);
        }
        ValidationRules.validateFullName("fullName", fullName, errors);
        ValidationRules.validateDob("dob", dob, errors);
        ValidationRules.validateIdNumber("idNumber", idNumber, errors);
        if (req.tier() == null || req.tier() < 0 || req.tier() > 2) {
            errors.put("tier", ERR_INVALID_TIER);
        }

        String resolvedNewPuk;
        if (rawNewPuk.isEmpty()) {
            resolvedNewPuk = CardGatewayService.generateRandomPuk();
        } else {
            ValidationRules.validatePuk("puk", rawNewPuk, errors);
            resolvedNewPuk = rawNewPuk;
        }
        ValidationRules.throwIfErrors(errors);

        int tier = req.tier();
        Station issuingStation = resolveIssuingStation(principal);
        Customer customer = resolveOrCreateCustomer(code, fullName, dob, idNumber, issuingStation);
        if (customer.getId() != null && (oldCardUid.isEmpty()
                ? cardRepository.existsByCustomerIdAndStatus(customer.getId(), STATUS_ACTIVE)
                : cardRepository.existsByCustomerIdAndStatusAndCardUidNot(customer.getId(), STATUS_ACTIVE, oldCardUid))) {
            throw new FieldValidationException(
                    "idNumber",
                    "Khách hàng này đang có thẻ hoạt động khác. Vui lòng thu hồi/xóa thẻ cũ trước khi ghi đè."
            );
        }
        String resolvedCode = customer.getCustomerCode();
        String activationCode = activationCodeService.issueFor(customer);

        String newCardUid = generateStructuredCardUid(issuingStation);
        String writtenUid = cardGateway.overwriteCard(ADMIN_SIDE, tier, newCardUid, fullName);
        String newPublicKeyBase64 = cardGateway.getCardPublicKeyBase64(ADMIN_SIDE);

        if (oldCardOpt.isPresent()) {
            Card oldCard = oldCardOpt.get();
            oldCard.setStatus(STATUS_DELETED);
            cardRepository.save(oldCard);
        }

        Customer savedCustomer = customerRepository.save(customer);

        Card newCard = new Card();
        newCard.setCardUid(writtenUid);
        newCard.setCustomer(savedCustomer);
        newCard.setStation(issuingStation);
        newCard.setTier((short) tier);
        newCard.setPukCode(secretCodeEncoder.encode(resolvedNewPuk));
        newCard.setPublicKey(newPublicKeyBase64);
        newCard.setHasPin(false);
        newCard.setPinLocked(false);
        newCard.setPinTries((short) 3);
        newCard.setHasAvatar(false);
        newCard.setStatus(STATUS_ACTIVE);
        newCard.setIssuedBy(principal != null ? principal.id() : null);
        newCard = cardRepository.save(newCard);

        writeAuditLog(
                writtenUid,
                principal,
                "OVERWRITE_CARD",
                "Ghi đè thẻ cũ " + oldCardUid + " -> thẻ mới " + writtenUid + " cho " + fullName + " (" + resolvedCode + ")"
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("issued", mapCard(newCard));
        result.put("issuedPukOnce", resolvedNewPuk);
        result.put("issuedActivationCodeOnce", activationCode);
        result.put("activationCodeExpiresAt", activationCode != null && savedCustomer.getActivationCodeExpiresAt() != null
                ? savedCustomer.getActivationCodeExpiresAt().toString() : null);
        result.put("replacedCardUid", oldCardUid);
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> unblockPin(StaffPrincipal principal, UnblockRequest req) {
        String puk = (req != null && req.puk() != null) ? req.puk().trim() : null;
        ValidationRules.validatePuk(puk);

        if (!cardGateway.isConnected(ADMIN_SIDE)) {
            throw new IllegalStateException("Vui lòng cắm thẻ cần mở khóa PIN tại Quầy Nhân viên.");
        }
        Map<String, Object> preStatus = cardGateway.getCardStatus(ADMIN_SIDE);
        String cardUid = String.valueOf(preStatus.getOrDefault("cardUid", ""));
        if (cardUid.isEmpty()) {
            throw new IllegalStateException("Thẻ hiện tại là thẻ trắng, chưa được phát hành.");
        }

        Card card = cardRepository.findByCardUid(cardUid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ thẻ trong hệ thống."));
        assertCardInStaffScope(principal, card);
        if (STATUS_DELETED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ này đã bị xóa khỏi hệ thống.");
        }

        // R2-1: chống dò PUK — kiểm tra khóa tạm (theo UID thẻ và theo nhân viên) TRƯỚC khi so PUK
        String cardKey = PukUnblockThrottleService.cardKey(cardUid);
        String staffKey = PukUnblockThrottleService.staffKey(principal.id());
        try {
            pukThrottle.assertNotLocked(cardKey, staffKey);
        } catch (ResponseStatusException locked) {
            securityAuditService.recordCardEvent(cardUid, principal.id(), principal.role(), "PUK_UNBLOCK_THROTTLED",
                    "Từ chối mở khóa PIN: chức năng mở khóa đang bị tạm khóa do nhập sai PUK quá nhiều lần");
            throw locked;
        }

        // Xác thực PUK qua mã băm một chiều BCrypt trên Server (thẻ không lưu PUK)
        if (card.getPukCode() == null || !passwordEncoder.matches(puk, card.getPukCode())) {
            boolean nowLocked = pukThrottle.recordFailure(cardKey, staffKey);
            securityAuditService.recordCardEvent(cardUid, principal.id(), principal.role(),
                    nowLocked ? "PUK_UNBLOCK_LOCKED" : "PUK_UNBLOCK_FAILED",
                    nowLocked
                            ? "Nhập sai PUK " + pukThrottle.getMaxFailures() + " lần liên tiếp — khóa chức năng mở khóa PIN "
                                    + pukThrottle.getLockDuration().toMinutes() + " phút"
                            : "Nhập sai mã PUK khi mở khóa PIN");
            if (nowLocked) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                        PukUnblockThrottleService.MSG_LOCKED_PREFIX + pukThrottle.getLockDuration().toMinutes() + " phút.");
            }
            throw new FieldValidationException("puk", "Mã PUK không chính xác. Nếu khách làm mất PUK, vui lòng dùng chức năng Cấp lại PUK.");
        }
        pukThrottle.recordSuccess(cardKey, staffKey);

        // PUK hợp lệ -> Server ký lệnh UNBLOCK_PIN bằng Issuer Private Key (kèm cardNonce 16B của chip)
        cardGateway.unblockPin(ADMIN_SIDE);

        card.setHasPin(false);
        card.setPinLocked(false);
        card.setPinTries((short) 3);
        // Chip đã xóa hồ sơ & ảnh (Master Key cũ bị hủy); chúng được đẩy lại từ CSDL sau CREATE_PIN + VERIFY_PIN
        card.setHasAvatar(false);
        cardRepository.save(card);

        writeAuditLog(cardUid, principal, "UNBLOCK_PIN", "Mở khóa mã PIN thẻ");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> resetCardPuk(StaffPrincipal principal, String cardUid, ResetPukRequest req) {
        if (principal == null || principal.id() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập lại.");
        }
        String staffPassword = (req != null && req.staffPassword() != null) ? req.staffPassword() : "";
        if (staffPassword.isBlank()) {
            throw new FieldValidationException("staffPassword", "Vui lòng nhập mật khẩu tài khoản để xác nhận cấp lại PUK.");
        }
        StaffAccount staff = staffAccountRepository.findById(principal.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không tìm thấy tài khoản nhân sự."));
        if (!passwordEncoder.matches(staffPassword, staff.getPasswordHash())) {
            throw new FieldValidationException("staffPassword", "Mật khẩu xác nhận không chính xác.");
        }

        Card card = findCardForStaff(principal, cardUid);
        if (STATUS_DELETED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ này đã bị xóa khỏi hệ thống.");
        }

        String newPuk = CardGatewayService.generateRandomPuk();
        card.setPukCode(secretCodeEncoder.encode(newPuk));
        cardRepository.save(card);

        writeAuditLog(card.getCardUid(), principal, "RESET_PUK",
                "Cấp lại mã PUK mới cho thẻ " + card.getCardUid());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cardUid", card.getCardUid());
        result.put("newPukOnce", newPuk);
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> updateTier(StaffPrincipal principal, UpdateTierRequest req) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (req == null || req.tier() == null || req.tier() < 0 || req.tier() > 2) {
            errors.put("tier", ERR_INVALID_TIER);
        }
        ValidationRules.throwIfErrors(errors);

        // B1-7: luôn kiểm tra hồ sơ & phạm vi trạm — thẻ không có trong CSDL bị từ chối
        if (!cardGateway.isConnected(ADMIN_SIDE)) {
            throw new IllegalStateException("Vui lòng cắm thẻ cần đổi hạng tại Quầy Nhân viên.");
        }
        Map<String, Object> preStatus = cardGateway.getCardStatus(ADMIN_SIDE);
        String cardUid = String.valueOf(preStatus.getOrDefault("cardUid", ""));
        if (cardUid.isEmpty()) {
            throw new IllegalStateException("Thẻ hiện tại là phôi trắng, chưa được phát hành.");
        }
        Card card = cardRepository.findByCardUid(cardUid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ thẻ trong hệ thống."));
        assertCardInStaffScope(principal, card);
        if (STATUS_DELETED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ này đã bị xóa khỏi hệ thống.");
        }

        int tier = req.tier();
        cardGateway.setTier(ADMIN_SIDE, tier);

        card.setTier((short) tier);
        cardRepository.save(card);

        writeAuditLog(cardUid, principal, "CHANGE_TIER",
                "Cập nhật hạng thẻ sang " + CardGatewayService.tierName(tier));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> lockCard(StaffPrincipal principal, String cardUid) {
        Card card = findCardForStaff(principal, cardUid);
        if (STATUS_DELETED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ này đã bị xóa khỏi hệ thống.");
        }
        if (STATUS_LOCKED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ này hiện đang ở trạng thái bị khóa.");
        }

        card.setStatus(STATUS_LOCKED);
        cardRepository.save(card);

        writeAuditLog(card.getCardUid(), principal, "LOCK_CARD",
                "Khóa chủ động thẻ " + card.getCardUid() + " của " + card.getCustomer().getFullName());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> unlockCard(StaffPrincipal principal, String cardUid) {
        Card card = findCardForStaff(principal, cardUid);
        if (STATUS_DELETED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ này đã bị xóa khỏi hệ thống và không thể mở khóa.");
        }
        if (!STATUS_LOCKED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ này không ở trạng thái bị khóa.");
        }
        if (walletTransactionRepository.existsByCardUidAndStatus(card.getCardUid(), ReconciliationService.STATUS_PENDING)) {
            throw new IllegalStateException(
                    "Thẻ đang có giao dịch chờ đối soát. Cần Quản trị viên chốt đối soát trước khi mở khóa thẻ.");
        }

        card.setStatus(STATUS_ACTIVE);
        cardRepository.save(card);

        writeAuditLog(card.getCardUid(), principal, "UNLOCK_CARD",
                "Mở khóa thẻ " + card.getCardUid() + " của " + card.getCustomer().getFullName());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> deleteCard(StaffPrincipal principal, String cardUid) {
        Card card = findCardForStaff(principal, cardUid);
        if (STATUS_DELETED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ này đã được xóa trước đó.");
        }
        if (rentalSessionRepository.existsByCardUidAndStatus(card.getCardUid(), "ACTIVE")
                || vehicleRepository.existsByCurrentCardUid(card.getCardUid())) {
            throw new IllegalStateException("Không thể xóa thẻ đang có giao dịch thuê xe chưa hoàn tất.");
        }
        if (walletTransactionRepository.existsByCardUidAndStatus(card.getCardUid(), ReconciliationService.STATUS_PENDING)) {
            throw new IllegalStateException(
                    "Thẻ đang có giao dịch chờ đối soát. Cần Quản trị viên xử lý đối soát trước khi thu hồi/xóa thẻ.");
        }
        if (!isAdmin(principal) && (card.getWalletBalance() > 0 || card.getEcoPoints() > 0)) {
            throw new IllegalStateException(String.format(
                    "Thẻ còn số dư %,d đ và %,d điểm Eco-Points. Vui lòng liên hệ Quản trị viên để tất toán trước khi thu hồi thẻ.",
                    card.getWalletBalance(), card.getEcoPoints()));
        }

        card.setStatus(STATUS_DELETED);
        cardRepository.save(card);
        cardGateway.removeVirtualCardByUid(card.getCardUid());

        String settlementNote = (card.getWalletBalance() > 0 || card.getEcoPoints() > 0)
                ? String.format(" (Admin tất toán số dư ví %,d đ, %,d Eco-Points)",
                        card.getWalletBalance(), card.getEcoPoints())
                : "";
        writeAuditLog(card.getCardUid(), principal, "DELETE_CARD",
                "Thu hồi thẻ " + card.getCardUid() + " của " + card.getCustomer().getFullName() + settlementNote);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> createStationVehicle(StaffPrincipal principal, UpsertVehicleRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ thông tin xe điện.");
        }
        UpsertVehicleRequest effectiveReq = req;
        Long staffStationId = principal != null ? principal.stationId() : null;
        if (staffStationId != null) {
            if (req.stationId() != null && !staffStationId.equals(req.stationId())) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Nhân viên chỉ được thêm xe vào đúng trạm mình phụ trách."
                );
            }
            effectiveReq = new UpsertVehicleRequest(
                    req.vehicleId(),
                    staffStationId,
                    req.model(),
                    req.batterySerial(),
                    req.batterySoc(),
                    req.status()
            );
        }
        return adminService.createVehicle(principal, effectiveReq);
    }

    @Transactional
    public Map<String, Object> updateStationVehicle(
            StaffPrincipal principal,
            String vehicleId,
            UpsertVehicleRequest req
    ) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập thông tin cần cập nhật.");
        }
        Vehicle vehicle = vehicleRepository.findById(vehicleId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy xe điện."));

        UpsertVehicleRequest effectiveReq = req;
        Long staffStationId = principal != null ? principal.stationId() : null;
        if (staffStationId != null) {
            Long vehicleStationId = vehicle.getStation() != null ? vehicle.getStation().getId() : null;
            if (!staffStationId.equals(vehicleStationId)) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Bạn không có quyền quản lý xe thuộc trạm khác."
                );
            }
            if (req.stationId() != null && !staffStationId.equals(req.stationId())) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Nhân viên không được chuyển xe sang trạm khác."
                );
            }
            effectiveReq = new UpsertVehicleRequest(
                    req.vehicleId(),
                    staffStationId,
                    req.model(),
                    req.batterySerial(),
                    req.batterySoc(),
                    req.status()
            );
        }
        return adminService.updateVehicle(principal, vehicleId, effectiveReq);
    }

    @Transactional
    public Map<String, Object> topUpWallet(StaffPrincipal principal, TopUpRequest req) {
        if (req == null || req.amount() == null) {
            throw new FieldValidationException("amount", "Vui lòng nhập số tiền cần nạp.");
        }
        long amount = req.amount();
        if (amount < 1_000L || amount > 50_000_000L || amount % 1_000L != 0L) {
            throw new FieldValidationException("amount", "Số tiền nạp phải từ 1.000₫ đến 50.000.000₫ và là bội số của 1.000₫.");
        }
        if (principal == null || principal.id() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập lại.");
        }
        if (!cardGateway.isConnected(ADMIN_SIDE)) {
            throw new IllegalStateException("Vui lòng cắm thẻ cần nạp tiền tại Quầy Nhân viên.");
        }
        Map<String, Object> status = cardGateway.getCardStatus(ADMIN_SIDE);
        if (!Boolean.TRUE.equals(status.get("isIssued"))) {
            throw new IllegalStateException("Thẻ hiện tại là thẻ trắng, chưa thể nạp tiền.");
        }
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));

        Card card = cardRepository.findByCardUid(cardUid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ thẻ trong hệ thống."));
        assertCardInStaffScope(principal, card);
        if (STATUS_DELETED.equalsIgnoreCase(card.getStatus())) {
            throw new IllegalStateException("Thẻ đã bị thu hồi/xóa, không thể nạp tiền.");
        }
        // B1-8: không có khóa công khai thì không thể xác minh biên lai -> từ chối thay vì ghi "verified"
        if (card.getPublicKey() == null || card.getPublicKey().isBlank()) {
            throw new IllegalStateException(KioskService.ERR_NO_PUBLIC_KEY);
        }
        // Xác thực thẻ bằng thử thách RSA trước khi gửi INS_TOPUP (chống thẻ giả mạo UID đầu độc DB / khóa thẻ thật)
        cardGateway.verifyCardChallenge(ADMIN_SIDE, card.getCardUid(), card.getPublicKey());
        enforceTopUpLimits(principal, cardUid, amount);

        long tsSec = java.time.Instant.now().getEpochSecond();
        byte[] nonce = CardGatewayService.generateNonce8();
        Map<String, Object> chipResp = cardGateway.topUp(ADMIN_SIDE, amount, tsSec, nonce);

        long txCounter = ((Number) chipResp.get("txCounter")).longValue();
        long newBalance = ((Number) chipResp.get("newBalance")).longValue();
        byte[] sigBytes = (byte[]) chipResp.get("signatureBytes");
        String sigBase64 = String.valueOf(chipResp.get("signatureBase64"));
        // Quầy không có PIN khách nên không đọc được GET_BALANCE: số dư trước suy ra từ biên lai đã ký (newBalance - amount)
        long balanceBefore = newBalance - amount;
        Long txStationId = card.getStation() != null ? card.getStation().getId() : null;

        // B1-9: chip đã cộng tiền — lỗi xác minh/ghi DB phía sau phải để lại bản ghi đối soát + khóa thẻ
        ReconciliationService.ArmHandle recon = reconciliationService.armAfterChipCommit(
                new ReconciliationService.ChipCommit(cardUid, "TOPUP", txCounter, amount, balanceBefore, newBalance,
                        null, java.time.Instant.ofEpochSecond(tsSec), CardGatewayService.toHex(nonce), sigBase64,
                        txStationId, principal.id(), principal.role()));

        boolean verified = cardGateway.verifyTransactionSignature(
                card.getPublicKey(), cardUid, (byte) 0x01, txCounter, amount, newBalance, tsSec, nonce, sigBytes
        );
        if (!verified) {
            recon.setReason("Xác thực biên lai nạp tiền thất bại");
            throw new IllegalStateException("Xác thực giao dịch nạp tiền thất bại! Thẻ đã được tạm khóa để đối soát.");
        }
        recon.markSignatureVerified();

        card.setWalletBalance(newBalance);
        card.setTxCounter(txCounter);
        cardRepository.save(card);

        WalletTransaction tx = new WalletTransaction();
        tx.setCardUid(cardUid);
        tx.setCustomerId(card.getCustomer().getId());
        tx.setStationId(txStationId);
        tx.setActorStaffId(principal.id());
        tx.setTxType("TOPUP");
        tx.setTxCounter(txCounter);
        tx.setAmount((int) amount);
        tx.setBalanceBefore(balanceBefore);
        tx.setBalanceAfter(newBalance);
        tx.setTxTimestamp(java.time.Instant.ofEpochSecond(tsSec));
        tx.setServerNonceHex(CardGatewayService.toHex(nonce));
        tx.setRsaSignatureBase64(sigBase64);
        tx.setSignatureVerified(true);
        tx.setStatus(ReconciliationService.STATUS_COMPLETED);
        walletTransactionRepository.save(tx);

        writeAuditLog(
                cardUid,
                principal,
                "TOPUP",
                "Nạp " + amount + " VND vào ví thẻ " + cardUid + " (Số dư mới: " + newBalance + " VND, Mã GD #" + txCounter + ")"
        );

        Map<String, Object> txDto = new LinkedHashMap<>();
        txDto.put("id", tx.getId());
        txDto.put("cardUid", cardUid);
        txDto.put("txType", "TOPUP");
        txDto.put("txCounter", txCounter);
        txDto.put("amount", amount);
        txDto.put("balanceBefore", balanceBefore);
        txDto.put("balanceAfter", newBalance);
        txDto.put("txTimestamp", tx.getTxTimestamp().toString());
        txDto.put("rsaSignature", sigBase64);
        txDto.put("signatureVerified", verified);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("transaction", txDto);
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    private Customer resolveOrCreateCustomer(
            String requestedCode,
            String fullName,
            String dob,
            String idNumber,
            Station issuingStation
    ) {
        Optional<Customer> byId = customerRepository.findByIdNumberHmac(piiCrypto.blindIndex(idNumber));
        if (requestedCode == null || requestedCode.isEmpty()) {
            if (byId.isPresent()) {
                Customer existing = byId.get();
                existing.setFullName(fullName);
                existing.setDob(dob);
                return existing;
            }
            Customer customer = new Customer();
            customer.setCustomerCode(generateStationCustomerCode(issuingStation));
            customer.setFullName(fullName);
            customer.setDob(dob);
            customer.setIdNumber(idNumber);
            return customer;
        }

        Optional<Customer> byCode = customerRepository.findByCustomerCode(requestedCode);

        if (byCode.isEmpty() && byId.isEmpty()) {
            Customer customer = new Customer();
            customer.setCustomerCode(requestedCode);
            customer.setFullName(fullName);
            customer.setDob(dob);
            customer.setIdNumber(idNumber);
            return customer;
        }
        if (byCode.isPresent() && byId.isPresent()
                && byCode.get().getId().equals(byId.get().getId())) {
            Customer customer = byCode.get();
            customer.setFullName(fullName);
            customer.setDob(dob);
            return customer;
        }
        Map<String, String> conflictErrors = new LinkedHashMap<>();
        if (byCode.isPresent()) {
            conflictErrors.put("customerId", ERR_DUPLICATE_CONFLICT);
        }
        if (byId.isPresent()) {
            conflictErrors.put("idNumber", ERR_DUPLICATE_CONFLICT);
        }
        throw new FieldValidationException(ERR_DUPLICATE_CONFLICT, conflictErrors);
    }

    /**
     * Tự sinh mã khách hàng theo tên trạm đăng ký: KH-<VIẾT TẮT TÊN TRẠM>-<0001>
     * Ví dụ: "Trạm Xanh-SM Cầu Giấy" -> KH-CG-0001, "Trạm Xanh-SM Hoàn Kiếm" -> KH-HK-0001.
     */
    private String generateStationCustomerCode(Station station) {
        if (station != null && station.getId() != null) {
            stationRepository.findByIdForUpdate(station.getId());
        }
        String abbr = resolveStationNameAbbr(station);
        String prefix = "KH-" + abbr + "-";

        int nextSeq = customerRepository.findMaxCustomerCodeByPrefix(prefix)
                .filter(c -> c.startsWith(prefix))
                .map(c -> c.substring(prefix.length()))
                .filter(tail -> tail.matches("^\\d{4,}$"))
                .map(Integer::parseInt)
                .orElse(0) + 1;

        String candidate = prefix + String.format("%04d", nextSeq);
        while (customerRepository.findByCustomerCode(candidate).isPresent()) {
            nextSeq++;
            candidate = prefix + String.format("%04d", nextSeq);
        }
        return candidate;
    }

    public static String resolveStationNameAbbr(Station station) {
        if (station == null) {
            return "XSM";
        }
        String name = station.getName();
        if (name != null && !name.isBlank()) {
            String normalized = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
                    .replaceAll("\\p{M}+", "")
                    .replace('Đ', 'D')
                    .replace('đ', 'd')
                    .toUpperCase(java.util.Locale.ROOT);
            String[] rawTokens = normalized.split("[^A-Z0-9]+");
            List<String> meaningful = new ArrayList<>();
            for (String token : rawTokens) {
                if (token.isEmpty()
                        || "TRAM".equals(token)
                        || "XANH".equals(token)
                        || "SM".equals(token)
                        || "XANHSM".equals(token)
                        || "QUAY".equals(token)) {
                    continue;
                }
                meaningful.add(token);
            }
            if (meaningful.size() >= 2) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(4, meaningful.size()); i++) {
                    sb.append(meaningful.get(i).charAt(0));
                }
                return sb.toString();
            }
            if (meaningful.size() == 1) {
                String only = meaningful.get(0);
                return only.substring(0, Math.min(4, only.length()));
            }
        }
        return resolveUnitCode4(station);
    }

    private Card findCardForStaff(StaffPrincipal principal, String cardUid) {
        String normalized = cardUid == null ? "" : cardUid.trim();
        Card card = cardRepository.findByCardUid(normalized)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy thẻ."));
        assertCardInStaffScope(principal, card);
        return card;
    }

    private static boolean isAdmin(StaffPrincipal principal) {
        return principal != null && "ADMIN".equals(principal.role());
    }

    /**
     * B1-14: hạn mức nạp tiền. STAFF: tối đa {@code staffMaxTopUpPerTx}/lần và {@code staffMaxTopUpPerDay}/ngày
     * (theo ngày giờ Việt Nam); ADMIN: tối đa {@code adminMaxTopUpPerTx}/lần. Vượt hạn mức -> 403 + nhật ký.
     */
    private void enforceTopUpLimits(StaffPrincipal principal, String cardUid, long amount) {
        boolean admin = isAdmin(principal);
        long perTx = admin ? adminMaxTopUpPerTx : staffMaxTopUpPerTx;
        if (amount > perTx) {
            securityAuditService.recordCardEvent(cardUid, principal.id(), principal.role(), "TOPUP_LIMIT_EXCEEDED",
                    "Từ chối nạp " + amount + " VND: vượt hạn mức " + perTx + " VND/lần của " + principal.role());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Số tiền nạp vượt hạn mức cho phép (" + String.format("%,d", perTx).replace(',', '.')
                            + "₫/lần đối với " + (admin ? "Quản trị viên" : "Nhân viên") + ").");
        }
        if (!admin) {
            java.time.Instant startOfDay = LocalDate.now(VN_ZONE).atStartOfDay(VN_ZONE).toInstant();
            long used = walletTransactionRepository.sumTopUpByStaffSince(principal.id(), startOfDay);
            if (used + amount > staffMaxTopUpPerDay) {
                securityAuditService.recordCardEvent(cardUid, principal.id(), principal.role(), "TOPUP_LIMIT_EXCEEDED",
                        "Từ chối nạp " + amount + " VND: vượt hạn mức ngày " + staffMaxTopUpPerDay
                                + " VND (đã nạp hôm nay " + used + " VND)");
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Vượt hạn mức nạp tiền trong ngày của nhân viên ("
                                + String.format("%,d", staffMaxTopUpPerDay).replace(',', '.') + "₫/ngày, đã nạp "
                                + String.format("%,d", used).replace(',', '.') + "₫).");
            }
        }
    }

    /**
     * B1-7: ADMIN không gắn trạm = toàn hệ thống; mọi tài khoản khác chỉ thao tác thẻ thuộc đúng trạm của mình.
     * Không có principal hoặc STAFF không gắn trạm -> từ chối (fail closed).
     */
    private void assertCardInStaffScope(StaffPrincipal principal, Card card) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập lại.");
        }
        if (principal.stationId() == null) {
            if (isAdmin(principal)) {
                return;
            }
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tài khoản chưa được gán trạm phụ trách.");
        }
        Long cardStationId = card.getStation() != null ? card.getStation().getId() : null;
        if (!principal.stationId().equals(cardStationId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Bạn không có quyền thao tác với thẻ thuộc quầy/trạm khác."
            );
        }
    }

    private Station resolveIssuingStation(StaffPrincipal principal) {
        if (principal != null && principal.stationId() != null) {
            return stationRepository.findById(principal.stationId())
                    .orElseThrow(() -> new IllegalStateException("Không tìm thấy trạm phụ trách của nhân viên."));
        }
        return stationRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .findFirst()
                .orElse(null);
    }

    private Map<String, Object> mapCard(Card card) {
        Customer customer = card.getCustomer();
        Station station = card.getStation();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cardUid", card.getCardUid());
        m.put("customerId", customer.getCustomerCode());
        m.put("fullName", customer.getFullName());
        m.put("dob", customer.getDob());
        m.put("idNumber", customer.getIdNumber());
        m.put("tier", (int) card.getTier());
        m.put("tierName", CardGatewayService.tierName(card.getTier()));
        m.put("hasPuk", card.getPukCode() != null && !card.getPukCode().isBlank());
        m.put("hasPublicKey", card.getPublicKey() != null && !card.getPublicKey().isBlank());
        m.put("hasPin", card.isHasPin());
        m.put("pinLocked", card.isPinLocked());
        m.put("pinTries", (int) card.getPinTries());
        boolean hasAvatar = card.isHasAvatar()
                || (customer.getAvatarUrl() != null && !customer.getAvatarUrl().isBlank())
                || (customer.getAvatarBytes() != null && customer.getAvatarBytes().length > 0);
        m.put("hasAvatar", hasAvatar);
        m.put("avatarUrl", customer.getAvatarUrl());
        m.put("walletBalance", card.getWalletBalance());
        m.put("txCounter", card.getTxCounter());
        m.put("ecoPoints", card.getEcoPoints());
        m.put("status", card.getStatus());
        m.put("stationId", station != null ? station.getId() : null);
        m.put("stationName", station != null ? station.getName() : null);
        m.put("issuedAt", card.getIssuedAt() != null ? card.getIssuedAt().toString() : null);
        m.put("inTray", cardGateway.isUidInTray(card.getCardUid()));
        m.put("heldBySide", cardGateway.getSlotHolderByUid(card.getCardUid()));
        return m;
    }

    /**
     * Sinh mã thẻ 16 ký tự có cấu trúc: <Đơn vị 4 ký tự>-<YYMMDD>-<Số thứ tự 4 chữ số>
     * Ví dụ: ST01-261218-0001 (Trạm ST-HN-01, ngày 18/12/2026, thẻ thứ 1 trong ngày).
     */
    private String generateStructuredCardUid(Station station) {
        // Khóa dòng Station đến hết @Transactional để ngăn trùng mã thẻ khi 2 nhân viên cùng cấp thẻ song song
        if (station != null && station.getId() != null) {
            stationRepository.findByIdForUpdate(station.getId());
        }
        String unitCode = resolveUnitCode4(station);
        String datePart = LocalDate.now(VN_ZONE).format(UID_DATE_FMT);
        String prefix = unitCode + "-" + datePart + "-";

        int maxSeq = cardRepository.findMaxCardUidByPrefix(prefix)
                .filter(uid -> uid.length() == 16 && uid.startsWith(prefix))
                .map(uid -> uid.substring(12))
                .filter(tail -> tail.matches("^\\d{4}$"))
                .map(Integer::parseInt)
                .orElse(0);
        return prefix + String.format("%04d", maxSeq + 1);
    }

    private static String resolveUnitCode4(Station station) {
        if (station == null || station.getCode() == null || station.getCode().isBlank()) {
            return "ST00";
        }
        String raw = station.getCode().trim().toUpperCase();
        // Ví dụ: "ST-HN-01" -> "ST01", "ST-HN-12" -> "ST12"
        if (raw.matches("^ST-[A-Z]{2}-\\d{2}$")) {
            return "ST" + raw.substring(raw.length() - 2);
        }
        String alnum = raw.replaceAll("[^A-Z0-9]", "");
        if (alnum.length() >= 4) {
            return alnum.substring(0, 4);
        }
        return String.format("%-4s", alnum).replace(' ', '0');
    }

    private void writeAuditLog(String cardUid, StaffPrincipal principal, String action, String details) {
        CardAuditLog log = new CardAuditLog();
        log.setCardUid(cardUid != null && !cardUid.isEmpty() ? cardUid : null);
        log.setActorStaffId(principal != null ? principal.id() : null);
        log.setActorRole(principal != null ? principal.role() : "STAFF");
        log.setAction(action);
        log.setDetails(details);
        auditLogRepository.save(log);
    }
}
