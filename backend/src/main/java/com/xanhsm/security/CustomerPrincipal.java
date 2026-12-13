package com.xanhsm.security;

public record CustomerPrincipal(
        Long id,
        String customerCode,
        String fullName,
        String phone
) {
}
