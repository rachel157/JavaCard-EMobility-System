package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import com.xanhsm.service.CardGatewayService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.smartcardio.CommandAPDU;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * B2: backend ↔ applet hardened protocol (domain-separated signatures, issuer-signed value ops with single-use
 * nonces, profile pushed from DB after PIN creation, PIN-gated wallet reads).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CardProtocolHardeningIntegrationTest {

    private static final String PIN = "246810";
    private static final String PUK = "12345678";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private CardGatewayService cardGatewayService;
    @Autowired private com.xanhsm.service.IssuerKeyService issuerKeyService;
    @Autowired private CardRepository cardRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private RentalSessionRepository rentalSessionRepository;
    @Autowired private CardAuditLogRepository cardAuditLogRepository;
    @Autowired private WalletTransactionRepository walletTransactionRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private StationRepository stationRepository;

    @BeforeEach
    void resetState() {
        cardGatewayService.resetAllForTests();
        for (Vehicle v : vehicleRepository.findAll()) {
            v.setStatus("AVAILABLE");
            v.setCurrentCardUid(null);
            v.setRentedAt(null);
            if ("EV-HN-001".equals(v.getVehicleId())) {
                v.setBatterySerial("BAT-2026-0001");
            }
            vehicleRepository.save(v);
        }
        walletTransactionRepository.deleteAll();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
    }

    // ------------------------------------------------------------------ receipts

    @Test
    void forgedOrTamperedReceiptsAreRejected() throws Exception {
        Cookie admin = login("admin", "Admin@123");
        String cardUid = issueViaStaff(admin, "Nguyễn Biên Lai", "001098700001");

        MvcResult topUp = topUp(admin, 30_000).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transaction.signatureVerified").value(true))
                .andReturn();
        JsonNode tx = objectMapper.readTree(topUp.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("transaction");
        long txCounter = tx.path("txCounter").asLong();
        long newBalance = tx.path("balanceAfter").asLong();
        long tsSec = Instant.parse(tx.path("txTimestamp").asText()).getEpochSecond();
        byte[] genuineSig = Base64.getDecoder().decode(tx.path("rsaSignature").asText());
        var row = walletTransactionRepository.findTop20ByCardUidOrderByCreatedAtDesc(cardUid).get(0);
        byte[] nonce = hex(row.getServerNonceHex());
        String pub = cardRepository.findByCardUid(cardUid).orElseThrow().getPublicKey();

        // Genuine receipt verifies over 0x54 ‖ 41-byte receipt
        assertThat(cardGatewayService.verifyTransactionSignature(pub, cardUid, (byte) 0x01, txCounter, 30_000,
                newBalance, tsSec, nonce, genuineSig)).isTrue();
        // Tampered fields (amount / balance / type / counter / nonce) are rejected
        assertThat(cardGatewayService.verifyTransactionSignature(pub, cardUid, (byte) 0x01, txCounter, 31_000,
                newBalance, tsSec, nonce, genuineSig)).isFalse();
        assertThat(cardGatewayService.verifyTransactionSignature(pub, cardUid, (byte) 0x01, txCounter, 30_000,
                newBalance + 1_000, tsSec, nonce, genuineSig)).isFalse();
        assertThat(cardGatewayService.verifyTransactionSignature(pub, cardUid, (byte) 0x03, txCounter, 30_000,
                newBalance, tsSec, nonce, genuineSig)).isFalse();
        assertThat(cardGatewayService.verifyTransactionSignature(pub, cardUid, (byte) 0x01, txCounter + 1, 30_000,
                newBalance, tsSec, nonce, genuineSig)).isFalse();
        byte[] otherNonce = nonce.clone();
        otherNonce[0] ^= 0x01;
        assertThat(cardGatewayService.verifyTransactionSignature(pub, cardUid, (byte) 0x01, txCounter, 30_000,
                newBalance, tsSec, otherNonce, genuineSig)).isFalse();
        byte[] flippedSig = genuineSig.clone();
        flippedSig[flippedSig.length - 1] ^= 0x01;
        assertThat(cardGatewayService.verifyTransactionSignature(pub, cardUid, (byte) 0x01, txCounter, 30_000,
                newBalance, tsSec, nonce, flippedSig)).isFalse();
        // Legacy (domain-less) receipt bytes no longer verify: the signature is bound to the 0x54 TX domain
        assertThat(rawVerify(pub, legacyReceipt(cardUid, (byte) 0x01, txCounter, 30_000, newBalance, tsSec, nonce),
                genuineSig)).isFalse();

        // A signature produced by SIGN_CHALLENGE (AUTH domain 0x41) over attacker-chosen bytes cannot pass as a receipt,
        // even when the challenge is exactly the tail of a receipt the attacker wants.
        byte[] receiptTail = Arrays.copyOfRange(
                legacyReceipt(cardUid, (byte) 0x01, txCounter + 1, 9_000_000, newBalance + 9_000_000, tsSec, nonce), 9, 41);
        byte[] authSig = cardGatewayService.signChallenge("admin", receiptTail);
        assertThat(CardGatewayService.verifyAuthSignature(pub, uid16(cardUid), receiptTail, authSig)).isTrue();
        assertThat(cardGatewayService.verifyTransactionSignature(pub, cardUid, (byte) 0x01, txCounter + 1, 9_000_000,
                newBalance + 9_000_000, tsSec, nonce, authSig)).isFalse();
        // ...and a TX receipt signature is not accepted as an AUTH response either
        assertThat(CardGatewayService.verifyAuthSignature(pub, uid16(cardUid), receiptTail, genuineSig)).isFalse();
    }

    // ------------------------------------------------------------------ foreign issuer key

    @Test
    void valueOperationsOnCardPersonalisedUnderForeignIssuerKeyAreRejected() throws Exception {
        Cookie admin = login("admin", "Admin@123");
        mockMvc.perform(post("/api/card/reset").cookie(admin).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());

        // Personalise the blank card with an attacker/foreign issuer key and issue it under that key (raw APDUs)
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(1024);
        KeyPair foreign = kpg.generateKeyPair();
        String foreignUid = "FOREIGN000000001";
        cardGatewayService.transmitRawChecked("admin", new CommandAPDU(0x80, 0x07, 0, 0, issuerKeyPayload(foreign)).getBytes());
        byte[] issueData = new byte[17];
        issueData[0] = 0;
        System.arraycopy(foreignUid.getBytes(StandardCharsets.US_ASCII), 0, issueData, 1, 16);
        foreignSigned("admin", foreign, new byte[16], 0x02, 0x01, issueData, true);
        Customer customer = new Customer();
        customer.setCustomerCode("KH-FOREIGN-1");
        customer.setFullName("Thẻ Khóa Lạ");
        customer.setDob("01/01/1995");
        customer.setIdNumber("001095007777");
        customer = customerRepository.save(customer);
        Card card = new Card();
        card.setCardUid(foreignUid);
        card.setCustomer(customer);
        card.setStation(stationRepository.findByCode("ST-HN-01").orElseThrow());
        card.setTier((short) 0);
        card.setPukCode("x");
        card.setStatus("ACTIVE");
        card.setPinTries((short) 3);
        card.setPublicKey(cardGatewayService.getCardPublicKeyBase64("admin"));
        cardRepository.save(card);

        // Staff top-up: chip rejects the (genuine-backend) issuer signature -> error, nothing recorded
        topUp(admin, 20_000).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("chữ ký Issuer")));
        assertThat(walletTransactionRepository.findTop20ByCardUidOrderByCreatedAtDesc(foreignUid)).isEmpty();
        // Tier change / overwrite (WIPE) are rejected the same way
        mockMvc.perform(post("/api/staff/tier").cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tier\":2}"))
                .andExpect(status().isBadRequest());
        assertThat(cardGatewayService.getCardStatus("admin").get("tier")).isEqualTo(0);

        // Customer side: give the card a balance with the foreign key so the chip reaches the signature check
        byte[] topData = new byte[16];
        putU32(topData, 0, 50_000);
        putU32(topData, 4, Instant.now().getEpochSecond());
        foreignSigned("admin", foreign, foreignUid.getBytes(StandardCharsets.US_ASCII), 0x41, 0, topData, true);
        // raw ISSUE does not label the virtual slot -> select it by slot id
        moveCard(admin, cardGatewayService.getActiveSlotId("admin"), "admin", "customer");
        cardGatewayService.createPin("customer", PIN);
        cardGatewayService.verifyPin("customer", PIN);

        mockMvc.perform(post("/api/rental/rent").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleId\":\"EV-HN-001\",\"batterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("chữ ký Issuer")));
        assertThat(cardGatewayService.getRentalState("customer").get("renting")).isEqualTo(false);
        assertThat(vehicleRepository.findById("EV-HN-001").orElseThrow().getStatus()).isEqualTo("AVAILABLE");
        assertThat(rentalSessionRepository.findAllByOrderByCheckoutAtDesc()).isEmpty();

        assertThat(cardGatewayService.getCardStatus("customer").get("walletBalance")).isEqualTo(50_000L);
    }

    // ------------------------------------------------------------------ profile push

    @Test
    void profileAndAvatarArePushedFromDbAfterPinCreationAndAgainAfterUnblock() throws Exception {
        Cookie admin = login("admin", "Admin@123");
        String cardUid = issueViaStaff(admin, "Trần Hồ Sơ", "001098700002");
        Customer customer = cardRepository.findByCardUid(cardUid).orElseThrow().getCustomer();
        byte[] avatar = new byte[192 * 3 + 77];
        new Random(7).nextBytes(avatar);
        customer = customerRepository.findById(customer.getId()).orElseThrow();
        customer.setAvatarBytes(avatar);
        customerRepository.save(customer);

        // ISSUE carries no profile
        Boolean hasInfoAfterIssue = (Boolean) cardGatewayService.getCardStatus("admin").get("hasInfo");
        assertThat(hasInfoAfterIssue).isFalse();
        assertThat(cardGatewayService.getCardStatus("admin")).doesNotContainKey("walletBalance");

        moveCard(admin, cardUid, "admin", "customer");
        mockMvc.perform(post("/api/pin/create").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"" + PIN + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.hasPin").value(true))
                .andExpect(jsonPath("$.data.card.hasInfo").value(true))
                .andExpect(jsonPath("$.data.card.authenticated").value(false))
                .andExpect(jsonPath("$.data.card.walletBalance").doesNotExist())
                .andExpect(jsonPath("$.data.info").isEmpty());
        mockMvc.perform(get("/api/avatar").header("X-Kiosk-Side", "customer")).andExpect(status().isNotFound());
        assertThat(cardRepository.findByCardUid(cardUid).orElseThrow().isHasAvatar()).isTrue();

        assertProfileReadableAfterVerify(avatar);

        // Unblock at the counter wipes MK/profile/avatar on the chip; the next CREATE_PIN restores them from DB
        moveCard(admin, cardUid, "customer", "admin");
        mockMvc.perform(post("/api/staff/unblock").cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"puk\":\"" + PUK + "\"}"))
                .andExpect(status().isOk());
        assertThat(cardGatewayService.getCardStatus("admin").get("hasInfo")).isEqualTo(false);
        assertThat(cardGatewayService.getCardStatus("admin").get("hasPin")).isEqualTo(false);
        moveCard(admin, cardUid, "admin", "customer");
        mockMvc.perform(post("/api/pin/create").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"135790\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.hasInfo").value(true));
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"135790\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.info.fullName").value("Trần Hồ Sơ"));
        MvcResult img = mockMvc.perform(get("/api/avatar").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk()).andReturn();
        assertThat(img.getResponse().getContentAsByteArray()).isEqualTo(avatar);
        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .extracting(com.xanhsm.entity.CardAuditLog::getAction).contains("PROFILE_PUSHED");
    }

    private void assertProfileReadableAfterVerify(byte[] avatar) throws Exception {
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"" + PIN + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.authenticated").value(true))
                .andExpect(jsonPath("$.data.card.hasAvatar").value(true))
                .andExpect(jsonPath("$.data.card.walletBalance").value(0))
                .andExpect(jsonPath("$.data.info.fullName").value("Trần Hồ Sơ"))
                .andExpect(jsonPath("$.data.info.dob").value("15/06/1998"))
                .andExpect(jsonPath("$.data.info.idNumber").value("001098700002"));
        MvcResult img = mockMvc.perform(get("/api/avatar").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andReturn();
        assertThat(img.getResponse().getContentAsByteArray()).isEqualTo(avatar);
        assertThat(cardGatewayService.getAvatarLength("customer")).isEqualTo(avatar.length);
    }

    // ------------------------------------------------------------------ replay

    @Test
    void replayedIssuerSignedApduIsRejectedByChip() throws Exception {
        Cookie admin = login("admin", "Admin@123");
        String cardUid = issueViaStaff(admin, "Lê Phát Lại", "001098700003");
        topUp(admin, 10_000).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transaction.txCounter").value(1));
        byte[] captured = cardGatewayService.lastIssuerSignedApdu("admin");
        assertThat(captured).isNotNull();
        assertThat(captured[1]).isEqualTo((byte) 0x41);

        // Replay without a nonce (consumed) and after requesting a fresh nonce: both 6982 -> surfaced as error
        assertThatThrownBy(() -> cardGatewayService.transmitRawChecked("admin", captured))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("chữ ký Issuer");
        cardGatewayService.transmitRawChecked("admin", new CommandAPDU(0x80, 0x06, 0, 0, 256).getBytes());
        assertThatThrownBy(() -> cardGatewayService.transmitRawChecked("admin", captured))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("chữ ký Issuer");

        // The replays had no effect: the next genuine top-up is TX #2 with balance 20,000
        topUp(admin, 10_000).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transaction.txCounter").value(2))
                .andExpect(jsonPath("$.data.transaction.balanceBefore").value(10_000))
                .andExpect(jsonPath("$.data.transaction.balanceAfter").value(20_000));
        assertThat(cardRepository.findByCardUid(cardUid).orElseThrow().getWalletBalance()).isEqualTo(20_000L);

        // Customer-side value op replay (RENT) is rejected too
        moveCard(admin, cardUid, "admin", "customer");
        mockMvc.perform(post("/api/pin/create").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"" + PIN + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"" + PIN + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.walletBalance").value(20_000));
        mockMvc.perform(post("/api/rental/rent").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleId\":\"EV-HN-001\",\"batterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isOk());
        byte[] rentApdu = cardGatewayService.lastIssuerSignedApdu("customer");
        assertThat(rentApdu[1]).isEqualTo((byte) 0x31);
        mockMvc.perform(post("/api/rental/return").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dockLocked\":true,\"dockBatterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.receipt.signatureVerified").value(true));
        cardGatewayService.transmitRawChecked("customer", new CommandAPDU(0x80, 0x06, 0, 0, 256).getBytes());
        assertThatThrownBy(() -> cardGatewayService.transmitRawChecked("customer", rentApdu))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("chữ ký Issuer");
        assertThat(cardGatewayService.getRentalState("customer").get("renting")).isEqualTo(false);
    }

    @Test
    void swapBatteryP1TamperingIsRejectedByChip() throws Exception {
        Cookie admin = login("admin", "Admin@123");
        String cardUid = issueViaStaff(admin, "Trần Chống Sửa Tham Số", "001098700004");
        topUp(admin, 50_000).andExpect(status().isOk());
        moveCard(admin, cardUid, "admin", "customer");
        mockMvc.perform(post("/api/pin/create").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"" + PIN + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"" + PIN + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/rental/rent").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleId\":\"EV-HN-001\",\"batterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isOk());

        // Ký SWAP với P1=1 (tắt thưởng Eco-Points) bằng IssuerKeyService thật, rồi đảo byte P1 -> 0 trước khi gửi thẻ
        byte[] nonce = cardGatewayService.transmitRawChecked("customer", new CommandAPDU(0x80, 0x06, 0, 0, 256).getBytes());
        byte[] oldB = "BAT-2026-0001".getBytes(StandardCharsets.UTF_8);
        byte[] newB = "BAT-CAB-0001".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream cmdData = new ByteArrayOutputStream();
        cmdData.write(oldB.length);
        cmdData.write(oldB, 0, oldB.length);
        cmdData.write(newB.length);
        cmdData.write(newB, 0, newB.length);
        cmdData.write(40);
        byte[] tsBytes = new byte[4];
        putU32(tsBytes, 0, Instant.now().getEpochSecond());
        cmdData.write(tsBytes, 0, 4);
        cmdData.write(CardGatewayService.generateNonce8(), 0, 8);
        byte[] data = cmdData.toByteArray();
        byte[] sigForP1Suppress = issuerKeyService.signAdminCommand(uid16(cardUid), (byte) 0x32, (byte) 0x01, data, nonce);
        byte[] payload = new byte[data.length + sigForP1Suppress.length];
        System.arraycopy(data, 0, payload, 0, data.length);
        System.arraycopy(sigForP1Suppress, 0, payload, data.length, sigForP1Suppress.length);

        byte[] tamperedApdu = new CommandAPDU(0x80, 0x32, 0x00, 0x00, payload, 256).getBytes();
        assertThatThrownBy(() -> cardGatewayService.transmitRawChecked("customer", tamperedApdu))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("chữ ký Issuer");
        assertThat(cardGatewayService.getCardStatus("customer").get("ecoPoints")).isEqualTo(0L);
        assertThat(cardGatewayService.getRentalState("customer").get("batterySerial")).isEqualTo("BAT-2026-0001");

        // Gửi hợp lệ qua CardGatewayService với allowReward=false (P1=1): đổi pin thành công, 0 Eco-Points
        var swapRes = cardGatewayService.swapBattery(
                "customer", "BAT-2026-0001", "BAT-CAB-0001", 40,
                Instant.now().getEpochSecond(), CardGatewayService.generateNonce8(), false);
        assertThat(swapRes.get("earnedPoints")).isEqualTo(0L);
        assertThat(swapRes.get("ecoPoints")).isEqualTo(0L);
        assertThat(cardGatewayService.lastIssuerSignedApdu("customer")[2]).isEqualTo((byte) 0x01);
    }

    // ------------------------------------------------------------------ helpers

    private String issueViaStaff(Cookie admin, String fullName, String idNumber) throws Exception {
        mockMvc.perform(post("/api/card/reset").cookie(admin).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        MvcResult res = mockMvc.perform(post("/api/staff/issue").cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"" + fullName + "\",\"dob\":\"15/06/1998\",\"idNumber\":\"" + idNumber
                                + "\",\"tier\":0,\"puk\":\"" + PUK + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();
    }

    private org.springframework.test.web.servlet.ResultActions topUp(Cookie staff, long amount) throws Exception {
        return mockMvc.perform(post("/api/staff/topup").cookie(staff)
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":" + amount + "}"));
    }

    private void moveCard(Cookie admin, String cardUidOrSlot, String from, String to) throws Exception {
        mockMvc.perform(post("/api/card/disconnect").cookie(admin).header("X-Kiosk-Side", from))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim").cookie(admin).header("X-Kiosk-Side", to)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cardUid\":\"" + cardUidOrSlot + "\"}"))
                .andExpect(status().isOk());
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return result.getResponse().getCookie("xanhsm_token");
    }

    /** 0x06 → command signed with a foreign issuer key over uid ‖ INS ‖ P1 ‖ data ‖ nonce. */
    private void foreignSigned(String side, KeyPair kp, byte[] uid16, int ins, int p1, byte[] data, boolean le)
            throws Exception {
        byte[] nonce = cardGatewayService.transmitRawChecked(side, new CommandAPDU(0x80, 0x06, 0, 0, 256).getBytes());
        Signature s = Signature.getInstance("SHA1withRSA");
        s.initSign(kp.getPrivate());
        s.update(uid16);
        s.update((byte) ins);
        s.update((byte) p1);
        s.update(data);
        s.update(nonce);
        byte[] sig = s.sign();
        byte[] payload = new byte[data.length + sig.length];
        System.arraycopy(data, 0, payload, 0, data.length);
        System.arraycopy(sig, 0, payload, data.length, sig.length);
        CommandAPDU cmd = le ? new CommandAPDU(0x80, ins, p1, 0, payload, 256) : new CommandAPDU(0x80, ins, p1, 0, payload);
        cardGatewayService.transmitRawChecked(side, cmd.getBytes());
    }

    private static byte[] issuerKeyPayload(KeyPair kp) {
        RSAPublicKey pub = (RSAPublicKey) kp.getPublic();
        byte[] mod = unsigned(pub.getModulus());
        byte[] exp = unsigned(pub.getPublicExponent());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(mod.length >> 8);
        out.write(mod.length & 0xFF);
        out.write(mod, 0, mod.length);
        out.write(exp.length >> 8);
        out.write(exp.length & 0xFF);
        out.write(exp, 0, exp.length);
        return out.toByteArray();
    }

    private static byte[] unsigned(BigInteger v) {
        byte[] b = v.toByteArray();
        return (b.length > 1 && b[0] == 0) ? Arrays.copyOfRange(b, 1, b.length) : b;
    }

    private static byte[] legacyReceipt(String uid, byte type, long ctr, long amount, long bal, long ts, byte[] nonce) {
        byte[] r = new byte[41];
        System.arraycopy(uid16(uid), 0, r, 0, 16);
        r[16] = type;
        putU32(r, 17, ctr);
        putU32(r, 21, amount);
        putU32(r, 25, bal);
        putU32(r, 29, ts);
        System.arraycopy(nonce, 0, r, 33, 8);
        return r;
    }

    private static boolean rawVerify(String pubB64, byte[] msg, byte[] sig) throws Exception {
        PublicKey pub = KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pubB64)));
        Signature v = Signature.getInstance("SHA1withRSA");
        v.initVerify(pub);
        v.update(msg);
        return v.verify(sig);
    }

    private static byte[] uid16(String uid) {
        return uid.getBytes(StandardCharsets.US_ASCII);
    }

    private static void putU32(byte[] b, int off, long v) {
        b[off] = (byte) (v >>> 24);
        b[off + 1] = (byte) (v >>> 16);
        b[off + 2] = (byte) (v >>> 8);
        b[off + 3] = (byte) v;
    }

    private static byte[] hex(String h) {
        byte[] out = new byte[h.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }
}
