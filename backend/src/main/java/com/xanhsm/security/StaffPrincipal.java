package com.xanhsm.security;

public record StaffPrincipal(
        Long id,
        String username,
        String fullName,
        String role,
        Long stationId
) {
}
