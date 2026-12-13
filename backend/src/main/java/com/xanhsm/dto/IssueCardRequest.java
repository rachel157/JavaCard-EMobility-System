package com.xanhsm.dto;

public record IssueCardRequest(
        String customerId,
        String fullName,
        String dob,
        String idNumber,
        Integer tier,
        String puk
) {
}
