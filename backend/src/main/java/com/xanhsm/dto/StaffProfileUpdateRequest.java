package com.xanhsm.dto;

public record StaffProfileUpdateRequest(
        String fullName,
        String dob,
        String phone,
        String email
) {
}
