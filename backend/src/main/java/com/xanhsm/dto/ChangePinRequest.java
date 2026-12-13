package com.xanhsm.dto;

public record ChangePinRequest(
        String oldPin,
        String newPin
) {
}
