package com.xanhsm.dto;

public record CustomerChangePasswordRequest(
        String oldPassword,
        String newPassword
) {
}
