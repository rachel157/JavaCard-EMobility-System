package com.xanhsm.service;

import com.xanhsm.common.FieldValidationException;
import com.xanhsm.common.ValidationRules;
import com.xanhsm.dto.IssueCardRequest;
import com.xanhsm.dto.UnblockRequest;
import com.xanhsm.dto.UpdateTierRequest;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.security.StaffPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class StaffCardService {

    private static final String ADMIN_SIDE = "admin";
    private static final String ERR_DUPLICATE_CONFLICT =
            "Mã khách hàng hoặc CCCD/GPLX đã thuộc về khách hàng khác.";
    private static final String ERR_INVALID_TIER =
            "Hạng thẻ không hợp lệ (chọn Thường, Vé tháng hoặc VIP).";

    private final CardGatewayService cardGateway;
    private final KioskService kioskService;
    private final CustomerRepository customerRepository;
    private final CardRepository cardRepository;
    private final VehicleRepository vehicleRepository;
    private final CardAuditLogRepository auditLogRepository;

    public StaffCardService(
            CardGatewayService cardGateway,
            KioskService kioskService,
            CustomerRepository customerRepository,
            CardRepository cardRepository,
            VehicleRepository vehicleRepository,
            CardAuditLogRepository auditLogRepository
    ) {
        this.cardGateway = cardGateway;
        this.kioskService = kioskService;
        this.customerRepository = customerRepository;
        this.cardRepository = cardRepository;
        this.vehicleRepository = vehicleRepository;
        this.auditLogRepository = auditLogRepository;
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

        List<Card> allCards = cardRepository.findAllByOrderByIssuedAtDesc();
        List<Map<String, Object>> cardDtos = new ArrayList<>(allCards.size());
        Map<String, Object> currentCardRecord = null;
        Map<String, String> ownerNameByUid = new LinkedHashMap<>();

        for (Card card : allCards) {
            Map<String, Object> dto = mapCard(card);
            cardDtos.add(dto);
            ownerNameByUid.put(card.getCardUid(), card.getCustomer().getFullName());
            if (!currentUid.isEmpty() && currentUid.equals(card.getCardUid())) {
                currentCardRecord = dto;
            }
        }

        List<Vehicle> vehicles = (principal != null && principal.stationId() != null)
                ? vehicleRepository.findByStationIdOrderByVehicleIdAsc(principal.stationId())
                : vehicleRepository.findAllByOrderByVehicleIdAsc();

        List<Map<String, Object>> fleet = new ArrayList<>(vehicles.size());
        for (Vehicle v : vehicles) {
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
            vm.put("rentedByName", v.getCurrentCardUid() != null ? ownerNameByUid.get(v.getCurrentCardUid()) : null);
            vm.put("rentedAt", v.getRentedAt() != null ? v.getRentedAt().toString() : null);
            fleet.add(vm);
        }

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("blockedBy", blockedBy);
        snapshot.put("currentUid", currentUid);
        snapshot.put("currentCardRecord", currentCardRecord);
        snapshot.put("cards", cardDtos);
        snapshot.put("fleet", fleet);
        return snapshot;
    }

    @Transactional(readOnly = true)
    public byte[] getCardAvatar(String cardUid) {
        if (cardUid == null || cardUid.isBlank()) {
            return null;
        }
        Optional<Card> cardOpt = cardRepository.findByCardUid(cardUid.trim());
        if (cardOpt.isEmpty()) {
            return null;
        }
        byte[] bytes = cardOpt.get().getCustomer().getAvatarBytes();
        return (bytes == null || bytes.length == 0) ? null : bytes;
    }

    @Transactional
    public Map<String, Object> issueCard(StaffPrincipal principal, IssueCardRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ thông tin phát hành thẻ.");
        }

        String code = req.customerId() != null ? req.customerId().trim() : null;
        String fullName = req.fullName() != null ? req.fullName().trim() : null;
        String dob = req.dob() != null ? req.dob().trim() : null;
        String idNumber = req.idNumber() != null ? req.idNumber().trim() : null;
        String rawPuk = req.puk() != null ? req.puk().trim() : "";

        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validateCustomerCode("customerId", code, errors);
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

        // Duplicate customer rule
        Optional<Customer> byCode = customerRepository.findByCustomerCode(code);
        Optional<Customer> byId = customerRepository.findByIdNumber(idNumber);

        Customer customer;
        if (byCode.isEmpty() && byId.isEmpty()) {
            customer = new Customer();
            customer.setCustomerCode(code);
            customer.setFullName(fullName);
            customer.setDob(dob);
            customer.setIdNumber(idNumber);
        } else if (byCode.isPresent() && byId.isPresent()
                && byCode.get().getId().equals(byId.get().getId())) {
            customer = byCode.get();
            customer.setFullName(fullName);
            customer.setDob(dob);
        } else {
            Map<String, String> conflictErrors = new LinkedHashMap<>();
            if (byCode.isPresent()) {
                conflictErrors.put("customerId", ERR_DUPLICATE_CONFLICT);
            }
            if (byId.isPresent()) {
                conflictErrors.put("idNumber", ERR_DUPLICATE_CONFLICT);
            }
            throw new FieldValidationException(ERR_DUPLICATE_CONFLICT, conflictErrors);
        }

        String nextCardUid = generateNextSequentialCardUid();
        String cardUid = cardGateway.issueCard(ADMIN_SIDE, resolvedPuk, tier, code, fullName, dob, idNumber, nextCardUid);

        Customer savedCustomer = customerRepository.save(customer);

        Card card = new Card();
        card.setCardUid(cardUid);
        card.setCustomer(savedCustomer);
        card.setTier((short) tier);
        card.setPukCode(resolvedPuk);
        card.setHasPin(false);
        card.setPinLocked(false);
        card.setPinTries((short) 3);
        card.setHasAvatar(false);
        card.setStatus("ACTIVE");
        card.setIssuedBy(principal != null ? principal.id() : null);
        card = cardRepository.save(card);

        writeAuditLog(
                cardUid,
                principal,
                "ISSUE_CARD",
                "Phát hành thẻ cho " + fullName + " (" + code + ") - Hạng " + CardGatewayService.tierName(tier)
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("issued", mapCard(card));
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> unblockPin(StaffPrincipal principal, UnblockRequest req) {
        String puk = (req != null && req.puk() != null) ? req.puk().trim() : null;
        ValidationRules.validatePuk(puk);

        cardGateway.unblockPin(ADMIN_SIDE, puk);

        Map<String, Object> status = cardGateway.getCardStatus(ADMIN_SIDE);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
        if (!cardUid.isEmpty()) {
            cardRepository.findByCardUid(cardUid).ifPresent(card -> {
                card.setHasPin(false);
                card.setPinLocked(false);
                card.setPinTries((short) 3);
                card.setStatus("ACTIVE");
                cardRepository.save(card);
            });
        }

        writeAuditLog(cardUid, principal, "UNBLOCK_PIN", "Mở khóa mã PIN thẻ bằng mã PUK");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    @Transactional
    public Map<String, Object> updateTier(StaffPrincipal principal, UpdateTierRequest req) {
        String puk = (req != null && req.puk() != null) ? req.puk().trim() : null;
        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validatePuk("puk", puk, errors);
        if (req == null || req.tier() == null || req.tier() < 0 || req.tier() > 2) {
            errors.put("tier", ERR_INVALID_TIER);
        }
        ValidationRules.throwIfErrors(errors);

        int tier = req.tier();
        cardGateway.setTier(ADMIN_SIDE, tier, puk);

        Map<String, Object> status = cardGateway.getCardStatus(ADMIN_SIDE);
        String cardUid = String.valueOf(status.getOrDefault("cardUid", ""));
        if (!cardUid.isEmpty()) {
            cardRepository.findByCardUid(cardUid).ifPresent(card -> {
                card.setTier((short) tier);
                cardRepository.save(card);
            });
        }

        writeAuditLog(cardUid, principal, "CHANGE_TIER",
                "Cập nhật hạng thẻ sang " + CardGatewayService.tierName(tier));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("state", kioskService.buildState(ADMIN_SIDE));
        result.put("admin", getStaffSnapshot(principal));
        return result;
    }

    private Map<String, Object> mapCard(Card card) {
        Customer customer = card.getCustomer();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cardUid", card.getCardUid());
        m.put("customerId", customer.getCustomerCode());
        m.put("fullName", customer.getFullName());
        m.put("dob", customer.getDob());
        m.put("idNumber", customer.getIdNumber());
        m.put("tier", (int) card.getTier());
        m.put("tierName", CardGatewayService.tierName(card.getTier()));
        m.put("puk", card.getPukCode());
        m.put("hasPin", card.isHasPin());
        m.put("pinLocked", card.isPinLocked());
        m.put("pinTries", (int) card.getPinTries());
        m.put("hasAvatar", card.isHasAvatar());
        m.put("status", card.getStatus());
        m.put("issuedAt", card.getIssuedAt() != null ? card.getIssuedAt().toString() : null);
        m.put("inTray", cardGateway.isUidInTray(card.getCardUid()));
        m.put("heldBySide", cardGateway.getSlotHolderByUid(card.getCardUid()));
        return m;
    }

    private String generateNextSequentialCardUid() {
        int maxSeq = 0;
        for (Card existing : cardRepository.findAll()) {
            String uid = existing.getCardUid();
            if (uid != null && uid.matches("^XSM\\d{5}$")) {
                int num = Integer.parseInt(uid.substring(3));
                if (num > maxSeq) {
                    maxSeq = num;
                }
            }
        }
        return String.format("XSM%05d", maxSeq + 1);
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
