package com.emobility.kiosk.client;

import java.util.LinkedHashMap;
import java.util.Map;

public class ApduTrace {
    public final long timestampMs;
    public final String name;
    public final String commandHex;
    public final String responseHex;
    public final String swHex;
    public final long durationMs;
    public final String rsaStatus;

    public ApduTrace(long timestampMs, String name, String commandHex, String responseHex,
                     String swHex, long durationMs, String rsaStatus) {
        this.timestampMs = timestampMs;
        this.name = name;
        this.commandHex = commandHex;
        this.responseHex = responseHex;
        this.swHex = swHex;
        this.durationMs = durationMs;
        this.rsaStatus = rsaStatus;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("timestampMs", Long.valueOf(timestampMs));
        m.put("name", name);
        m.put("commandHex", commandHex);
        m.put("responseHex", responseHex);
        m.put("swHex", swHex);
        m.put("durationMs", Long.valueOf(durationMs));
        m.put("rsaStatus", rsaStatus);
        return m;
    }
}
