package com.xanhsm.controller;

import com.xanhsm.common.ApiResponse;
import com.xanhsm.dto.IssueCardRequest;
import com.xanhsm.dto.OverwriteCardRequest;
import com.xanhsm.dto.ResetPukRequest;
import com.xanhsm.dto.RestoreVirtualCardRequest;
import com.xanhsm.dto.StaffChangePasswordRequest;
import com.xanhsm.dto.StaffProfileUpdateRequest;
import com.xanhsm.dto.TopUpRequest;
import com.xanhsm.dto.UnblockRequest;
import com.xanhsm.dto.UpdateTierRequest;
import com.xanhsm.dto.UpsertBatteryRequest;
import com.xanhsm.dto.UpsertVehicleRequest;
import com.xanhsm.security.JwtCookieFilter;
import com.xanhsm.security.JwtService;
import com.xanhsm.security.StaffPrincipal;
import com.xanhsm.service.BatteryService;
import com.xanhsm.service.StaffCardService;
import com.xanhsm.service.StaffProfileService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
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
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/staff")
public class StaffController {

    private final StaffCardService staffCardService;
    private final StaffProfileService staffProfileService;
    private final BatteryService batteryService;
    private final JwtService jwtService;

    public StaffController(
            StaffCardService staffCardService,
            StaffProfileService staffProfileService,
            BatteryService batteryService,
            JwtService jwtService
    ) {
        this.staffCardService = staffCardService;
        this.staffProfileService = staffProfileService;
        this.batteryService = batteryService;
        this.jwtService = jwtService;
    }

    @GetMapping("/profile")
    public ApiResponse<Map<String, Object>> getProfile(
            @AuthenticationPrincipal StaffPrincipal principal
    ) {
        return ApiResponse.ok(staffProfileService.getProfile(principal.id()));
    }

    @PutMapping("/profile")
    public ApiResponse<Map<String, Object>> updateProfile(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) StaffProfileUpdateRequest request,
            HttpServletResponse response
    ) {
        StaffProfileService.UpdatedStaffProfile updated = staffProfileService.updateProfile(principal, request);
        if (updated.refreshedPrincipal() != null) {
            String token = jwtService.generateToken(updated.refreshedPrincipal(), updated.tokenVersion());
            ResponseCookie cookie = jwtService.buildCookie(JwtCookieFilter.COOKIE_NAME, token, JwtService.EXPIRATION);
            response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        }
        return ApiResponse.ok(updated.profile());
    }

    @PostMapping(value = "/profile/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> uploadProfileAvatar(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestParam("file") MultipartFile file
    ) {
        return ApiResponse.ok(staffProfileService.uploadAvatar(principal, file));
    }

    @GetMapping("/avatar/{staffId}")
    public ResponseEntity<byte[]> getStaffAvatar(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable Long staffId
    ) {
        // B1-15: chỉ chính chủ hoặc ADMIN (UI chỉ hiển thị ảnh của bản thân / danh sách nhân sự ở trang Admin)
        boolean allowed = principal != null
                && (principal.id().equals(staffId) || "ADMIN".equals(principal.role()));
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền xem ảnh đại diện của nhân sự khác.");
        }
        byte[] avatar = staffProfileService.getAvatarBytes(staffId);
        if (avatar == null || avatar.length == 0) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.noStore())
                .body(avatar);
    }

    @PostMapping("/profile/change-password")
    public ApiResponse<Boolean> changeProfilePassword(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) StaffChangePasswordRequest request,
            HttpServletResponse response
    ) {
        int newVersion = staffProfileService.changePassword(principal, request);
        // Các phiên cũ bị thu hồi; cấp lại cookie mới cho phiên hiện tại
        String token = jwtService.generateToken(principal, newVersion);
        ResponseCookie cookie = jwtService.buildCookie(JwtCookieFilter.COOKIE_NAME, token, JwtService.EXPIRATION);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        return ApiResponse.ok(Boolean.TRUE);
    }

    @GetMapping("/cards")
    public ApiResponse<Map<String, Object>> getCards(
            @AuthenticationPrincipal StaffPrincipal principal
    ) {
        return ApiResponse.ok(staffCardService.getStaffSnapshot(principal));
    }

    @GetMapping("/cards/{cardUid}/avatar")
    public ResponseEntity<byte[]> getCardAvatar(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String cardUid
    ) {
        byte[] avatar = staffCardService.getCardAvatar(principal, cardUid);
        if (avatar == null || avatar.length == 0) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.noStore())
                .body(avatar);
    }

    @PostMapping(value = "/cards/{cardUid}/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> uploadCardAvatar(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String cardUid,
            @RequestParam("file") MultipartFile file
    ) {
        return ApiResponse.ok(staffCardService.uploadCardAvatar(principal, cardUid, file));
    }

    @PostMapping("/issue")
    public ApiResponse<Map<String, Object>> issueCard(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) IssueCardRequest request
    ) {
        return ApiResponse.ok(staffCardService.issueCard(principal, request));
    }

    @PostMapping("/cards/overwrite")
    public ApiResponse<Map<String, Object>> overwriteCard(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) OverwriteCardRequest request
    ) {
        return ApiResponse.ok(staffCardService.overwriteCard(principal, request));
    }

    @PostMapping("/unblock")
    public ApiResponse<Map<String, Object>> unblockPin(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) UnblockRequest request
    ) {
        return ApiResponse.ok(staffCardService.unblockPin(principal, request));
    }

    @PostMapping("/cards/{cardUid}/reset-puk")
    public ApiResponse<Map<String, Object>> resetCardPuk(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String cardUid,
            @RequestBody(required = false) ResetPukRequest request
    ) {
        return ApiResponse.ok(staffCardService.resetCardPuk(principal, cardUid, request));
    }

    @PostMapping("/tier")
    public ApiResponse<Map<String, Object>> updateTier(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) UpdateTierRequest request
    ) {
        return ApiResponse.ok(staffCardService.updateTier(principal, request));
    }

    @PostMapping("/topup")
    public ApiResponse<Map<String, Object>> topUpWallet(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) TopUpRequest request
    ) {
        return ApiResponse.ok(staffCardService.topUpWallet(principal, request));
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

    @PostMapping("/cards/{cardUid}/restore-virtual")
    public ApiResponse<Map<String, Object>> restoreVirtualCard(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String cardUid,
            @RequestBody(required = false) RestoreVirtualCardRequest request
    ) {
        return ApiResponse.ok(staffCardService.restoreVirtualCard(principal, cardUid, request));
    }

    @PostMapping("/vehicles")
    public ApiResponse<Map<String, Object>> createVehicle(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) UpsertVehicleRequest request
    ) {
        return ApiResponse.ok(staffCardService.createStationVehicle(principal, request));
    }

    @PutMapping("/vehicles/{vehicleId}")
    public ApiResponse<Map<String, Object>> updateVehicle(
            @AuthenticationPrincipal StaffPrincipal principal,
            @PathVariable String vehicleId,
            @RequestBody(required = false) UpsertVehicleRequest request
    ) {
        return ApiResponse.ok(staffCardService.updateStationVehicle(principal, vehicleId, request));
    }

    @GetMapping("/batteries")
    public ApiResponse<java.util.List<Map<String, Object>>> listBatteries(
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
}
