package com.xanhsm.dto;

public record CustomerProfileUpdateRequest(
        String fullName,
        String dob,
        String phone,
        String email
) {
}
