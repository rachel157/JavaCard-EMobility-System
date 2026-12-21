package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.security.JwtCookieFilter;
import com.xanhsm.service.AvatarStorageService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockBean
    private AvatarStorageService avatarStorageService;

    @BeforeEach
    void resetMocks() {
        Mockito.reset(avatarStorageService);
    }

    @AfterEach
    void cleanupCreatedStaff() {
        cardAuditLogRepository.deleteAll();
        staffAccountRepository.findByUsername("staff_v6_test")
                .ifPresent(staffAccountRepository::delete);
        staffAccountRepository.findByUsername("staff_prof_test")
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
                .andReturn();

        String createdCode = objectMapper.readTree(createResult.getResponse().getContentAsString())
                .path("data").path("staffCode").asText();
        assertThat(createdCode).matches("^NV-\\d{4}$");
    }

    @Test
    void authMeAndStaffProfileUpdateRefreshesJwtAndAllowsClearingOptionalFields() throws Exception {
        StaffAccount staff = createTestStaff("staff_prof_test", "Staff@123", "STAFF");
        Cookie cookie = loginStaff("staff_prof_test", "Staff@123");

        mockMvc.perform(get("/api/auth/me").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.staffCode").value(staff.getStaffCode()))
                .andExpect(jsonPath("$.data.stationCode").value("ST-HN-01"))
                .andExpect(jsonPath("$.data.stationName").isNotEmpty());

        // Invalid fields -> 400 with fieldErrors
        mockMvc.perform(put("/api/staff/profile")
                        .cookie(cookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "A",
                                  "dob": "31/02/2000",
                                  "phone": "12345",
                                  "email": "not-an-email"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.fullName").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.dob").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.phone").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.email").isNotEmpty());

        // Valid update -> updates DB and refreshes JWT cookie
        MvcResult updateRes = mockMvc.perform(put("/api/staff/profile")
                        .cookie(cookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Nguyễn Minh Quân",
                                  "dob": "12/08/1995",
                                  "phone": "0912345678",
                                  "email": "quan.staff@xanhsm.vn"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.fullName").value("Nguyễn Minh Quân"))
                .andExpect(jsonPath("$.data.dob").value("12/08/1995"))
                .andExpect(jsonPath("$.data.phone").value("0912345678"))
                .andExpect(jsonPath("$.data.email").value("quan.staff@xanhsm.vn"))
                .andReturn();

        Cookie refreshedCookie = extractCookieOrFallback(updateRes, cookie);
        mockMvc.perform(get("/api/auth/me").cookie(refreshedCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Nguyễn Minh Quân"))
                .andExpect(jsonPath("$.data.dob").value("12/08/1995"));

        // Clearing optional fields with blank strings
        mockMvc.perform(put("/api/staff/profile")
                        .cookie(refreshedCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Nguyễn Minh Quân",
                                  "dob": "",
                                  "phone": "   ",
                                  "email": ""
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dob").doesNotExist())
                .andExpect(jsonPath("$.data.phone").doesNotExist())
                .andExpect(jsonPath("$.data.email").doesNotExist());
    }

    @Test
    void changeStaffPasswordVerifiesOldPasswordAndPersistsNewHash() throws Exception {
        createTestStaff("staff_prof_test", "Staff@123", "STAFF");
        Cookie cookie = loginStaff("staff_prof_test", "Staff@123");

        // Wrong old password -> 400
        mockMvc.perform(post("/api/staff/profile/change-password")
                        .cookie(cookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"oldPassword":"WrongPassword","newPassword":"NewStaff@456"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.oldPassword").isNotEmpty());

        // Same password -> 400
        mockMvc.perform(post("/api/staff/profile/change-password")
                        .cookie(cookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"oldPassword":"Staff@123","newPassword":"Staff@123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.newPassword").isNotEmpty());

        // Valid change -> 200 and new password logs in
        mockMvc.perform(post("/api/staff/profile/change-password")
                        .cookie(cookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"oldPassword":"Staff@123","newPassword":"NewStaff@456"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data").value(true));

        loginStaff("staff_prof_test", "NewStaff@456");
    }

    @Test
    void uploadStaffAvatarFallsBackToPostgresWhenR2DisabledAndUploadsToR2WhenEnabled() throws Exception {
        StaffAccount staff = createTestStaff("staff_prof_test", "Staff@123", "STAFF");
        Cookie cookie = loginStaff("staff_prof_test", "Staff@123");

        // R2 disabled -> stores in PostgreSQL avatar_bytes & serves via GET /api/staff/avatar/{id}
        when(avatarStorageService.isEnabled()).thenReturn(false);
        MockMultipartFile file1 = new MockMultipartFile("file", "s1.png", "image/png", createTestPng(300, 300));
        MvcResult fbRes = mockMvc.perform(multipart("/api/staff/profile/avatar").file(file1).cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.avatarUrl").isNotEmpty())
                .andReturn();
        String fbUrl = objectMapper.readTree(fbRes.getResponse().getContentAsString())
                .path("data").path("avatarUrl").asText();
        assertThat(fbUrl).startsWith("/api/staff/avatar/" + staff.getId() + "?v=");

        mockMvc.perform(get("/api/staff/avatar/" + staff.getId()).cookie(cookie))
                .andExpect(status().isOk());

        // R2 enabled -> uploads v1, clears avatarBytes, then v2 and deletes v1
        String url1 = "https://pub-demo.r2.dev/avatars/staff/" + staff.getId() + "/v1.jpg";
        String url2 = "https://pub-demo.r2.dev/avatars/staff/" + staff.getId() + "/v2.jpg";
        when(avatarStorageService.isEnabled()).thenReturn(true);
        when(avatarStorageService.uploadAvatar(eq("avatars/staff/" + staff.getId()), any(byte[].class)))
                .thenReturn(url1, url2);

        mockMvc.perform(multipart("/api/staff/profile/avatar").file(file1).cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.avatarUrl").value(url1));

        MockMultipartFile file2 = new MockMultipartFile("file", "s2.png", "image/png", createTestPng(260, 260));
        mockMvc.perform(multipart("/api/staff/profile/avatar").file(file2).cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatarUrl").value(url2));

        verify(avatarStorageService).deleteByUrl(url1);
    }

    @Test
    void unauthenticatedAccessToStaffProfileReturns401() throws Exception {
        mockMvc.perform(get("/api/staff/profile"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void resolveStationNameAbbrProducesCleanInitialsFromVietnameseStationNames() {
        Station s1 = new Station();
        s1.setName("Trạm Xanh-SM Cầu Giấy");
        s1.setCode("ST-HN-01");
        assertThat(com.xanhsm.service.StaffCardService.resolveStationNameAbbr(s1)).isEqualTo("CG");

        Station s2 = new Station();
        s2.setName("Trạm Xanh-SM Hoàn Kiếm");
        s2.setCode("ST-HN-02");
        assertThat(com.xanhsm.service.StaffCardService.resolveStationNameAbbr(s2)).isEqualTo("HK");

        Station s3 = new Station();
        s3.setName("Trạm Xanh-SM Đống Đa");
        s3.setCode("ST-HN-04");
        assertThat(com.xanhsm.service.StaffCardService.resolveStationNameAbbr(s3)).isEqualTo("DD");

        Station s4 = new Station();
        s4.setName("Trạm Xanh-SM Mỹ Đình");
        s4.setCode("ST-HN-03");
        assertThat(com.xanhsm.service.StaffCardService.resolveStationNameAbbr(s4)).isEqualTo("MD");

        Station s5 = new Station();
        s5.setName("Trạm Xanh-SM Hồ Tây");
        s5.setCode("ST-HN-05");
        assertThat(com.xanhsm.service.StaffCardService.resolveStationNameAbbr(s5)).isEqualTo("HT");
    }

    private StaffAccount createTestStaff(String username, String rawPassword, String role) {
        Station st = stationRepository.findByCode("ST-HN-01").orElseThrow();
        StaffAccount acc = new StaffAccount();
        acc.setUsername(username);
        acc.setStaffCode("NV-9999");
        acc.setPasswordHash(passwordEncoder.encode(rawPassword));
        acc.setFullName("Nhân Viên Test");
        acc.setRole(role);
        acc.setStation(st);
        acc.setActive(true);
        return staffAccountRepository.save(acc);
    }

    private Cookie loginStaff(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn();
        return extractCookieOrFallback(result, null);
    }

    private static Cookie extractCookieOrFallback(MvcResult result, Cookie fallback) {
        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        if (setCookie == null || setCookie.isBlank()) {
            assertThat(fallback).isNotNull();
            return fallback;
        }
        String prefix = JwtCookieFilter.COOKIE_NAME + "=";
        int start = setCookie.indexOf(prefix) + prefix.length();
        int end = setCookie.indexOf(';', start);
        String token = end >= 0 ? setCookie.substring(start, end) : setCookie.substring(start);
        return new Cookie(JwtCookieFilter.COOKIE_NAME, token);
    }

    private static byte[] createTestPng(int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0, 181, 173));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
