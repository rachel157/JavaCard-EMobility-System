package com.emobility.kiosk.transport;

import java.util.List;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;

public interface CardTransport {
    String APPLET_AID_HEX = "454D4F42000101";

    String getMode();
    boolean isConnected();
    String getActiveReader();
    List<String> listReaders();
    void connect(String readerName) throws Exception;
    void disconnect();
    void resetCard() throws Exception;
    ResponseAPDU transmit(CommandAPDU command) throws Exception;
}
