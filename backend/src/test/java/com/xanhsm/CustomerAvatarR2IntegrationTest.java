package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.common.AvatarStorageException;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.security.JwtCookieFilter;
import com.xanhsm.service.AvatarStorageService;
import com.xanhsm.service.CardGatewayService;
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
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CustomerAvatarR2IntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardAuditLogRepository cardAuditLogRepository;

    @Autowired
    private RentalSessionRepository rentalSessionRepository;

    @Autowired
    private StationRepository stationRepository;

    @Autowired
    private StaffAccountRepository staffAccountRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private CardGatewayService cardGatewayService;

    @MockBean
    private AvatarStorageService avatarStorageService;

    @BeforeEach
    void resetState() {
        Mockito.reset(avatarStorageService);
        cardGatewayService.resetAllForTests();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
        staffAccountRepository.findByUsername("nhanvien_hk_av").ifPresent(staffAccountRepository::delete);
    }

    @AfterEach
    void cleanupExtraStaff() {
        staffAccountRepository.findByUsername("nhanvien_hk_av").ifPresent(staffAccountRepository::delete);
    }

    @Test
    void customerAppUploadWithR2EnabledUploadsToR2SavesChipBytesAndDeletesOldUrl() throws Exception {
        Customer customer = createCustomerWithPassword("0911223344", "Pass@123", "KH-R2-01", "001098000111");
        Cookie cookie = loginCustomer("0911223344", "Pass@123");

        String url1 = "https://pub-demo.r2.dev/avatars/customers/" + customer.getId() + "/v1.jpg";
        String url2 = "https://pub-demo.r2.dev/avatars/customers/" + customer.getId() + "/v2.jpg";
        when(avatarStorageService.isEnabled()).thenReturn(true);
        when(avatarStorageService.uploadAvatar(eq("avatars/customers/" + customer.getId()), any(byte[].class)))
                .thenReturn(url1, url2);

        MockMultipartFile file1 = new MockMultipartFile("file", "a.png", "image/png", createTestPng(300, 300));
        mockMvc.perform(multipart("/api/customer/avatar").file(file1).cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.profile.hasAvatar").value(true))
                .andExpect(jsonPath("$.data.profile.avatarUrl").value(url1));

        Customer afterFirst = customerRepository.findById(customer.getId()).orElseThrow();
        assertThat(afterFirst.getAvatarUrl()).isEqualTo(url1);
        assertThat(afterFirst.getAvatarBytes()).isNotEmpty();

        MockMultipartFile file2 = new MockMultipartFile("file", "b.png", "image/png", createTestPng(250, 250));
        mockMvc.perform(multipart("/api/customer/avatar").file(file2).cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profile.avatarUrl").value(url2));

        verify(avatarStorageService).deleteByUrl(url1);
    }

    @Test
    void customerAppUploadWithR2DisabledSavesChipBytesAndClearsStaleAvatarUrl() throws Exception {
        Customer customer = createCustomerWithPassword("0911223355", "Pass@123", "KH-R2-02", "001098000222");
        customer.setAvatarUrl("https://pub-demo.r2.dev/avatars/customers/stale.jpg");
        customerRepository.save(customer);
        Cookie cookie = loginCustomer("0911223355", "Pass@123");

        when(avatarStorageService.isEnabled()).thenReturn(false);

        MockMultipartFile file = new MockMultipartFile("file", "local.png", "image/png", createTestPng(240, 240));
        mockMvc.perform(multipart("/api/customer/avatar").file(file).cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profile.hasAvatar").value(true))
                .andExpect(jsonPath("$.data.profile.avatarUrl").doesNotExist());

        Customer reloaded = customerRepository.findById(customer.getId()).orElseThrow();
        assertThat(reloaded.getAvatarUrl()).isNull();
        assertThat(reloaded.getAvatarBytes()).isNotEmpty();

        mockMvc.perform(get("/api/customer/avatar").cookie(cookie))
                .andExpect(status().isOk());
    }

    @Test
    void kioskUploadDualWritesR2AndChipAndFailsFast503WhenR2Fails() throws Exception {
        mockMvc.perform(post("/api/card/connect")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));

        String puk = "87654321";
        String cardUid = cardGatewayService.issueCard("customer", 0, null, "Nguyễn Văn R2");
        Station station = stationRepository.findByCode("ST-HN-01").orElseThrow();

        Customer customer = createCustomerWithPassword("0911223366", "Pass@123", "KH-R2-03", "001098000333");
        Card card = new Card();
        card.setCardUid(cardUid);
        card.setCustomer(customer);
        card.setStation(station);
        card.setTier((short) 0);
        card.setPukCode(puk);
        card.setHasPin(false);
        card.setPinLocked(false);
        card.setPinTries((short) 3);
        card.setHasAvatar(false);
        card.setStatus("ACTIVE");
        // R2-4: thao tác thẻ tại Kiosk yêu cầu thẻ có khóa công khai + vượt qua AUTH challenge
        card.setPublicKey(cardGatewayService.getCardPublicKeyBase64("customer"));
        cardRepository.save(card);
        // B2: hồ sơ/ảnh trên chip chỉ ghi được trong phiên PIN đã xác minh
        cardGatewayService.createPin("customer", "123456");
        cardGatewayService.verifyPin("customer", "123456");

        // 1. Fail-fast 503 when R2 fails -> chip & DB stay untouched
        when(avatarStorageService.isEnabled()).thenReturn(true);
        when(avatarStorageService.uploadAvatar(eq("avatars/customers/" + customer.getId()), any(byte[].class)))
                .thenThrow(new AvatarStorageException("Không thể tải ảnh lên Cloudflare R2. Vui lòng thử lại sau."));

        MockMultipartFile failFile = new MockMultipartFile("file", "fail.png", "image/png", createTestPng(200, 200));
        mockMvc.perform(multipart("/api/avatar").file(failFile))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.ok").value(false));

        assertThat(cardGatewayService.getAvatarLength("customer")).isEqualTo(0);
        assertThat(cardRepository.findByCardUid(cardUid).orElseThrow().isHasAvatar()).isFalse();

        // 2. Success when R2 succeeds -> both R2 avatarUrl and chip bytes saved
        String cloudUrl = "https://pub-demo.r2.dev/avatars/customers/" + customer.getId() + "/kiosk.jpg";
        Mockito.reset(avatarStorageService);
        when(avatarStorageService.isEnabled()).thenReturn(true);
        when(avatarStorageService.uploadAvatar(eq("avatars/customers/" + customer.getId()), any(byte[].class)))
                .thenReturn(cloudUrl);

        MockMultipartFile okFile = new MockMultipartFile("file", "ok.png", "image/png", createTestPng(300, 300));
        mockMvc.perform(multipart("/api/avatar").file(okFile))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.card.hasAvatar").value(true))
                .andExpect(jsonPath("$.data.card.avatarUrl").value(cloudUrl));

        assertThat(cardGatewayService.getAvatarLength("customer")).isGreaterThan(0);
        Customer reloaded = customerRepository.findById(customer.getId()).orElseThrow();
        assertThat(reloaded.getAvatarUrl()).isEqualTo(cloudUrl);
        assertThat(reloaded.getAvatarBytes()).isEqualTo(cardGatewayService.getAvatar("customer"));
    }

    @Test
    void staffUploadCardAvatarAtIssuanceSavesToDbAndR2ThenKioskCreatePinPushesToChip() throws Exception {
        Cookie staffCookie = loginStaff("nhanvien", "Staff@123");
        String cardUid = issueBlankCardViaStaff(staffCookie, "Nguyễn Ảnh Thẻ", "001099004401");

        Card issuedCard = cardRepository.findByCardUid(cardUid).orElseThrow();
        Long customerId = issuedCard.getCustomer().getId();
        assertThat(issuedCard.isHasPin()).isFalse();
        assertThat(issuedCard.isHasAvatar()).isFalse();

        String url1 = "https://pub-demo.r2.dev/avatars/customers/" + customerId + "/issue-v1.jpg";
        String url2 = "https://pub-demo.r2.dev/avatars/customers/" + customerId + "/issue-v2.jpg";
        when(avatarStorageService.isEnabled()).thenReturn(true);
        when(avatarStorageService.uploadAvatar(eq("avatars/customers/" + customerId), any(byte[].class)))
                .thenReturn(url1, url2);

        MockMultipartFile file1 = new MockMultipartFile("file", "issue1.png", "image/png", createTestPng(300, 300));
        mockMvc.perform(multipart("/api/staff/cards/" + cardUid + "/avatar")
                        .file(file1)
                        .cookie(staffCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.state.card.cardUid").value(cardUid))
                .andExpect(jsonPath("$.data.admin.cards[0].cardUid").value(cardUid))
                .andExpect(jsonPath("$.data.admin.cards[0].hasAvatar").value(true))
                .andExpect(jsonPath("$.data.admin.cards[0].avatarUrl").value(url1));

        Customer afterFirst = customerRepository.findById(customerId).orElseThrow();
        assertThat(afterFirst.getAvatarUrl()).isEqualTo(url1);
        assertThat(afterFirst.getAvatarBytes()).isNotEmpty();
        assertThat(cardRepository.findByCardUid(cardUid).orElseThrow().isHasAvatar()).isFalse();

        mockMvc.perform(get("/api/staff/cards/" + cardUid + "/avatar").cookie(staffCookie))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsByteArray())
                        .isEqualTo(afterFirst.getAvatarBytes()));

        MockMultipartFile file2 = new MockMultipartFile("file", "issue2.png", "image/png", createTestPng(260, 260));
        mockMvc.perform(multipart("/api/staff/cards/" + cardUid + "/avatar")
                        .file(file2)
                        .cookie(staffCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.admin.cards[0].avatarUrl").value(url2));

        verify(avatarStorageService).deleteByUrl(url1);
        Customer afterSecond = customerRepository.findById(customerId).orElseThrow();
        assertThat(afterSecond.getAvatarUrl()).isEqualTo(url2);
        assertThat(afterSecond.getAvatarBytes()).isNotEmpty();

        // Khách mang thẻ mới sang Kiosk tạo PIN -> hệ thống tự đẩy ảnh từ DB xuống chip
        mockMvc.perform(post("/api/card/disconnect")
                        .cookie(staffCookie)
                        .header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + cardUid + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/create")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.hasPin").value(true));
        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.authenticated").value(true));

        assertThat(cardRepository.findByCardUid(cardUid).orElseThrow().isHasAvatar()).isTrue();
        assertThat(cardGatewayService.getAvatar("customer")).isEqualTo(afterSecond.getAvatarBytes());

        mockMvc.perform(get("/api/avatar").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsByteArray())
                        .isEqualTo(afterSecond.getAvatarBytes()));
    }

    @Test
    void staffUploadCardAvatarWithR2DisabledSavesBytesAndFailsFast503OnR2Error() throws Exception {
        Cookie staffCookie = loginStaff("nhanvien", "Staff@123");
        String cardUid = issueBlankCardViaStaff(staffCookie, "Trần Ảnh Cục Bộ", "001099004402");
        Long customerId = cardRepository.findByCardUid(cardUid).orElseThrow().getCustomer().getId();

        when(avatarStorageService.isEnabled()).thenReturn(false);

        MockMultipartFile localFile = new MockMultipartFile("file", "local.png", "image/png", createTestPng(240, 240));
        mockMvc.perform(multipart("/api/staff/cards/" + cardUid + "/avatar")
                        .file(localFile)
                        .cookie(staffCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.admin.cards[0].hasAvatar").value(true))
                .andExpect(jsonPath("$.data.admin.cards[0].avatarUrl").doesNotExist());

        Customer savedLocal = customerRepository.findById(customerId).orElseThrow();
        byte[] savedBytes = savedLocal.getAvatarBytes();
        assertThat(savedLocal.getAvatarUrl()).isNull();
        assertThat(savedBytes).isNotEmpty();

        // Fail-fast 503 khi R2 lỗi -> giữ nguyên avatar cũ trong DB
        Mockito.reset(avatarStorageService);
        when(avatarStorageService.isEnabled()).thenReturn(true);
        when(avatarStorageService.uploadAvatar(eq("avatars/customers/" + customerId), any(byte[].class)))
                .thenThrow(new AvatarStorageException("Không thể tải ảnh lên Cloudflare R2. Vui lòng thử lại sau."));

        MockMultipartFile failFile = new MockMultipartFile("file", "fail.png", "image/png", createTestPng(200, 200));
        mockMvc.perform(multipart("/api/staff/cards/" + cardUid + "/avatar")
                        .file(failFile)
                        .cookie(staffCookie))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.ok").value(false));

        Customer afterFail = customerRepository.findById(customerId).orElseThrow();
        assertThat(afterFail.getAvatarBytes()).isEqualTo(savedBytes);
        assertThat(afterFail.getAvatarUrl()).isNull();
    }

    @Test
    void staffUploadCardAvatarEnforcesStationScopeAndRejectsDeletedCard() throws Exception {
        Cookie staffCg = loginStaff("nhanvien", "Staff@123");
        String cardUid = issueBlankCardViaStaff(staffCg, "Lê Bảo Vệ Trạm", "001099004403");
        Long customerId = cardRepository.findByCardUid(cardUid).orElseThrow().getCustomer().getId();

        Station otherStation = stationRepository.findByCode("ST-HN-02").orElseThrow();
        StaffAccount otherStaff = new StaffAccount();
        otherStaff.setUsername("nhanvien_hk_av");
        otherStaff.setStaffCode("NV-HK-AV");
        otherStaff.setPasswordHash(passwordEncoder.encode("Staff@123"));
        otherStaff.setFullName("Nhân viên Trạm Hai");
        otherStaff.setRole("STAFF");
        otherStaff.setActive(true);
        otherStaff.setStation(otherStation);
        staffAccountRepository.save(otherStaff);

        Cookie staffHk = loginStaff("nhanvien_hk_av", "Staff@123");
        when(avatarStorageService.isEnabled()).thenReturn(false);

        MockMultipartFile file = new MockMultipartFile("file", "scope.png", "image/png", createTestPng(200, 200));
        mockMvc.perform(multipart("/api/staff/cards/" + cardUid + "/avatar")
                        .file(file)
                        .cookie(staffHk))
                .andExpect(status().isForbidden());
        assertThat(customerRepository.findById(customerId).orElseThrow().getAvatarBytes()).isNull();

        // Thu hồi thẻ rồi upload ảnh -> từ chối 400
        mockMvc.perform(delete("/api/staff/cards/" + cardUid).cookie(staffCg))
                .andExpect(status().isOk());
        mockMvc.perform(multipart("/api/staff/cards/" + cardUid + "/avatar")
                        .file(file)
                        .cookie(staffCg))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
        assertThat(customerRepository.findById(customerId).orElseThrow().getAvatarBytes()).isNull();
    }

    @Test
    void appProfileAndAvatarUpdatesAutoSyncToChipOnNextKioskVerifyPin() throws Exception {
        Cookie staffCookie = loginStaff("nhanvien", "Staff@123");
        String cardUid = issueBlankCardViaStaff(staffCookie, "Nguyễn Tên Cũ", "001099004499");
        Long customerId = cardRepository.findByCardUid(cardUid).orElseThrow().getCustomer().getId();

        // Khách tạo PIN & đăng nhập lần đầu tại Kiosk (chip có sẵn hồ sơ cũ, chưa có ảnh)
        mockMvc.perform(post("/api/card/disconnect").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + cardUid + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/create").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.info.fullName").value("Nguyễn Tên Cũ"));
        assertThat(cardGatewayService.getAvatarLength("customer")).isEqualTo(0);

        mockMvc.perform(post("/api/pin/logout").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk());

        // Khách cập nhật hồ sơ & đổi ảnh đại diện trên App (chỉ ghi DB)
        Customer customer = customerRepository.findById(customerId).orElseThrow();
        customer.setPhone("0919888777");
        customer.setEmail("syncapp@example.com");
        customer.setPasswordHash(passwordEncoder.encode("Pass@123"));
        customerRepository.save(customer);

        Cookie customerCookie = loginCustomer("0919888777", "Pass@123");
        when(avatarStorageService.isEnabled()).thenReturn(false);

        mockMvc.perform(put("/api/customer/profile")
                        .cookie(customerCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Nguyễn Tên Mới","dob":"20/10/1999","phone":"0919888777","email":"syncapp@example.com"}
                                """))
                .andExpect(status().isOk());

        MockMultipartFile appAvatar = new MockMultipartFile("file", "app-new.png", "image/png", createTestPng(280, 280));
        mockMvc.perform(multipart("/api/customer/avatar").file(appAvatar).cookie(customerCookie))
                .andExpect(status().isOk());

        byte[] expectedAvatarBytes = customerRepository.findById(customerId).orElseThrow().getAvatarBytes();
        assertThat(expectedAvatarBytes).isNotEmpty();

        // Lần nhập PIN tiếp theo tại Kiosk -> tự động đồng bộ hồ sơ & ảnh mới từ DB xuống chip
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.info.fullName").value("Nguyễn Tên Mới"))
                .andExpect(jsonPath("$.data.info.dob").value("20/10/1999"))
                .andExpect(jsonPath("$.data.card.hasAvatar").value(true));

        assertThat(cardGatewayService.readInfo("customer").get("fullName")).isEqualTo("Nguyễn Tên Mới");
        assertThat(cardGatewayService.getAvatar("customer")).isEqualTo(expectedAvatarBytes);

        mockMvc.perform(get("/api/avatar").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsByteArray())
                        .isEqualTo(expectedAvatarBytes));
    }

    private Cookie loginStaff(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie(JwtCookieFilter.COOKIE_NAME);
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private String issueBlankCardViaStaff(Cookie staffCookie, String fullName, String idNumber) throws Exception {
        mockMvc.perform(post("/api/card/reset")
                        .cookie(staffCookie)
                        .header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        MvcResult res = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"%s","dob":"12/08/1999","idNumber":"%s","tier":0}
                                """.formatted(fullName, idNumber)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return root.path("data").path("issued").path("cardUid").asText();
    }

    private Customer createCustomerWithPassword(String phone, String password, String code, String idNumber) {
        Customer c = new Customer();
        c.setCustomerCode(code);
        c.setFullName("Khách Hàng R2");
        c.setDob("15/06/1998");
        c.setIdNumber(idNumber);
        c.setPhone(phone);
        c.setEmail(code.toLowerCase() + "@example.com");
        c.setPasswordHash(passwordEncoder.encode(password));
        return customerRepository.save(c);
    }

    private Cookie loginCustomer(String identifier, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/customer-auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"identifier":"%s","password":"%s"}
                                """.formatted(identifier, password)))
                .andExpect(status().isOk())
                .andReturn();
        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).isNotBlank();
        String prefix = JwtCookieFilter.CUSTOMER_COOKIE_NAME + "=";
        int start = setCookie.indexOf(prefix) + prefix.length();
        int end = setCookie.indexOf(';', start);
        String token = end >= 0 ? setCookie.substring(start, end) : setCookie.substring(start);
        return new Cookie(JwtCookieFilter.CUSTOMER_COOKIE_NAME, token);
    }

    private static byte[] createTestPng(int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0, 181, 173));
        g.fillRect(0, 0, width, height);
        g.setColor(Color.WHITE);
        g.fillOval(width / 4, height / 4, width / 2, height / 2);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
