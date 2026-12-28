package com.xanhsm.service;

import com.xanhsm.common.FieldValidationException;
import com.xanhsm.common.ValidationRules;
import com.xanhsm.dto.CustomerActivateRequest;
import com.xanhsm.dto.CustomerChangePasswordRequest;
import com.xanhsm.dto.CustomerLoginRequest;
import com.xanhsm.dto.CustomerProfileUpdateRequest;
import com.xanhsm.dto.CustomerRegisterRequest;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.RentalSession;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.security.CustomerPrincipal;
import com.xanhsm.security.LoginThrottleService;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class CustomerAppService {

    private final CustomerRepository customerRepository;
    private final CardRepository cardRepository;
    private final StationRepository stationRepository;
    private final VehicleRepository vehicleRepository;
    private final RentalSessionRepository rentalSessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final AvatarImageService avatarImageService;
    private final AvatarStorageService avatarStorageService;
    private final ActivationCodeService activationCodeService;
    private final LoginThrottleService loginThrottleService;
    private final SecurityAuditService securityAuditService;

    // BCrypt của một chuỗi giả — chỉ để cân bằng thời gian khi không tìm thấy tài khoản
    private final String dummyHash;

    private final PiiCryptoService piiCrypto;

    public CustomerAppService(
            CustomerRepository customerRepository,
            CardRepository cardRepository,
            StationRepository stationRepository,
            VehicleRepository vehicleRepository,
            RentalSessionRepository rentalSessionRepository,
            PasswordEncoder passwordEncoder,
            AvatarImageService avatarImageService,
            AvatarStorageService avatarStorageService,
            ActivationCodeService activationCodeService,
            LoginThrottleService loginThrottleService,
            SecurityAuditService securityAuditService,
            PiiCryptoService piiCrypto
    ) {
        this.piiCrypto = piiCrypto;
        this.customerRepository = customerRepository;
        this.cardRepository = cardRepository;
        this.stationRepository = stationRepository;
        this.vehicleRepository = vehicleRepository;
        this.rentalSessionRepository = rentalSessionRepository;
        this.passwordEncoder = passwordEncoder;
        this.avatarImageService = avatarImageService;
        this.avatarStorageService = avatarStorageService;
        this.activationCodeService = activationCodeService;
        this.loginThrottleService = loginThrottleService;
        this.securityAuditService = securityAuditService;
        this.dummyHash = passwordEncoder.encode("xanhsm-dummy-password-for-timing");
    }

    /** Kết quả xác thực khách hàng: principal + token_version để cấp JWT. */
    public record CustomerAuthResult(CustomerPrincipal principal, int tokenVersion) {
    }

    private static final String ERR_ACTIVATION_FAILED =
            "Thông tin kích hoạt không chính xác hoặc mã kích hoạt đã hết hạn. Vui lòng liên hệ quầy để được cấp mã mới.";
    private static final String ERR_LOGIN_FAILED = "Thông tin đăng nhập hoặc mật khẩu không chính xác.";

    /**
     * B1-11: Kích hoạt tài khoản ứng dụng từ thẻ = Mã KH + CCCD/GPLX + mã kích hoạt dùng 1 lần (cấp tại quầy).
     * Mọi sai lệch trả về CÙNG một thông báo; bị giới hạn số lần thử theo mã KH và theo IP (B1-3).
     */
    @Transactional
    public CustomerAuthResult activateFromCard(CustomerActivateRequest req, String ip) {
        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validateCustomerCode("customerCode", req.customerCode(), errors);
        ValidationRules.validateIdNumber("idNumber", req.idNumber(), errors);
        ValidationRules.validateActivationCode("activationCode", req.activationCode(), errors);
        ValidationRules.validatePhone("phone", req.phone(), errors);
        ValidationRules.validateOptionalEmail("email", req.email(), errors);
        ValidationRules.validateCustomerPassword("password", req.password(), errors);
        ValidationRules.throwIfErrors(errors);

        String code = req.customerCode().trim();
        String idNumber = req.idNumber().trim();
        String phone = req.phone().trim();
        String email = normalizeOptional(req.email());

        String codeKey = LoginThrottleService.accountKey("activate", code);
        String ipKey = LoginThrottleService.ipKey(ip);
        try {
            loginThrottleService.assertNotLocked(codeKey, ipKey);
        } catch (RuntimeException locked) {
            securityAuditService.recordAuth("CUSTOMER", code, "ACTIVATE_THROTTLED", false, ip, null);
            throw locked;
        }

        Optional<Customer> found = customerRepository.findByCustomerCode(code)
                .filter(c -> piiCrypto.matchesIdNumber(idNumber, c.getIdNumberHmac()));
        boolean codeOk = found.isPresent() && activationCodeService.matches(found.get(), req.activationCode());
        if (!codeOk) {
            if (found.isEmpty()) {
                // Cân bằng thời gian xử lý với nhánh có khách hàng (BCrypt)
                passwordEncoder.matches(req.activationCode(), dummyHash);
            }
            loginThrottleService.recordFailure(codeKey, ipKey);
            securityAuditService.recordAuth("CUSTOMER", code, "ACTIVATE_FAILED", false, ip, null);
            throw new FieldValidationException("activationCode", ERR_ACTIVATION_FAILED);
        }

        Customer customer = found.get();
        if (customer.getPasswordHash() != null && !customer.getPasswordHash().isBlank()) {
            throw new IllegalStateException("Tài khoản ứng dụng của thẻ này đã được kích hoạt. Vui lòng đăng nhập.");
        }

        ensurePhoneAndEmailAvailable(customer.getId(), phone, email);

        customer.setPhone(phone);
        customer.setEmail(email);
        customer.setPasswordHash(passwordEncoder.encode(req.password()));
        // Mã kích hoạt chỉ dùng 1 lần
        customer.setActivationCodeHash(null);
        customer.setActivationCodeExpiresAt(null);
        customer.bumpTokenVersion();
        customer.setUpdatedAt(Instant.now());
        customerRepository.save(customer);

        loginThrottleService.recordSuccess(codeKey, ipKey);
        securityAuditService.recordAuth("CUSTOMER", code, "ACTIVATE_SUCCESS", true, ip, null);
        return new CustomerAuthResult(toPrincipal(customer), customer.getTokenVersion());
    }

    @Transactional
    public CustomerAuthResult registerNew(CustomerRegisterRequest req) {
        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validateFullName("fullName", req.fullName(), errors);
        ValidationRules.validateDob("dob", req.dob(), errors);
        ValidationRules.validateIdNumber("idNumber", req.idNumber(), errors);
        ValidationRules.validatePhone("phone", req.phone(), errors);
        ValidationRules.validateOptionalEmail("email", req.email(), errors);
        ValidationRules.validateCustomerPassword("password", req.password(), errors);
        ValidationRules.throwIfErrors(errors);

        String idNumber = req.idNumber().trim();
        String phone = req.phone().trim();
        String email = normalizeOptional(req.email());

        if (customerRepository.findByIdNumberHmac(piiCrypto.blindIndex(idNumber)).isPresent()) {
            throw new FieldValidationException(
                    "idNumber",
                    "Số CCCD / GPLX này đã có hồ sơ. Nếu bạn đã được cấp thẻ tại quầy, hãy chọn mục Kích hoạt từ thẻ."
            );
        }
        ensurePhoneAndEmailAvailable(null, phone, email);

        Customer customer = new Customer();
        customer.setCustomerCode(generateUniqueCustomerCode());
        customer.setFullName(req.fullName().trim());
        customer.setDob(req.dob().trim());
        customer.setIdNumber(idNumber);
        customer.setPhone(phone);
        customer.setEmail(email);
        customer.setPasswordHash(passwordEncoder.encode(req.password()));
        Instant now = Instant.now();
        customer.setCreatedAt(now);
        customer.setUpdatedAt(now);
        Customer saved = customerRepository.save(customer);

        return new CustomerAuthResult(toPrincipal(saved), saved.getTokenVersion());
    }

    @Transactional // R2-5: có thể băm lại mật khẩu (rehash)
    public CustomerAuthResult login(CustomerLoginRequest req, String ip) {
        Map<String, String> errors = new LinkedHashMap<>();
        String identifier = req.identifier() == null ? "" : req.identifier().trim();
        if (identifier.isEmpty()) {
            errors.put("identifier", "Vui lòng nhập số điện thoại hoặc email.");
        }
        if (req.password() == null || req.password().isEmpty()) {
            errors.put("password", "Vui lòng nhập mật khẩu.");
        }
        ValidationRules.throwIfErrors(errors);

        String userKey = LoginThrottleService.accountKey("customer", identifier);
        String ipKey = LoginThrottleService.ipKey(ip);
        try {
            loginThrottleService.assertNotLocked(userKey, ipKey);
        } catch (RuntimeException locked) {
            securityAuditService.recordAuth("CUSTOMER", identifier, "LOGIN_THROTTLED", false, ip, null);
            throw locked;
        }

        Optional<Customer> found = identifier.contains("@")
                ? customerRepository.findByEmailIgnoreCase(identifier)
                : customerRepository.findByPhone(identifier);

        String hash = found.map(Customer::getPasswordHash).filter(h -> !h.isBlank()).orElse(null);
        boolean passwordOk = passwordEncoder.matches(req.password(), hash != null ? hash : dummyHash) && hash != null;
        if (!passwordOk) {
            loginThrottleService.recordFailure(userKey, ipKey);
            securityAuditService.recordAuth("CUSTOMER", identifier, "LOGIN_FAILED", false, ip, null);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, ERR_LOGIN_FAILED);
        }

        Customer customer = found.get();
        // R2-5: băm lại mật khẩu cost cũ lên cost hiện hành khi đăng nhập thành công
        if (passwordEncoder.upgradeEncoding(customer.getPasswordHash())) {
            customer.setPasswordHash(passwordEncoder.encode(req.password()));
            customerRepository.save(customer);
        }
        loginThrottleService.recordSuccess(userKey, ipKey);
        securityAuditService.recordAuth("CUSTOMER", identifier, "LOGIN_SUCCESS", true, ip, customer.getCustomerCode());
        return new CustomerAuthResult(toPrincipal(customer), customer.getTokenVersion());
    }

    /** Đăng xuất: thu hồi mọi token đã cấp của khách hàng (B1-4). */
    @Transactional
    public void revokeTokens(Long customerId) {
        customerRepository.findById(customerId).ifPresent(c -> {
            c.bumpTokenVersion();
            customerRepository.save(c);
        });
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getCustomerOverview(Long customerId) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không tìm thấy tài khoản."));

        List<Card> cards = cardRepository.findByCustomerIdAndStatusNotOrderByIssuedAtDesc(customerId, "DELETED");
        List<RentalSession> sessions = rentalSessionRepository.findByCustomerIdOrderByCheckoutAtDesc(customerId);

        int completedTrips = 0;
        long totalSpent = 0;
        long totalSaved = 0;
        Map<String, Object> activeRental = null;

        Map<Long, String> stationNames = loadStationNames();
        Map<String, String> vehicleModels = loadVehicleModels(sessions);

        for (RentalSession s : sessions) {
            if ("ACTIVE".equalsIgnoreCase(s.getStatus()) && activeRental == null) {
                activeRental = mapTrip(s, stationNames, vehicleModels);
            } else if ("COMPLETED".equalsIgnoreCase(s.getStatus())) {
                completedTrips++;
                if (s.getFinalFee() != null) totalSpent += s.getFinalFee();
                if (s.getDiscountAmount() != null) totalSaved += s.getDiscountAmount();
            }
        }

        long totalWalletBalance = 0;
        long totalEcoPoints = 0;
        List<Map<String, Object>> cardDtos = new ArrayList<>();
        for (Card c : cards) {
            totalWalletBalance += c.getWalletBalance();
            totalEcoPoints += c.getEcoPoints();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("cardUid", c.getCardUid());
            m.put("tier", c.getTier());
            m.put("tierName", CardGatewayService.tierName(c.getTier()));
            m.put("discountPercent", CardGatewayService.tierDiscount(c.getTier()));
            m.put("hasPin", c.isHasPin());
            m.put("pinLocked", c.isPinLocked());
            m.put("pinTries", c.getPinTries());
            m.put("walletBalance", c.getWalletBalance());
            m.put("txCounter", c.getTxCounter());
            m.put("ecoPoints", c.getEcoPoints());
            m.put("status", c.getStatus());
            m.put("issuedAt", c.getIssuedAt() != null ? c.getIssuedAt().toString() : null);
            cardDtos.add(m);
        }

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("id", customer.getId());
        profile.put("customerCode", customer.getCustomerCode());
        profile.put("fullName", customer.getFullName());
        profile.put("dob", customer.getDob());
        profile.put("idNumber", customer.getIdNumber());
        profile.put("phone", customer.getPhone());
        profile.put("email", customer.getEmail());
        boolean hasAvatar = (customer.getAvatarUrl() != null && !customer.getAvatarUrl().isBlank())
                || (customer.getAvatarBytes() != null && customer.getAvatarBytes().length > 0);
        profile.put("hasAvatar", hasAvatar);
        profile.put("avatarUrl", customer.getAvatarUrl());

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalTrips", sessions.size());
        stats.put("completedTrips", completedTrips);
        stats.put("totalSpent", totalSpent);
        stats.put("totalSaved", totalSaved);
        stats.put("totalWalletBalance", totalWalletBalance);
        stats.put("totalEcoPoints", totalEcoPoints);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("profile", profile);
        out.put("cards", cardDtos);
        out.put("activeRental", activeRental);
        out.put("stats", stats);
        return out;
    }

    @Transactional(readOnly = true)
    public byte[] getCustomerAvatar(Long customerId) {
        return customerRepository.findById(customerId)
                .map(Customer::getAvatarBytes)
                .filter(b -> b != null && b.length > 0)
                .orElse(null);
    }

    @Transactional
    public Map<String, Object> uploadAvatar(Long customerId, MultipartFile file) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không tìm thấy tài khoản."));

        AvatarImageService.ProcessedAvatar processed = avatarImageService.processForChipAndCloud(file);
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
            customerRepository.save(customer);

            List<Card> cards = cardRepository.findByCustomerIdAndStatusNotOrderByIssuedAtDesc(customerId, "DELETED");
            for (Card card : cards) {
                if (!card.isHasAvatar()) {
                    card.setHasAvatar(true);
                    cardRepository.save(card);
                }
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

        return getCustomerOverview(customerId);
    }

    @Transactional
    public Map<String, Object> updateProfile(Long customerId, CustomerProfileUpdateRequest req) {
        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validateFullName("fullName", req.fullName(), errors);
        ValidationRules.validateDob("dob", req.dob(), errors);
        ValidationRules.validatePhone("phone", req.phone(), errors);
        ValidationRules.validateOptionalEmail("email", req.email(), errors);
        ValidationRules.throwIfErrors(errors);

        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không tìm thấy tài khoản."));

        String phone = req.phone().trim();
        String email = normalizeOptional(req.email());
        ensurePhoneAndEmailAvailable(customerId, phone, email);

        customer.setFullName(req.fullName().trim());
        customer.setDob(req.dob().trim());
        customer.setPhone(phone);
        customer.setEmail(email);
        customer.setUpdatedAt(Instant.now());
        customerRepository.save(customer);

        return getCustomerOverview(customerId);
    }

    /** Đổi mật khẩu: thu hồi token cũ, trả về kết quả để cấp lại cookie cho phiên hiện tại. */
    @Transactional
    public CustomerAuthResult changePassword(Long customerId, CustomerChangePasswordRequest req) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (req.oldPassword() == null || req.oldPassword().isEmpty()) {
            errors.put("oldPassword", "Vui lòng nhập mật khẩu hiện tại.");
        }
        ValidationRules.validateCustomerPassword("newPassword", req.newPassword(), errors);
        ValidationRules.throwIfErrors(errors);

        if (req.oldPassword().equals(req.newPassword())) {
            throw new FieldValidationException("newPassword", "Mật khẩu mới không được trùng với mật khẩu hiện tại.");
        }

        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không tìm thấy tài khoản."));

        if (customer.getPasswordHash() == null
                || !passwordEncoder.matches(req.oldPassword(), customer.getPasswordHash())) {
            throw new FieldValidationException("oldPassword", "Mật khẩu hiện tại không chính xác.");
        }

        customer.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        customer.bumpTokenVersion();
        customer.setUpdatedAt(Instant.now());
        customerRepository.save(customer);
        return new CustomerAuthResult(toPrincipal(customer), customer.getTokenVersion());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listStationsWithVehicles() {
        return listStationsWithVehicles(null, null);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listStationsWithVehicles(Double userLat, Double userLng) {
        boolean hasUserCoords = userLat != null && userLng != null
                && userLat >= -90.0 && userLat <= 90.0
                && userLng >= -180.0 && userLng <= 180.0;

        List<Station> stations = stationRepository.findAll();
        List<Vehicle> allVehicles = vehicleRepository.findAllByOrderByVehicleIdAsc();

        Map<Long, List<Vehicle>> byStation = new LinkedHashMap<>();
        for (Vehicle v : allVehicles) {
            if (v.getStation() != null) {
                byStation.computeIfAbsent(v.getStation().getId(), k -> new ArrayList<>()).add(v);
            }
        }

        List<Map<String, Object>> out = new ArrayList<>();
        for (Station st : stations) {
            if (!"ACTIVE".equalsIgnoreCase(st.getStatus())) {
                continue;
            }
            List<Vehicle> stationVehicles = byStation.getOrDefault(st.getId(), List.of());
            int availableCount = 0;
            List<Map<String, Object>> vDtos = new ArrayList<>();
            for (Vehicle v : stationVehicles) {
                if ("AVAILABLE".equalsIgnoreCase(v.getStatus())) {
                    availableCount++;
                }
                Map<String, Object> vm = new LinkedHashMap<>();
                vm.put("vehicleId", v.getVehicleId());
                vm.put("model", v.getModel());
                vm.put("batterySerial", v.getBatterySerial());
                vm.put("batterySoc", v.getBatterySoc());
                vm.put("status", v.getStatus());
                vDtos.add(vm);
            }

            Double distanceKm = null;
            if (hasUserCoords && st.getLatitude() != null && st.getLongitude() != null) {
                distanceKm = Math.round(haversineKm(userLat, userLng, st.getLatitude(), st.getLongitude()) * 10.0) / 10.0;
            }

            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("id", st.getId());
            sm.put("code", st.getCode());
            sm.put("name", st.getName());
            sm.put("address", st.getAddress());
            sm.put("latitude", st.getLatitude());
            sm.put("longitude", st.getLongitude());
            sm.put("distanceKm", distanceKm);
            sm.put("availableCount", availableCount);
            sm.put("totalCount", stationVehicles.size());
            sm.put("vehicles", vDtos);
            out.add(sm);
        }

        if (hasUserCoords) {
            out.sort((a, b) -> {
                Double da = (Double) a.get("distanceKm");
                Double db = (Double) b.get("distanceKm");
                if (da == null && db == null) return 0;
                if (da == null) return 1;
                if (db == null) return -1;
                return Double.compare(da, db);
            });
        }
        return out;
    }

    private static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listCustomerTrips(Long customerId) {
        List<RentalSession> sessions = rentalSessionRepository.findByCustomerIdOrderByCheckoutAtDesc(customerId);
        Map<Long, String> stationNames = loadStationNames();
        Map<String, String> vehicleModels = loadVehicleModels(sessions);
        List<Map<String, Object>> out = new ArrayList<>();
        for (RentalSession s : sessions) {
            out.add(mapTrip(s, stationNames, vehicleModels));
        }
        return out;
    }

    private Map<Long, String> loadStationNames() {
        Map<Long, String> map = new LinkedHashMap<>();
        for (Station st : stationRepository.findAll()) {
            map.put(st.getId(), st.getName());
        }
        return map;
    }

    private Map<String, String> loadVehicleModels(List<RentalSession> sessions) {
        Map<String, String> map = new LinkedHashMap<>();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (RentalSession s : sessions) {
            if (s.getVehicleId() != null && !s.getVehicleId().isBlank()) {
                ids.add(s.getVehicleId());
            }
        }
        if (ids.isEmpty()) {
            return map;
        }
        for (Vehicle v : vehicleRepository.findAllById(ids)) {
            map.put(v.getVehicleId(), v.getModel());
        }
        return map;
    }

    private Map<String, Object> mapTrip(
            RentalSession s,
            Map<Long, String> stationNames,
            Map<String, String> vehicleModels
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("cardUid", s.getCardUid() != null ? s.getCardUid() : "");
        m.put("vehicleId", s.getVehicleId() != null ? s.getVehicleId() : "");
        m.put("vehicleModel", s.getVehicleId() != null ? vehicleModels.getOrDefault(s.getVehicleId(), "") : "");
        m.put("batterySerial", s.getBatterySerial());
        m.put("startStationName", s.getStartStationId() != null ? stationNames.getOrDefault(s.getStartStationId(), "") : "");
        m.put("endStationName", s.getEndStationId() != null ? stationNames.get(s.getEndStationId()) : null);
        m.put("checkoutAt", s.getCheckoutAt() != null ? s.getCheckoutAt().toString() : null);
        m.put("returnAt", s.getReturnAt() != null ? s.getReturnAt().toString() : null);
        m.put("durationSec", s.getDurationSec());
        m.put("billedMinutes", s.getBilledMinutes());
        m.put("discountPercent", s.getDiscountPercent());
        m.put("grossFee", s.getGrossFee());
        m.put("discountAmount", s.getDiscountAmount());
        m.put("finalFee", s.getFinalFee());
        m.put("status", s.getStatus());
        return m;
    }

    private void ensurePhoneAndEmailAvailable(Long selfCustomerId, String phone, String email) {
        Map<String, String> conflicts = new LinkedHashMap<>();
        customerRepository.findByPhone(phone).ifPresent(existing -> {
            if (selfCustomerId == null || !existing.getId().equals(selfCustomerId)) {
                conflicts.put("phone", "Số điện thoại này đã được sử dụng cho tài khoản khác.");
            }
        });
        if (email != null) {
            customerRepository.findByEmailIgnoreCase(email).ifPresent(existing -> {
                if (selfCustomerId == null || !existing.getId().equals(selfCustomerId)) {
                    conflicts.put("email", "Địa chỉ email này đã được sử dụng cho tài khoản khác.");
                }
            });
        }
        ValidationRules.throwIfErrors(conflicts);
    }

    private String generateUniqueCustomerCode() {
        for (int i = 0; i < 10; i++) {
            int n = ThreadLocalRandom.current().nextInt(1000, 9999);
            String candidate = "KH-APP-" + n;
            if (customerRepository.findByCustomerCode(candidate).isEmpty()) {
                return candidate;
            }
        }
        return "KH-" + (System.currentTimeMillis() % 1000000);
    }

    private static String normalizeOptional(String s) {
        if (s == null) return null;
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed.toLowerCase();
    }

    private static CustomerPrincipal toPrincipal(Customer c) {
        return new CustomerPrincipal(c.getId(), c.getCustomerCode(), c.getFullName(), c.getPhone());
    }
}
