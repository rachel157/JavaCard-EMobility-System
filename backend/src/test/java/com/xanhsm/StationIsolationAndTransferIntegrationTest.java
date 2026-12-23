package com.xanhsm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.Battery;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.repository.BatteryRepository;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StationRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StationIsolationAndTransferIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private CardGatewayService cardGatewayService;
    @Autowired private StationRepository stationRepository;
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
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();
        Station st2 = stationRepository.findByCode("ST-HN-02").orElseThrow();
        Station st3 = stationRepository.findByCode("ST-HN-03").orElseThrow();
        st1.setStatus("ACTIVE");
        st2.setStatus("ACTIVE");
        st3.setStatus("ACTIVE");
        stationRepository.saveAll(List.of(st1, st2, st3));

        vehicleRepository.findById("EV-HN-001").ifPresent(v -> {
            v.setStation(st1);
            v.setStatus("AVAILABLE");
            v.setCurrentCardUid(null);
            v.setRentedAt(null);
            v.setBatterySerial("BAT-2026-0001");
            v.setBatterySoc((short) 96);
            vehicleRepository.save(v);
        });
        batteryRepository.findById("BAT-2026-0001").ifPresent(b -> {
            b.setStation(st1);
            b.setStatus("IN_USE");
            b.setVehicleId("EV-HN-001");
            b.setSoc((short) 96);
            b.setCycleCount(0);
            batteryRepository.save(b);
        });
        batteryRepository.findById("BAT-CAB-0001").ifPresent(b -> {
            b.setStation(st1);
            b.setStatus("AVAILABLE");
            b.setVehicleId(null);
            b.setSoc((short) 100);
            b.setCycleCount(0);
            batteryRepository.save(b);
        });
        batteryRepository.findById("BAT-HK-0001").ifPresent(b -> {
            b.setStation(st2);
            b.setStatus("AVAILABLE");
            b.setVehicleId(null);
            b.setSoc((short) 100);
            b.setCycleCount(0);
            batteryRepository.save(b);
        });

        walletTransactionRepository.deleteAll();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
    }

    @Test
    void seededStationsHaveAvailableCabinetBatteries() {
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();
        Station st2 = stationRepository.findByCode("ST-HN-02").orElseThrow();
        Station st3 = stationRepository.findByCode("ST-HN-03").orElseThrow();

        long st1Avail = batteryRepository.findByStationIdOrderByBatterySerialAsc(st1.getId()).stream()
                .filter(b -> "AVAILABLE".equals(b.getStatus()) && b.getVehicleId() == null)
                .count();
        long st2Avail = batteryRepository.findByStationIdOrderByBatterySerialAsc(st2.getId()).stream()
                .filter(b -> "AVAILABLE".equals(b.getStatus()) && b.getVehicleId() == null)
                .count();
        long st3Avail = batteryRepository.findByStationIdOrderByBatterySerialAsc(st3.getId()).stream()
                .filter(b -> "AVAILABLE".equals(b.getStatus()) && b.getVehicleId() == null)
                .count();

        assertThat(st1Avail).isEqualTo(6);
        assertThat(st2Avail).isEqualTo(4);
        assertThat(st3Avail).isEqualTo(4);
        assertThat(batteryRepository.findById("BAT-HK-0001")).isPresent();
        assertThat(batteryRepository.findById("BAT-MD-0001")).isPresent();
    }

    @Test
    void kioskRejectsCrossStationCabinetBatteryBeforeChipMutation() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");

        mockMvc.perform(post("/api/card/reset").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        MvcResult issueRes = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Đỗ Chéo Trạm\",\"dob\":\"05/05/1997\",\"idNumber\":\"001097888999\",\"tier\":0}"))
                .andExpect(status().isOk())
                .andReturn();
        String cardUid = objectMapper.readTree(issueRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();

        mockMvc.perform(post("/api/staff/topup")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":20000}"))
                .andExpect(status().isOk());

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

        // Attempt to swap using BAT-HK-0001 (belongs to ST-HN-02, not current kiosk ST-HN-01)
        mockMvc.perform(post("/api/rental/swap-battery")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-2026-0001\",\"newBatterySerial\":\"BAT-HK-0001\",\"returnedSoc\":40}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.fieldErrors.newBatterySerial").exists());

        // Verify chip was NOT mutated
        mockMvc.perform(get("/api/state").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rental.batterySerial").value("BAT-2026-0001"))
                .andExpect(jsonPath("$.data.card.ecoPoints").value(0));
    }

    @Test
    void adminCanTransferVehicleAndSyncsAttachedBatteryWhileBlockingRentedOrSameStationAndStaff() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Cookie staffCookie = login("nhanvien", "Staff@123");
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();
        Station st2 = stationRepository.findByCode("ST-HN-02").orElseThrow();

        // Staff forbidden
        mockMvc.perform(post("/api/admin/vehicles/EV-HN-001/transfer")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStationId\":" + st2.getId() + "}"))
                .andExpect(status().isForbidden());

        // Same station rejected 400
        mockMvc.perform(post("/api/admin/vehicles/EV-HN-001/transfer")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStationId\":" + st1.getId() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));

        // Transfer EV-HN-001 from ST-HN-01 to ST-HN-02 -> syncs attached BAT-2026-0001 + audit log
        mockMvc.perform(post("/api/admin/vehicles/EV-HN-001/transfer")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStationId\":" + st2.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stationId").value(st2.getId()));

        Vehicle movedVehicle = vehicleRepository.findById("EV-HN-001").orElseThrow();
        Battery attachedBattery = batteryRepository.findById("BAT-2026-0001").orElseThrow();
        assertThat(movedVehicle.getStation().getId()).isEqualTo(st2.getId());
        assertThat(attachedBattery.getStation().getId()).isEqualTo(st2.getId());
        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .anyMatch(l -> "TRANSFER_VEHICLE".equals(l.getAction()) && l.getDetails().contains("EV-HN-001"));

        // RENTED vehicle cannot be transferred
        movedVehicle.setStatus("RENTED");
        vehicleRepository.save(movedVehicle);
        mockMvc.perform(post("/api/admin/vehicles/EV-HN-001/transfer")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStationId\":" + st1.getId() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
    }

    @Test
    void adminCanTransferCabinetBatteryUpdatesStatusForInactiveStationAndBlocksInUse() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();
        Station st2 = stationRepository.findByCode("ST-HN-02").orElseThrow();
        Station st3 = stationRepository.findByCode("ST-HN-03").orElseThrow();

        // IN_USE battery rejected
        mockMvc.perform(post("/api/admin/batteries/BAT-2026-0001/transfer")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStationId\":" + st2.getId() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));

        // Transfer AVAILABLE BAT-CAB-0001 from ST-HN-01 to ST-HN-02 (ACTIVE) -> stays AVAILABLE
        mockMvc.perform(post("/api/admin/batteries/BAT-CAB-0001/transfer")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStationId\":" + st2.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stationId").value(st2.getId()))
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"));

        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .anyMatch(l -> "TRANSFER_BATTERY".equals(l.getAction()) && l.getDetails().contains("BAT-CAB-0001"));

        // Transfer to INACTIVE station -> auto-downgrades to CHARGING, then back to ACTIVE -> AVAILABLE
        st3.setStatus("INACTIVE");
        stationRepository.save(st3);
        mockMvc.perform(post("/api/admin/batteries/BAT-CAB-0001/transfer")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStationId\":" + st3.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stationId").value(st3.getId()))
                .andExpect(jsonPath("$.data.status").value("CHARGING"));

        mockMvc.perform(post("/api/admin/batteries/BAT-CAB-0001/transfer")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStationId\":" + st1.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stationId").value(st1.getId()))
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"));
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return res.getResponse().getCookie("xanhsm_token");
    }
}
