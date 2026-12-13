package com.xanhsm.dto;

public record UpdateInfoRequest(
        String customerId,
        String fullName,
        String dob,
        String idNumber
) {
}
