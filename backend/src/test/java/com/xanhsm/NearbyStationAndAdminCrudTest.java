package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.VehicleRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class NearbyStationAndAdminCrudTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StationRepository stationRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Test
    void flywayV3SeedsFiveStationsAndHaversineSortsNearestFirst() throws Exception {
        assertThat(stationRepository.count()).isGreaterThanOrEqualTo(5);
        assertThat(stationRepository.findByCode("ST-HN-02")).isPresent();
        assertThat(stationRepository.findByCode("ST-HN-05")).isPresent();

        // Register a customer to obtain customer cookie
        MvcResult reg = mockMvc.perform(post("/api/customer-auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Lê Minh Hoàng",
                                  "dob": "10/05/1998",
                                  "idNumber": "001098005566",
                                  "phone": "0988776655",
                                  "password": "Password123"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();
        Cookie custCookie = reg.getResponse().getCookie("xanhsm_customer_token");
        assertThat(custCookie).isNotNull();

        // Query near Hoan Kiem (ST-HN-02: 21.0285, 105.8542)
        MvcResult res = mockMvc.perform(get("/api/customer/stations")
                        .param("lat", "21.0285")
                        .param("lng", "105.8542")
                        .cookie(custCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data[0].code").value("ST-HN-02"))
                .andExpect(jsonPath("$.data[0].distanceKm").value(0.0))
                .andReturn();

        JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).get("data");
        assertThat(data.size()).isGreaterThanOrEqualTo(5);
        double prev = -1.0;
        for (JsonNode st : data) {
            double d = st.get("distanceKm").asDouble();
            assertThat(d).isGreaterThanOrEqualTo(prev);
            prev = d;
        }
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void adminCanCreateAndUpdateStationWhileStaffGets403() throws Exception {
        Cookie staffCookie = loginStaff("nhanvien", "Staff@123");
        mockMvc.perform(post("/api/admin/stations")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "ST-HN-99",
                                  "name": "Trạm Thử Nghiệm",
                                  "address": "Số 1 Đại Cồ Việt, Hà Nội",
                                  "latitude": 21.0073,
                                  "longitude": 105.8431,
                                  "status": "ACTIVE"
                                }
                                """))
                .andExpect(status().isForbidden());

        Cookie adminCookie = loginStaff("admin", "Admin@123");
        MvcResult created = mockMvc.perform(post("/api/admin/stations")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "ST-HN-88",
                                  "name": "Trạm Xanh-SM Bách Khoa",
                                  "address": "Số 1 Đại Cồ Việt, Hai Bà Trưng, Hà Nội",
                                  "latitude": 21.0073,
                                  "longitude": 105.8431,
                                  "status": "ACTIVE"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("ST-HN-88"))
                .andExpect(jsonPath("$.data.latitude").value(21.0073))
                .andReturn();

        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .get("data").get("id").asLong();

        mockMvc.perform(put("/api/admin/stations/" + id)
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Trạm Xanh-SM Bách Khoa (Cập nhật)",
                                  "address": "Số 1 Đại Cồ Việt, Hà Nội",
                                  "latitude": 21.0075,
                                  "longitude": 105.8435,
                                  "status": "INACTIVE"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INACTIVE"))
                .andExpect(jsonPath("$.data.name").value("Trạm Xanh-SM Bách Khoa (Cập nhật)"));
    }

    private Cookie loginStaff(String username, String password) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return r.getResponse().getCookie("xanhsm_token");
    }
}
