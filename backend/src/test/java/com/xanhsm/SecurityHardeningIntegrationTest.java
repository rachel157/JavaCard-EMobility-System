package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.AuthAuditLog;
import com.xanhsm.entity.Battery;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.entity.WalletTransaction;
import com.xanhsm.repository.AuthAuditLogRepository;
import com.xanhsm.repository.BatteryRepository;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import com.xanhsm.security.LoginThrottleService;
import com.xanhsm.service.CardGatewayService;
import com.xanhsm.service.KioskService;
import com.xanhsm.service.ReconciliationService;
import com.xanhsm.support.DefaultClientHeadersCustomizer;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kiểm thử tấn công cho PART B1 (B1-1 … B1-15). Mỗi test chứng minh một hướng tấn công đã bị chặn.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityHardeningIntegrationTest {

    private static final List<String> PROBE_USERS = List.of("probe_staff", "probe_admin", "probe_hk");

    @Autowired private MockMvc mockMvc;
    @Autowired private WebApplicationContext wac;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter springSecurityFilterChain;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private CardGatewayService cardGatewayService;
    @Autowired private StaffAccountRepository staffAccountRepository;
    @Autowired private StationRepository stationRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private CardRepository cardRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private BatteryRepository batteryRepository;
    @Autowired private RentalSessionRepository rentalSessionRepository;
    @Autowired private CardAuditLogRepository cardAuditLogRepository;
    @Autowired private AuthAuditLogRepository authAuditLogRepository;
    @Autowired private WalletTransactionRepository walletTransactionRepository;
    @Autowired private LoginThrottleService loginThrottleService;
    @Autowired private ReconciliationService reconciliationService;
    @Autowired private PasswordEncoder passwordEncoder;

    /** MockMvc "trần" — KHÔNG tự gắn X-Kiosk-Key / X-Requested-With như client hợp lệ. */
    private MockMvc raw;

    @BeforeEach
    void setUp() {
        raw = MockMvcBuilders.webAppContextSetup(wac).addFilters(springSecurityFilterChain).build();
        resetFleet();
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        resetFleet();
        cleanDatabase();
        for (String u : PROBE_USERS) {
            staffAccountRepository.findByUsername(u).ifPresent(staffAccountRepository::delete);
        }
        loginThrottleService.useClock(Clock.systemUTC());
        loginThrottleService.resetAll();
    }

    // ------------------------------------------------------------------ B1-1 Kiosk device key

    @Test
    void kioskEndpointsRequireDeviceKey() throws Exception {
        raw.perform(get("/api/state"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.ok").value(false));
        raw.perform(get("/api/state").header("X-Kiosk-Key", "wrong-key-wrong-key"))
                .andExpect(status().isUnauthorized());
        raw.perform(post("/api/rental/rent").header("X-Requested-With", "XanhSM")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"vehicleId\":\"EV-HN-001\"}"))
                .andExpect(status().isUnauthorized());
        raw.perform(get("/api/state").header("X-Kiosk-Key", DefaultClientHeadersCustomizer.TEST_KIOSK_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
    }

    // ------------------------------------------------------------------ B1-2 PII minimisation

    @Test
    void customerSideStateHidesOwnerNamesAndRenterIdentity() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String uid = issueCardViaStaff(staff, "Nguyễn Văn Bí Mật", "001098123001");
        // Thuê xe để có thông tin người thuê trong đội xe
        prepareWalletAndRent(staff, uid);
        // Chủ thẻ đăng xuất PIN: người kế tiếp đứng ở Kiosk không được thấy tên chủ thẻ/người thuê
        mockMvc.perform(post("/api/pin/logout").header("X-Kiosk-Side", "customer")).andExpect(status().isOk());

        String customerBody = mockMvc.perform(get("/api/state").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(customerBody).doesNotContain("Bí Mật").doesNotContain("rentedByName").doesNotContain("rentedByUid");
        JsonNode sims = objectMapper.readTree(customerBody).path("data").path("simCards");
        boolean sawMasked = false;
        for (JsonNode sim : sims) {
            if (!sim.path("cardUid").asText().isEmpty()) {
                assertThat(sim.path("cardUid").asText()).contains("****").isNotEqualTo(uid);
                assertThat(sim.path("label").asText()).doesNotContain(uid);
                sawMasked = true;
            }
        }
        assertThat(sawMasked).isTrue();

        // Phía nhân viên (đã xác thực) vẫn thấy đầy đủ
        String staffBody = mockMvc.perform(get("/api/state").header("X-Kiosk-Side", "admin").cookie(staff))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(staffBody).contains("rentedByName").contains(uid);
    }

    // ------------------------------------------------------------------ B1-3 Login hardening

    @Test
    void sixthWrongLoginIsThrottledWith429AndUnlocksAfterFiveMinutes() throws Exception {
        createStaff("probe_staff", "Probe@1234", "STAFF", station("ST-HN-01"), true);
        MutableClock clock = new MutableClock(Instant.parse("2026-12-24T08:00:00Z"));
        loginThrottleService.useClock(clock);
        String ip = "203.0.113.7";

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(loginRequest("probe_staff", "WrongPass" + i).header("X-Forwarded-For", ip))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error").value("Tên đăng nhập hoặc mật khẩu không chính xác."));
        }
        // Lần thứ 6 — kể cả đúng mật khẩu — bị chặn 429
        mockMvc.perform(loginRequest("probe_staff", "Probe@1234").header("X-Forwarded-For", ip))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.startsWith(LoginThrottleService.MSG_LOCKED_PREFIX)));
        // Khóa theo IP: tài khoản khác từ cùng IP cũng bị chặn
        mockMvc.perform(loginRequest("admin", "Admin@123").header("X-Forwarded-For", ip))
                .andExpect(status().isTooManyRequests());
        // Khóa theo username: IP khác vẫn bị chặn với tài khoản này
        mockMvc.perform(loginRequest("probe_staff", "Probe@1234").header("X-Forwarded-For", "198.51.100.9"))
                .andExpect(status().isTooManyRequests());

        clock.advance(Duration.ofMinutes(6));
        mockMvc.perform(loginRequest("probe_staff", "Probe@1234").header("X-Forwarded-For", ip))
                .andExpect(status().isOk());

        List<AuthAuditLog> audit = authAuditLogRepository.findByIdentifierOrderByIdDesc("probe_staff");
        assertThat(audit).extracting(AuthAuditLog::getAction)
                .contains("LOGIN_FAILED", "LOGIN_THROTTLED", "LOGIN_SUCCESS");
    }

    @Test
    void lockedAccountStateIsOnlyRevealedAfterCorrectPassword() throws Exception {
        createStaff("probe_staff", "Probe@1234", "STAFF", station("ST-HN-01"), false);
        mockMvc.perform(loginRequest("probe_staff", "totally-wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Tên đăng nhập hoặc mật khẩu không chính xác."));
        mockMvc.perform(loginRequest("probe_staff", "Probe@1234"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Tài khoản đã bị khóa."));
    }

    @Test
    void customerPasswordPolicyRequiresEightCharsWithLetterAndDigit() throws Exception {
        for (String weak : List.of("abc123", "abcdefgh", "12345678")) {
            mockMvc.perform(post("/api/customer-auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"fullName\":\"Trần Mật Khẩu\",\"dob\":\"20/05/1998\",\"idNumber\":\"001098777001\","
                                    + "\"phone\":\"0911000001\",\"password\":\"" + weak + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.password").isNotEmpty());
        }
    }

    // ------------------------------------------------------------------ B1-4 JWT revocation & DB reload

    @Test
    void staleRoleTokenIsRejectedAfterDemotionAndOldTokenAfterLogout() throws Exception {
        StaffAccount probeAdmin = createStaff("probe_admin", "Probe@1234", "ADMIN", null, true);
        Cookie adminToken = login("probe_admin", "Probe@1234");
        mockMvc.perform(get("/api/admin/staff").cookie(adminToken)).andExpect(status().isOk());

        // Hạ quyền trực tiếp trong DB (không tăng token_version): quyền phải đọc lại từ DB -> 403
        probeAdmin = staffAccountRepository.findById(probeAdmin.getId()).orElseThrow();
        probeAdmin.setRole("STAFF");
        probeAdmin.setStation(station("ST-HN-01"));
        staffAccountRepository.save(probeAdmin);
        mockMvc.perform(get("/api/admin/staff").cookie(adminToken)).andExpect(status().isForbidden());

        // Đổi trạm qua API quản trị -> token_version tăng -> token cũ bị từ chối hoàn toàn (401)
        Cookie realAdmin = login("admin", "Admin@123");
        mockMvc.perform(put("/api/admin/staff/" + probeAdmin.getId())
                        .cookie(realAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Nhân Viên Thử\",\"role\":\"STAFF\",\"stationId\":" + station("ST-HN-02").getId() + "}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/staff/cards").cookie(adminToken)).andExpect(status().isUnauthorized());

        // Đăng xuất thu hồi token ở mọi nơi
        Cookie staffToken = login("probe_admin", "Probe@1234");
        mockMvc.perform(get("/api/staff/cards").cookie(staffToken)).andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/logout").cookie(staffToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/staff/cards").cookie(staffToken)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").cookie(staffToken)).andExpect(status().isUnauthorized());
    }

    @Test
    void passwordChangeRevokesOldTokensButReissuesCurrentSessionAndCookieIsSecure() throws Exception {
        createStaff("probe_staff", "Probe@1234", "STAFF", station("ST-HN-01"), true);
        MvcResult loginRes = mockMvc.perform(loginRequest("probe_staff", "Probe@1234"))
                .andExpect(status().isOk()).andReturn();
        String setCookie = loginRes.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).contains("HttpOnly").contains("SameSite=Lax").contains("Secure");
        Cookie oldToken = loginRes.getResponse().getCookie("xanhsm_token");
        Cookie otherDevice = login("probe_staff", "Probe@1234");

        MvcResult changed = mockMvc.perform(post("/api/staff/profile/change-password")
                        .cookie(oldToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"Probe@1234\",\"newPassword\":\"Probe@5678\"}"))
                .andExpect(status().isOk()).andReturn();
        Cookie reissued = changed.getResponse().getCookie("xanhsm_token");
        assertThat(reissued).isNotNull();

        mockMvc.perform(get("/api/staff/cards").cookie(otherDevice)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/staff/cards").cookie(oldToken)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/staff/cards").cookie(reissued)).andExpect(status().isOk());
    }

    @Test
    void customerTokenIsRevokedOnLogout() throws Exception {
        MvcResult reg = mockMvc.perform(post("/api/customer-auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Lê Đăng Xuất\",\"dob\":\"20/05/1998\",\"idNumber\":\"001098777002\","
                                + "\"phone\":\"0911000002\",\"password\":\"Customer@123\"}"))
                .andExpect(status().isOk()).andReturn();
        Cookie token = reg.getResponse().getCookie("xanhsm_customer_token");
        mockMvc.perform(get("/api/customer/me").cookie(token)).andExpect(status().isOk());
        mockMvc.perform(post("/api/customer-auth/logout").cookie(token)).andExpect(status().isOk());
        mockMvc.perform(get("/api/customer/me").cookie(token)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ B1-5 CSRF header

    @Test
    void stateChangingRequestWithoutRequestedWithHeaderIsRejected() throws Exception {
        raw.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Admin@123\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.ok").value(false));
        raw.perform(post("/api/auth/login").header("X-Requested-With", "XMLHttpRequest")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Admin@123\"}"))
                .andExpect(status().isForbidden());
        Cookie admin = login("admin", "Admin@123");
        raw.perform(post("/api/admin/stations").cookie(admin).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        // GET không bị ảnh hưởng
        raw.perform(get("/api/auth/me").cookie(admin)).andExpect(status().isOk());
        raw.perform(post("/api/auth/login").header("X-Requested-With", "XanhSM")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Admin@123\"}"))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ B1-6 Station consistency

    @Test
    void crossStationRentIsRejectedAndReturnMovesVehicleToKioskStation() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String uid = issueCardViaStaff(staff, "Phạm Trạm Khác", "001098123002");
        topUp(staff, 50_000);
        moveCardToKioskAndLogin(uid, staff);

        Station other = station("ST-HN-02");
        Vehicle ev2 = vehicleRepository.findById("EV-HN-002").orElseThrow();
        ev2.setStation(other);
        vehicleRepository.save(ev2);

        mockMvc.perform(post("/api/rental/rent").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"vehicleId\":\"EV-HN-002\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("không thuộc trạm")));
        assertThat(cardGatewayService.getRentalState("customer").get("renting")).isEqualTo(false);
        assertThat(vehicleRepository.findById("EV-HN-002").orElseThrow().getStatus()).isEqualTo("AVAILABLE");

        // Thuê hợp lệ tại ST-HN-01, sau đó DB ghi nhận xe "ở" trạm khác — trả xe tại Kiosk phải kéo xe & pin về trạm Kiosk
        mockMvc.perform(post("/api/rental/rent").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"vehicleId\":\"EV-HN-001\"}"))
                .andExpect(status().isOk());
        Vehicle ev1 = vehicleRepository.findById("EV-HN-001").orElseThrow();
        ev1.setStation(other);
        vehicleRepository.save(ev1);
        batteryRepository.findById(ev1.getBatterySerial()).ifPresent(b -> {
            b.setStation(other);
            batteryRepository.save(b);
        });

        mockMvc.perform(post("/api/rental/return").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dockLocked\":true,\"dockBatterySerial\":\"" + ev1.getBatterySerial() + "\"}"))
                .andExpect(status().isOk());
        Station kiosk = station("ST-HN-01");
        Vehicle returned = vehicleRepository.findById("EV-HN-001").orElseThrow();
        assertThat(returned.getStation().getId()).isEqualTo(kiosk.getId());
        assertThat(batteryRepository.findById(returned.getBatterySerial()).orElseThrow().getStation().getId())
                .isEqualTo(kiosk.getId());
        assertThat(rentalSessionRepository.findAllByOrderByCheckoutAtDesc().get(0).getEndStationId()).isEqualTo(kiosk.getId());
    }

    // ------------------------------------------------------------------ B1-7 Staff scope bypass

    @Test
    void staffCannotChangeTierTopUpOrOverwriteUnregisteredCard() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        cardGatewayService.connect("admin", null);
        cardGatewayService.issueCard("admin", 0, null, "Thẻ Ma");

        mockMvc.perform(post("/api/staff/tier").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tier\":2}"))
                .andExpect(status().isNotFound());
        assertThat(cardGatewayService.getCardStatus("admin").get("tier")).isEqualTo(0);

        mockMvc.perform(post("/api/staff/topup").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":10000}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/staff/cards/overwrite").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Người Chiếm Thẻ\",\"dob\":\"01/01/1990\",\"idNumber\":\"001090004321\",\"tier\":2}"))
                .andExpect(status().isForbidden());

        // ADMIN toàn hệ thống được phép ghi đè thẻ không rõ nguồn gốc
        Cookie admin = login("admin", "Admin@123");
        mockMvc.perform(post("/api/staff/cards/overwrite").cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Chủ Thẻ Mới\",\"dob\":\"01/01/1990\",\"idNumber\":\"001090004322\",\"tier\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.issuedActivationCodeOnce").isNotEmpty());
    }

    @Test
    void staffOfAnotherStationCannotTouchCard() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        issueCardViaStaff(staff, "Hoàng Trạm Một", "001098123003");
        createStaff("probe_hk", "Probe@1234", "STAFF", station("ST-HN-02"), true);
        Cookie otherStation = login("probe_hk", "Probe@1234");

        mockMvc.perform(post("/api/staff/tier").cookie(otherStation)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tier\":2}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/staff/topup").cookie(otherStation)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":10000}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/staff/unblock").cookie(otherStation)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"puk\":\"12345678\"}"))
                .andExpect(status().isForbidden());
        // B2: GET_BALANCE cần PIN khách -> phía quầy không đọc được ví trên chip; dùng bản sao CSDL (từ biên lai đã ký)
        assertThat(cardGatewayService.getCardStatus("admin").get("walletReadable")).isEqualTo(false);
        assertThat(adminWalletMirror()).isEqualTo(0L);
    }

    // ------------------------------------------------------------------ B1-8 Fail closed on missing public key

    @Test
    void valueOperationsAreRefusedForCardWithoutPublicKey() throws Exception {
        cardGatewayService.connect("customer", null);
        String uid = cardGatewayService.issueCard("customer", 0, null, "Không Khóa");
        Customer c = new Customer();
        c.setCustomerCode("KH-NOKEY");
        c.setFullName("Không Khóa");
        c.setDob("01/01/1995");
        c.setIdNumber("001095005555");
        c = customerRepository.save(c);
        Card card = new Card();
        card.setCardUid(uid);
        card.setCustomer(c);
        card.setStation(station("ST-HN-01"));
        card.setPukCode("x");
        card.setStatus("ACTIVE");
        cardRepository.save(card);
        cardGatewayService.topUp("customer", 50_000L, Instant.now().getEpochSecond(), CardGatewayService.generateNonce8());
        cardGatewayService.createPin("customer", "123456");
        cardGatewayService.verifyPin("customer", "123456");

        mockMvc.perform(post("/api/rental/rent").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"vehicleId\":\"EV-HN-001\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(KioskService.ERR_NO_PUBLIC_KEY));
        mockMvc.perform(post("/api/rental/redeem-points").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"points\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(KioskService.ERR_NO_PUBLIC_KEY));
        assertThat(cardGatewayService.getRentalState("customer").get("renting")).isEqualTo(false);
        assertThat(walletTransactionRepository.findByCardUidOrderByIdAsc(uid)).isEmpty();
    }

    // ------------------------------------------------------------------ B1-9 Chip-then-DB reconciliation & Pre-topup card auth

    @Test
    void chipCommittedTopUpWithUnverifiableReceiptIsRecordedForReconciliationAndCardLocked() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String uid = issueCardViaStaff(staff, "Đỗ Đối Soát", "001098123004");

        // 1. Thẻ giả / khóa công khai không khớp chip bị chặn TRƯỚC khi gửi INS_TOPUP (không khóa/đầu độc DB thẻ thật)
        Card card = cardRepository.findByCardUid(uid).orElseThrow();
        String genuinePubKey = card.getPublicKey();
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(1024);
        card.setPublicKey(Base64.getEncoder().encodeToString(kpg.generateKeyPair().getPublic().getEncoded()));
        cardRepository.save(card);

        mockMvc.perform(post("/api/staff/topup").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":20000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));

        assertThat(walletTransactionRepository.findByCardUidOrderByIdAsc(uid)).isEmpty();
        Card untouched = cardRepository.findByCardUid(uid).orElseThrow();
        assertThat(untouched.getStatus()).isEqualTo("ACTIVE");
        assertThat(untouched.getWalletBalance()).isEqualTo(0L);
        assertThat(untouched.getTxCounter()).isEqualTo(0L);

        // Khôi phục khóa thật để kiểm tra đối soát B1-9 cho cả 2 nhánh: chưa xác thực vs đã xác thực biên lai
        untouched.setPublicKey(genuinePubKey);
        cardRepository.save(untouched);

        // 2a. Biên lai chưa xác thực chữ ký -> khóa thẻ + PENDING_RECONCILIATION, KHÔNG ghi đè số dư DB
        reconciliationService.recordPending(
                new ReconciliationService.ChipCommit(uid, "TOPUP", 999L, 20000L, 0L, 99_000_000L, null,
                        Instant.now(), "0102030405060708", "ZmFrZQ==", station("ST-HN-01").getId(), null, "STAFF"),
                "Biên lai chưa xác thực", false);
        Card afterUnverified = cardRepository.findByCardUid(uid).orElseThrow();
        assertThat(afterUnverified.getStatus()).isEqualTo("LOCKED");
        assertThat(afterUnverified.getWalletBalance()).isEqualTo(0L);
        assertThat(afterUnverified.getTxCounter()).isEqualTo(0L);

        // 2b. Biên lai đã xác thực chữ ký RSA nhưng DB lỗi rollback -> khóa thẻ + phản chiếu số dư đã xác thực
        reconciliationService.recordPending(
                new ReconciliationService.ChipCommit(uid, "TOPUP", 1L, 20000L, 0L, 20000L, null,
                        Instant.now(), "0102030405060709", "dmVyaWZpZWQ=", station("ST-HN-01").getId(), null, "STAFF"),
                "Lỗi ghi CSDL sau khi xác thực biên lai", true);

        List<WalletTransaction> txs = walletTransactionRepository.findByCardUidOrderByIdAsc(uid);
        assertThat(txs).hasSize(2);
        assertThat(txs.get(0).getStatus()).isEqualTo(ReconciliationService.STATUS_PENDING);
        assertThat(txs.get(0).isSignatureVerified()).isFalse();
        assertThat(txs.get(1).getStatus()).isEqualTo(ReconciliationService.STATUS_PENDING);
        assertThat(txs.get(1).isSignatureVerified()).isTrue();
        assertThat(txs.get(1).getAmount()).isEqualTo(20000);
        Card reloaded = cardRepository.findByCardUid(uid).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("LOCKED");
        assertThat(reloaded.getWalletBalance()).isEqualTo(20000L);
        assertThat(reloaded.getTxCounter()).isEqualTo(1L);
        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .extracting(CardAuditLog::getAction).contains("RECONCILIATION_REQUIRED");
    }

    // ------------------------------------------------------------------ B1-10 Battery swap anti-fraud

    @Test
    void batterySwapRejectsUnknownSerialInflatedSocAndRewardFarming() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String uid = issueCardViaStaff(staff, "Vũ Đổi Pin", "001098123005");
        prepareWalletAndRent(staff, uid);

        mockMvc.perform(post("/api/rental/swap-battery").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-2026-0001\",\"newBatterySerial\":\"BAT-GHOST-999\",\"returnedSoc\":50}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.newBatterySerial").isNotEmpty());
        assertThat(batteryRepository.findById("BAT-GHOST-999")).isEmpty();

        mockMvc.perform(post("/api/rental/swap-battery").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-2026-0001\",\"newBatterySerial\":\"BAT-CAB-0001\",\"returnedSoc\":99}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.returnedSoc").isNotEmpty());
        assertThat(cardGatewayService.getRentalState("customer").get("batterySerial")).isEqualTo("BAT-2026-0001");

        mockMvc.perform(post("/api/rental/swap-battery").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-2026-0001\",\"newBatterySerial\":\"BAT-CAB-0001\",\"returnedSoc\":50}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.earnedPoints").value(10));

        // Đổi pin lần 2 trong vòng 5 phút -> 429, chip không đổi
        mockMvc.perform(post("/api/rental/swap-battery").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldBatterySerial\":\"BAT-CAB-0001\",\"newBatterySerial\":\"BAT-CAB-0002\",\"returnedSoc\":40}"))
                .andExpect(status().isTooManyRequests());
        assertThat(cardGatewayService.getRentalState("customer").get("batterySerial")).isEqualTo("BAT-CAB-0001");
        assertThat(cardGatewayService.getCardStatus("customer").get("ecoPoints")).isEqualTo(10L);
    }

    // ------------------------------------------------------------------ B1-11 Activation code

    @Test
    void appActivationRequiresSingleUseActivationCode() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        MvcResult issued = issueCardViaStaffRaw(staff, "Mai Kích Hoạt", "001098123006");
        JsonNode data = objectMapper.readTree(issued.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        String code = data.path("issuedActivationCodeOnce").asText();
        String customerCode = data.path("issued").path("customerId").asText();
        assertThat(code).hasSizeGreaterThanOrEqualTo(8);
        Customer stored = customerRepository.findByCustomerCode(customerCode).orElseThrow();
        assertThat(stored.getActivationCodeHash()).startsWith("$2a$12$").doesNotContain(code);

        String base = "{\"customerCode\":\"" + customerCode + "\",\"idNumber\":\"001098123006\",\"phone\":\"0911000006\","
                + "\"password\":\"Activate123\"";
        // Không có mã
        mockMvc.perform(post("/api/customer-auth/activate").contentType(MediaType.APPLICATION_JSON).content(base + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.activationCode").isNotEmpty());
        // Sai mã
        mockMvc.perform(post("/api/customer-auth/activate").contentType(MediaType.APPLICATION_JSON)
                        .content(base + ",\"activationCode\":\"ZZZZZZZZZZ\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.activationCode").isNotEmpty());
        // Đúng mã
        mockMvc.perform(post("/api/customer-auth/activate").contentType(MediaType.APPLICATION_JSON)
                        .content(base + ",\"activationCode\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerCode").value(customerCode));
        // Dùng lại mã -> từ chối
        mockMvc.perform(post("/api/customer-auth/activate").contentType(MediaType.APPLICATION_JSON)
                        .content(base.replace("0911000006", "0911000007") + ",\"activationCode\":\"" + code + "\"}"))
                .andExpect(status().isBadRequest());
        assertThat(customerRepository.findByCustomerCode(customerCode).orElseThrow().getActivationCodeHash()).isNull();
    }

    @Test
    void activationBruteForceIsThrottled() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        MvcResult issued = issueCardViaStaffRaw(staff, "Mai Dò Mã", "001098123007");
        JsonNode data = objectMapper.readTree(issued.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        String code = data.path("issuedActivationCodeOnce").asText();
        String customerCode = data.path("issued").path("customerId").asText();
        String body = "{\"customerCode\":\"" + customerCode + "\",\"idNumber\":\"001098123007\",\"phone\":\"0911000008\","
                + "\"password\":\"Activate123\",\"activationCode\":\"%s\"}";
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/customer-auth/activate").header("X-Forwarded-For", "192.0.2." + (10 + i))
                            .contentType(MediaType.APPLICATION_JSON).content(String.format(body, "WRONGCODE" + i)))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/api/customer-auth/activate").header("X-Forwarded-For", "192.0.2.99")
                        .contentType(MediaType.APPLICATION_JSON).content(String.format(body, code)))
                .andExpect(status().isTooManyRequests());
    }

    // ------------------------------------------------------------------ B1-12 Secrets

    @Test
    void pukIsHashedWithBcryptCost12() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String uid = issueCardViaStaff(staff, "Lý Mã Puk", "001098123008");
        assertThat(cardRepository.findByCardUid(uid).orElseThrow().getPukCode()).startsWith("$2a$12$");
    }

    // ------------------------------------------------------------------ B1-14 Top-up limits

    @Test
    void staffTopUpLimitsPerTransactionAndPerDayAreEnforced() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String uid = issueCardViaStaff(staff, "Trịnh Hạn Mức", "001098123009");

        mockMvc.perform(post("/api/staff/topup").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":5001000}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("hạn mức")));
        for (int i = 0; i < 4; i++) {
            topUp(staff, 5_000_000);
        }
        mockMvc.perform(post("/api/staff/topup").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1000}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("trong ngày")));
        // B2: GET_BALANCE cần PIN khách -> phía quầy không đọc được ví trên chip; dùng bản sao CSDL (từ biên lai đã ký)
        assertThat(cardGatewayService.getCardStatus("admin").get("walletReadable")).isEqualTo(false);
        assertThat(adminWalletMirror()).isEqualTo(20_000_000L);
        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .extracting(CardAuditLog::getAction).contains("TOPUP_LIMIT_EXCEEDED");

        // ADMIN vẫn nạp được tới 50.000.000₫/lần (vượt hạn mức nhân viên)
        Cookie admin = login("admin", "Admin@123");
        topUp(admin, 10_000_000);
        assertThat(cardRepository.findByCardUid(uid).orElseThrow().getWalletBalance()).isEqualTo(30_000_000L);
    }

    // ------------------------------------------------------------------ B1-15 Staff avatar access

    @Test
    void staffAvatarIsOnlyVisibleToSelfOrAdmin() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        Long adminId = staffAccountRepository.findByUsername("admin").orElseThrow().getId();
        Long staffId = staffAccountRepository.findByUsername("nhanvien").orElseThrow().getId();
        mockMvc.perform(get("/api/staff/avatar/" + adminId).cookie(staff)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/staff/avatar/" + staffId).cookie(staff)).andExpect(status().isNotFound());
        Cookie admin = login("admin", "Admin@123");
        mockMvc.perform(get("/api/staff/avatar/" + staffId).cookie(admin)).andExpect(status().isNotFound());
        raw.perform(get("/api/staff/avatar/" + staffId)).andExpect(status().isUnauthorized());
    }

    // ================================================================== helpers

    private void prepareWalletAndRent(Cookie staff, String uid) throws Exception {
        // chuyển thẻ về quầy để nạp tiền rồi đưa lại Kiosk
        mockMvc.perform(post("/api/card/disconnect").header("X-Kiosk-Side", "customer")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim").cookie(staff).header("X-Kiosk-Side", "admin")
                .contentType(MediaType.APPLICATION_JSON).content("{\"cardUid\":\"" + uid + "\"}")).andExpect(status().isOk());
        topUp(staff, 50_000);
        moveCardToKioskAndLogin(uid, staff);
        mockMvc.perform(post("/api/rental/rent").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"vehicleId\":\"EV-HN-001\",\"batterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isOk());
    }

    private void moveCardToKioskAndLogin(String uid, Cookie staff) throws Exception {
        mockMvc.perform(post("/api/card/disconnect").cookie(staff).header("X-Kiosk-Side", "admin")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim").header("X-Kiosk-Side", "customer")
                .contentType(MediaType.APPLICATION_JSON).content("{\"cardUid\":\"" + uid + "\"}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").header("X-Kiosk-Side", "customer")).andExpect(status().isOk());
        if (!Boolean.TRUE.equals(cardGatewayService.getCardStatus("customer").get("hasPin"))) {
            mockMvc.perform(post("/api/pin/create").header("X-Kiosk-Side", "customer")
                    .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"123456\"}")).andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"123456\"}")).andExpect(status().isOk());
    }

    private void topUp(Cookie actor, long amount) throws Exception {
        mockMvc.perform(post("/api/staff/topup").cookie(actor)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":" + amount + "}"))
                .andExpect(status().isOk());
    }

    private String issueCardViaStaff(Cookie staff, String fullName, String idNumber) throws Exception {
        MvcResult res = issueCardViaStaffRaw(staff, fullName, idNumber);
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();
    }

    private MvcResult issueCardViaStaffRaw(Cookie staff, String fullName, String idNumber) throws Exception {
        mockMvc.perform(post("/api/card/reset").cookie(staff).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        return mockMvc.perform(post("/api/staff/issue").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"" + fullName + "\",\"dob\":\"10/10/1998\",\"idNumber\":\"" + idNumber + "\",\"tier\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.issuedPukOnce").isNotEmpty())
                .andReturn();
    }

    private MockHttpServletRequestBuilder loginRequest(String username, String password) {
        return post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(loginRequest(username, password))
                .andExpect(status().isOk())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie("xanhsm_token");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private StaffAccount createStaff(String username, String password, String role, Station station, boolean active) {
        StaffAccount acc = new StaffAccount();
        acc.setUsername(username);
        acc.setStaffCode("PRB-" + username.substring(Math.max(0, username.length() - 8)));
        acc.setPasswordHash(passwordEncoder.encode(password));
        acc.setFullName("Nhân Viên Thử");
        acc.setRole(role);
        acc.setStation(station);
        acc.setActive(active);
        return staffAccountRepository.save(acc);
    }

    private Station station(String code) {
        return stationRepository.findByCode(code).orElseThrow();
    }

    private void cleanDatabase() {
        cardGatewayService.resetAllForTests();
        walletTransactionRepository.deleteAll();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        authAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
    }

    private void resetFleet() {
        Station home = station("ST-HN-01");
        for (Vehicle v : vehicleRepository.findAll()) {
            if (v.getVehicleId().startsWith("EV-HN-00") && Integer.parseInt(v.getVehicleId().substring(8)) <= 4) {
                v.setStation(home);
            }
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
            b.setStation(home);
            b.setStatus("IN_USE");
            b.setVehicleId("EV-HN-001");
            b.setSoc((short) 96);
            b.setCycleCount(0);
            batteryRepository.save(b);
        });
        for (String serial : List.of("BAT-CAB-0001", "BAT-CAB-0002")) {
            batteryRepository.findById(serial).ifPresent(b -> {
                b.setStation(home);
                b.setStatus("AVAILABLE");
                b.setVehicleId(null);
                b.setSoc((short) 100);
                b.setCycleCount(0);
                batteryRepository.save(b);
            });
        }
    }

    /** Đồng hồ điều khiển được cho kiểm thử khóa đăng nhập. */
    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private long adminWalletMirror() {
        String uid = String.valueOf(cardGatewayService.getCardStatus("admin").get("cardUid"));
        return cardRepository.findByCardUid(uid).orElseThrow().getWalletBalance();
    }
}
