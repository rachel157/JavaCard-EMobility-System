package com.xanhsm;

import com.xanhsm.entity.Card;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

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
class AdminCoreExpansionIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private StationRepository stationRepository;
    @Autowired private StaffAccountRepository staffAccountRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private CardRepository cardRepository;
    @Autowired private RentalSessionRepository rentalSessionRepository;
    @Autowired private CardAuditLogRepository cardAuditLogRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @BeforeEach
    @AfterEach
    void resetState() {
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();
        staffAccountRepository.findByUsername("nhanvien").ifPresent(acc -> {
            acc.setFullName("Nhân viên Quầy Cầu Giấy");
            acc.setRole("STAFF");
            acc.setStation(st1);
            acc.setActive(true);
            acc.setPasswordHash(passwordEncoder.encode("Staff@123"));
            staffAccountRepository.save(acc);
        });
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
    }

    @Test
    void adminCanUpdateStaffStationAndResetPasswordWhileBlockingSelfDemotionAndStaffAccess() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Cookie staffCookie = login("nhanvien", "Staff@123");
        StaffAccount adminAcc = staffAccountRepository.findByUsername("admin").orElseThrow();
        StaffAccount staffAcc = staffAccountRepository.findByUsername("nhanvien").orElseThrow();
        Station st2 = stationRepository.findByCode("ST-HN-02").orElseThrow();

        // Staff forbidden on admin endpoints
        mockMvc.perform(put("/api/admin/staff/" + staffAcc.getId())
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Test\",\"role\":\"STAFF\",\"stationId\":" + st2.getId() + "}"))
                .andExpect(status().isForbidden());

        // Admin cannot demote self to STAFF
        mockMvc.perform(put("/api/admin/staff/" + adminAcc.getId())
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Admin Self\",\"role\":\"STAFF\",\"stationId\":" + st2.getId() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));

        // Update staff name & transfer station to ST-HN-02
        mockMvc.perform(put("/api/admin/staff/" + staffAcc.getId())
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Nguyễn Văn Chuyển\",\"role\":\"STAFF\",\"stationId\":" + st2.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Nguyễn Văn Chuyển"))
                .andExpect(jsonPath("$.data.stationId").value(st2.getId()));

        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .anyMatch(l -> "UPDATE_STAFF".equals(l.getAction()));

        // Reset password -> old password fails, new password succeeds
        mockMvc.perform(post("/api/admin/staff/" + staffAcc.getId() + "/reset-password")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"NewStaff@99\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(true));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nhanvien\",\"password\":\"Staff@123\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nhanvien\",\"password\":\"NewStaff@99\"}"))
                .andExpect(status().isOk());

        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .anyMatch(l -> "RESET_STAFF_PASSWORD".equals(l.getAction()));
    }

    @Test
    void adminCanListAndManageCardsAcrossAllStations() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Cookie staffCookie = login("nhanvien", "Staff@123");
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();
        Station st2 = stationRepository.findByCode("ST-HN-02").orElseThrow();

        Customer c1 = saveCustomer("KH-ADM-01", "Trần Quốc Khánh", "001095111222");
        Customer c2 = saveCustomer("KH-ADM-02", "Lê Hồng Ngọc", "001096333444");
        saveCard("ADMCARD01", c1, st1);
        saveCard("ADMCARD02", c2, st2);

        // Staff forbidden on /api/admin/cards
        mockMvc.perform(get("/api/admin/cards").cookie(staffCookie))
                .andExpect(status().isForbidden());

        // Admin sees cards across all stations
        mockMvc.perform(get("/api/admin/cards").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        // Admin locks, unlocks, and deletes ADMCARD02 (belongs to ST-HN-02)
        mockMvc.perform(post("/api/admin/cards/ADMCARD02/lock").cookie(adminCookie))
                .andExpect(status().isOk());
        assertThat(cardRepository.findByCardUid("ADMCARD02").orElseThrow().getStatus()).isEqualTo("LOCKED");

        mockMvc.perform(post("/api/admin/cards/ADMCARD02/unlock").cookie(adminCookie))
                .andExpect(status().isOk());
        assertThat(cardRepository.findByCardUid("ADMCARD02").orElseThrow().getStatus()).isEqualTo("ACTIVE");

        mockMvc.perform(delete("/api/admin/cards/ADMCARD02").cookie(adminCookie))
                .andExpect(status().isOk());
        assertThat(cardRepository.findByCardUid("ADMCARD02").orElseThrow().getStatus()).isEqualTo("DELETED");
    }

    @Test
    void adminDashboardAggregatesOverviewAndPerStationMetrics() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Cookie staffCookie = login("nhanvien", "Staff@123");
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();
        Station st2 = stationRepository.findByCode("ST-HN-02").orElseThrow();

        mockMvc.perform(get("/api/admin/dashboard").cookie(staffCookie))
                .andExpect(status().isForbidden());

        Customer c1 = saveCustomer("KH-KPI-01", "Phạm Tổng Quan", "001097555666");
        Customer c2 = saveCustomer("KH-KPI-02", "Vũ Thống Kê", "001097777888");
        saveCard("KPICARD01", c1, st1);
        saveCard("KPICARD02", c2, st2);

        RentalSession trip = new RentalSession();
        trip.setCustomerId(c1.getId());
        trip.setCardUid("KPICARD01");
        trip.setVehicleId("EV-HN-001");
        trip.setBatterySerial("BAT-2026-0001");
        trip.setStartStationId(st1.getId());
        trip.setEndStationId(st1.getId());
        trip.setBilledMinutes(10);
        trip.setFinalFee(15000);
        trip.setStatus("COMPLETED");
        rentalSessionRepository.save(trip);

        int expectedStations = (int) stationRepository.count();
        mockMvc.perform(get("/api/admin/dashboard").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.overview.totalStations").value(expectedStations))
                .andExpect(jsonPath("$.data.overview.totalRevenue").value(15000))
                .andExpect(jsonPath("$.data.overview.activeCards").value(2))
                .andExpect(jsonPath("$.data.stations.length()").value(expectedStations))
                .andExpect(jsonPath("$.data.stations[?(@.code=='ST-HN-01')].batteriesAvailable").value(org.hamcrest.Matchers.contains(6)))
                .andExpect(jsonPath("$.data.stations[?(@.code=='ST-HN-01')].revenue").value(org.hamcrest.Matchers.contains(15000)))
                .andExpect(jsonPath("$.data.stations[?(@.code=='ST-HN-02')].batteriesAvailable").value(org.hamcrest.Matchers.contains(4)))
                .andExpect(jsonPath("$.data.stations[?(@.code=='ST-HN-02')].activeCards").value(org.hamcrest.Matchers.contains(1)));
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
        c.setDob("01/01/1996");
        c.setIdNumber(idNum);
        return customerRepository.save(c);
    }

    private void saveCard(String uid, Customer c, Station st) {
        Card card = new Card();
        card.setCardUid(uid);
        card.setCustomer(c);
        card.setStation(st);
        card.setTier((short) 0);
        card.setPukCode(passwordEncoder.encode("12345678"));
        card.setStatus("ACTIVE");
        cardRepository.save(card);
    }
}
