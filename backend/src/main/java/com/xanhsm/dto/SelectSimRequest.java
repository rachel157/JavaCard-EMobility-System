package com.xanhsm.dto;

public record SelectSimRequest(
        String slotId,
        String cardUid
) {
    public String resolvedTarget() {
        if (slotId != null && !slotId.isBlank()) {
            return slotId.trim();
        }
        return cardUid != null ? cardUid.trim() : "";
    }
}
