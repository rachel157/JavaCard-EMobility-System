package com.xanhsm.controller;

import com.xanhsm.common.ApiResponse;
import com.xanhsm.dto.IssueCardRequest;
import com.xanhsm.dto.OverwriteCardRequest;
import com.xanhsm.dto.UnblockRequest;
import com.xanhsm.dto.UpdateTierRequest;
import com.xanhsm.dto.UpsertVehicleRequest;
import com.xanhsm.security.StaffPrincipal;
import com.xanhsm.service.StaffCardService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/staff")
public class StaffController {

    private final StaffCardService staffCardService;

    public StaffController(StaffCardService staffCardService) {
        this.staffCardService = staffCardService;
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

    @PostMapping("/tier")
    public ApiResponse<Map<String, Object>> updateTier(
            @AuthenticationPrincipal StaffPrincipal principal,
            @RequestBody(required = false) UpdateTierRequest request
    ) {
        return ApiResponse.ok(staffCardService.updateTier(principal, request));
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
}
