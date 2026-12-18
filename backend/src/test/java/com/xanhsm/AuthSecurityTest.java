package com.xanhsm;

import com.xanhsm.common.FieldValidationException;
import com.xanhsm.common.ValidationRules;
import com.xanhsm.config.DemoDataSeeder;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.repository.StaffAccountRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StaffAccountRepository staffAccountRepository;

    @Test
    void loginWithValidAdminSetsHttpOnlyCookieAndMeReturnsAdmin() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Admin@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.username").value("admin"))
                .andExpect(jsonPath("$.data.role").value("ADMIN"))
                .andReturn();

        String setCookie = loginResult.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
                .isNotNull()
                .contains("xanhsm_token=")
                .contains("HttpOnly")
                .contains("Path=/")
                .contains("SameSite=Lax");

        Cookie authCookie = extractTokenCookie(setCookie);

        mockMvc.perform(get("/api/auth/me").cookie(authCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.username").value("admin"))
                .andExpect(jsonPath("$.data.role").value("ADMIN"));

        MvcResult logoutResult = mockMvc.perform(post("/api/auth/logout").cookie(authCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data").value(true))
                .andReturn();

        String clearedCookie = logoutResult.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(clearedCookie)
                .isNotNull()
                .contains("xanhsm_token=")
                .contains("Max-Age=0");
    }

    @Test
    void loginWithWrongPasswordReturns401() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"wrongpass\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void staffCannotAccessAdminEndpointReturns403() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nhanvien\",\"password\":\"Staff@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.role").value("STAFF"))
                .andExpect(jsonPath("$.data.stationId").isNumber())
                .andReturn();

        Cookie staffCookie = extractTokenCookie(loginResult.getResponse().getHeader(HttpHeaders.SET_COOKIE));

        mockMvc.perform(get("/api/admin/staff").cookie(staffCookie))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void unauthenticatedCannotAccessStaffEndpointReturns401() throws Exception {
        mockMvc.perform(get("/api/staff/cards"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").isNotEmpty());

        mockMvc.perform(post("/api/card/reset"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void unauthenticatedCannotUseAdminKioskSideReturns403() throws Exception {
        mockMvc.perform(get("/api/state").header("X-Kiosk-Side", "admin"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.ok").value(false));

        mockMvc.perform(post("/api/card/disconnect").header("X-Kiosk-Side", "admin"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.ok").value(false));

        mockMvc.perform(get("/api/state").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void disabledStaffJwtIsImmediatelyRejectedWith401() throws Exception {
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nhanvien\",\"password\":\"Staff@123\"}"))
                .andExpect(status().isOk())
                .andReturn();

        Cookie staffCookie = extractTokenCookie(loginResult.getResponse().getHeader(HttpHeaders.SET_COOKIE));
        StaffAccount staff = staffAccountRepository.findByUsername("nhanvien").orElseThrow();
        try {
            staff.setActive(false);
            staffAccountRepository.saveAndFlush(staff);

            mockMvc.perform(get("/api/staff/cards").cookie(staffCookie))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(get("/api/auth/me").cookie(staffCookie))
                    .andExpect(status().isUnauthorized());
        } finally {
            staff.setActive(true);
            staffAccountRepository.saveAndFlush(staff);
        }
    }

    @Test
    void demoDataSeederIsRestrictedToDevProfileAndMainConfigHasNoDefaultSecret() throws Exception {
        Profile profile = DemoDataSeeder.class.getAnnotation(Profile.class);
        assertThat(profile).isNotNull();
        assertThat(profile.value()).containsExactly("dev");

        String mainYaml = new ClassPathResource("application.yml")
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(mainYaml).contains("${JWT_SECRET}");
        assertThat(mainYaml).doesNotContain("xanh-sm-dev-jwt-secret-key");
    }

    @Test
    void invalidLoginPayloadReturns400WithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"password\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.fieldErrors.username").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.password").isNotEmpty());
    }

    @Test
    void validationRulesAcceptValidAndRejectInvalidInputs() {
        // Full name: valid Vietnamese name accepted, >64 UTF-8 bytes rejected, digits rejected
        assertThatCode(() -> ValidationRules.validateFullName("Nguyễn Văn Ánh")).doesNotThrowAnyException();
        assertThatThrownBy(() -> ValidationRules.validateFullName("Nguyễn Hoàng Phương Thảo Minh Anh Ngọc Bảo Trâm Quỳnh Như"))
                .isInstanceOf(FieldValidationException.class)
                .hasMessageContaining("Họ tên quá dài để lưu trên thẻ.");
        assertThatThrownBy(() -> ValidationRules.validateFullName("Nguyen Van 123"))
                .isInstanceOf(FieldValidationException.class)
                .hasMessageContaining("Vui lòng nhập họ tên hợp lệ");

        // DOB: real date & age 16..100 accepted; 31/02/2000 & age < 16 rejected
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd/MM/uuuu");
        assertThatCode(() -> ValidationRules.validateDob(LocalDate.now().minusYears(25).format(fmt)))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> ValidationRules.validateDob("31/02/2000"))
                .isInstanceOf(FieldValidationException.class);
        assertThatThrownBy(() -> ValidationRules.validateDob(LocalDate.now().minusYears(10).format(fmt)))
                .isInstanceOf(FieldValidationException.class);

        // ID number: 9 & 12 digits accepted, 10 digits rejected
        assertThatCode(() -> ValidationRules.validateIdNumber("123456789")).doesNotThrowAnyException();
        assertThatCode(() -> ValidationRules.validateIdNumber("001099012345")).doesNotThrowAnyException();
        assertThatThrownBy(() -> ValidationRules.validateIdNumber("1234567890"))
                .isInstanceOf(FieldValidationException.class);

        // Customer code, PIN, PUK, username, password
        assertThatCode(() -> ValidationRules.validateCustomerCode("KH_2026-01")).doesNotThrowAnyException();
        assertThatThrownBy(() -> ValidationRules.validateCustomerCode("ab"))
                .isInstanceOf(FieldValidationException.class);

        assertThatCode(() -> ValidationRules.validatePin("123456")).doesNotThrowAnyException();
        assertThatThrownBy(() -> ValidationRules.validatePin("123"))
                .isInstanceOf(FieldValidationException.class);

        assertThatCode(() -> ValidationRules.validatePuk("12345678")).doesNotThrowAnyException();
        assertThatThrownBy(() -> ValidationRules.validatePuk("1234567"))
                .isInstanceOf(FieldValidationException.class);

        assertThatCode(() -> ValidationRules.validateUsername("nhan_vien.01")).doesNotThrowAnyException();
        assertThatThrownBy(() -> ValidationRules.validateUsername("nv 1"))
                .isInstanceOf(FieldValidationException.class);

        assertThatCode(() -> ValidationRules.validatePassword("Secret1")).doesNotThrowAnyException();
        assertThatThrownBy(() -> ValidationRules.validatePassword("12345"))
                .isInstanceOf(FieldValidationException.class);
    }

    private Cookie extractTokenCookie(String setCookieHeader) {
        assertThat(setCookieHeader).isNotNull();
        String firstPart = setCookieHeader.split(";")[0].trim();
        int eq = firstPart.indexOf('=');
        assertThat(eq).isGreaterThan(0);
        String name = firstPart.substring(0, eq);
        String value = firstPart.substring(eq + 1);
        assertThat(name).isEqualTo("xanhsm_token");
        assertThat(value).isNotBlank();
        return new Cookie(name, value);
    }
}
