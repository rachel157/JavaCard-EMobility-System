package com.emobility.kiosk.transport;

import com.emobility.applet.EMobilityApplet;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import java.util.Collections;
import java.util.List;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

/**
 * In-process jCardSim 3.0.4 smart card transport with realistic unplug/replug (CLEAR_ON_RESET/DESELECT)
 * and fresh blank-card insertion (resetCard).
 */
public class JCardSimTransport implements CardTransport {
    private static final String VIRTUAL_READER = "jCardSim 3.0.4 Virtual Smart Card";

    private CardSimulator simulator;
    private final AID appletAid;
    private boolean connected;

    public JCardSimTransport() {
        this.appletAid = AIDUtil.create(APPLET_AID_HEX);
        initBlankSimulator();
    }

    private void initBlankSimulator() {
        this.simulator = new CardSimulator();
        this.simulator.installApplet(appletAid, EMobilityApplet.class);
        this.connected = false;
    }

    @Override
    public String getMode() {
        return "sim";
    }

    @Override
    public boolean isConnected() {
        return connected;
    }

    @Override
    public String getActiveReader() {
        return connected ? VIRTUAL_READER : null;
    }

    @Override
    public List<String> listReaders() {
        return Collections.singletonList(VIRTUAL_READER);
    }

    @Override
    public void connect(String readerName) {
        if (!simulator.selectApplet(appletAid)) {
            throw new IllegalStateException("Failed to select EMobilityApplet on jCardSim");
        }
        connected = true;
    }

    @Override
    public void disconnect() {
        if (connected) {
            try {
                simulator.transmitCommand(new CommandAPDU(0x80, 0x03, 0x00, 0x00));
            } catch (Exception ignored) {
            }
            // Warm reset wipes transient RAM while keeping EEPROM data intact
            simulator.reset();
            connected = false;
        }
    }

    @Override
    public void resetCard() {
        initBlankSimulator();
        connect(null);
    }

    @Override
    public ResponseAPDU transmit(CommandAPDU command) {
        if (!connected) {
            throw new IllegalStateException("Chưa cắm thẻ vào khe đọc");
        }
        return simulator.transmitCommand(command);
    }
}
