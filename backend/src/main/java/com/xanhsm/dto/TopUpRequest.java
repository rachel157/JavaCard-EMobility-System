package com.xanhsm.dto;

public record TopUpRequest(
        Long amount,
        String puk
) {
}
