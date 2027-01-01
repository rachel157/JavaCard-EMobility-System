package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.RentalSession;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StaffAccountRepository;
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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StaffStationScopingAndCardLifecycleTest {

    private static final Set<String> SEED_STAFF = Set.of("admin", "nhanvien");
    private static final Set<String> SEED_VEHICLES = Set.of("EV-HN-001", "EV-HN-002", "EV-HN-003", "EV-HN-004");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CardGatewayService cardGatewayService;

    @Autowired
    private StationRepository stationRepository;

    @Autowired
    private StaffAccountRepository staffAccountRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private WalletTransactionRepository walletTransactionRepository;

    @Autowired
    private RentalSessionRepository rentalSessionRepository;

    @Autowired
    private CardAuditLogRepository cardAuditLogRepository;

    @BeforeEach
    void resetState() {
        cardGatewayService.resetAllForTests();
        walletTransactionRepository.deleteAll();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();

        List<Vehicle> extraVehicles = vehicleRepository.findAll().stream()
                .filter(v -> !SEED_VEHICLES.contains(v.getVehicleId()))
                .toList();
        vehicleRepository.deleteAll(extraVehicles);

        Station defaultStation = stationRepository.findByCode("ST-HN-01").orElseThrow();
        for (Vehicle v : vehicleRepository.findAll()) {
            v.setStation(defaultStation);
            v.setStatus("AVAILABLE");
            v.setCurrentCardUid(null);
            v.setRentedAt(null);
            vehicleRepository.save(v);
        }

        List<StaffAccount> extraStaff = staffAccountRepository.findAll().stream()
                .filter(s -> !SEED_STAFF.contains(s.getUsername()))
                .toList();
        staffAccountRepository.deleteAll(extraStaff);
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

    private String issueCardAtCounter(Cookie staffCookie, String customerId, String fullName, String idNumber) throws Exception {
        mockMvc.perform(post("/api/card/reset")
                        .cookie(staffCookie)
                        .header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());

        MvcResult issueRes = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "fullName": "%s",
                                  "dob": "15/08/1998",
                                  "idNumber": "%s",
                                  "tier": 1,
                                  "puk": "12345678"
                                }
                                """.formatted(customerId, fullName, idNumber)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andReturn();

        JsonNode root = objectMapper.readTree(issueRes.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return root.path("data").path("issued").path("cardUid").asText();
    }

    @Test
    void staffSeesOnlyOwnStationCardsAndVehiclesAndCannotAccessOtherStation() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Cookie staffACookie = login("nhanvien", "Staff@123");

        Station stationA = stationRepository.findByCode("ST-HN-01").orElseThrow();
        Station stationB = stationRepository.findByCode("ST-HN-02").orElseThrow();

        // Admin creates Staff B at Station B
        mockMvc.perform(post("/api/admin/staff")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "nhanvien_b",
                                  "password": "StaffB@123",
                                  "fullName": "Nhân viên Trạm B",
                                  "role": "STAFF",
                                  "stationId": %d
                                }
                                """.formatted(stationB.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stationId").value(stationB.getId()));

        Cookie staffBCookie = login("nhanvien_b", "StaffB@123");

        // Staff A issues Card A & adds Vehicle A
        String cardA = issueCardAtCounter(staffACookie, "KH-A01", "Khách Trạm A", "001098000011");
        mockMvc.perform(post("/api/staff/vehicles")
                        .cookie(staffACookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "vehicleId": "EV-STA-01",
                                  "model": "VinFast Evo200",
                                  "batterySerial": "BAT-STA-0001",
                                  "batterySoc": 95,
                                  "status": "AVAILABLE"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stationId").value(stationA.getId()));

        // Staff B issues Card B & adds Vehicle B
        String cardB = issueCardAtCounter(staffBCookie, "KH-B01", "Khách Trạm B", "001098000022");
        mockMvc.perform(post("/api/staff/vehicles")
                        .cookie(staffBCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "vehicleId": "EV-STB-01",
                                  "model": "VinFast Feliz S",
                                  "batterySerial": "BAT-STB-0001",
                                  "batterySoc": 90,
                                  "status": "AVAILABLE"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stationId").value(stationB.getId()));

        // Staff A only sees Card A and Station A's vehicles
        mockMvc.perform(get("/api/staff/cards").cookie(staffACookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stationId").value(stationA.getId()))
                .andExpect(jsonPath("$.data.cards.length()").value(1))
                .andExpect(jsonPath("$.data.cards[0].cardUid").value(cardA))
                .andExpect(jsonPath("$.data.cards[0].stationId").value(stationA.getId()));

        // Staff B only sees Card B and Vehicle B
        mockMvc.perform(get("/api/staff/cards").cookie(staffBCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stationId").value(stationB.getId()))
                .andExpect(jsonPath("$.data.cards.length()").value(1))
                .andExpect(jsonPath("$.data.cards[0].cardUid").value(cardB))
                .andExpect(jsonPath("$.data.fleet.length()").value(1))
                .andExpect(jsonPath("$.data.fleet[0].vehicleId").value("EV-STB-01"));

        // Staff A gets 403 when trying to lock/delete/read avatar of Card B or touch Station B's vehicle
        mockMvc.perform(post("/api/staff/cards/" + cardB + "/lock").cookie(staffACookie))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/staff/cards/" + cardB).cookie(staffACookie))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/staff/cards/" + cardB + "/avatar").cookie(staffACookie))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/staff/vehicles/EV-STB-01")
                        .cookie(staffACookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "model": "VinFast Feliz S",
                                  "batterySerial": "BAT-STB-0001",
                                  "batterySoc": 80,
                                  "status": "MAINTENANCE"
                                }
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/staff/vehicles")
                        .cookie(staffACookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "vehicleId": "EV-CROSS-01",
                                  "stationId": %d,
                                  "model": "VinFast Evo200",
                                  "batterySerial": "BAT-CROSS-01",
                                  "batterySoc": 100,
                                  "status": "AVAILABLE"
                                }
                                """.formatted(stationB.getId())))
                .andExpect(status().isForbidden());

        // Staff A can update own vehicle to MAINTENANCE
        mockMvc.perform(put("/api/staff/vehicles/EV-STA-01")
                        .cookie(staffACookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "model": "VinFast Evo200",
                                  "batterySerial": "BAT-STA-0001",
                                  "batterySoc": 75,
                                  "status": "MAINTENANCE"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("MAINTENANCE"));

        // Admin visiting /api/staff/cards sees both stations' cards
        mockMvc.perform(get("/api/staff/cards").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cards.length()").value(2));
    }

    @Test
    void lockAndUnlockCardBlocksAndRestoresKioskWithoutPinSyncOverwrite() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");
        String cardUid = issueCardAtCounter(staffCookie, "KH-LCK1", "Nguyễn Văn Khóa", "001098000033");

        // Disconnect from admin side, connect on customer side, create PIN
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
        mockMvc.perform(post("/api/pin/logout").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk());

        // Staff locks the card
        mockMvc.perform(post("/api/staff/cards/" + cardUid + "/lock").cookie(staffCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));

        assertThat(cardRepository.findByCardUid(cardUid).orElseThrow().getStatus()).isEqualTo("LOCKED");

        // Customer Kiosk blocks verifyPin while card is LOCKED and status stays LOCKED
        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
        assertThat(cardRepository.findByCardUid(cardUid).orElseThrow().getStatus()).isEqualTo("LOCKED");

        // Staff unlocks the card -> Kiosk verifyPin works again
        mockMvc.perform(post("/api/staff/cards/" + cardUid + "/unlock").cookie(staffCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));

        assertThat(cardRepository.findByCardUid(cardUid).orElseThrow().getStatus()).isEqualTo("ACTIVE");

        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.authenticated").value(true));
    }

    @Test
    void softDeleteCardBlockedWhileRentingThenSucceedsAfterReturnPreservingHistory() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");
        String cardUid = issueCardAtCounter(staffCookie, "KH-DEL1", "Trần Thị Xóa", "001098000044");

        // Top up 50,000 VND at staff counter before moving to customer side
        mockMvc.perform(post("/api/staff/topup")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":50000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transaction.signatureVerified").value(true));

        // Move card to customer side, create PIN, verify PIN, rent EV-HN-001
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

        // Attempting to delete while actively renting must be rejected
        mockMvc.perform(delete("/api/staff/cards/" + cardUid).cookie(staffCookie))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
        assertThat(cardRepository.findByCardUid(cardUid).orElseThrow().getStatus()).isEqualTo("ACTIVE");

        // Return vehicle (remaining wallet balance > 0 -> STAFF cannot revoke; ADMIN revokes after settlement)
        mockMvc.perform(post("/api/rental/return")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dockLocked\":true,\"dockBatterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/staff/cards/" + cardUid).cookie(staffCookie))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));

        Cookie adminCookie = login("admin", "Admin@123");
        mockMvc.perform(delete("/api/admin/cards/" + cardUid).cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.admin.cards.length()").value(0));

        // DB row still exists with status DELETED, rental history preserved, virtual tray cleaned up
        Card deleted = cardRepository.findByCardUid(cardUid).orElseThrow();
        assertThat(deleted.getStatus()).isEqualTo("DELETED");
        assertThat(cardGatewayService.isUidInTray(cardUid)).isFalse();
        List<RentalSession> history = rentalSessionRepository.findAllByOrderByCheckoutAtDesc();
        assertThat(history).hasSize(1);
        assertThat(history.get(0).getCardUid()).isEqualTo(cardUid);
        assertThat(history.get(0).getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void adminMustProvideStationIdWhenCreatingStaffAccount() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");

        mockMvc.perform(post("/api/admin/staff")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "nhanvien_nostation",
                                  "password": "Staff@123",
                                  "fullName": "Nhân viên chưa chọn trạm",
                                  "role": "STAFF",
                                  "stationId": null
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.fieldErrors.stationId").isNotEmpty());
    }

    @Test
    void issueCardWithoutCustomerIdAutoGeneratesByStationNameAndReusesExistingByIdNumber() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123"); // ST-HN-01: Trạm Xanh-SM Cầu Giấy -> CG

        // First new customer without customerId -> KH-CG-0001
        mockMvc.perform(post("/api/card/reset")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie))
                .andExpect(status().isOk());

        MvcResult firstRes = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Nguyễn Thị Mai",
                                  "dob": "15/06/1998",
                                  "idNumber": "001098111222",
                                  "tier": 0,
                                  "puk": "12345678"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.issued.customerId").value("KH-CG-0001"))
                .andReturn();
        String firstCardUid = objectMapper.readTree(firstRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();

        // Second new customer without customerId -> KH-CG-0002
        mockMvc.perform(post("/api/card/reset")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "",
                                  "fullName": "Lê Văn Hùng",
                                  "dob": "20/08/1995",
                                  "idNumber": "001095333444",
                                  "tier": 1,
                                  "puk": "87654321"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.issued.customerId").value("KH-CG-0002"));

        // Issuing another card for existing CCCD while first card is still ACTIVE -> rejected (max 1 ACTIVE card)
        mockMvc.perform(post("/api/card/reset")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Nguyễn Thị Mai",
                                  "dob": "15/06/1998",
                                  "idNumber": "001098111222",
                                  "tier": 2,
                                  "puk": "11223344"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.idNumber").isNotEmpty());

        // After revoking/deleting the first card, issuing a new card for the same CCCD succeeds and reuses KH-CG-0001
        mockMvc.perform(delete("/api/staff/cards/" + firstCardUid).cookie(staffCookie))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Nguyễn Thị Mai",
                                  "dob": "15/06/1998",
                                  "idNumber": "001098111222",
                                  "tier": 2,
                                  "puk": "11223344"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.issued.customerId").value("KH-CG-0001"));
    }
}
