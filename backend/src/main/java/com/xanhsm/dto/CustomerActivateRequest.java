package com.xanhsm.dto;

public record CustomerActivateRequest(
        String customerCode,
        String idNumber,
        String phone,
        String email,
        String password
) {
}
