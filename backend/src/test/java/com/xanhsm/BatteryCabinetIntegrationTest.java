package com.xanhsm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.Battery;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.repository.BatteryRepository;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import com.xanhsm.service.BatteryService;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BatteryCabinetIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private CardGatewayService cardGatewayService;
    @Autowired private BatteryRepository batteryRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private WalletTransactionRepository walletTransactionRepository;
    @Autowired private RentalSessionRepository rentalSessionRepository;
    @Autowired private CardAuditLogRepository cardAuditLogRepository;
    @Autowired private CardRepository cardRepository;
    @Autowired private CustomerRepository customerRepository;

    @BeforeEach
    @AfterEach
    void resetState() {
        cardGatewayService.resetAllForTests();
        for (Vehicle v : vehicleRepository.findAll()) {
            v.setStatus("AVAILABLE");
            v.setCurrentCardUid(null);
            v.setRentedAt(null);
            if ("EV-HN-001".equals(v.getVehicleId())) {
                v.setBatterySerial("BAT-2026-0001");
                v.setBatterySoc((short) 96);
            }
            vehicleRepository.save(v);
        }
        batteryRepository.findById("BAT-2026-0001").ifPresent(b -> {
            b.setStatus("IN_USE");
            b.setVehicleId("EV-HN-001");
            b.setSoc((short) 96);
            b.setCycleCount(0);
            batteryRepository.save(b);
        });
        batteryRepository.findById("BAT-CAB-0001").ifPresent(b -> {
            b.setStatus("AVAILABLE");
            b.setVehicleId(null);
            b.setSoc((short) 100);
            b.setCycleCount(0);
            batteryRepository.save(b);
        });
        batteryRepository.findById("BAT-CAB-0002").ifPresent(b -> {
            b.setStatus("AVAILABLE");
            b.setVehicleId(null);
            b.setSoc((short) 100);
            b.setCycleCount(0);
            batteryRepository.save(b);
        });
        batteryRepository.findById("BAT-LOW-01").ifPresent(batteryRepository::delete);
        walletTransactionRepository.deleteAll();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
    }

    @Test
    void cabinetSwapEnforcesAvailableCriteriaReturnsOldToChargingAndHandlesChargeMaintenanceAndCycleLimit() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");

        // 1. Kiosk state exposes seeded AVAILABLE cabinet batteries (BAT-CAB-0001..0006)
        mockMvc.perform(get("/api/state").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availableBatteries.length()").value(6));

        // 2. Staff adds a low-SoC battery (50%) -> auto-set to CHARGING (not AVAILABLE)
        mockMvc.perform(post("/api/staff/batteries")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batterySerial\":\"BAT-LOW-01\",\"soc\":50}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CHARGING"))
                .andExpect(jsonPath("$.data.eligibleForSwap").value(false));

        // 3. Issue card, top-up 20k, rent EV-HN-001 with BAT-2026-0001
        mockMvc.perform(post("/api/card/reset").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        MvcResult issueRes = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Lê Tủ Pin\",\"dob\":\"10/10/1998\",\"idNumber\":\"001098444555\",\"tier\":0}"))
                .andExpect(status().isOk())
                .andReturn();
        String cardUid = objectMapper.readTree(issueRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();

        mockMvc.perform(post("/api/staff/topup")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":20000}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/card/disconnect").cookie(staffCookie).header("X-Kiosk-Side", "admin")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim").header("X-Kiosk-Side", "customer")
                .contentType(MediaType.APPLICATION_JSON).content("{\"cardUid\":\"" + cardUid + "\"}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").header("X-Kiosk-Side", "customer")).andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/create").header("X-Kiosk-Side", "customer")
                .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"123456\"}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"123456\"}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/rental/rent").header("X-Kiosk-Side", "customer")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"vehicleId\":\"EV-HN-001\",\"batterySerial\":\"BAT-2026-0001\"}")).andExpect(status().isOk());

        // 4. Attempting to swap to CHARGING battery (50%) -> rejected 400 BEFORE mutating chip
        mockMvc.perform(post("/api/rental/swap-battery")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-2026-0001\",\"newBatterySerial\":\"BAT-LOW-01\",\"returnedSoc\":25}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.newBatterySerial").isNotEmpty());
        assertThat(cardGatewayService.getRentalState("customer").get("batterySerial")).isEqualTo("BAT-2026-0001");

        // 5. Swap to AVAILABLE BAT-CAB-0001 (returnedSoc=20% >= 15%) -> +10 Eco-Points;
        //    BAT-2026-0001 -> CHARGING (20%, cycle=1); BAT-CAB-0001 -> IN_USE on EV-HN-001
        mockMvc.perform(post("/api/rental/swap-battery")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-2026-0001\",\"newBatterySerial\":\"BAT-CAB-0001\",\"returnedSoc\":20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.earnedPoints").value(10));

        Battery oldBat = batteryRepository.findById("BAT-2026-0001").orElseThrow();
        assertThat(oldBat.getStatus()).isEqualTo("CHARGING");
        assertThat(oldBat.getSoc()).isEqualTo((short) 20);
        assertThat(oldBat.getCycleCount()).isEqualTo(1);
        assertThat(oldBat.getVehicleId()).isNull();

        Battery newBat = batteryRepository.findById("BAT-CAB-0001").orElseThrow();
        assertThat(newBat.getStatus()).isEqualTo("IN_USE");
        assertThat(newBat.getVehicleId()).isEqualTo("EV-HN-001");

        // 6. Staff charges BAT-2026-0001 to 100% -> becomes AVAILABLE; toggle MAINTENANCE -> blocks charging
        mockMvc.perform(post("/api/staff/batteries/BAT-2026-0001/charge").cookie(staffCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.soc").value(100))
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"));

        mockMvc.perform(patch("/api/staff/batteries/BAT-2026-0001/maintenance")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maintenance\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("MAINTENANCE"));

        mockMvc.perform(post("/api/staff/batteries/BAT-2026-0001/charge").cookie(staffCookie))
                .andExpect(status().isBadRequest());

        // 7. Cycle limit (999 -> 1000) auto-flags MAINTENANCE even when returnedSoc >= 90%
        newBat.setCycleCount(BatteryService.MAX_CYCLE_COUNT - 1);
        batteryRepository.save(newBat);
        // B1-10: đổi pin có thưởng bị giới hạn 1 lần / 10 phút — giả lập đã qua 11 phút kể từ lần thưởng trước
        cardRepository.findByCardUid(cardUid).ifPresent(c -> {
            c.setLastEcoRewardAt(java.time.Instant.now().minus(java.time.Duration.ofMinutes(11)));
            cardRepository.save(c);
        });

        mockMvc.perform(post("/api/rental/swap-battery")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-CAB-0001\",\"newBatterySerial\":\"BAT-CAB-0002\",\"returnedSoc\":95}"))
                .andExpect(status().isOk());

        Battery agedBat = batteryRepository.findById("BAT-CAB-0001").orElseThrow();
        assertThat(agedBat.getCycleCount()).isEqualTo(BatteryService.MAX_CYCLE_COUNT);
        assertThat(agedBat.getStatus()).isEqualTo("MAINTENANCE");

        // Cleanup extra test battery
        batteryRepository.deleteById("BAT-LOW-01");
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
