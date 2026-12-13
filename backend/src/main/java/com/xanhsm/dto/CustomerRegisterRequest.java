package com.xanhsm.dto;

public record CustomerRegisterRequest(
        String fullName,
        String dob,
        String idNumber,
        String phone,
        String email,
        String password
) {
}
