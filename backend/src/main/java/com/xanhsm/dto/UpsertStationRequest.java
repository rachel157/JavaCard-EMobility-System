package com.xanhsm.dto;

public record UpsertStationRequest(
        String code,
        String name,
        String address,
        Double latitude,
        Double longitude,
        String status
) {
}
