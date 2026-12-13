package com.xanhsm.controller;

import com.xanhsm.common.ApiResponse;
import com.xanhsm.dto.IssueCardRequest;
import com.xanhsm.dto.UnblockRequest;
import com.xanhsm.dto.UpdateTierRequest;
import com.xanhsm.security.StaffPrincipal;
import com.xanhsm.service.StaffCardService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
    public ResponseEntity<byte[]> getCardAvatar(@PathVariable String cardUid) {
        byte[] avatar = staffCardService.getCardAvatar(cardUid);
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
}
