package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.Station;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import com.xanhsm.service.CardGatewayService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VirtualCardRestoreIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CardGatewayService cardGatewayService;

    @Autowired
    private StationRepository stationRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private WalletTransactionRepository walletTransactionRepository;

    @Autowired
    private RentalSessionRepository rentalSessionRepository;

    @Autowired
    private CardAuditLogRepository cardAuditLogRepository;

    @BeforeEach
    void resetState() {
        cardGatewayService.resetAllForTests();
        walletTransactionRepository.deleteAll();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie cookie = result.getResponse().getCookie("xanhsm_token");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private static byte[] createSamplePng(Color color) throws Exception {
        BufferedImage img = new BufferedImage(96, 96, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 96, 96);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    @Test
    void staffCanRestoreVirtualCardWithDefaultPinAndSwipeAtKiosk() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");

        // 1. Phát hành thẻ tại quầy, tải ảnh và nạp 50.000đ
        mockMvc.perform(post("/api/card/connect")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        MvcResult issueRes = mockMvc.perform(post("/api/staff/issue")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "KH-RS-0001",
                                  "fullName": "Trần Phục Hồi",
                                  "dob": "15/06/1996",
                                  "idNumber": "001096009911",
                                  "tier": 2
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String cardUid = objectMapper.readTree(issueRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();

        MockMultipartFile avatarFile = new MockMultipartFile(
                "file", "avatar.png", "image/png", createSamplePng(new Color(0, 181, 173)));
        mockMvc.perform(multipart("/api/staff/cards/" + cardUid + "/avatar")
                        .file(avatarFile)
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/staff/topup")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 50000}"))
                .andExpect(status().isOk());

        // 2. Mô phỏng Render restart: toàn bộ khay thẻ ảo jCardSim trong RAM bị xóa sạch
        cardGatewayService.resetAllForTests();
        assertThat(cardGatewayService.isUidInTray(cardUid)).isFalse();

        // 3. Nhân viên bấm "Khôi phục phôi ảo" (mặc định đặt PIN tạm 123456 & nạp hồ sơ + ảnh + số dư)
        MvcResult restoreRes = mockMvc.perform(post("/api/staff/cards/" + cardUid + "/restore-virtual")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.cardUid").value(cardUid))
                .andExpect(jsonPath("$.data.card.inTray").value(true))
                .andExpect(jsonPath("$.data.card.hasPin").value(true))
                .andExpect(jsonPath("$.data.card.hasAvatar").value(true))
                .andExpect(jsonPath("$.data.pinConfigured").value(true))
                .andExpect(jsonPath("$.data.tempPin").value("123456"))
                .andReturn();

        String slotId = objectMapper.readTree(restoreRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("slotId").asText();
        assertThat(slotId).isNotBlank();
        assertThat(cardGatewayService.isUidInTray(cardUid)).isTrue();

        // Khôi phục lại lần nữa khi đã có trong khay -> từ chối
        mockMvc.perform(post("/api/staff/cards/" + cardUid + "/restore-virtual")
                        .header("X-Kiosk-Side", "admin")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        // 4. Khách ra Kiosk chọn đúng khe thẻ vừa khôi phục, nhập PIN 123456 -> quẹt được ngay
        mockMvc.perform(post("/api/card/select-sim")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slotId\":\"" + slotId + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.authenticated").value(true))
                .andExpect(jsonPath("$.data.card.hasInfo").value(true))
                .andExpect(jsonPath("$.data.card.hasAvatar").value(true))
                .andExpect(jsonPath("$.data.card.walletBalance").value(50000))
                .andExpect(jsonPath("$.data.card.tier").value(2))
                .andExpect(jsonPath("$.data.info.fullName").value("Trần Phục Hồi"))
                .andExpect(jsonPath("$.data.info.customerId").value("KH-RS-0001"));

        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .anyMatch(l -> cardUid.equals(l.getCardUid()) && "RESTORE_VIRTUAL_CARD".equals(l.getAction()));
    }

    @Test
    void adminCanRestoreOtherStationCardWithUnsetPinWhileStaffIsForbidden() throws Exception {
        Cookie staffCookie = login("nhanvien", "Staff@123");
        Cookie adminCookie = login("admin", "Admin@123");

        // Tạo trạm thứ 2 và 1 thẻ chỉ có trong DB (không có trong khay jCardSim)
        Station station2 = stationRepository.findByCode("ST-HN-99").orElseGet(() -> {
            Station s = new Station();
            s.setCode("ST-HN-99");
            s.setName("Trạm Thử Nghiệm 99");
            s.setAddress("Hà Nội");
            return stationRepository.save(s);
        });

        Customer customer = new Customer();
        customer.setCustomerCode("KH-RS-0002");
        customer.setFullName("Lê Quản Trị");
        customer.setDob("20/03/1994");
        customer.setIdNumber("001094008822");
        customer = customerRepository.save(customer);

        Card dbOnlyCard = new Card();
        dbOnlyCard.setCardUid("ST99-270102-0001");
        dbOnlyCard.setCustomer(customer);
        dbOnlyCard.setStation(station2);
        dbOnlyCard.setTier((short) 1);
        dbOnlyCard.setPukCode("hashed-puk");
        dbOnlyCard.setPublicKey("old-key");
        dbOnlyCard.setHasPin(true);
        dbOnlyCard.setPinLocked(false);
        dbOnlyCard.setPinTries((short) 3);
        dbOnlyCard.setWalletBalance(25_000L);
        dbOnlyCard.setTxCounter(4L);
        dbOnlyCard.setStatus("ACTIVE");
        cardRepository.save(dbOnlyCard);

        // Nhân viên trạm ST-HN-01 không được khôi phục thẻ thuộc trạm ST-HN-99
        mockMvc.perform(post("/api/staff/cards/ST99-270102-0001/restore-virtual")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        // Admin khôi phục được và có thể để trống PIN (pin = "") để khách tự tạo PIN mới tại Kiosk
        MvcResult adminRestoreRes = mockMvc.perform(post("/api/admin/cards/ST99-270102-0001/restore-virtual")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.inTray").value(true))
                .andExpect(jsonPath("$.data.card.hasPin").value(false))
                .andExpect(jsonPath("$.data.pinConfigured").value(false))
                .andReturn();

        String slotId = objectMapper.readTree(adminRestoreRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("slotId").asText();
        assertThat(slotId).isNotBlank();

        // Khách ra Kiosk tạo PIN mới 654321 trên thẻ vừa khôi phục -> tự nạp hồ sơ từ DB
        mockMvc.perform(post("/api/card/select-sim")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slotId\":\"" + slotId + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/create")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"654321\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.hasPin").value(true));
        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"654321\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.authenticated").value(true))
                .andExpect(jsonPath("$.data.card.walletBalance").value(25000))
                .andExpect(jsonPath("$.data.info.fullName").value("Lê Quản Trị"));
    }
}
