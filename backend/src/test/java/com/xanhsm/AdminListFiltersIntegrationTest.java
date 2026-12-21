package com.xanhsm;

import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.RentalSession;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.repository.StationRepository;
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

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminListFiltersIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private RentalSessionRepository rentalSessionRepository;
    @Autowired private CardAuditLogRepository cardAuditLogRepository;
    @Autowired private CardRepository cardRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private StationRepository stationRepository;
    @Autowired private StaffAccountRepository staffAccountRepository;

    @BeforeEach
    @AfterEach
    void cleanup() {
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
    }

    @Test
    void tripsFilterByStatusAndQueryMatchesCustomerOrVehicle() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Station st = stationRepository.findByCode("ST-HN-01").orElseThrow();

        Customer c1 = saveCustomer("KH-FLT-01", "Nguyễn Hoàng Long", "001099000111");
        Customer c2 = saveCustomer("KH-FLT-02", "Trần Thùy Dương", "001099000222");
        saveCard("UIDFLT01", c1, st);
        saveCard("UIDFLT02", c2, st);

        Instant day1 = LocalDate.of(2026, 5, 10).atTime(9, 0).toInstant(ZoneOffset.UTC);
        Instant day2 = LocalDate.of(2026, 5, 12).atTime(15, 30).toInstant(ZoneOffset.UTC);

        saveTrip(c1.getId(), "UIDFLT01", "EV-HN-001", "BAT-2026-0001", st.getId(), day1, "COMPLETED", 12000);
        saveTrip(c2.getId(), "UIDFLT02", "EV-HN-002", "BAT-2026-0002", st.getId(), day2, "FORCE_CLOSED", 0);

        mockMvc.perform(get("/api/admin/trips")
                        .param("status", "FORCE_CLOSED")
                        .cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trips.length()").value(1))
                .andExpect(jsonPath("$.data.trips[0].vehicleId").value("EV-HN-002"))
                .andExpect(jsonPath("$.data.pagination.totalElements").value(1));

        mockMvc.perform(get("/api/admin/trips")
                        .param("q", "EV-HN-001")
                        .cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trips.length()").value(1))
                .andExpect(jsonPath("$.data.trips[0].cardUid").value("UIDFLT01"));

        mockMvc.perform(get("/api/admin/trips")
                        .param("q", "Thùy Dương")
                        .cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trips.length()").value(1))
                .andExpect(jsonPath("$.data.trips[0].cardUid").value("UIDFLT02"));
    }

    @Test
    void tripsFilterByDateRangeIncludesEndDayAndRejectsMalformedDateSafely() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Station st = stationRepository.findByCode("ST-HN-01").orElseThrow();

        Customer c1 = saveCustomer("KH-FLT-03", "Phạm Gia Huy", "001099000333");
        saveCard("UIDFLT03", c1, st);

        Instant lateDay = LocalDate.of(2026, 6, 15).atTime(22, 45).toInstant(ZoneOffset.UTC);
        saveTrip(c1.getId(), "UIDFLT03", "EV-HN-001", "BAT-2026-0001", st.getId(), lateDay, "COMPLETED", 8000);

        mockMvc.perform(get("/api/admin/trips")
                        .param("from", "2026-06-15")
                        .param("to", "2026-06-15")
                        .cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trips.length()").value(1));

        mockMvc.perform(get("/api/admin/trips")
                        .param("from", "2026-06-16")
                        .cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trips.length()").value(0));

        mockMvc.perform(get("/api/admin/trips")
                        .param("from", "not-a-date")
                        .cookie(adminCookie))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
    }

    @Test
    void auditLogsFilterByActionRoleQueryAndDate() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Station st = stationRepository.findByCode("ST-HN-01").orElseThrow();
        StaffAccount adminAcc = staffAccountRepository.findByUsername("admin").orElseThrow();
        StaffAccount staffAcc = staffAccountRepository.findByUsername("nhanvien").orElseThrow();

        Customer c = saveCustomer("KH-FLT-04", "Lê Kiểm Toán", "001099000444");
        saveCard("XSM99999", c, st);

        saveLog(null, adminAcc.getId(), "ADMIN", "CREATE_STAFF", "Tạo tài khoản nhân sự nhanvien99",
                LocalDate.of(2026, 7, 1).atTime(10, 0).toInstant(ZoneOffset.UTC));
        saveLog("XSM99999", staffAcc.getId(), "STAFF", "LOCK_CARD", "Khóa khẩn cấp thẻ XSM99999",
                LocalDate.of(2026, 7, 5).atTime(18, 0).toInstant(ZoneOffset.UTC));

        mockMvc.perform(get("/api/admin/audit-logs")
                        .param("action", "LOCK_CARD")
                        .cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].cardUid").value("XSM99999"));

        mockMvc.perform(get("/api/admin/audit-logs")
                        .param("role", "ADMIN")
                        .cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].action").value("CREATE_STAFF"));

        mockMvc.perform(get("/api/admin/audit-logs")
                        .param("q", "XSM99999")
                        .param("from", "2026-07-05")
                        .param("to", "2026-07-05")
                        .cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].action").value("LOCK_CARD"));
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return res.getResponse().getCookie("xanhsm_token");
    }

    private Customer saveCustomer(String code, String name, String idNum) {
        Customer c = new Customer();
        c.setCustomerCode(code);
        c.setFullName(name);
        c.setDob("01/01/1998");
        c.setIdNumber(idNum);
        return customerRepository.save(c);
    }

    private void saveCard(String uid, Customer c, Station st) {
        Card card = new Card();
        card.setCardUid(uid);
        card.setCustomer(c);
        card.setStation(st);
        card.setTier((short) 0);
        card.setPukCode("$2a$10$dummyhashfortestingonly000000000000000000000000000000");
        card.setStatus("ACTIVE");
        cardRepository.save(card);
    }

    private void saveTrip(Long customerId, String cardUid, String vehicleId, String batterySerial,
                          Long stationId, Instant checkoutAt, String status, int finalFee) {
        RentalSession s = new RentalSession();
        s.setCustomerId(customerId);
        s.setCardUid(cardUid);
        s.setVehicleId(vehicleId);
        s.setBatterySerial(batterySerial);
        s.setStartStationId(stationId);
        s.setEndStationId(stationId);
        s.setCheckoutAt(checkoutAt);
        s.setReturnAt(checkoutAt.plusSeconds(600));
        s.setDurationSec(600);
        s.setBilledMinutes(10);
        s.setFinalFee(finalFee);
        s.setStatus(status);
        rentalSessionRepository.save(s);
    }

    private void saveLog(String cardUid, Long actorStaffId, String actorRole, String action, String details, Instant createdAt) {
        CardAuditLog log = new CardAuditLog();
        log.setCardUid(cardUid);
        log.setActorStaffId(actorStaffId);
        log.setActorRole(actorRole);
        log.setAction(action);
        log.setDetails(details);
        log.setCreatedAt(createdAt);
        cardAuditLogRepository.save(log);
    }
}
