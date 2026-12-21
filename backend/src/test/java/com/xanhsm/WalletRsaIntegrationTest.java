package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.entity.WalletTransaction;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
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

    @BeforeEach
    void resetState() {
        cardGatewayService.resetAllForTests();
        for (Vehicle v : vehicleRepository.findAll()) {
            v.setStatus("AVAILABLE");
            v.setCurrentCardUid(null);
            v.setRentedAt(null);
            vehicleRepository.save(v);
        }
        walletTransactionRepository.deleteAll();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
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
