package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.security.JwtCookieFilter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StaffProfileIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StaffAccountRepository staffAccountRepository;

    @Autowired
    private StationRepository stationRepository;

    @Autowired
    private CardAuditLogRepository cardAuditLogRepository;

    @AfterEach
    void cleanupCreatedStaff() {
        cardAuditLogRepository.deleteAll();
        staffAccountRepository.findByUsername("staff_v6_test")
                .ifPresent(staffAccountRepository::delete);
    }

    @Test
    void migrationBackfillsStaffCodesAndCreateStaffGeneratesUniqueStaffCode() throws Exception {
        Cookie adminCookie = loginStaff("admin", "Admin@123");

        MvcResult listResult = mockMvc.perform(get("/api/admin/staff").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andReturn();

        JsonNode data = objectMapper.readTree(listResult.getResponse().getContentAsString()).get("data");
        assertThat(data.isArray()).isTrue();
        boolean foundAdmin = false;
        boolean foundNhanVien = false;
        for (JsonNode item : data) {
            String username = item.get("username").asText();
            String staffCode = item.has("staffCode") && !item.get("staffCode").isNull()
                    ? item.get("staffCode").asText() : "";
            if ("admin".equals(username)) {
                assertThat(staffCode).matches("^ADM-\\d{4}$");
                foundAdmin = true;
            }
            if ("nhanvien".equals(username)) {
                assertThat(staffCode).matches("^NV-\\d{4}$");
                foundNhanVien = true;
            }
        }
        assertThat(foundAdmin).isTrue();
        assertThat(foundNhanVien).isTrue();

        Station st = stationRepository.findByCode("ST-HN-01").orElseThrow();
        String createBody = """
                {
                  "username": "staff_v6_test",
                  "password": "Password123",
                  "fullName": "Trần Văn Kiểm Thử",
                  "role": "STAFF",
                  "stationId": %d
                }
                """.formatted(st.getId());

        MvcResult createResult = mockMvc.perform(post("/api/admin/staff")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.staffCode").isNotEmpty())
                .andExpect(jsonPath("$.data.dob").doesNotExist())
                .andExpect(jsonPath("$.data.phone").doesNotExist())
                .andExpect(jsonPath("$.data.email").doesNotExist())
                .andExpect(jsonPath("$.data.avatarUrl").doesNotExist())
                .andReturn();

        String createdCode = objectMapper.readTree(createResult.getResponse().getContentAsString())
                .path("data").path("staffCode").asText();
        assertThat(createdCode).matches("^NV-\\d{4}$");

        StaffAccount reloaded = staffAccountRepository.findByUsername("staff_v6_test").orElseThrow();
        assertThat(reloaded.getId()).isNotNull();
    }

    private Cookie loginStaff(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn();
        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).isNotBlank();
        String prefix = JwtCookieFilter.COOKIE_NAME + "=";
        int start = setCookie.indexOf(prefix) + prefix.length();
        int end = setCookie.indexOf(';', start);
        String token = end >= 0 ? setCookie.substring(start, end) : setCookie.substring(start);
        return new Cookie(JwtCookieFilter.COOKIE_NAME, token);
    }
}
