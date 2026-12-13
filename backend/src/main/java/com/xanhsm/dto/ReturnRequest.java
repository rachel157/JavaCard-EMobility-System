package com.xanhsm.dto;

public record ReturnRequest(
        Boolean dockLocked,
        String dockBatterySerial
) {
}
