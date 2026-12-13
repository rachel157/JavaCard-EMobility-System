package com.xanhsm.dto;

public record CreateStaffRequest(
        String username,
        String password,
        String fullName,
        String role,
        Long stationId
) {
}
