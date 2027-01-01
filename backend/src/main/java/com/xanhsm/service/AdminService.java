package com.xanhsm.service;

import com.xanhsm.common.FieldValidationException;
import com.xanhsm.common.ValidationRules;
import com.xanhsm.dto.CreateStaffRequest;
import com.xanhsm.dto.ResetStaffPasswordRequest;
import com.xanhsm.dto.ResolveReconciliationRequest;
import com.xanhsm.dto.TransferStationRequest;
import com.xanhsm.dto.UpdateStaffRequest;
import com.xanhsm.dto.UpdateStaffStatusRequest;
import com.xanhsm.dto.UpsertStationRequest;
import com.xanhsm.dto.UpsertVehicleRequest;
import com.xanhsm.entity.Battery;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.RentalSession;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.entity.WalletTransaction;
import com.xanhsm.repository.BatteryRepository;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import com.xanhsm.security.StaffPrincipal;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class AdminService {

    private static final Set<String> VALID_ROLES = Set.of("STAFF", "ADMIN");
    private static final Set<String> VALID_VEHICLE_STATUSES = Set.of("AVAILABLE", "MAINTENANCE", "RENTED");
    private static final Set<String> VALID_STATION_STATUSES = Set.of("ACTIVE", "INACTIVE");
    private static final List<String> SENSITIVE_AUDIT_ACTIONS = List.of(
            "RESET_PUK",
            "OVERWRITE_CARD",
            "FORCE_CLOSE_VEHICLE",
            "RESET_STAFF_PASSWORD",
            "LOCK_CARD",
            "DELETE_CARD",
            "UPDATE_STAFF_STATUS",
            "RECONCILIATION_REQUIRED",
            "RECONCILIATION_RESOLVED"
    );

    private final StationRepository stationRepository;
    private final StaffAccountRepository staffAccountRepository;
    private final CustomerRepository customerRepository;
    private final CardRepository cardRepository;
    private final VehicleRepository vehicleRepository;
    private final BatteryRepository batteryRepository;
    private final RentalSessionRepository rentalSessionRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final CardAuditLogRepository auditLogRepository;
    private final IssuerKeyService issuerKeyService;
    private final PasswordEncoder passwordEncoder;

    public AdminService(
            StationRepository stationRepository,
            StaffAccountRepository staffAccountRepository,
            CustomerRepository customerRepository,
            CardRepository cardRepository,
            VehicleRepository vehicleRepository,
            BatteryRepository batteryRepository,
            RentalSessionRepository rentalSessionRepository,
            WalletTransactionRepository walletTransactionRepository,
            CardAuditLogRepository auditLogRepository,
            IssuerKeyService issuerKeyService,
            PasswordEncoder passwordEncoder
    ) {
        this.stationRepository = stationRepository;
        this.staffAccountRepository = staffAccountRepository;
        this.customerRepository = customerRepository;
        this.cardRepository = cardRepository;
        this.vehicleRepository = vehicleRepository;
        this.batteryRepository = batteryRepository;
        this.rentalSessionRepository = rentalSessionRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.auditLogRepository = auditLogRepository;
        this.issuerKeyService = issuerKeyService;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getDashboardSummary() {
        List<Station> stations = stationRepository.findAll(Sort.by(Sort.Direction.ASC, "id"));
        List<Vehicle> vehicles = vehicleRepository.findAll();
        List<Battery> batteries = batteryRepository.findAll();
        List<Card> cards = cardRepository.findByStatusNotOrderByIssuedAtDesc("DELETED");
        List<RentalSession> sessions = rentalSessionRepository.findAll();

        Map<Long, Map<String, Object>> byStation = new LinkedHashMap<>();
        int activeStations = 0;
        for (Station s : stations) {
            if ("ACTIVE".equalsIgnoreCase(s.getStatus())) {
                activeStations++;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("stationId", s.getId());
            row.put("code", s.getCode());
            row.put("name", s.getName());
            row.put("status", s.getStatus());
            row.put("vehiclesTotal", 0);
            row.put("vehiclesAvailable", 0);
            row.put("vehiclesRented", 0);
            row.put("vehiclesMaintenance", 0);
            row.put("batteriesAvailable", 0);
            row.put("batteriesCharging", 0);
            row.put("batteriesInUse", 0);
            row.put("batteriesMaintenance", 0);
            row.put("activeCards", 0);
            row.put("totalTrips", 0);
            row.put("revenue", 0L);
            byStation.put(s.getId(), row);
        }

        int availableVehicles = 0;
        int rentedVehicles = 0;
        int maintenanceVehicles = 0;
        for (Vehicle v : vehicles) {
            String st = v.getStatus() != null ? v.getStatus().toUpperCase() : "";
            Map<String, Object> row = v.getStation() != null ? byStation.get(v.getStation().getId()) : null;
            if (row != null) incInt(row, "vehiclesTotal");
            if ("AVAILABLE".equals(st)) {
                availableVehicles++;
                if (row != null) incInt(row, "vehiclesAvailable");
            } else if ("RENTED".equals(st)) {
                rentedVehicles++;
                if (row != null) incInt(row, "vehiclesRented");
            } else if ("MAINTENANCE".equals(st)) {
                maintenanceVehicles++;
                if (row != null) incInt(row, "vehiclesMaintenance");
            }
        }

        int availableBatteries = 0;
        int chargingBatteries = 0;
        int inUseBatteries = 0;
        int maintenanceBatteries = 0;
        for (Battery b : batteries) {
            String st = b.getStatus() != null ? b.getStatus().toUpperCase() : "";
            Map<String, Object> row = b.getStation() != null ? byStation.get(b.getStation().getId()) : null;
            if ("AVAILABLE".equals(st)) {
                availableBatteries++;
                if (row != null) incInt(row, "batteriesAvailable");
            } else if ("CHARGING".equals(st)) {
                chargingBatteries++;
                if (row != null) incInt(row, "batteriesCharging");
            } else if ("IN_USE".equals(st)) {
                inUseBatteries++;
                if (row != null) incInt(row, "batteriesInUse");
            } else {
                maintenanceBatteries++;
                if (row != null) incInt(row, "batteriesMaintenance");
            }
        }

        int activeCards = 0;
        int lockedCards = 0;
        for (Card c : cards) {
            if ("ACTIVE".equalsIgnoreCase(c.getStatus())) {
                activeCards++;
                Map<String, Object> row = c.getStation() != null ? byStation.get(c.getStation().getId()) : null;
                if (row != null) incInt(row, "activeCards");
            } else if ("LOCKED".equalsIgnoreCase(c.getStatus())) {
                lockedCards++;
            }
        }

        int activeTrips = 0;
        long totalRevenue = 0L;
        for (RentalSession rs : sessions) {
            if ("ACTIVE".equalsIgnoreCase(rs.getStatus())) {
                activeTrips++;
            }
            long fee = rs.getFinalFee() != null ? rs.getFinalFee() : 0L;
            totalRevenue += fee;
            Map<String, Object> row = rs.getStartStationId() != null ? byStation.get(rs.getStartStationId()) : null;
            if (row != null) {
                incInt(row, "totalTrips");
                row.put("revenue", ((Number) row.get("revenue")).longValue() + fee);
            }
        }

        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("totalStations", stations.size());
        overview.put("activeStations", activeStations);
        overview.put("totalVehicles", vehicles.size());
        overview.put("availableVehicles", availableVehicles);
        overview.put("rentedVehicles", rentedVehicles);
        overview.put("maintenanceVehicles", maintenanceVehicles);
        overview.put("totalBatteries", batteries.size());
        overview.put("availableBatteries", availableBatteries);
        overview.put("chargingBatteries", chargingBatteries);
        overview.put("inUseBatteries", inUseBatteries);
        overview.put("maintenanceBatteries", maintenanceBatteries);
        overview.put("activeCards", activeCards);
        overview.put("lockedCards", lockedCards);
        overview.put("totalTrips", sessions.size());
        overview.put("activeTrips", activeTrips);
        overview.put("totalRevenue", totalRevenue);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("overview", overview);
        out.put("stations", new ArrayList<>(byStation.values()));
        return out;
    }

    private static void incInt(Map<String, Object> map, String key) {
        map.put(key, ((Number) map.get(key)).intValue() + 1);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listStations() {
        List<Station> stations = stationRepository.findAll(Sort.by(Sort.Direction.ASC, "id"));
        List<Map<String, Object>> out = new ArrayList<>(stations.size());
        for (Station s : stations) {
            out.add(mapStation(s));
        }
        return out;
    }

    @Transactional
    public Map<String, Object> createStation(StaffPrincipal admin, UpsertStationRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ thông tin trạm.");
        }
        Map<String, String> errors = new LinkedHashMap<>();
        String code = trim(req.code()).toUpperCase();
        String name = trim(req.name());
        String address = trim(req.address());
        String status = req.status() == null || req.status().isBlank()
                ? "ACTIVE" : req.status().trim().toUpperCase();

        if (!code.matches("^[A-Z0-9_-]{3,32}$")) {
            errors.put("code", "Mã trạm từ 3–32 ký tự (chữ in hoa, số, dấu - hoặc _).");
        }
        if (name.length() < 3 || name.length() > 120) {
            errors.put("name", "Tên trạm phải từ 3 đến 120 ký tự.");
        }
        if (address.length() < 5 || address.length() > 255) {
            errors.put("address", "Địa chỉ trạm phải từ 5 đến 255 ký tự.");
        }
        if (req.latitude() != null && (req.latitude() < -90.0 || req.latitude() > 90.0)) {
            errors.put("latitude", "Vĩ độ phải nằm trong khoảng -90 đến 90.");
        }
        if (req.longitude() != null && (req.longitude() < -180.0 || req.longitude() > 180.0)) {
            errors.put("longitude", "Kinh độ phải nằm trong khoảng -180 đến 180.");
        }
        if (!VALID_STATION_STATUSES.contains(status)) {
            errors.put("status", "Trạng thái trạm không hợp lệ.");
        }
        ValidationRules.throwIfErrors(errors);

        if (stationRepository.findByCode(code).isPresent()) {
            throw new FieldValidationException("code", "Mã trạm này đã tồn tại trong hệ thống.");
        }

        Station station = new Station();
        station.setCode(code);
        station.setName(name);
        station.setAddress(address);
        station.setLatitude(req.latitude());
        station.setLongitude(req.longitude());
        station.setStatus(status);
        station.setCreatedAt(Instant.now());
        Station saved = stationRepository.save(station);

        writeAuditLog(null, admin, "CREATE_STATION", "Thêm trạm mới " + code + " (" + name + ")");
        return mapStation(saved);
    }

    @Transactional
    public Map<String, Object> updateStation(StaffPrincipal admin, Long stationId, UpsertStationRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập thông tin cập nhật trạm.");
        }
        Station station = stationRepository.findById(stationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy trạm."));

        Map<String, String> errors = new LinkedHashMap<>();
        String name = trim(req.name());
        String address = trim(req.address());
        String status = req.status() == null || req.status().isBlank()
                ? station.getStatus() : req.status().trim().toUpperCase();

        if (name.length() < 3 || name.length() > 120) {
            errors.put("name", "Tên trạm phải từ 3 đến 120 ký tự.");
        }
        if (address.length() < 5 || address.length() > 255) {
            errors.put("address", "Địa chỉ trạm phải từ 5 đến 255 ký tự.");
        }
        if (req.latitude() != null && (req.latitude() < -90.0 || req.latitude() > 90.0)) {
            errors.put("latitude", "Vĩ độ phải nằm trong khoảng -90 đến 90.");
        }
        if (req.longitude() != null && (req.longitude() < -180.0 || req.longitude() > 180.0)) {
            errors.put("longitude", "Kinh độ phải nằm trong khoảng -180 đến 180.");
        }
        if (!VALID_STATION_STATUSES.contains(status)) {
            errors.put("status", "Trạng thái trạm không hợp lệ.");
        }
        ValidationRules.throwIfErrors(errors);

        station.setName(name);
        station.setAddress(address);
        station.setLatitude(req.latitude());
        station.setLongitude(req.longitude());
        station.setStatus(status);
        Station saved = stationRepository.save(station);

        writeAuditLog(null, admin, "UPDATE_STATION", "Cập nhật trạm " + saved.getCode() + " (" + ("ACTIVE".equalsIgnoreCase(status) ? "Hoạt động" : "Tạm ngưng") + ")");
        return mapStation(saved);
    }

    private Map<String, Object> mapStation(Station s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("code", s.getCode());
        m.put("name", s.getName());
        m.put("address", s.getAddress());
        m.put("latitude", s.getLatitude());
        m.put("longitude", s.getLongitude());
        m.put("status", s.getStatus());
        return m;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listStaff() {
        List<StaffAccount> accounts = staffAccountRepository.findAllByOrderByIdAsc();
        List<Map<String, Object>> out = new ArrayList<>(accounts.size());
        for (StaffAccount account : accounts) {
            out.add(mapStaff(account));
        }
        return out;
    }

    @Transactional
    public Map<String, Object> createStaff(StaffPrincipal admin, CreateStaffRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ thông tin tài khoản.");
        }

        String username = req.username() != null ? req.username().trim() : null;
        String password = req.password();
        String fullName = req.fullName() != null ? req.fullName().trim() : null;
        String role = req.role() != null ? req.role().trim().toUpperCase() : "";

        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validateUsername("username", username, errors);
        ValidationRules.validatePassword("password", password, errors);
        ValidationRules.validateFullName("fullName", fullName, errors);
        if (!VALID_ROLES.contains(role)) {
            errors.put("role", "Vai trò không hợp lệ (chọn Nhân viên hoặc Quản trị viên).");
        }
        if ("STAFF".equals(role) && req.stationId() == null) {
            errors.put("stationId", "Vui lòng chọn trạm phụ trách cho nhân viên quầy.");
        }
        ValidationRules.throwIfErrors(errors);

        if (staffAccountRepository.findByUsername(username).isPresent()) {
            throw new FieldValidationException("username", "Tên đăng nhập này đã tồn tại trong hệ thống.");
        }

        Station station = null;
        if (req.stationId() != null) {
            station = stationRepository.findById(req.stationId())
                    .orElseThrow(() -> new FieldValidationException("stationId", "Không tìm thấy trạm được chọn."));
        }

        StaffAccount account = new StaffAccount();
        account.setUsername(username);
        account.setStaffCode("TMP-" + java.util.UUID.randomUUID().toString().substring(0, 12));
        account.setPasswordHash(passwordEncoder.encode(password));
        account.setFullName(fullName);
        account.setRole(role);
        account.setStation(station);
        account.setActive(true);
        account = staffAccountRepository.saveAndFlush(account);
        String prefix = "ADMIN".equalsIgnoreCase(role) ? "ADM-" : "NV-";
        account.setStaffCode(prefix + String.format("%04d", account.getId()));
        account = staffAccountRepository.save(account);

        writeAuditLog(
                null,
                admin,
                "CREATE_STAFF",
                "Tạo tài khoản nhân sự " + username + " (" + ("ADMIN".equalsIgnoreCase(role) ? "Quản trị viên" : "Nhân viên") + ")"
        );

        return mapStaff(account);
    }

    @Transactional
    public Map<String, Object> updateStaffStatus(
            StaffPrincipal admin,
            Long staffId,
            UpdateStaffStatusRequest req
    ) {
        if (req == null || req.active() == null) {
            throw new FieldValidationException("active", "Vui lòng chọn trạng thái tài khoản.");
        }
        if (admin != null && admin.id().equals(staffId) && !req.active()) {
            throw new IllegalArgumentException("Không thể tự khóa tài khoản đang đăng nhập.");
        }

        StaffAccount account = staffAccountRepository.findById(staffId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản nhân viên."));

        if (account.isActive() != req.active()) {
            // Khóa/mở khóa tài khoản -> thu hồi các token đã cấp (B1-4)
            account.bumpTokenVersion();
        }
        account.setActive(req.active());
        account = staffAccountRepository.save(account);

        writeAuditLog(
                null,
                admin,
                "UPDATE_STAFF_STATUS",
                (req.active() ? "Kích hoạt" : "Khóa") + " tài khoản " + account.getUsername()
        );

        return mapStaff(account);
    }

    @Transactional
    public Map<String, Object> updateStaff(
            StaffPrincipal admin,
            Long staffId,
            UpdateStaffRequest req
    ) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập thông tin cần cập nhật.");
        }
        StaffAccount account = staffAccountRepository.findById(staffId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản nhân viên."));

        String fullName = req.fullName() != null ? req.fullName().trim() : account.getFullName();
        String role = req.role() != null && !req.role().isBlank()
                ? req.role().trim().toUpperCase()
                : account.getRole();

        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validateFullName("fullName", fullName, errors);
        if (!VALID_ROLES.contains(role)) {
            errors.put("role", "Vai trò không hợp lệ (chọn Nhân viên hoặc Quản trị viên).");
        }
        if (admin != null && admin.id().equals(staffId) && !"ADMIN".equals(role)) {
            errors.put("role", "Không thể tự hạ vai trò tài khoản quản trị đang đăng nhập.");
        }
        if ("STAFF".equals(role) && req.stationId() == null) {
            errors.put("stationId", "Vui lòng chọn trạm phụ trách cho nhân viên quầy.");
        }
        ValidationRules.throwIfErrors(errors);

        Station station = null;
        if (req.stationId() != null) {
            station = stationRepository.findById(req.stationId())
                    .orElseThrow(() -> new FieldValidationException("stationId", "Không tìm thấy trạm được chọn."));
        }

        Long oldStationId = account.getStation() != null ? account.getStation().getId() : null;
        Long newStationId = station != null ? station.getId() : null;
        if (!role.equals(account.getRole()) || !java.util.Objects.equals(oldStationId, newStationId)) {
            // Đổi vai trò / đổi trạm -> token cũ (mang quyền cũ) bị thu hồi ngay (B1-4)
            account.bumpTokenVersion();
        }
        account.setFullName(fullName);
        account.setRole(role);
        account.setStation(station);
        account = staffAccountRepository.save(account);

        writeAuditLog(
                null,
                admin,
                "UPDATE_STAFF",
                "Cập nhật nhân sự " + account.getUsername() + " (" + ("ADMIN".equalsIgnoreCase(role) ? "Quản trị viên" : "Nhân viên")
                        + (station != null ? " · " + station.getName() : " · Toàn hệ thống") + ")"
        );
        return mapStaff(account);
    }

    @Transactional
    public void resetStaffPassword(
            StaffPrincipal admin,
            Long staffId,
            ResetStaffPasswordRequest req
    ) {
        String newPassword = req != null ? req.newPassword() : null;
        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validatePassword("newPassword", newPassword, errors);
        ValidationRules.throwIfErrors(errors);

        StaffAccount account = staffAccountRepository.findById(staffId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản nhân viên."));

        account.setPasswordHash(passwordEncoder.encode(newPassword));
        account.bumpTokenVersion();
        staffAccountRepository.save(account);

        writeAuditLog(
                null,
                admin,
                "RESET_STAFF_PASSWORD",
                "Quản trị viên đặt lại mật khẩu cho tài khoản " + account.getUsername()
        );
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listVehicles() {
        List<Vehicle> vehicles = vehicleRepository.findAllByOrderByVehicleIdAsc();
        List<Map<String, Object>> out = new ArrayList<>(vehicles.size());
        for (Vehicle v : vehicles) {
            out.add(mapVehicle(v));
        }
        return out;
    }

    @Transactional
    public Map<String, Object> createVehicle(StaffPrincipal admin, UpsertVehicleRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ thông tin xe điện.");
        }

        String vehicleId = req.vehicleId() != null ? req.vehicleId().trim() : "";
        String model = req.model() != null ? req.model().trim() : "";
        String batterySerial = req.batterySerial() != null ? req.batterySerial().trim() : "";
        int batterySoc = req.batterySoc() != null ? req.batterySoc() : 100;
        String status = (req.status() == null || req.status().isBlank())
                ? "AVAILABLE"
                : req.status().trim().toUpperCase();

        Map<String, String> errors = new LinkedHashMap<>();
        if (vehicleId.isEmpty() || vehicleId.length() > 20) {
            errors.put("vehicleId", "Mã xe không hợp lệ (từ 1 đến 20 ký tự).");
        }
        if (model.isEmpty() || model.length() > 100) {
            errors.put("model", "Vui lòng nhập tên dòng xe.");
        }
        if (batterySerial.isEmpty() || batterySerial.length() > 20) {
            errors.put("batterySerial", "Mã seri pin không hợp lệ (từ 1 đến 20 ký tự).");
        }
        if (batterySoc < 0 || batterySoc > 100) {
            errors.put("batterySoc", "Mức pin phải từ 0 đến 100%.");
        }
        if (!VALID_VEHICLE_STATUSES.contains(status)) {
            errors.put("status", "Trạng thái xe không hợp lệ.");
        }
        ValidationRules.throwIfErrors(errors);

        if (vehicleRepository.existsById(vehicleId)) {
            throw new FieldValidationException("vehicleId", "Mã xe này đã tồn tại trong hệ thống.");
        }
        if (vehicleRepository.findByBatterySerial(batterySerial).isPresent()) {
            throw new FieldValidationException("batterySerial", "Mã seri pin này đã được gắn cho xe khác.");
        }

        Station station;
        if (req.stationId() != null) {
            station = stationRepository.findById(req.stationId())
                    .orElseThrow(() -> new FieldValidationException("stationId", "Không tìm thấy trạm được chọn."));
        } else {
            station = stationRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Hệ thống chưa có trạm nào."));
        }

        Vehicle vehicle = new Vehicle();
        vehicle.setVehicleId(vehicleId);
        vehicle.setStation(station);
        vehicle.setModel(model);
        vehicle.setBatterySerial(batterySerial);
        vehicle.setBatterySoc((short) batterySoc);
        vehicle.setStatus(status);
        vehicle = vehicleRepository.save(vehicle);

        writeAuditLog(
                null,
                admin,
                "CREATE_VEHICLE",
                "Thêm xe điện mới " + vehicleId + " (" + model + ")"
        );

        return mapVehicle(vehicle);
    }

    @Transactional
    public Map<String, Object> updateVehicle(
            StaffPrincipal admin,
            String vehicleId,
            UpsertVehicleRequest req
    ) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập thông tin cần cập nhật.");
        }

        Vehicle vehicle = vehicleRepository.findById(vehicleId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy xe điện."));

        Map<String, String> errors = new LinkedHashMap<>();
        String model = req.model() != null ? req.model().trim() : vehicle.getModel();
        String batterySerial = req.batterySerial() != null ? req.batterySerial().trim() : vehicle.getBatterySerial();
        int batterySoc = req.batterySoc() != null ? req.batterySoc() : vehicle.getBatterySoc();
        String newStatus = (req.status() != null && !req.status().isBlank())
                ? req.status().trim().toUpperCase()
                : vehicle.getStatus();

        if (model.isEmpty() || model.length() > 100) {
            errors.put("model", "Vui lòng nhập tên dòng xe.");
        }
        if (batterySerial.isEmpty() || batterySerial.length() > 20) {
            errors.put("batterySerial", "Mã seri pin không hợp lệ (từ 1 đến 20 ký tự).");
        }
        if (batterySoc < 0 || batterySoc > 100) {
            errors.put("batterySoc", "Mức pin phải từ 0 đến 100%.");
        }
        if (!VALID_VEHICLE_STATUSES.contains(newStatus)) {
            errors.put("status", "Trạng thái xe không hợp lệ.");
        }
        ValidationRules.throwIfErrors(errors);

        Optional<Vehicle> existingBat = vehicleRepository.findByBatterySerial(batterySerial);
        if (existingBat.isPresent() && !existingBat.get().getVehicleId().equals(vehicleId)) {
            throw new FieldValidationException("batterySerial", "Mã seri pin này đã được gắn cho xe khác.");
        }

        Station station = vehicle.getStation();
        if (req.stationId() != null) {
            station = stationRepository.findById(req.stationId())
                    .orElseThrow(() -> new FieldValidationException("stationId", "Không tìm thấy trạm được chọn."));
        }

        String oldStatus = vehicle.getStatus();
        boolean forceClose = "RENTED".equalsIgnoreCase(oldStatus)
                && ("AVAILABLE".equals(newStatus) || "MAINTENANCE".equals(newStatus));

        vehicle.setModel(model);
        vehicle.setBatterySerial(batterySerial);
        vehicle.setBatterySoc((short) batterySoc);
        vehicle.setStation(station);
        vehicle.setStatus(newStatus);

        if (forceClose) {
            String prevCardUid = vehicle.getCurrentCardUid();
            vehicle.setCurrentCardUid(null);
            vehicle.setRentedAt(null);

            Station endStation = vehicle.getStation();
            rentalSessionRepository.findFirstByVehicleIdAndStatusOrderByCheckoutAtDesc(vehicleId, "ACTIVE")
                    .ifPresent(session -> {
                        session.setStatus("FORCE_CLOSED");
                        session.setReturnAt(Instant.now());
                        if (endStation != null) {
                            session.setEndStationId(endStation.getId());
                        }
                        rentalSessionRepository.save(session);
                    });

            vehicle = vehicleRepository.save(vehicle);
            String statusLabel = "AVAILABLE".equalsIgnoreCase(newStatus) ? "Sẵn sàng" : "Bảo trì";
            writeAuditLog(
                    prevCardUid,
                    admin,
                    "FORCE_CLOSE_VEHICLE",
                    "Quản trị viên cưỡng chế đóng phiên thuê xe " + vehicleId + " sang trạng thái " + statusLabel
            );
        } else {
            vehicle = vehicleRepository.save(vehicle);
            String statusLabel = switch (newStatus) {
                case "AVAILABLE" -> "Sẵn sàng";
                case "RENTED" -> "Đang thuê";
                case "MAINTENANCE" -> "Bảo trì";
                default -> newStatus;
            };
            writeAuditLog(
                    null,
                    admin,
                    "UPDATE_VEHICLE",
                    "Cập nhật thông tin xe " + vehicleId + " (" + statusLabel + ")"
            );
        }

        return mapVehicle(vehicle);
    }

    @Transactional
    public Map<String, Object> transferVehicle(
            StaffPrincipal admin,
            String vehicleId,
            TransferStationRequest req
    ) {
        if (req == null || req.targetStationId() == null) {
            throw new FieldValidationException("targetStationId", "Vui lòng chọn trạm đích để điều chuyển.");
        }
        Vehicle vehicle = vehicleRepository.findById(vehicleId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy xe điện."));
        if ("RENTED".equalsIgnoreCase(vehicle.getStatus())) {
            throw new IllegalStateException("Xe đang được khách thuê, không thể điều chuyển sang trạm khác.");
        }
        Station targetStation = stationRepository.findById(req.targetStationId())
                .orElseThrow(() -> new FieldValidationException("targetStationId", "Không tìm thấy trạm đích."));

        Station oldStation = vehicle.getStation();
        if (oldStation != null && oldStation.getId().equals(targetStation.getId())) {
            throw new FieldValidationException("targetStationId", "Xe hiện đã nằm tại trạm này.");
        }

        vehicle.setStation(targetStation);
        vehicle = vehicleRepository.save(vehicle);

        if (vehicle.getBatterySerial() != null && !vehicle.getBatterySerial().isBlank()) {
            batteryRepository.findById(vehicle.getBatterySerial()).ifPresent(bat -> {
                bat.setStation(targetStation);
                batteryRepository.save(bat);
            });
        }

        String oldName = oldStation != null ? oldStation.getName() : "Chưa gán trạm";
        writeAuditLog(
                null,
                admin,
                "TRANSFER_VEHICLE",
                "Điều chuyển xe " + vehicle.getVehicleId() + " từ " + oldName + " sang " + targetStation.getName()
        );
        return mapVehicle(vehicle);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getTripsReport(int page, int size) {
        return getTripsReport(page, size, null, null, null, null);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getTripsReport(
            int page,
            int size,
            String q,
            String status,
            String from,
            String to
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String normalizedQ = trim(q);
        String normalizedStatus = trim(status).toUpperCase();
        Instant fromInstant = parseDateStart(from, "from");
        Instant toExclusiveInstant = parseDateEndExclusive(to, "to");

        List<Long> matchingCustomerIds = normalizedQ.isEmpty()
                ? List.of()
                : customerRepository.findIdsMatchingQuery("%" + normalizedQ.toLowerCase() + "%");

        Specification<RentalSession> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!normalizedStatus.isEmpty() && !"ALL".equals(normalizedStatus)) {
                predicates.add(cb.equal(cb.upper(root.get("status")), normalizedStatus));
            }
            if (fromInstant != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("checkoutAt"), fromInstant));
            }
            if (toExclusiveInstant != null) {
                predicates.add(cb.lessThan(root.get("checkoutAt"), toExclusiveInstant));
            }
            if (!normalizedQ.isEmpty()) {
                String pattern = "%" + normalizedQ.toLowerCase() + "%";
                List<Predicate> searchOr = new ArrayList<>();
                searchOr.add(cb.like(cb.lower(root.get("cardUid")), pattern));
                searchOr.add(cb.like(cb.lower(root.get("vehicleId")), pattern));
                searchOr.add(cb.like(cb.lower(root.get("batterySerial")), pattern));
                if (!matchingCustomerIds.isEmpty()) {
                    searchOr.add(root.get("customerId").in(matchingCustomerIds));
                }
                predicates.add(cb.or(searchOr.toArray(new Predicate[0])));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<RentalSession> tripPage = rentalSessionRepository.findAll(
                spec,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Order.desc("checkoutAt"), Sort.Order.desc("id")))
        );
        List<RentalSession> sessions = tripPage.getContent();

        Set<Long> customerIds = new java.util.HashSet<>();
        for (RentalSession s : sessions) {
            if (s.getCustomerId() != null) {
                customerIds.add(s.getCustomerId());
            }
        }
        Map<Long, String[]> customerSummaryMap = new LinkedHashMap<>();
        if (!customerIds.isEmpty()) {
            for (Object[] row : customerRepository.findSummariesByIds(customerIds)) {
                customerSummaryMap.put((Long) row[0], new String[] { (String) row[1], (String) row[2] });
            }
        }

        Map<Long, Station> stationMap = new LinkedHashMap<>();
        for (Station s : stationRepository.findAll()) {
            stationMap.put(s.getId(), s);
        }

        List<Map<String, Object>> tripDtos = new ArrayList<>(sessions.size());
        for (RentalSession s : sessions) {
            String[] customerSummary = customerSummaryMap.get(s.getCustomerId());
            Station startStation = s.getStartStationId() != null ? stationMap.get(s.getStartStationId()) : null;
            Station endStation = s.getEndStationId() != null ? stationMap.get(s.getEndStationId()) : null;

            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("id", s.getId());
            tm.put("customerId", s.getCustomerId());
            tm.put("customerCode", customerSummary != null ? customerSummary[0] : null);
            tm.put("customerName", customerSummary != null ? customerSummary[1] : null);
            tm.put("cardUid", s.getCardUid());
            tm.put("vehicleId", s.getVehicleId());
            tm.put("batterySerial", s.getBatterySerial());
            tm.put("startStationId", s.getStartStationId());
            tm.put("startStationName", startStation != null ? startStation.getName() : null);
            tm.put("endStationId", s.getEndStationId());
            tm.put("endStationName", endStation != null ? endStation.getName() : null);
            tm.put("checkoutAt", s.getCheckoutAt() != null ? s.getCheckoutAt().toString() : null);
            tm.put("returnAt", s.getReturnAt() != null ? s.getReturnAt().toString() : null);
            tm.put("durationSec", s.getDurationSec());
            tm.put("billedMinutes", s.getBilledMinutes());
            tm.put("tierAtReturn", s.getTierAtReturn());
            tm.put("discountPercent", s.getDiscountPercent());
            tm.put("grossFee", s.getGrossFee());
            tm.put("discountAmount", s.getDiscountAmount());
            tm.put("finalFee", s.getFinalFee());
            tm.put("status", s.getStatus());
            tripDtos.add(tm);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalTrips", rentalSessionRepository.count());
        summary.put("completedTrips", rentalSessionRepository.countByStatusIgnoreCase("COMPLETED"));
        summary.put("activeTrips", rentalSessionRepository.countByStatusIgnoreCase("ACTIVE"));
        summary.put("totalRevenue", rentalSessionRepository.sumFinalFee());
        summary.put("activeCards", cardRepository.countByStatus("ACTIVE"));

        Map<String, Object> pagination = new LinkedHashMap<>();
        pagination.put("page", tripPage.getNumber());
        pagination.put("size", tripPage.getSize());
        pagination.put("totalElements", tripPage.getTotalElements());
        pagination.put("totalPages", tripPage.getTotalPages());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary);
        result.put("trips", tripDtos);
        result.put("pagination", pagination);
        return result;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAuditLogs() {
        return getAuditLogs(null, null, null, null, null);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAuditLogs(
            String q,
            String action,
            String role,
            String from,
            String to
    ) {
        String normalizedQ = trim(q);
        String normalizedAction = trim(action).toUpperCase();
        String normalizedRole = trim(role).toUpperCase();
        Instant fromInstant = parseDateStart(from, "from");
        Instant toExclusiveInstant = parseDateEndExclusive(to, "to");

        Map<Long, String> staffNameMap = new LinkedHashMap<>();
        List<Long> matchingStaffIds = new ArrayList<>();
        String qLower = normalizedQ.toLowerCase();
        for (StaffAccount staff : staffAccountRepository.findAll()) {
            staffNameMap.put(staff.getId(), staff.getFullName());
            if (!normalizedQ.isEmpty()) {
                String fn = staff.getFullName() != null ? staff.getFullName().toLowerCase() : "";
                String un = staff.getUsername() != null ? staff.getUsername().toLowerCase() : "";
                if (fn.contains(qLower) || un.contains(qLower)) {
                    matchingStaffIds.add(staff.getId());
                }
            }
        }

        Specification<CardAuditLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!normalizedAction.isEmpty() && !"ALL".equals(normalizedAction)) {
                predicates.add(cb.equal(cb.upper(root.get("action")), normalizedAction));
            }
            if (!normalizedRole.isEmpty() && !"ALL".equals(normalizedRole)) {
                predicates.add(cb.equal(cb.upper(root.get("actorRole")), normalizedRole));
            }
            if (fromInstant != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromInstant));
            }
            if (toExclusiveInstant != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), toExclusiveInstant));
            }
            if (!normalizedQ.isEmpty()) {
                String pattern = "%" + qLower + "%";
                List<Predicate> searchOr = new ArrayList<>();
                searchOr.add(cb.like(cb.lower(cb.coalesce(root.get("cardUid"), "")), pattern));
                searchOr.add(cb.like(cb.lower(cb.coalesce(root.get("details"), "")), pattern));
                searchOr.add(cb.like(cb.lower(cb.coalesce(root.get("action"), "")), pattern));
                if (!matchingStaffIds.isEmpty()) {
                    searchOr.add(root.get("actorStaffId").in(matchingStaffIds));
                }
                predicates.add(cb.or(searchOr.toArray(new Predicate[0])));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        List<CardAuditLog> logs = auditLogRepository.findAll(
                spec,
                PageRequest.of(0, 100, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))
        ).getContent();

        List<Map<String, Object>> out = new ArrayList<>(logs.size());
        for (CardAuditLog log : logs) {
            String actorName;
            if (log.getActorStaffId() != null) {
                actorName = staffNameMap.getOrDefault(log.getActorStaffId(), "Nhân viên #" + log.getActorStaffId());
            } else if ("CUSTOMER".equalsIgnoreCase(log.getActorRole())) {
                actorName = "Khách hàng";
            } else {
                actorName = "Hệ thống";
            }

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", log.getId());
            m.put("cardUid", log.getCardUid());
            m.put("actorName", actorName);
            m.put("actorRole", log.getActorRole());
            m.put("action", log.getAction());
            m.put("details", log.getDetails());
            m.put("createdAt", log.getCreatedAt() != null ? log.getCreatedAt().toString() : null);
            out.add(m);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getWalletTransactionsAudit(
            String q,
            String txType,
            String verified,
            String from,
            String to
    ) {
        String normalizedQ = trim(q);
        String normalizedType = trim(txType).toUpperCase();
        String normalizedVerified = trim(verified).toLowerCase();
        Instant fromInstant = parseDateStart(from, "from");
        Instant toExclusiveInstant = parseDateEndExclusive(to, "to");

        List<Long> matchingCustomerIds = normalizedQ.isEmpty()
                ? List.of()
                : customerRepository.findIdsMatchingQuery("%" + normalizedQ.toLowerCase() + "%");

        Specification<WalletTransaction> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!normalizedType.isEmpty() && !"ALL".equals(normalizedType)) {
                predicates.add(cb.equal(cb.upper(root.get("txType")), normalizedType));
            }
            if ("true".equals(normalizedVerified)) {
                predicates.add(cb.isTrue(root.get("signatureVerified")));
            } else if ("false".equals(normalizedVerified)) {
                predicates.add(cb.isFalse(root.get("signatureVerified")));
            }
            if (fromInstant != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("txTimestamp"), fromInstant));
            }
            if (toExclusiveInstant != null) {
                predicates.add(cb.lessThan(root.get("txTimestamp"), toExclusiveInstant));
            }
            if (!normalizedQ.isEmpty()) {
                String pattern = "%" + normalizedQ.toLowerCase() + "%";
                List<Predicate> searchOr = new ArrayList<>();
                searchOr.add(cb.like(cb.lower(root.get("cardUid")), pattern));
                searchOr.add(cb.like(cb.lower(root.get("serverNonceHex")), pattern));
                if (!matchingCustomerIds.isEmpty()) {
                    searchOr.add(root.get("customerId").in(matchingCustomerIds));
                }
                predicates.add(cb.or(searchOr.toArray(new Predicate[0])));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        List<WalletTransaction> rows = walletTransactionRepository.findAll(
                spec,
                PageRequest.of(0, 200, Sort.by(Sort.Order.desc("txTimestamp"), Sort.Order.desc("id")))
        ).getContent();

        Set<Long> customerIds = new java.util.HashSet<>();
        for (WalletTransaction tx : rows) {
            if (tx.getCustomerId() != null) customerIds.add(tx.getCustomerId());
        }
        Map<Long, String[]> customerMap = new LinkedHashMap<>();
        if (!customerIds.isEmpty()) {
            for (Object[] r : customerRepository.findSummariesByIds(customerIds)) {
                customerMap.put((Long) r[0], new String[] { (String) r[1], (String) r[2] });
            }
        }
        Map<Long, String> stationNameMap = new LinkedHashMap<>();
        for (Station s : stationRepository.findAll()) {
            stationNameMap.put(s.getId(), s.getName());
        }

        long verifiedCount = 0;
        long failedCount = 0;
        long pendingCount = 0;
        long totalTopup = 0;
        long totalPaid = 0;
        long totalRedeem = 0;

        List<Map<String, Object>> txDtos = new ArrayList<>(rows.size());
        for (WalletTransaction tx : rows) {
            if (tx.isSignatureVerified()) verifiedCount++;
            else failedCount++;
            if (ReconciliationService.STATUS_PENDING.equalsIgnoreCase(tx.getStatus())) {
                pendingCount++;
            }

            if ("TOPUP".equalsIgnoreCase(tx.getTxType())) totalTopup += tx.getAmount();
            else if ("PAY_RENTAL".equalsIgnoreCase(tx.getTxType())) totalPaid += tx.getAmount();
            else if ("REDEEM_ECO".equalsIgnoreCase(tx.getTxType())) totalRedeem += tx.getAmount();

            String[] cSummary = customerMap.get(tx.getCustomerId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", tx.getId());
            m.put("cardUid", tx.getCardUid());
            m.put("customerCode", cSummary != null ? cSummary[0] : null);
            m.put("customerName", cSummary != null ? cSummary[1] : null);
            m.put("stationId", tx.getStationId());
            m.put("stationName", tx.getStationId() != null ? stationNameMap.get(tx.getStationId()) : null);
            m.put("txType", tx.getTxType());
            m.put("txCounter", tx.getTxCounter());
            m.put("amount", tx.getAmount());
            m.put("balanceBefore", tx.getBalanceBefore());
            m.put("balanceAfter", tx.getBalanceAfter());
            m.put("txTimestamp", tx.getTxTimestamp() != null ? tx.getTxTimestamp().toString() : null);
            m.put("serverNonceHex", tx.getServerNonceHex());
            m.put("rsaSignatureBase64", tx.getRsaSignatureBase64());
            m.put("signatureVerified", tx.isSignatureVerified());
            m.put("status", tx.getStatus());
            txDtos.add(m);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalCount", rows.size());
        summary.put("verifiedCount", verifiedCount);
        summary.put("failedCount", failedCount);
        summary.put("pendingCount", pendingCount);
        summary.put("totalTopup", totalTopup);
        summary.put("totalPaid", totalPaid);
        summary.put("totalRedeem", totalRedeem);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary);
        result.put("transactions", txDtos);
        return result;
    }

    @Transactional
    public Map<String, Object> resolveWalletReconciliation(
            StaffPrincipal principal,
            Long txId,
            ResolveReconciliationRequest req
    ) {
        String note = req != null ? trim(req.note()) : "";
        Map<String, String> errors = new LinkedHashMap<>();
        if (note.length() < 3) {
            errors.put("note", "Vui lòng nhập ghi chú kết quả đối soát (tối thiểu 3 ký tự).");
        } else if (note.length() > 300) {
            errors.put("note", "Ghi chú đối soát tối đa 300 ký tự.");
        }
        ValidationRules.throwIfErrors(errors);

        WalletTransaction tx = walletTransactionRepository.findById(txId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy giao dịch cần đối soát."));

        if (!ReconciliationService.STATUS_PENDING.equalsIgnoreCase(tx.getStatus())) {
            throw new IllegalStateException("Giao dịch này không ở trạng thái chờ đối soát.");
        }

        tx.setStatus(ReconciliationService.STATUS_RESOLVED);
        walletTransactionRepository.saveAndFlush(tx);

        boolean remainingPending = walletTransactionRepository.existsByCardUidAndStatus(
                tx.getCardUid(), ReconciliationService.STATUS_PENDING);

        Card card = cardRepository.findByCardUid(tx.getCardUid()).orElse(null);
        boolean requestUnlock = req != null && Boolean.TRUE.equals(req.unlockCard());
        boolean cardUnlocked = false;
        if (requestUnlock && !remainingPending && card != null && "LOCKED".equalsIgnoreCase(card.getStatus())) {
            card.setStatus("ACTIVE");
            cardRepository.save(card);
            cardUnlocked = true;
        }
        String cardStatus = card != null ? card.getStatus() : null;

        writeAuditLog(
                tx.getCardUid(),
                principal,
                "RECONCILIATION_RESOLVED",
                "Chốt đối soát " + tx.getTxType() + " TX #" + tx.getTxCounter()
                        + " (GD #" + tx.getId() + ", RSA: "
                        + (tx.isSignatureVerified() ? "Hợp lệ" : "Cảnh báo")
                        + "): " + note
                        + (cardUnlocked
                                ? " — đã mở khóa lại thẻ."
                                : (remainingPending
                                        ? " — giữ khóa thẻ do còn giao dịch chờ đối soát khác."
                                        : " — giữ nguyên trạng thái thẻ."))
        );

        Map<String, Object> txDto = new LinkedHashMap<>();
        txDto.put("id", tx.getId());
        txDto.put("cardUid", tx.getCardUid());
        txDto.put("txType", tx.getTxType());
        txDto.put("txCounter", tx.getTxCounter());
        txDto.put("status", tx.getStatus());
        txDto.put("signatureVerified", tx.isSignatureVerified());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("transaction", txDto);
        out.put("cardUid", tx.getCardUid());
        out.put("cardStatus", cardStatus);
        out.put("cardUnlocked", cardUnlocked);
        out.put("remainingPending", remainingPending);
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getSecurityCenter() {
        Specification<CardAuditLog> sensitiveSpec = (root, query, cb) ->
                cb.upper(root.get("action")).in(SENSITIVE_AUDIT_ACTIONS);

        List<CardAuditLog> logs = auditLogRepository.findAll(
                sensitiveSpec,
                PageRequest.of(0, 30, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))
        ).getContent();

        Map<Long, String> staffNameMap = new LinkedHashMap<>();
        for (StaffAccount staff : staffAccountRepository.findAll()) {
            staffNameMap.put(staff.getId(), staff.getFullName());
        }

        List<Map<String, Object>> sensitiveDtos = new ArrayList<>(logs.size());
        for (CardAuditLog log : logs) {
            String actorName = log.getActorStaffId() != null
                    ? staffNameMap.getOrDefault(log.getActorStaffId(), "Nhân viên #" + log.getActorStaffId())
                    : ("CUSTOMER".equalsIgnoreCase(log.getActorRole()) ? "Khách hàng" : "Hệ thống");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", log.getId());
            m.put("cardUid", log.getCardUid());
            m.put("actorName", actorName);
            m.put("actorRole", log.getActorRole());
            m.put("action", log.getAction());
            m.put("details", log.getDetails());
            m.put("createdAt", log.getCreatedAt() != null ? log.getCreatedAt().toString() : null);
            sensitiveDtos.add(m);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("issuerKey", issuerKeyService.getPublicKeyInfo());
        out.put("sensitiveActions", SENSITIVE_AUDIT_ACTIONS);
        out.put("sensitiveAuditCount", sensitiveDtos.size());
        out.put("recentSensitiveLogs", sensitiveDtos);
        return out;
    }

    private Map<String, Object> mapStaff(StaffAccount account) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", account.getId());
        m.put("staffCode", account.getStaffCode());
        m.put("username", account.getUsername());
        m.put("fullName", account.getFullName());
        m.put("dob", account.getDob());
        m.put("phone", account.getPhone());
        m.put("email", account.getEmail());
        m.put("avatarUrl", account.getAvatarUrl());
        m.put("role", account.getRole());
        m.put("stationId", account.getStation() != null ? account.getStation().getId() : null);
        m.put("stationName", account.getStation() != null ? account.getStation().getName() : null);
        m.put("active", account.isActive());
        m.put("createdAt", account.getCreatedAt() != null ? account.getCreatedAt().toString() : null);
        return m;
    }

    private Map<String, Object> mapVehicle(Vehicle v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("vehicleId", v.getVehicleId());
        m.put("stationId", v.getStation() != null ? v.getStation().getId() : null);
        m.put("stationName", v.getStation() != null ? v.getStation().getName() : null);
        m.put("model", v.getModel());
        m.put("batterySerial", v.getBatterySerial());
        m.put("batterySoc", v.getBatterySoc());
        m.put("status", v.getStatus());
        m.put("currentCardUid", v.getCurrentCardUid());
        m.put("rentedAt", v.getRentedAt() != null ? v.getRentedAt().toString() : null);
        return m;
    }

    private void writeAuditLog(String cardUid, StaffPrincipal admin, String action, String details) {
        CardAuditLog log = new CardAuditLog();
        log.setCardUid(cardUid != null && !cardUid.isEmpty() ? cardUid : null);
        log.setActorStaffId(admin != null ? admin.id() : null);
        log.setActorRole(admin != null ? admin.role() : "ADMIN");
        log.setAction(action);
        log.setDetails(details);
        auditLogRepository.save(log);
    }

    private static Instant parseDateStart(String dateStr, String field) {
        String s = trim(dateStr);
        if (s.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException ex) {
            throw new FieldValidationException(field, "Định dạng ngày không hợp lệ (YYYY-MM-DD).");
        }
    }

    private static Instant parseDateEndExclusive(String dateStr, String field) {
        String s = trim(dateStr);
        if (s.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(s).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException ex) {
            throw new FieldValidationException(field, "Định dạng ngày không hợp lệ (YYYY-MM-DD).");
        }
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
