package com.xanhsm;

import com.xanhsm.common.AvatarStorageException;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.Station;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.security.JwtCookieFilter;
import com.xanhsm.service.AvatarStorageService;
import com.xanhsm.service.CardGatewayService;
import jakarta.servlet.http.Cookie;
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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CustomerAvatarR2IntegrationTest {

    @Autowired
    private MockMvc mockMvc;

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
    private PasswordEncoder passwordEncoder;

    @Autowired
    private CardGatewayService cardGatewayService;

    @MockBean
    private AvatarStorageService avatarStorageService;

    @BeforeEach
    void resetState() {
        Mockito.reset(avatarStorageService);
        cardGatewayService.disconnect("customer");
        cardGatewayService.disconnect("admin");
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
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
