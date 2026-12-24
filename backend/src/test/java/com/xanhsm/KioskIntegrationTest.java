package com.xanhsm;

import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.RentalSession;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import com.xanhsm.service.AvatarImageService;
import com.xanhsm.service.CardGatewayService;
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
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class KioskIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CardGatewayService cardGatewayService;

    @Autowired
    private AvatarImageService avatarImageService;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private RentalSessionRepository rentalSessionRepository;

    @Autowired
    private CardAuditLogRepository cardAuditLogRepository;

    @Autowired
    private WalletTransactionRepository walletTransactionRepository;

    @BeforeEach
    void resetState() {
        cardGatewayService.resetAllForTests();
        walletTransactionRepository.deleteAll();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();

        vehicleRepository.findById("EV-HN-001").ifPresent(v -> {
            v.setStatus("AVAILABLE");
            v.setCurrentCardUid(null);
            v.setRentedAt(null);
            vehicleRepository.save(v);
        });
    }

    @Test
    void avatarImageServiceCompressesPngToUnder8192BytesAndRejectsNonImageOrOversized() throws Exception {
        byte[] pngBytes = createTestPng(300, 200);
        MockMultipartFile validPng = new MockMultipartFile(
                "file", "avatar.png", "image/png", pngBytes
        );

        byte[] compressed = avatarImageService.compressForChip(validPng);
        assertThat(compressed).isNotEmpty();
        assertThat(compressed.length).isLessThanOrEqualTo(AvatarImageService.MAX_CHIP_AVATAR_BYTES);

        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(compressed));
        assertThat(decoded).isNotNull();
        assertThat(decoded.getWidth()).isEqualTo(128);
        assertThat(decoded.getHeight()).isEqualTo(128);

        // Non-image text payload disguised as image/jpeg -> 400
        MockMultipartFile fakeJpeg = new MockMultipartFile(
                "file", "fake.jpg", "image/jpeg",
                "this is plain text, not a jpeg image".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/avatar").file(fakeJpeg))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").isNotEmpty());

        // Oversized (> 5 MB) file -> 400
        byte[] oversizedBytes = new byte[5 * 1024 * 1024 + 1024];
        MockMultipartFile oversized = new MockMultipartFile(
                "file", "huge.jpg", "image/jpeg", oversizedBytes
        );
        mockMvc.perform(multipart("/api/avatar").file(oversized))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void customerInfoUpdateValidatesVietnameseRulesAndUtf8ByteLimit() throws Exception {
        cardGatewayService.connect("customer", null);
        cardGatewayService.issueCard("customer", 0, null, "Nguyễn Văn An");
        cardGatewayService.createPin("customer", "123456");
        cardGatewayService.verifyPin("customer", "123456");

        // 1. Invalid calendar date 31/02/2000
        MvcResult r1 = mockMvc.perform(post("/api/info")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Nguyễn Văn An\",\"dob\":\"31/02/2000\",\"idNumber\":\"001200001234\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.fieldErrors.dob").isNotEmpty())
                .andReturn();
        assertThat(r1.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("UTF-8 byte");

        // 2. Age < 16 (01/01/2015)
        MvcResult r2 = mockMvc.perform(post("/api/info")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Nguyễn Văn An\",\"dob\":\"01/01/2015\",\"idNumber\":\"001200001234\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.fieldErrors.dob").isNotEmpty())
                .andReturn();
        assertThat(r2.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("UTF-8 byte");

        // 3. Invalid 10-digit ID number
        MvcResult r3 = mockMvc.perform(post("/api/info")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Nguyễn Văn An\",\"dob\":\"15/07/2000\",\"idNumber\":\"1234567890\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.fieldErrors.idNumber").isNotEmpty())
                .andReturn();
        assertThat(r3.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("UTF-8 byte");

        // 4. 35-char accented Vietnamese name > 64 UTF-8 bytes
        String longVietnameseName = "Nguyễn Phượng Ước Ệựớứẩộửữậịọụệựớứẩ";
        assertThat(longVietnameseName.length()).isEqualTo(35);
        assertThat(longVietnameseName.getBytes(StandardCharsets.UTF_8).length).isGreaterThan(64);

        MvcResult r4 = mockMvc.perform(post("/api/info")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"" + longVietnameseName + "\",\"dob\":\"15/07/2000\",\"idNumber\":\"001200001234\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.fieldErrors.fullName").isNotEmpty())
                .andReturn();
        String body4 = r4.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body4).doesNotContain("UTF-8 byte");
        assertThat(body4).contains("Họ tên quá dài để lưu trên thẻ.");
    }

    @Test
    void fullCustomerLifecycleWithOnChipAvatarAndRentalSessionPersistence() throws Exception {
        // 1. Connect virtual card via API
        mockMvc.perform(post("/api/card/connect")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.connected").value(true));

        // 2. Issue card on chip and seed matching Customer + Card in DB (tier 0 => 400 VND / min)
        String puk = "87654321";
        String cardUid = cardGatewayService.issueCard("customer", 0, null, "Phạm Viết Hùng");

        Customer customer = new Customer();
        customer.setCustomerCode("KH-2026-001");
        customer.setFullName("Phạm Viết Hùng");
        customer.setDob("15/07/2004");
        customer.setIdNumber("022204001234");
        customer = customerRepository.save(customer);

        Card card = new Card();
        card.setCardUid(cardUid);
        card.setCustomer(customer);
        card.setTier((short) 0);
        card.setPukCode(puk);
        card.setHasPin(false);
        card.setPinLocked(false);
        card.setPinTries((short) 3);
        card.setHasAvatar(false);
        card.setStatus("ACTIVE");
        // B1-8: giao dịch giá trị yêu cầu khóa công khai của thẻ đã được đăng ký trong CSDL
        card.setPublicKey(cardGatewayService.getCardPublicKeyBase64("customer"));
        cardRepository.save(card);

        // 3a. Create PIN -> Verify PIN (B2: ISSUE không mang hồ sơ; backend đẩy hồ sơ từ CSDL sau CREATE_PIN)
        mockMvc.perform(post("/api/pin/create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.card.hasPin").value(true));

        mockMvc.perform(post("/api/pin/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.card.authenticated").value(true))
                .andExpect(jsonPath("$.data.info.customerId").value("KH-2026-001"))
                .andExpect(jsonPath("$.data.info.fullName").value("Phạm Viết Hùng"));

        // Before upload, GET /api/avatar returns 404
        mockMvc.perform(get("/api/avatar"))
                .andExpect(status().isNotFound());

        // 3. Upload real PNG to POST /api/avatar -> GET /api/avatar returns 200 image/jpeg with exact chip bytes
        MockMultipartFile pngFile = new MockMultipartFile(
                "file", "portrait.png", "image/png", createTestPng(300, 200)
        );
        mockMvc.perform(multipart("/api/avatar").file(pngFile))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.card.hasAvatar").value(true));

        MvcResult avatarResp = mockMvc.perform(get("/api/avatar"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
        byte[] responseAvatarBytes = avatarResp.getResponse().getContentAsByteArray();
        byte[] chipAvatarBytes = cardGatewayService.getAvatar("customer");
        assertThat(responseAvatarBytes).isNotEmpty();
        assertThat(responseAvatarBytes).isEqualTo(chipAvatarBytes);

        Customer reloadedCustomer = customerRepository.findById(customer.getId()).orElseThrow();
        assertThat(reloadedCustomer.getAvatarBytes()).isEqualTo(chipAvatarBytes);
        Card reloadedCard = cardRepository.findByCardUid(cardUid).orElseThrow();
        assertThat(reloadedCard.isHasAvatar()).isTrue();

        // 5. Update info (omitting customerId keeps existing KH-2026-001)
        mockMvc.perform(post("/api/info")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Phạm Viết Hùng Anh\",\"dob\":\"15/07/2004\",\"idNumber\":\"022204001234\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.info.customerId").value("KH-2026-001"))
                .andExpect(jsonPath("$.data.info.fullName").value("Phạm Viết Hùng Anh"));

        cardGatewayService.topUp("customer", 50_000L, java.time.Instant.now().getEpochSecond(),
                CardGatewayService.generateNonce8());

        // 6. Rent EV-HN-001
        mockMvc.perform(post("/api/rental/rent")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleId\":\"EV-HN-001\",\"batterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.rental.renting").value(true))
                .andExpect(jsonPath("$.data.rental.vehicleId").value("EV-HN-001"));

        Vehicle rentedVehicle = vehicleRepository.findById("EV-HN-001").orElseThrow();
        assertThat(rentedVehicle.getStatus()).isEqualTo("RENTED");
        assertThat(rentedVehicle.getCurrentCardUid()).isEqualTo(cardUid);

        // 7. Return EV-HN-001
        mockMvc.perform(post("/api/rental/return")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dockLocked\":true,\"dockBatterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.receipt.finalFee").isNumber())
                .andExpect(jsonPath("$.data.state.rental.renting").value(false));

        // Assert RentalSession persisted as COMPLETED with finalFee >= 400
        List<RentalSession> sessions = rentalSessionRepository.findAllByOrderByCheckoutAtDesc();
        assertThat(sessions).hasSize(1);
        RentalSession completed = sessions.get(0);
        assertThat(completed.getStatus()).isEqualTo("COMPLETED");
        assertThat(completed.getVehicleId()).isEqualTo("EV-HN-001");
        assertThat(completed.getFinalFee()).isNotNull().isGreaterThanOrEqualTo(400);
        assertThat(completed.getEndStationId()).isNotNull();

        Vehicle returnedVehicle = vehicleRepository.findById("EV-HN-001").orElseThrow();
        assertThat(returnedVehicle.getStatus()).isEqualTo("AVAILABLE");
        assertThat(returnedVehicle.getCurrentCardUid()).isNull();

        // Assert CardAuditLog recorded events
        List<CardAuditLog> logs = cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc();
        assertThat(logs).extracting(CardAuditLog::getAction)
                .contains("UPDATE_AVATAR", "CREATE_PIN", "UPDATE_INFO", "RENT", "RETURN");
    }

    @Test
    void rentVehicleWithUnregisteredCardRejectsBeforeMutatingChip() throws Exception {
        // Issue card directly on chip without inserting into DB cards table
        cardGatewayService.connect("customer", null);
        cardGatewayService.issueCard("customer", 0, null, "Khách Lạ");
        cardGatewayService.createPin("customer", "123456");
        cardGatewayService.verifyPin("customer", "123456");

        mockMvc.perform(post("/api/rental/rent")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleId\":\"EV-HN-001\",\"batterySerial\":\"BAT-2026-0001\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));

        // Chip MUST remain idle (not stuck in RENTAL_ACTIVE)
        assertThat(cardGatewayService.getRentalState("customer").get("renting")).isEqualTo(false);
        assertThat(vehicleRepository.findById("EV-HN-001").orElseThrow().getStatus()).isEqualTo("AVAILABLE");
    }

    private static byte[] createTestPng(int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(new Color(0, 168, 132));
            g.fillRect(0, 0, width, height);
            g.setColor(Color.WHITE);
            g.fillOval(width / 4, height / 4, width / 2, height / 2);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
