package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.Battery;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.entity.WalletTransaction;
import com.xanhsm.repository.BatteryRepository;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import com.xanhsm.service.CardGatewayService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class WalletRsaIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CardGatewayService cardGatewayService;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private RentalSessionRepository rentalSessionRepository;

    @Autowired
    private CardAuditLogRepository cardAuditLogRepository;

    @Autowired
    private WalletTransactionRepository walletTransactionRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private BatteryRepository batteryRepository;

    @Autowired
    private StationRepository stationRepository;

    // B1-10: pin mới phải có sẵn trong tủ sạc của trạm (không còn chấp nhận mã pin nhập tay chưa đăng ký)
    private static final List<String> TEST_CABINET_BATTERIES = List.of("BAT-2026-9001", "BAT-2026-9002");

    @AfterEach
    void removeTestBatteries() {
        vehicleRepository.findById("EV-HN-001").ifPresent(v -> {
            v.setBatterySerial("BAT-2026-0001");
            vehicleRepository.save(v);
        });
        TEST_CABINET_BATTERIES.forEach(serial -> batteryRepository.findById(serial).ifPresent(batteryRepository::delete));
    }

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

        batteryRepository.findById("BAT-2026-0001").ifPresent(b -> {
            b.setStatus("IN_USE");
            b.setVehicleId("EV-HN-001");
            b.setSoc((short) 96);
            batteryRepository.save(b);
        });
        var station = stationRepository.findByCode("ST-HN-01").orElseThrow();
        for (String serial : TEST_CABINET_BATTERIES) {
            Battery b = batteryRepository.findById(serial).orElseGet(Battery::new);
            b.setBatterySerial(serial);
            b.setStation(station);
            b.setSoc((short) 100);
            b.setCycleCount(0);
            b.setVehicleId(null);
            b.setStatus("AVAILABLE");
            batteryRepository.save(b);
        }
    }

    @Test
    void fullPrepaidWalletLifecycleWithStaffTopUpRentGuardAndRsaSignedReturn() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");

        // 1. Issue blank card at staff counter (balance starts at 0)
        mockMvc.perform(post("/api/card/reset").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());

        MvcResult issueRes = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Nguyễn Ví Điện Tử",
                                  "dob": "15/06/1998",
                                  "idNumber": "001098555666",
                                  "tier": 0,
                                  "puk": "12345678"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.issued.walletBalance").value(0))
                .andReturn();

        JsonNode issuedNode = objectMapper.readTree(issueRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued");
        String cardUid = issuedNode.path("cardUid").asText();

        // 2. Move card to Kiosk, create & verify PIN, try renting with 0 balance -> rejected
        mockMvc.perform(post("/api/card/disconnect").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + cardUid + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/create")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/rental/rent")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleId\":\"EV-HN-001\",\"batterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));

        // 3. Move card back to Staff counter, top up 50,000 VND (verifies RSA signature)
        mockMvc.perform(post("/api/card/disconnect").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim")
                        .cookie(staffCookie)
                        .header("X-Kiosk-Side", "admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + cardUid + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());

        // Validation: non-multiple of 1,000 rejected
        mockMvc.perform(post("/api/staff/topup")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1500}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.amount").isNotEmpty());

        mockMvc.perform(post("/api/staff/topup")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":50000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.transaction.txType").value("TOPUP"))
                .andExpect(jsonPath("$.data.transaction.txCounter").value(1))
                .andExpect(jsonPath("$.data.transaction.balanceAfter").value(50000))
                .andExpect(jsonPath("$.data.transaction.signatureVerified").value(true))
                .andExpect(jsonPath("$.data.transaction.rsaSignature").isNotEmpty());

        // 4. Move card back to Kiosk -> rent EV-HN-001 -> return EV-HN-001 (RSA signed, 400 VND deducted -> 49,600)
        mockMvc.perform(post("/api/card/disconnect").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + cardUid + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/rental/rent")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleId\":\"EV-HN-001\",\"batterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rental.renting").value(true));

        mockMvc.perform(post("/api/rental/return")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dockLocked\":true,\"dockBatterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.receipt.finalFee").value(400))
                .andExpect(jsonPath("$.data.receipt.newBalance").value(49600))
                .andExpect(jsonPath("$.data.receipt.txCounter").value(2))
                .andExpect(jsonPath("$.data.receipt.signatureVerified").value(true))
                .andExpect(jsonPath("$.data.receipt.rsaSignature").isNotEmpty());

        Card reloaded = cardRepository.findByCardUid(cardUid).orElseThrow();
        assertThat(reloaded.getWalletBalance()).isEqualTo(49600L);
        assertThat(reloaded.getTxCounter()).isEqualTo(2L);

        List<WalletTransaction> txs = walletTransactionRepository.findTop20ByCardUidOrderByCreatedAtDesc(cardUid);
        assertThat(txs).hasSize(2);
        assertThat(txs).allMatch(WalletTransaction::isSignatureVerified);
    }

    @Test
    void batterySwapVerifiesSerialAwardsEcoPointsAndRedeemsToWalletWithRsaSignature() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");

        mockMvc.perform(post("/api/card/reset").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());

        MvcResult issueRes = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Trần Đổi Pin",
                                  "dob": "20/08/1999",
                                  "idNumber": "001099777888",
                                  "tier": 0,
                                  "puk": "12345678"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();

        String cardUid = objectMapper.readTree(issueRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();

        // Top up 20,000 VND so card can rent
        mockMvc.perform(post("/api/staff/topup")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":20000}"))
                .andExpect(status().isOk());

        // Move card to Kiosk, create PIN, verify PIN, rent EV-HN-001
        mockMvc.perform(post("/api/card/disconnect").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + cardUid + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/create")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/rental/rent")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleId\":\"EV-HN-001\",\"batterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isOk());

        // 1. Wrong old battery serial -> 400 field error
        mockMvc.perform(post("/api/rental/swap-battery")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-WRONG\",\"newBatterySerial\":\"BAT-2026-9001\",\"returnedSoc\":25}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.oldBatterySerial").isNotEmpty());

        // 1b. Duplicate new battery serial already assigned to EV-HN-002 -> 400 BEFORE mutating chip
        mockMvc.perform(post("/api/rental/swap-battery")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-2026-0001\",\"newBatterySerial\":\"BAT-2026-0002\",\"returnedSoc\":25}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.newBatterySerial").isNotEmpty());

        // 2. SoC 14% (<15%) -> swap succeeds, 0 Eco-Points
        mockMvc.perform(post("/api/rental/swap-battery")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-2026-0001\",\"newBatterySerial\":\"BAT-2026-9001\",\"returnedSoc\":14}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.earnedPoints").value(0))
                .andExpect(jsonPath("$.data.ecoPoints").value(0))
                .andExpect(jsonPath("$.data.txCounter").value(2))
                .andExpect(jsonPath("$.data.signatureVerified").value(true))
                .andExpect(jsonPath("$.data.state.rental.batterySerial").value("BAT-2026-9001"));

        // 3. SoC 20% (15%-50%) after 5-min cooldown -> swap succeeds, +10 Eco-Points
        cardAuditLogRepository.findAll().forEach(log -> {
            if ("SWAP_BATTERY".equals(log.getAction())) {
                log.setCreatedAt(java.time.Instant.now().minusSeconds(600));
                cardAuditLogRepository.save(log);
            }
        });
        mockMvc.perform(post("/api/rental/swap-battery")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-2026-9001\",\"newBatterySerial\":\"BAT-2026-9002\",\"returnedSoc\":20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.earnedPoints").value(10))
                .andExpect(jsonPath("$.data.ecoPoints").value(10))
                .andExpect(jsonPath("$.data.txCounter").value(3))
                .andExpect(jsonPath("$.data.signatureVerified").value(true))
                .andExpect(jsonPath("$.data.state.card.ecoPoints").value(10))
                .andExpect(jsonPath("$.data.state.rental.batterySerial").value("BAT-2026-9002"));

        // 4. Redeem 10 Eco-Points -> +5,000 VND (20,000 -> 25,000), RSA verified
        mockMvc.perform(post("/api/rental/redeem-points")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"points\":10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transaction.txType").value("REDEEM_ECO"))
                .andExpect(jsonPath("$.data.transaction.creditedVnd").value(5000))
                .andExpect(jsonPath("$.data.transaction.newBalance").value(25000))
                .andExpect(jsonPath("$.data.transaction.remainingPoints").value(0))
                .andExpect(jsonPath("$.data.transaction.txCounter").value(4))
                .andExpect(jsonPath("$.data.transaction.signatureVerified").value(true))
                .andExpect(jsonPath("$.data.state.card.walletBalance").value(25000))
                .andExpect(jsonPath("$.data.state.card.ecoPoints").value(0));

        // 5. Return vehicle with the NEW battery serial BAT-2026-9002 -> succeeds (25,000 - 400 = 24,600)
        // Also verify on-card EEPROM circular tx logs (newest first: PAY_RENTAL #5, REDEEM_ECO #4, ECO_REWARD #3, ECO_REWARD #2, TOPUP #1)
        mockMvc.perform(post("/api/rental/return")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dockLocked\":true,\"dockBatterySerial\":\"BAT-2026-9002\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.receipt.newBalance").value(24600))
                .andExpect(jsonPath("$.data.receipt.txCounter").value(5))
                .andExpect(jsonPath("$.data.state.chipTxLogs.length()").value(5))
                .andExpect(jsonPath("$.data.state.chipTxLogs[0].txType").value("PAY_RENTAL"))
                .andExpect(jsonPath("$.data.state.chipTxLogs[0].txCounter").value(5))
                .andExpect(jsonPath("$.data.state.chipTxLogs[0].balanceAfter").value(24600))
                .andExpect(jsonPath("$.data.state.chipTxLogs[1].txType").value("REDEEM_ECO"))
                .andExpect(jsonPath("$.data.state.chipTxLogs[1].txCounter").value(4))
                .andExpect(jsonPath("$.data.state.chipTxLogs[2].txType").value("ECO_REWARD"))
                .andExpect(jsonPath("$.data.state.chipTxLogs[2].txCounter").value(3))
                .andExpect(jsonPath("$.data.state.chipTxLogs[2].amount").value(10))
                .andExpect(jsonPath("$.data.state.chipTxLogs[3].txType").value("ECO_REWARD"))
                .andExpect(jsonPath("$.data.state.chipTxLogs[3].amount").value(0))
                .andExpect(jsonPath("$.data.state.chipTxLogs[4].txType").value("TOPUP"))
                .andExpect(jsonPath("$.data.state.chipTxLogs[4].txCounter").value(1));

        // R2-2: each swap stored as a card-signed ECO_REWARD wallet transaction (amount/balance in Eco-Points)
        var ecoRows = walletTransactionRepository.findByCardUidOrderByIdAsc(cardUid).stream()
                .filter(t -> "ECO_REWARD".equals(t.getTxType())).toList();
        assertThat(ecoRows).hasSize(2);
        assertThat(ecoRows).allMatch(t -> t.isSignatureVerified() && "COMPLETED".equals(t.getStatus())
                && !t.getRsaSignatureBase64().isBlank() && t.getServerNonceHex().length() == 16);
        assertThat(ecoRows.get(1).getAmount()).isEqualTo(10);
        assertThat(ecoRows.get(1).getBalanceAfter()).isEqualTo(10L);
        assertThat(ecoRows.get(1).getTxCounter()).isEqualTo(3L);

        Card reloaded = cardRepository.findByCardUid(cardUid).orElseThrow();
        assertThat(reloaded.getWalletBalance()).isEqualTo(24600L);
        assertThat(reloaded.getEcoPoints()).isEqualTo(0L);
        assertThat(reloaded.getTxCounter()).isEqualTo(5L);

        Vehicle veh = vehicleRepository.findById("EV-HN-001").orElseThrow();
        assertThat(veh.getBatterySerial()).isEqualTo("BAT-2026-9002");
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie("xanhsm_token");
        assertThat(cookie).isNotNull();
        return cookie;
    }
}
