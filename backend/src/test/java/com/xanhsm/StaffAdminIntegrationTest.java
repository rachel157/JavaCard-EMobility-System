package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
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
import com.xanhsm.service.CardGatewayService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StaffAdminIntegrationTest {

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
    private RentalSessionRepository rentalSessionRepository;

    @Autowired
    private CardAuditLogRepository cardAuditLogRepository;

    @BeforeEach
    void resetState() {
        cardGatewayService.resetAllForTests();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();

        for (StaffAccount staff : staffAccountRepository.findAll()) {
            if (!SEED_STAFF.contains(staff.getUsername())) {
                staffAccountRepository.delete(staff);
            } else if (!staff.isActive()) {
                staff.setActive(true);
                staffAccountRepository.save(staff);
            }
        }

        for (Vehicle v : vehicleRepository.findAll()) {
            if (!SEED_VEHICLES.contains(v.getVehicleId())) {
                vehicleRepository.delete(v);
            } else {
                v.setStatus("AVAILABLE");
                v.setCurrentCardUid(null);
                v.setRentedAt(null);
                vehicleRepository.save(v);
            }
        }
    }

    @Test
    void staffIssuesNewCardThenReissuesForSameCustomerAndRejectsPartialConflict() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");

        // Reset blank card on admin side and issue 1st card
        mockMvc.perform(post("/api/card/reset")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));

        MvcResult issue1 = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"KH-2026-100\",\"fullName\":\"Nguyễn Văn An\",\"dob\":\"15/07/2000\",\"idNumber\":\"001200001111\",\"tier\":0,\"puk\":\"12345678\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.issued.cardUid").isNotEmpty())
                .andExpect(jsonPath("$.data.issued.customerId").value("KH-2026-100"))
                .andExpect(jsonPath("$.data.admin.cards.length()").value(1))
                .andReturn();

        String uid1 = readData(issue1).path("issued").path("cardUid").asText();

        // Revoke 1st active card before reissuing 2nd card for SAME customerId + SAME idNumber (max 1 ACTIVE card per customer)
        mockMvc.perform(delete("/api/staff/cards/" + uid1).cookie(staffCookie))
                .andExpect(status().isOk());

        // Reset blank card and issue 2nd card for SAME customerId + SAME idNumber -> reuses Customer
        mockMvc.perform(post("/api/card/reset")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie))
                .andExpect(status().isOk());

        MvcResult issue2 = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"KH-2026-100\",\"fullName\":\"Nguyễn Văn An Updated\",\"dob\":\"15/07/2000\",\"idNumber\":\"001200001111\",\"tier\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.issued.cardUid").isNotEmpty())
                .andExpect(jsonPath("$.data.issuedPukOnce").isNotEmpty())
                .andExpect(jsonPath("$.data.issued.puk").doesNotExist())
                .andReturn();

        String uid2 = readData(issue2).path("issued").path("cardUid").asText();
        assertThat(uid1).matches("^ST01-\\d{6}-0001$");
        assertThat(uid2).matches("^ST01-\\d{6}-0002$");

        Card card1 = cardRepository.findByCardUid(uid1).orElseThrow();
        Card card2 = cardRepository.findByCardUid(uid2).orElseThrow();
        assertThat(card1.getCustomer().getId()).isEqualTo(card2.getCustomer().getId());
        assertThat(customerRepository.count()).isEqualTo(1);

        // Reset blank card and issue with SAME customerId + DIFFERENT idNumber -> 400 with fieldErrors
        mockMvc.perform(post("/api/card/reset")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"KH-2026-100\",\"fullName\":\"Trần Văn B\",\"dob\":\"10/05/1999\",\"idNumber\":\"001200009999\",\"tier\":0,\"puk\":\"87654321\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.customerId").isNotEmpty());
    }

    @Test
    void staffUnblocksLockedCardAndUpdatesTierWithAuditLogs() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");

        // 1. Issue card on admin side
        mockMvc.perform(post("/api/card/reset")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie))
                .andExpect(status().isOk());

        String puk = "24681357";
        MvcResult issueResp = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"KH-2026-200\",\"fullName\":\"Lê Thị Hoa\",\"dob\":\"20/08/1998\",\"idNumber\":\"001198002222\",\"tier\":0,\"puk\":\"" + puk + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String cardUid = readData(issueResp).path("issued").path("cardUid").asText();

        // 2. Move card to customer side: create PIN and fail 3 times to lock it
        mockMvc.perform(post("/api/card/disconnect")
                        .cookie(staffCookie)
                        .header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/card/select-sim")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + cardUid + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/pin/create")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk());

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/pin/verify")
                            .header("X-Kiosk-Side", "customer")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pin\":\"000000\"}"))
                    .andExpect(status().isBadRequest());
        }

        Card lockedCard = cardRepository.findByCardUid(cardUid).orElseThrow();
        assertThat(lockedCard.isPinLocked()).isTrue();
        assertThat(lockedCard.getStatus()).isEqualTo("ACTIVE");

        // 3. Move card back to admin side -> Staff unblocks PIN
        mockMvc.perform(post("/api/card/disconnect")
                        .header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/card/select-sim")
                        .cookie(staffCookie)
                        .header("X-Kiosk-Side", "admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + cardUid + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/staff/unblock")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"puk\":\"" + puk + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.state.card.pinLocked").value(false))
                .andExpect(jsonPath("$.data.state.card.hasPin").value(false));

        Card unlockedCard = cardRepository.findByCardUid(cardUid).orElseThrow();
        assertThat(unlockedCard.isPinLocked()).isFalse();
        assertThat(unlockedCard.getStatus()).isEqualTo("ACTIVE");
        assertThat(unlockedCard.getPinTries()).isEqualTo((short) 3);

        // 4. Staff updates card tier to VIP (2)
        mockMvc.perform(post("/api/staff/tier")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tier\":2,\"puk\":\"" + puk + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.state.card.tier").value(2))
                .andExpect(jsonPath("$.data.state.card.tierName").value("VIP"));

        Card upgradedCard = cardRepository.findByCardUid(cardUid).orElseThrow();
        assertThat(upgradedCard.getTier()).isEqualTo((short) 2);

        List<CardAuditLog> logs = cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc();
        assertThat(logs).extracting(CardAuditLog::getAction)
                .contains("ISSUE_CARD", "UNBLOCK_PIN", "CHANGE_TIER");
    }

    @Test
    void adminCreatesStaffAndTogglesStatusWhileStaffGets403() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");
        Station station = stationRepository.findByCode("ST-HN-01").orElseThrow();

        // STAFF cannot call /api/admin/staff -> 403
        mockMvc.perform(post("/api/admin/staff")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nv_test_01\",\"password\":\"Secret@123\",\"fullName\":\"Nhân Viên Thử\",\"role\":\"STAFF\",\"stationId\":" + station.getId() + "}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.ok").value(false));

        // ADMIN creates staff -> 200 (never returns passwordHash)
        Cookie adminCookie = login("admin", "Admin@123");
        MvcResult createResp = mockMvc.perform(post("/api/admin/staff")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nv_test_01\",\"password\":\"Secret@123\",\"fullName\":\"Nhân Viên Thử\",\"role\":\"STAFF\",\"stationId\":" + station.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.username").value("nv_test_01"))
                .andExpect(jsonPath("$.data.role").value("STAFF"))
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist())
                .andReturn();

        long createdStaffId = readData(createResp).path("id").asLong();

        // ADMIN deactivates the new staff -> 200
        mockMvc.perform(patch("/api/admin/staff/" + createdStaffId + "/status")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.active").value(false));

        // ADMIN cannot deactivate their own account -> 400
        StaffAccount adminAccount = staffAccountRepository.findByUsername("admin").orElseThrow();
        mockMvc.perform(patch("/api/admin/staff/" + adminAccount.getId() + "/status")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").value("Không thể tự khóa tài khoản đang đăng nhập."));
    }

    @Test
    void adminForceClosesStuckRentedVehicleUpdatesSessionToForceClosed() throws Exception {
        Station station = stationRepository.findByCode("ST-HN-01").orElseThrow();

        Customer customer = new Customer();
        customer.setCustomerCode("KH-2026-300");
        customer.setFullName("Phạm Minh Đức");
        customer.setDob("12/03/1995");
        customer.setIdNumber("001195003333");
        customer = customerRepository.save(customer);

        String cardUid = "AABBCCDD11223344";
        Card card = new Card();
        card.setCardUid(cardUid);
        card.setCustomer(customer);
        card.setTier((short) 0);
        card.setPukCode("11223344");
        card.setStatus("ACTIVE");
        cardRepository.save(card);

        Vehicle vehicle = vehicleRepository.findById("EV-HN-002").orElseThrow();
        vehicle.setStatus("RENTED");
        vehicle.setCurrentCardUid(cardUid);
        vehicle.setRentedAt(Instant.now().minusSeconds(600));
        vehicleRepository.save(vehicle);

        RentalSession session = new RentalSession();
        session.setCustomerId(customer.getId());
        session.setCardUid(cardUid);
        session.setVehicleId("EV-HN-002");
        session.setBatterySerial(vehicle.getBatterySerial());
        session.setStartStationId(station.getId());
        session.setCheckoutAt(Instant.now().minusSeconds(600));
        session.setStatus("ACTIVE");
        session = rentalSessionRepository.save(session);

        Cookie adminCookie = login("admin", "Admin@123");

        mockMvc.perform(put("/api/admin/vehicles/EV-HN-002")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"AVAILABLE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.currentCardUid").isEmpty());

        Vehicle updatedVehicle = vehicleRepository.findById("EV-HN-002").orElseThrow();
        assertThat(updatedVehicle.getStatus()).isEqualTo("AVAILABLE");
        assertThat(updatedVehicle.getCurrentCardUid()).isNull();
        assertThat(updatedVehicle.getRentedAt()).isNull();

        RentalSession updatedSession = rentalSessionRepository.findById(session.getId()).orElseThrow();
        assertThat(updatedSession.getStatus()).isEqualTo("FORCE_CLOSED");
        assertThat(updatedSession.getReturnAt()).isNotNull();
        assertThat(updatedSession.getEndStationId()).isEqualTo(station.getId());

        List<CardAuditLog> logs = cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc();
        assertThat(logs).extracting(CardAuditLog::getAction).contains("FORCE_CLOSE_VEHICLE");
    }

    @Test
    void adminTripsEndpointReturnsRevenueSummaryAndAuditLogs() throws Exception {
        Station station = stationRepository.findByCode("ST-HN-01").orElseThrow();

        Customer customer = new Customer();
        customer.setCustomerCode("KH-2026-400");
        customer.setFullName("Đỗ Thu Trang");
        customer.setDob("05/11/1997");
        customer.setIdNumber("001197004444");
        customer = customerRepository.save(customer);

        Card card = new Card();
        card.setCardUid("11223344AABBCCDD");
        card.setCustomer(customer);
        card.setTier((short) 1);
        card.setPukCode("55667788");
        card.setStatus("ACTIVE");
        cardRepository.save(card);

        RentalSession completed = new RentalSession();
        completed.setCustomerId(customer.getId());
        completed.setCardUid(card.getCardUid());
        completed.setVehicleId("EV-HN-001");
        completed.setBatterySerial("BAT-2026-0001");
        completed.setStartStationId(station.getId());
        completed.setEndStationId(station.getId());
        completed.setCheckoutAt(Instant.now().minusSeconds(900));
        completed.setReturnAt(Instant.now().minusSeconds(300));
        completed.setDurationSec(600);
        completed.setBilledMinutes(10);
        completed.setTierAtReturn((short) 1);
        completed.setDiscountPercent((short) 20);
        completed.setGrossFee(4000);
        completed.setDiscountAmount(800);
        completed.setFinalFee(3200);
        completed.setStatus("COMPLETED");
        rentalSessionRepository.save(completed);

        RentalSession older = new RentalSession();
        older.setCustomerId(customer.getId());
        older.setCardUid(card.getCardUid());
        older.setVehicleId("EV-HN-002");
        older.setBatterySerial("BAT-2026-0002");
        older.setStartStationId(station.getId());
        older.setEndStationId(station.getId());
        older.setCheckoutAt(Instant.now().minusSeconds(3600));
        older.setReturnAt(Instant.now().minusSeconds(3000));
        older.setDurationSec(600);
        older.setBilledMinutes(10);
        older.setTierAtReturn((short) 0);
        older.setDiscountPercent((short) 0);
        older.setGrossFee(4000);
        older.setDiscountAmount(0);
        older.setFinalFee(4000);
        older.setStatus("COMPLETED");
        rentalSessionRepository.save(older);

        CardAuditLog log = new CardAuditLog();
        log.setCardUid(card.getCardUid());
        log.setActorRole("CUSTOMER");
        log.setAction("RETURN");
        log.setDetails("Trả xe EV-HN-001");
        cardAuditLogRepository.save(log);

        Cookie adminCookie = login("admin", "Admin@123");

        mockMvc.perform(get("/api/admin/trips?page=0&size=1").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.summary.totalTrips").value(2))
                .andExpect(jsonPath("$.data.summary.completedTrips").value(2))
                .andExpect(jsonPath("$.data.summary.activeTrips").value(0))
                .andExpect(jsonPath("$.data.summary.totalRevenue").value(7200))
                .andExpect(jsonPath("$.data.summary.activeCards").value(1))
                .andExpect(jsonPath("$.data.trips.length()").value(1))
                .andExpect(jsonPath("$.data.trips[0].vehicleId").value("EV-HN-001"))
                .andExpect(jsonPath("$.data.trips[0].customerName").value("Đỗ Thu Trang"))
                .andExpect(jsonPath("$.data.trips[0].finalFee").value(3200))
                .andExpect(jsonPath("$.data.pagination.page").value(0))
                .andExpect(jsonPath("$.data.pagination.size").value(1))
                .andExpect(jsonPath("$.data.pagination.totalElements").value(2))
                .andExpect(jsonPath("$.data.pagination.totalPages").value(2));

        mockMvc.perform(get("/api/admin/trips?page=1&size=1").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trips.length()").value(1))
                .andExpect(jsonPath("$.data.trips[0].vehicleId").value("EV-HN-002"))
                .andExpect(jsonPath("$.data.trips[0].finalFee").value(4000))
                .andExpect(jsonPath("$.data.summary.totalRevenue").value(7200))
                .andExpect(jsonPath("$.data.pagination.page").value(1))
                .andExpect(jsonPath("$.data.pagination.totalPages").value(2));

        mockMvc.perform(get("/api/admin/audit-logs").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].action").value("RETURN"))
                .andExpect(jsonPath("$.data[0].actorName").value("Khách hàng"));
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();

        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).isNotNull();
        String firstPart = setCookie.split(";")[0].trim();
        int eq = firstPart.indexOf('=');
        return new Cookie(firstPart.substring(0, eq), firstPart.substring(eq + 1));
    }

    private JsonNode readData(MvcResult result) throws Exception {
        String json = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(json).path("data");
    }
}
