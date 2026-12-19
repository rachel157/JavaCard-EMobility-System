package com.xanhsm.dto;

public record StaffChangePasswordRequest(
        String oldPassword,
        String newPassword
) {
}
