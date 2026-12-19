package com.xanhsm.controller;

import com.xanhsm.common.ApiResponse;
import com.xanhsm.dto.CustomerChangePasswordRequest;
import com.xanhsm.dto.CustomerProfileUpdateRequest;
import com.xanhsm.security.CustomerPrincipal;
import com.xanhsm.service.CustomerAppService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/customer")
public class CustomerAppController {

    private final CustomerAppService customerAppService;

    public CustomerAppController(CustomerAppService customerAppService) {
        this.customerAppService = customerAppService;
    }

    @GetMapping("/me")
    public ApiResponse<Map<String, Object>> me(@AuthenticationPrincipal CustomerPrincipal principal) {
        return ApiResponse.ok(customerAppService.getCustomerOverview(principal.id()));
    }

    @GetMapping("/avatar")
    public ResponseEntity<byte[]> avatar(@AuthenticationPrincipal CustomerPrincipal principal) {
        byte[] bytes = customerAppService.getCustomerAvatar(principal.id());
        if (bytes == null || bytes.length == 0) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.noStore())
                .body(bytes);
    }

    @PostMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> uploadAvatar(
            @AuthenticationPrincipal CustomerPrincipal principal,
            @RequestParam("file") MultipartFile file
    ) {
        return ApiResponse.ok(customerAppService.uploadAvatar(principal.id(), file));
    }

    @PutMapping("/profile")
    public ApiResponse<Map<String, Object>> updateProfile(
            @AuthenticationPrincipal CustomerPrincipal principal,
            @RequestBody CustomerProfileUpdateRequest req
    ) {
        return ApiResponse.ok(customerAppService.updateProfile(principal.id(), req));
    }

    @PostMapping("/change-password")
    public ApiResponse<Boolean> changePassword(
            @AuthenticationPrincipal CustomerPrincipal principal,
            @RequestBody CustomerChangePasswordRequest req
    ) {
        customerAppService.changePassword(principal.id(), req);
        return ApiResponse.ok(Boolean.TRUE);
    }

    @GetMapping("/stations")
    public ApiResponse<List<Map<String, Object>>> stations(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng
    ) {
        return ApiResponse.ok(customerAppService.listStationsWithVehicles(lat, lng));
    }

    @GetMapping("/trips")
    public ApiResponse<List<Map<String, Object>>> trips(@AuthenticationPrincipal CustomerPrincipal principal) {
        return ApiResponse.ok(customerAppService.listCustomerTrips(principal.id()));
    }
}
