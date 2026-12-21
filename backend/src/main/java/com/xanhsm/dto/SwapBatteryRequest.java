package com.xanhsm.dto;

public record SwapBatteryRequest(
        String oldBatterySerial,
        String newBatterySerial,
        Integer returnedSoc
) {
}
