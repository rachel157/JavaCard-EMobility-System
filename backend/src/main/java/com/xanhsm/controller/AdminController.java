package com.xanhsm.controller;

import com.xanhsm.common.ApiResponse;
import com.xanhsm.dto.CreateStaffRequest;
import com.xanhsm.dto.ResetPukRequest;
import com.xanhsm.dto.ResetStaffPasswordRequest;
import com.xanhsm.dto.ResolveReconciliationRequest;
import com.xanhsm.dto.RestoreVirtualCardRequest;
import com.xanhsm.dto.TransferStationRequest;
import com.xanhsm.dto.UpdateStaffRequest;
import com.xanhsm.dto.UpdateStaffStatusRequest;
import com.xanhsm.dto.UpsertBatteryRequest;
import com.xanhsm.dto.UpsertStationRequest;
import com.xanhsm.dto.UpsertVehicleRequest;
import com.xanhsm.security.StaffPrincipal;
import com.xanhsm.service.AdminService;
import com.xanhsm.service.BatteryService;
import com.xanhsm.service.StaffCardService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminService adminService;
    private final BatteryService batteryService;
    private final StaffCardService staffCardService;

    public AdminController(
            AdminService adminService,
            BatteryService batteryService,
            StaffCardService staffCardService
    ) {
        this.adminService = adminService;
        this.batteryService = batteryService;
        this.staffCardService = staffCardService;
    }

    @GetMapping("/dashboard")
    public ApiResponse<Map<String, Object>> getDashboard() {
        return ApiResponse.ok(adminService.getDashboardSummary());
    }

    @GetMapping("/stations")
    public ApiResponse<List<Map<String, Object>>> listStations() {
        return ApiResponse.ok(adminService.listStations());
    }

    @PostMapping("/stations")
    public ApiResponse<Map<String, Object>> createStation(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) UpsertStationRequest request
    ) {
        return ApiResponse.ok(adminService.createStation(principal, request));
    }

    @PutMapping("/stations/{id}")
    public ApiResponse<Map<String, Object>> updateStation(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) UpsertStationRequest request
    ) {
        return ApiResponse.ok(adminService.updateStation(principal, id, request));
    }

    @GetMapping("/staff")
    public ApiResponse<List<Map<String, Object>>> listStaff() {
        return ApiResponse.ok(adminService.listStaff());
    }

    @PostMapping("/staff")
    public ApiResponse<Map<String, Object>> createStaff(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) CreateStaffRequest request
    ) {
        return ApiResponse.ok(adminService.createStaff(principal, request));
    }

    @PatchMapping("/staff/{id}/status")
    public ApiResponse<Map<String, Object>> updateStaffStatus(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) UpdateStaffStatusRequest request
    ) {
        return ApiResponse.ok(adminService.updateStaffStatus(principal, id, request));
    }

    @PutMapping("/staff/{id}")
    public ApiResponse<Map<String, Object>> updateStaff(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) UpdateStaffRequest request
    ) {
        return ApiResponse.ok(adminService.updateStaff(principal, id, request));
    }

    @PostMapping("/staff/{id}/reset-password")
    public ApiResponse<Boolean> resetStaffPassword(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) ResetStaffPasswordRequest request
    ) {
        adminService.resetStaffPassword(principal, id, request);
        return ApiResponse.ok(Boolean.TRUE);
    }

    @GetMapping("/cards")
    @SuppressWarnings("unchecked")
    public ApiResponse<List<Map<String, Object>>> listAllCards(
            @AuthenticationPrincipal StaffPrincipal principal
    ) {
        Map<String, Object> snapshot = staffCardService.getStaffSnapshot(principal);
        List<Map<String, Object>> cards = (List<Map<String, Object>>) snapshot.getOrDefault("cards", List.of());
        return ApiResponse.ok(cards);
    }

    @PostMapping("/cards/{cardUid}/lock")
    public ApiResponse<Map<String, Object>> lockCard(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String cardUid
    ) {
        return ApiResponse.ok(staffCardService.lockCard(principal, cardUid));
    }

    @PostMapping("/cards/{cardUid}/unlock")
    public ApiResponse<Map<String, Object>> unlockCard(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String cardUid
    ) {
        return ApiResponse.ok(staffCardService.unlockCard(principal, cardUid));
    }

    @DeleteMapping("/cards/{cardUid}")
    public ApiResponse<Map<String, Object>> deleteCard(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String cardUid
    ) {
        return ApiResponse.ok(staffCardService.deleteCard(principal, cardUid));
    }

    @PostMapping("/cards/{cardUid}/reset-puk")
    public ApiResponse<Map<String, Object>> resetCardPuk(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String cardUid,
            @RequestBody(required = false) ResetPukRequest request
    ) {
        return ApiResponse.ok(staffCardService.resetCardPuk(principal, cardUid, request));
    }

    @PostMapping("/cards/{cardUid}/restore-virtual")
    public ApiResponse<Map<String, Object>> restoreVirtualCard(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String cardUid,
            @RequestBody(required = false) RestoreVirtualCardRequest request
    ) {
        return ApiResponse.ok(staffCardService.restoreVirtualCard(principal, cardUid, request));
    }

    @GetMapping("/vehicles")
    public ApiResponse<List<Map<String, Object>>> listVehicles() {
        return ApiResponse.ok(adminService.listVehicles());
    }

    @PostMapping("/vehicles")
    public ApiResponse<Map<String, Object>> createVehicle(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) UpsertVehicleRequest request
    ) {
        return ApiResponse.ok(adminService.createVehicle(principal, request));
    }

    @PutMapping("/vehicles/{vehicleId}")
    public ApiResponse<Map<String, Object>> updateVehicle(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String vehicleId,
            @RequestBody(required = false) UpsertVehicleRequest request
    ) {
        return ApiResponse.ok(adminService.updateVehicle(principal, vehicleId, request));
    }

    @PostMapping("/vehicles/{vehicleId}/transfer")
    public ApiResponse<Map<String, Object>> transferVehicle(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String vehicleId,
            @RequestBody(required = false) TransferStationRequest request
    ) {
        return ApiResponse.ok(adminService.transferVehicle(principal, vehicleId, request));
    }

    @GetMapping("/trips")
    public ApiResponse<Map<String, Object>> getTrips(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to
    ) {
        return ApiResponse.ok(adminService.getTripsReport(page, size, q, status, from, to));
    }

    @GetMapping("/audit-logs")
    public ApiResponse<List<Map<String, Object>>> getAuditLogs(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to
    ) {
        return ApiResponse.ok(adminService.getAuditLogs(q, action, role, from, to));
    }

    @GetMapping("/wallet-transactions")
    public ApiResponse<Map<String, Object>> getWalletTransactions(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String txType,
            @RequestParam(required = false) String verified,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to
    ) {
        return ApiResponse.ok(adminService.getWalletTransactionsAudit(q, txType, verified, from, to));
    }

    @PostMapping("/wallet-transactions/{id}/resolve")
    public ApiResponse<Map<String, Object>> resolveWalletReconciliation(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) ResolveReconciliationRequest request
    ) {
        return ApiResponse.ok(adminService.resolveWalletReconciliation(principal, id, request));
    }

    @GetMapping("/security-center")
    public ApiResponse<Map<String, Object>> getSecurityCenter() {
        return ApiResponse.ok(adminService.getSecurityCenter());
    }

    @GetMapping("/batteries")
    public ApiResponse<List<Map<String, Object>>> listBatteries(
            @AuthenticationPrincipal StaffPrincipal principal
    ) {
        return ApiResponse.ok(batteryService.listForStaff(principal));
    }

    @PostMapping("/batteries")
    public ApiResponse<Map<String, Object>> createBattery(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) UpsertBatteryRequest request
    ) {
        return ApiResponse.ok(batteryService.createBattery(principal, request));
    }

    @PostMapping("/batteries/{serial}/charge")
    public ApiResponse<Map<String, Object>> chargeBattery(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String serial
    ) {
        return ApiResponse.ok(batteryService.chargeFull(principal, serial));
    }

    @PatchMapping("/batteries/{serial}/maintenance")
    public ApiResponse<Map<String, Object>> toggleBatteryMaintenance(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String serial,
            @RequestBody(required = false) Map<String, Boolean> body
    ) {
        boolean maintenance = body != null && Boolean.TRUE.equals(body.get("maintenance"));
        return ApiResponse.ok(batteryService.setMaintenance(principal, serial, maintenance));
    }

    @PostMapping("/batteries/{serial}/transfer")
    public ApiResponse<Map<String, Object>> transferBattery(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String serial,
            @RequestBody(required = false) TransferStationRequest request
    ) {
        return ApiResponse.ok(batteryService.transferBattery(principal, serial, request));
    }
}
