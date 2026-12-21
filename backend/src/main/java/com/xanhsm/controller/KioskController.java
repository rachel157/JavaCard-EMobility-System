package com.xanhsm.controller;

import com.xanhsm.common.ApiResponse;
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
import com.xanhsm.service.CardGatewayService;
import com.xanhsm.service.KioskService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class KioskController {

    private static final String HEADER_SIDE = "X-Kiosk-Side";

    private final KioskService kioskService;

    public KioskController(KioskService kioskService) {
        this.kioskService = kioskService;
    }

    private void assertSideAuthorized(String side, Authentication authentication) {
        if (!"admin".equals(CardGatewayService.resolveSide(side))) {
            return;
        }
        boolean allowed = authentication != null
                && authentication.isAuthenticated()
                && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(a -> "ROLE_STAFF".equals(a) || "ROLE_ADMIN".equals(a));
        if (!allowed) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Bạn không có quyền thao tác với đầu đọc Quầy Nhân viên."
            );
        }
    }

    @GetMapping("/state")
    public ApiResponse<Map<String, Object>> getState(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.buildState(side));
    }

    @PostMapping("/card/mode")
    public ApiResponse<Map<String, Object>> setMode(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) CardModeRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.setMode(side, request));
    }

    @PostMapping("/card/connect")
    public ApiResponse<Map<String, Object>> connect(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) CardConnectRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.connect(side, request));
    }

    @PostMapping("/card/disconnect")
    public ApiResponse<Map<String, Object>> disconnect(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.disconnect(side));
    }

    @PostMapping("/card/select-sim")
    public ApiResponse<Map<String, Object>> selectSim(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) SelectSimRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.selectSim(side, request));
    }

    @PostMapping("/card/reset")
    public ApiResponse<Map<String, Object>> resetBlankCard(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.resetBlankCard(side));
    }

    @PostMapping("/pin/create")
    public ApiResponse<Map<String, Object>> createPin(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) PinRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.createPin(side, request));
    }

    @PostMapping("/pin/verify")
    public ApiResponse<Map<String, Object>> verifyPin(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) PinRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.verifyPin(side, request));
    }

    @PostMapping("/pin/change")
    public ApiResponse<Map<String, Object>> changePin(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) ChangePinRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.changePin(side, request));
    }

    @PostMapping("/pin/logout")
    public ApiResponse<Map<String, Object>> logout(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.logout(side));
    }

    @GetMapping("/info")
    public ApiResponse<Map<String, Object>> getInfo(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.getInfo(side));
    }

    @PostMapping("/info")
    public ApiResponse<Map<String, Object>> saveInfo(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) UpdateInfoRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.saveInfo(side, request));
    }

    @GetMapping("/avatar")
    public ResponseEntity<byte[]> getAvatar(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        byte[] avatar = kioskService.getChipAvatar(side);
        if (avatar == null || avatar.length == 0) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.noStore())
                .body(avatar);
    }

    @PostMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> uploadAvatar(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestParam("file") MultipartFile file,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.uploadAvatar(side, file));
    }

    @GetMapping("/rental")
    public ApiResponse<Map<String, Object>> getRental(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.getRental(side));
    }

    @PostMapping("/rental/rent")
    public ApiResponse<Map<String, Object>> rentVehicle(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) RentRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.rentVehicle(side, request));
    }

    @PostMapping("/rental/return")
    public ApiResponse<Map<String, Object>> returnVehicle(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) ReturnRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.returnVehicle(side, request));
    }

    @PostMapping("/rental/swap-battery")
    public ApiResponse<Map<String, Object>> swapBattery(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) SwapBatteryRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.swapBattery(side, request));
    }

    @PostMapping("/rental/redeem-points")
    public ApiResponse<Map<String, Object>> redeemEcoPoints(
            @RequestHeader(value = HEADER_SIDE, defaultValue = "customer") String side,
            @RequestBody(required = false) RedeemPointsRequest request,
            Authentication authentication
    ) {
        assertSideAuthorized(side, authentication);
        return ApiResponse.ok(kioskService.redeemEcoPoints(side, request));
    }
}
