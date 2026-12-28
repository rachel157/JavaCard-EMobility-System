package com.xanhsm.service;

import com.xanhsm.common.FieldValidationException;
import com.xanhsm.common.ValidationRules;
import com.xanhsm.dto.TransferStationRequest;
import com.xanhsm.dto.UpsertBatteryRequest;
import com.xanhsm.entity.Battery;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.repository.BatteryRepository;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.security.StaffPrincipal;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class BatteryService {

    public static final int AVAILABLE_MIN_SOC = 90;
    public static final int MAX_CYCLE_COUNT = 1000;

    private final BatteryRepository batteryRepository;
    private final StationRepository stationRepository;
    private final VehicleRepository vehicleRepository;
    private final CardAuditLogRepository auditLogRepository;

    public BatteryService(
            BatteryRepository batteryRepository,
            StationRepository stationRepository,
            VehicleRepository vehicleRepository,
            CardAuditLogRepository auditLogRepository
    ) {
        this.batteryRepository = batteryRepository;
        this.stationRepository = stationRepository;
        this.vehicleRepository = vehicleRepository;
        this.auditLogRepository = auditLogRepository;
    }

    public static boolean isEligibleAvailable(Battery b) {
        if (b == null) return false;
        if (b.getVehicleId() != null && !b.getVehicleId().isBlank()) return false;
        if (b.getStation() == null || !"ACTIVE".equalsIgnoreCase(b.getStation().getStatus())) return false;
        if (b.getSoc() < AVAILABLE_MIN_SOC) return false;
        if ("MAINTENANCE".equalsIgnoreCase(b.getStatus())) return false;
        return b.getCycleCount() < MAX_CYCLE_COUNT;
    }

    public static String computeCabinetStatus(short soc, int cycleCount, Station station) {
        if (cycleCount >= MAX_CYCLE_COUNT) {
            return "MAINTENANCE";
        }
        if (soc >= AVAILABLE_MIN_SOC && station != null && "ACTIVE".equalsIgnoreCase(station.getStatus())) {
            return "AVAILABLE";
        }
        return "CHARGING";
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listForStaff(StaffPrincipal principal) {
        Long staffStationId = principal != null ? principal.stationId() : null;
        List<Battery> rows = (staffStationId != null)
                ? batteryRepository.findByStationIdOrderByBatterySerialAsc(staffStationId)
                : batteryRepository.findAllByOrderByBatterySerialAsc();
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Battery b : rows) {
            out.add(mapBattery(b));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listAvailableAtStation(Long stationId) {
        if (stationId == null) {
            return List.of();
        }
        List<Battery> rows = batteryRepository.findByStationIdOrderByBatterySerialAsc(stationId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Battery b : rows) {
            if ("AVAILABLE".equalsIgnoreCase(b.getStatus()) && isEligibleAvailable(b)) {
                out.add(mapBattery(b));
            }
        }
        return out;
    }

    @Transactional
    public Map<String, Object> createBattery(StaffPrincipal principal, UpsertBatteryRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ thông tin pin.");
        }
        String serial = req.batterySerial() != null ? req.batterySerial().trim() : "";
        int soc = req.soc() != null ? req.soc() : 100;

        Map<String, String> errors = new LinkedHashMap<>();
        if (serial.isEmpty() || serial.length() > 20) {
            errors.put("batterySerial", "Mã seri pin phải từ 1 đến 20 ký tự.");
        }
        if (soc < 0 || soc > 100) {
            errors.put("soc", "Dung lượng pin phải từ 0% đến 100%.");
        }
        ValidationRules.throwIfErrors(errors);

        if (batteryRepository.existsById(serial) || vehicleRepository.findByBatterySerial(serial).isPresent()) {
            throw new FieldValidationException("batterySerial", "Mã seri pin này đã tồn tại trong hệ thống.");
        }

        Station station = resolveStationForWrite(principal, req.stationId());
        Battery b = new Battery();
        b.setBatterySerial(serial);
        b.setStation(station);
        b.setSoc((short) soc);
        b.setVehicleId(null);
        b.setCycleCount(0);
        b.setStatus(computeCabinetStatus((short) soc, 0, station));
        b = batteryRepository.save(b);

        writeAuditLog(principal, "CREATE_BATTERY",
                "Thêm pin " + serial + " (" + soc + "%, " + statusLabel(b.getStatus()) + ") vào tủ sạc trạm " + station.getName());
        return mapBattery(b);
    }

    @Transactional
    public Map<String, Object> chargeFull(StaffPrincipal principal, String batterySerial) {
        Battery b = findAndCheckScope(principal, batterySerial);
        if ("IN_USE".equalsIgnoreCase(b.getStatus()) || (b.getVehicleId() != null && !b.getVehicleId().isBlank())) {
            throw new IllegalStateException("Pin đang gắn trên xe, không thể sạc trong tủ.");
        }
        if ("MAINTENANCE".equalsIgnoreCase(b.getStatus())) {
            throw new IllegalStateException("Pin đang bảo trì. Vui lòng hoàn tất bảo trì trước khi sạc.");
        }
        if (b.getCycleCount() >= MAX_CYCLE_COUNT) {
            b.setStatus("MAINTENANCE");
            batteryRepository.save(b);
            throw new IllegalStateException("Pin đã đạt giới hạn " + MAX_CYCLE_COUNT + " chu kỳ, tự động chuyển sang Bảo trì.");
        }
        b.setSoc((short) 100);
        b.setStatus(computeCabinetStatus((short) 100, b.getCycleCount(), b.getStation()));
        b = batteryRepository.save(b);

        writeAuditLog(principal, "CHARGE_BATTERY",
                "Sạc đầy pin " + b.getBatterySerial() + " lên 100% (" + statusLabel(b.getStatus()) + ")");
        return mapBattery(b);
    }

    @Transactional
    public Map<String, Object> setMaintenance(StaffPrincipal principal, String batterySerial, boolean maintenance) {
        Battery b = findAndCheckScope(principal, batterySerial);
        if ("IN_USE".equalsIgnoreCase(b.getStatus()) || (b.getVehicleId() != null && !b.getVehicleId().isBlank())) {
            throw new IllegalStateException("Pin đang gắn trên xe, không thể đổi trạng thái bảo trì.");
        }
        if (maintenance) {
            b.setStatus("MAINTENANCE");
        } else {
            if (b.getCycleCount() >= MAX_CYCLE_COUNT) {
                throw new IllegalStateException("Pin đã vượt giới hạn " + MAX_CYCLE_COUNT + " chu kỳ sử dụng.");
            }
            b.setStatus(computeCabinetStatus(b.getSoc(), b.getCycleCount(), b.getStation()));
        }
        b = batteryRepository.save(b);

        writeAuditLog(principal, "UPDATE_BATTERY_STATUS",
                (maintenance ? "Đưa pin " : "Mở lại pin ") + b.getBatterySerial() + " -> " + statusLabel(b.getStatus()));
        return mapBattery(b);
    }

    @Transactional
    public Map<String, Object> transferBattery(
            StaffPrincipal admin,
            String batterySerial,
            TransferStationRequest req
    ) {
        if (req == null || req.targetStationId() == null) {
            throw new FieldValidationException("targetStationId", "Vui lòng chọn trạm đích để điều chuyển.");
        }
        String normalized = batterySerial == null ? "" : batterySerial.trim();
        Battery b = batteryRepository.findByIdForUpdate(normalized)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy pin."));
        if ("IN_USE".equalsIgnoreCase(b.getStatus()) || (b.getVehicleId() != null && !b.getVehicleId().isBlank())) {
            throw new IllegalStateException("Pin đang gắn trên xe, không thể điều chuyển độc lập. Hãy điều chuyển xe.");
        }
        Station targetStation = stationRepository.findById(req.targetStationId())
                .orElseThrow(() -> new FieldValidationException("targetStationId", "Không tìm thấy trạm đích."));

        Station oldStation = b.getStation();
        if (oldStation != null && oldStation.getId().equals(targetStation.getId())) {
            throw new FieldValidationException("targetStationId", "Pin hiện đã nằm tại trạm này.");
        }

        b.setStation(targetStation);
        if (!"MAINTENANCE".equalsIgnoreCase(b.getStatus())) {
            b.setStatus(computeCabinetStatus(b.getSoc(), b.getCycleCount(), targetStation));
        }
        b = batteryRepository.save(b);

        String oldName = oldStation != null ? oldStation.getName() : "Chưa gán trạm";
        writeAuditLog(admin, "TRANSFER_BATTERY",
                "Điều chuyển pin " + b.getBatterySerial() + " từ " + oldName + " sang " + targetStation.getName()
                        + " (" + statusLabel(b.getStatus()) + ")");
        return mapBattery(b);
    }

    /**
     * Kiểm tra điều kiện đổi pin TRƯỚC khi gọi chip 0x32 để tránh lệch EEPROM & DB.
     * B1-10: KHÔNG còn chấp nhận mã pin "nhập tay" chưa có trong hệ thống — pin mới bắt buộc phải nằm
     * trong tủ sạc của đúng trạm Kiosk, trạng thái AVAILABLE và không gắn trên xe nào.
     */
    public Battery validateCabinetBatteryForSwap(String newBatSerial, String vehicleId, Long expectedStationId) {
        if (expectedStationId == null) {
            throw new IllegalStateException("Không xác định được trạm hiện tại để đổi pin.");
        }
        Battery bat = batteryRepository.findByIdForUpdate(newBatSerial)
                .orElseThrow(() -> new FieldValidationException("newBatterySerial",
                        "Pin " + newBatSerial + " không có trong tủ sạc của trạm hiện tại."));
        if ("IN_USE".equalsIgnoreCase(bat.getStatus()) || (bat.getVehicleId() != null && !bat.getVehicleId().isBlank())) {
            throw new FieldValidationException("newBatterySerial", "Pin " + newBatSerial + " hiện đang gắn trên xe khác.");
        }
        if (vehicleRepository.findByBatterySerial(newBatSerial).isPresent()) {
            throw new FieldValidationException("newBatterySerial", "Pin " + newBatSerial + " đang được ghi nhận trên một xe khác.");
        }
        if ("MAINTENANCE".equalsIgnoreCase(bat.getStatus())) {
            throw new FieldValidationException("newBatterySerial", "Pin " + newBatSerial + " đang bảo trì, không thể đổi.");
        }
        if (bat.getCycleCount() >= MAX_CYCLE_COUNT) {
            throw new FieldValidationException("newBatterySerial", "Pin " + newBatSerial + " đã vượt ngưỡng chu kỳ bảo dưỡng.");
        }
        if (bat.getSoc() < AVAILABLE_MIN_SOC) {
            throw new FieldValidationException("newBatterySerial",
                    "Pin " + newBatSerial + " đang sạc (" + bat.getSoc() + "% < " + AVAILABLE_MIN_SOC + "%), chưa sẵn sàng đổi.");
        }
        if (!"AVAILABLE".equalsIgnoreCase(bat.getStatus())) {
            throw new FieldValidationException("newBatterySerial", "Pin " + newBatSerial + " chưa sẵn sàng để đổi.");
        }
        if (bat.getStation() == null || !"ACTIVE".equalsIgnoreCase(bat.getStation().getStatus())) {
            throw new FieldValidationException("newBatterySerial", "Trạm chứa pin " + newBatSerial + " hiện không hoạt động.");
        }
        if (!expectedStationId.equals(bat.getStation().getId())) {
            throw new FieldValidationException("newBatterySerial",
                    "Pin " + newBatSerial + " thuộc trạm " + bat.getStation().getName()
                            + ", không nằm trong tủ sạc tại trạm hiện tại.");
        }
        return bat;
    }

    /**
     * SoC của pin lúc được giao cho xe (pin IN_USE giữ nguyên SoC lúc rời tủ). Pin chỉ xả, không tự sạc khi chạy,
     * nên SoC trả lại không được lớn hơn giá trị này (B1-10).
     */
    public int getHandoutSoc(String batterySerial, Vehicle vehicle) {
        return batteryRepository.findById(batterySerial)
                .map(b -> (int) b.getSoc())
                .orElse(vehicle != null ? (int) vehicle.getBatterySoc() : 0);
    }

    /** Khi trả xe ở trạm khác, pin đang gắn trên xe cũng được ghi nhận chuyển về trạm đó (B1-6). */
    public void relocateAttachedBattery(String batterySerial, Station station) {
        batteryRepository.findByIdForUpdate(batterySerial).ifPresent(b -> {
            if (station != null && (b.getStation() == null || !station.getId().equals(b.getStation().getId()))) {
                b.setStation(station);
                batteryRepository.save(b);
            }
        });
    }

    /**
     * Cập nhật kho pin sau khi chip 0x32 đã ghi thành công:
     * - Pin cũ -> vào tủ sạc tại trạm hiện tại (tăng cycleCount, soc=returnedSoc, status=CHARGING/AVAILABLE/MAINTENANCE)
     * - Pin mới -> IN_USE gắn lên vehicle (pin mới bắt buộc đã tồn tại — đã kiểm tra ở validateCabinetBatteryForSwap)
     */
    public short completeSwapInDb(
            String oldBatSerial,
            String newBatSerial,
            int returnedSoc,
            Vehicle vehicle,
            Station swapStation
    ) {
        Station targetStation = swapStation != null ? swapStation : vehicle.getStation();

        Battery oldBat = batteryRepository.findByIdForUpdate(oldBatSerial).orElseGet(() -> {
            // Tương thích dữ liệu cũ: pin đang gắn trên xe nhưng chưa có hồ sơ trong bảng batteries
            Battery created = new Battery();
            created.setBatterySerial(oldBatSerial);
            created.setStation(targetStation);
            created.setCycleCount(0);
            return created;
        });
        int nextCycle = oldBat.getCycleCount() + 1;
        oldBat.setStation(targetStation);
        oldBat.setVehicleId(null);
        oldBat.setSoc((short) returnedSoc);
        oldBat.setCycleCount(nextCycle);
        oldBat.setStatus(computeCabinetStatus((short) returnedSoc, nextCycle, targetStation));
        batteryRepository.save(oldBat);

        Battery newBat = batteryRepository.findByIdForUpdate(newBatSerial)
                .orElseThrow(() -> new IllegalStateException("Pin mới " + newBatSerial + " không tồn tại trong hệ thống."));
        newBat.setStation(targetStation);
        newBat.setVehicleId(vehicle.getVehicleId());
        newBat.setStatus("IN_USE");
        batteryRepository.save(newBat);

        return newBat.getSoc();
    }

    private Battery findAndCheckScope(StaffPrincipal principal, String serial) {
        String normalized = serial == null ? "" : serial.trim();
        Battery b = batteryRepository.findById(normalized)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy pin."));
        if (principal != null && principal.stationId() != null) {
            Long batStationId = b.getStation() != null ? b.getStation().getId() : null;
            if (!principal.stationId().equals(batStationId)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền thao tác với pin thuộc trạm khác.");
            }
        }
        return b;
    }

    private Station resolveStationForWrite(StaffPrincipal principal, Long requestedStationId) {
        Long staffStationId = principal != null ? principal.stationId() : null;
        if (staffStationId != null) {
            if (requestedStationId != null && !staffStationId.equals(requestedStationId)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Nhân viên chỉ được thêm pin vào trạm mình phụ trách.");
            }
            return stationRepository.findById(staffStationId)
                    .orElseThrow(() -> new IllegalStateException("Không tìm thấy trạm phụ trách."));
        }
        if (requestedStationId != null) {
            return stationRepository.findById(requestedStationId)
                    .orElseThrow(() -> new FieldValidationException("stationId", "Không tìm thấy trạm được chọn."));
        }
        return stationRepository.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Hệ thống chưa có trạm nào."));
    }

    private Map<String, Object> mapBattery(Battery b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("batterySerial", b.getBatterySerial());
        m.put("stationId", b.getStation() != null ? b.getStation().getId() : null);
        m.put("stationName", b.getStation() != null ? b.getStation().getName() : null);
        m.put("soc", b.getSoc());
        m.put("status", b.getStatus());
        m.put("vehicleId", b.getVehicleId());
        m.put("cycleCount", b.getCycleCount());
        m.put("eligibleForSwap", isEligibleAvailable(b));
        m.put("updatedAt", b.getUpdatedAt() != null ? b.getUpdatedAt().toString() : null);
        return m;
    }

    private static String statusLabel(String status) {
        if (status == null) return "";
        return switch (status.toUpperCase()) {
            case "AVAILABLE" -> "Sẵn sàng";
            case "CHARGING" -> "Đang sạc";
            case "IN_USE" -> "Đang gắn xe";
            case "MAINTENANCE" -> "Bảo trì";
            default -> status;
        };
    }

    private void writeAuditLog(StaffPrincipal principal, String action, String details) {
        CardAuditLog log = new CardAuditLog();
        log.setActorStaffId(principal != null ? principal.id() : null);
        log.setActorRole(principal != null ? principal.role() : "STAFF");
        log.setAction(action);
        log.setDetails(details);
        auditLogRepository.save(log);
    }
}
