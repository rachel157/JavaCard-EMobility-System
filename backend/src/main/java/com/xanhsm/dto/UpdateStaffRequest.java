package com.xanhsm.dto;

public record UpdateStaffRequest(
        String fullName,
        String role,
        Long stationId
) {
}
