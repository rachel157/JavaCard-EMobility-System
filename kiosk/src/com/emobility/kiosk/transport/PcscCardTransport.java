package com.emobility.kiosk.transport;

import java.util.ArrayList;
import java.util.List;
import javax.smartcardio.Card;
import javax.smartcardio.CardChannel;
import javax.smartcardio.CardTerminal;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import javax.smartcardio.TerminalFactory;

/**
 * Physical PC/SC smart card transport using JDK 8 built-in javax.smartcardio.
 */
public class PcscCardTransport implements CardTransport {
    private static final byte[] APPLET_AID_BYTES = {
        0x45, 0x4D, 0x4F, 0x42, 0x00, 0x01, 0x01
    };

    private Card card;
    private CardChannel channel;
    private String activeReader;

    @Override
    public String getMode() {
        return "pcsc";
    }

    @Override
    public boolean isConnected() {
        return card != null && channel != null;
    }

    @Override
    public String getActiveReader() {
        return activeReader;
    }

    @Override
    public List<String> listReaders() {
        List<String> names = new ArrayList<String>();
        try {
            TerminalFactory factory = TerminalFactory.getDefault();
            for (CardTerminal t : factory.terminals().list()) {
                names.add(t.getName());
            }
        } catch (Exception ignored) {
            // No PC/SC readers available on this host
        }
        return names;
    }

    @Override
    public void connect(String readerName) throws Exception {
        disconnect();
        TerminalFactory factory = TerminalFactory.getDefault();
        List<CardTerminal> terminals = factory.terminals().list();
        if (terminals.isEmpty()) {
            throw new IllegalStateException("Không tìm thấy đầu đọc thẻ PC/SC nào trên máy");
        }
        CardTerminal target = terminals.get(0);
        if (readerName != null && !readerName.trim().isEmpty()) {
            for (CardTerminal t : terminals) {
                if (t.getName().equals(readerName)) {
                    target = t;
                    break;
                }
            }
        }
        if (!target.isCardPresent()) {
            throw new IllegalStateException("Chưa có thẻ vật lý đặt trên đầu đọc: " + target.getName());
        }
        card = target.connect("*");
        channel = card.getBasicChannel();
        activeReader = target.getName();

        ResponseAPDU selectResp = channel.transmit(new CommandAPDU(0x00, 0xA4, 0x04, 0x00, APPLET_AID_BYTES));
        if (selectResp.getSW() != 0x9000) {
            disconnect();
            throw new IllegalStateException(
                    "Không tìm thấy EMobilityApplet (AID " + APPLET_AID_HEX + ") trên thẻ. SW="
                    + String.format("%04X", selectResp.getSW()));
        }
    }

    @Override
    public void disconnect() {
        if (card != null) {
            try {
                card.disconnect(true);
            } catch (Exception ignored) {
            }
        }
        card = null;
        channel = null;
        activeReader = null;
    }

    @Override
    public void resetCard() throws Exception {
        String prev = activeReader;
        disconnect();
        connect(prev);
    }

    @Override
    public ResponseAPDU transmit(CommandAPDU command) throws Exception {
        if (!isConnected()) {
            throw new IllegalStateException("Chưa kết nối thẻ vật lý PC/SC");
        }
        return channel.transmit(command);
    }
}
