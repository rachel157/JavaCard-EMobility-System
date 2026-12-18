package com.xanhsm.dto;

public record OverwriteCardRequest(
        String oldPuk,
        String customerId,
        String fullName,
        String dob,
        String idNumber,
        Integer tier,
        String puk
) {}
