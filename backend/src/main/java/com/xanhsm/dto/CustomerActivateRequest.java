package com.xanhsm.dto;

public record CustomerActivateRequest(
        String customerCode,
        String idNumber,
        String activationCode,
        String phone,
        String email,
        String password
) {
}
