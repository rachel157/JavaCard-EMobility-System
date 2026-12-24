package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.entity.Card;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.service.CardGatewayService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CardCryptoAndOverwriteIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CardGatewayService cardGatewayService;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private RentalSessionRepository rentalSessionRepository;

    @Autowired
    private CardAuditLogRepository cardAuditLogRepository;

    @BeforeEach
    void reset() {
        cardGatewayService.resetAllForTests();
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
    }

    private Cookie loginStaff() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nhanvien\",\"password\":\"Staff@123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return result.getResponse().getCookie("xanhsm_token");
    }

    @Test
    void structuredCardUidEncryptedPukAndRsaChallengeResponseVerification() throws Exception {
        Cookie staffCookie = loginStaff();

        mockMvc.perform(post("/api/card/reset").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());

        MvcResult issue1 = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "KH-CR01",
                                  "fullName": "Nguyễn Minh Bảo",
                                  "dob": "15/08/1998",
                                  "idNumber": "001098111222",
                                  "tier": 2,
                                  "puk": "11223344"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.issued.hasPublicKey").value(true))
                .andReturn();

        JsonNode root1 = objectMapper.readTree(issue1.getResponse().getContentAsString(StandardCharsets.UTF_8));
        String uid1 = root1.path("data").path("issued").path("cardUid").asText();
        String expectedDate = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).format(DateTimeFormatter.ofPattern("yyMMdd"));
        assertThat(uid1).isEqualTo("ST01-" + expectedDate + "-0001");

        // Verify DB stores RSA public_key and one-way BCrypt(PUK) (NOT plaintext & NOT decryptable!)
        Card dbCard1 = cardRepository.findByCardUid(uid1).orElseThrow();
        assertThat(dbCard1.getPublicKey()).isNotBlank();
        assertThat(dbCard1.getPukCode()).startsWith("$2");
        assertThat(dbCard1.getPukCode()).doesNotContain("11223344");
        assertThat(root1.path("data").path("issuedPukOnce").asText()).isEqualTo("11223344");
        assertThat(root1.path("data").path("issued").has("puk")).isFalse();

        // Staff resets PUK: wrong password rejected, right password rotates BCrypt PUK and returns newPukOnce
        mockMvc.perform(post("/api/staff/cards/" + uid1 + "/reset-puk")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"staffPassword\":\"WrongPass\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.staffPassword").isNotEmpty());

        MvcResult resetRes = mockMvc.perform(post("/api/staff/cards/" + uid1 + "/reset-puk")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"staffPassword\":\"Staff@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newPukOnce").isNotEmpty())
                .andReturn();
        String rotatedPuk = objectMapper.readTree(resetRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("newPukOnce").asText();
        assertThat(rotatedPuk).matches("^\\d{8}$");
        Card afterReset = cardRepository.findByCardUid(uid1).orElseThrow();
        assertThat(afterReset.getPukCode()).startsWith("$2").isNotEqualTo(dbCard1.getPukCode());

        // Issue a 2nd card to get a different RSA public key
        mockMvc.perform(post("/api/card/reset").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        MvcResult issue2 = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "KH-CR02",
                                  "fullName": "Trần Thu Trang",
                                  "dob": "20/05/1999",
                                  "idNumber": "001099333444",
                                  "tier": 1,
                                  "puk": "11223344"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String uid2 = objectMapper.readTree(issue2.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();
        assertThat(uid2).isEqualTo("ST01-" + expectedDate + "-0002");
        assertThat(cardRepository.findMaxCardUidByPrefix("ST01-" + expectedDate + "-")).contains(uid2);
        var stationLockMethod = com.xanhsm.repository.StationRepository.class.getMethod("findByIdForUpdate", Long.class);
        assertThat(stationLockMethod.getAnnotation(org.springframework.data.jpa.repository.Lock.class).value())
                .isEqualTo(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);

        Card dbCard2 = cardRepository.findByCardUid(uid2).orElseThrow();
        // PUK is stored as a one-way BCrypt hash (cost 12, random per-hash salt): identical PUK "11223344"
        // still yields different hashes, and the plaintext PUK is never recoverable from the DB
        assertThat(dbCard2.getPukCode()).isNotEqualTo(dbCard1.getPukCode());

        // Move card 1 to customer Kiosk -> create PIN & verify PIN (RSA Challenge-Response succeeds)
        mockMvc.perform(post("/api/card/disconnect").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + uid1 + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/create")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.info.fullName").value("Nguyễn Minh Bảo"));

        // Tamper DB public_key of card 1 with card 2's public_key -> RSA Challenge-Response MUST reject
        dbCard1.setPublicKey(dbCard2.getPublicKey());
        cardRepository.saveAndFlush(dbCard1);

        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
    }

    @Test
    void overwriteRefusedWhileCardStillHoldsWalletBalance() throws Exception {
        Cookie staffCookie = loginStaff();
        mockMvc.perform(post("/api/card/reset").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        MvcResult issueRes = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "KH-BAL1",
                                  "fullName": "Trần Thu Hà",
                                  "dob": "01/02/1999",
                                  "idNumber": "001099123123",
                                  "tier": 0,
                                  "puk": "12341234"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String uid = objectMapper.readTree(issueRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();
        // Thẻ còn số dư (bản ghi đồng bộ ví trong DB)
        Card withBalance = cardRepository.findByCardUid(uid).orElseThrow();
        withBalance.setWalletBalance(50000L);
        cardRepository.saveAndFlush(withBalance);

        // Ghi đè (WIPE xóa ví trên chip) phải bị từ chối khi thẻ còn tiền
        mockMvc.perform(post("/api/staff/cards/overwrite")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "KH-BAL2",
                                  "fullName": "Ngô Minh Tuấn",
                                  "dob": "03/04/2001",
                                  "idNumber": "001201456456",
                                  "tier": 1,
                                  "puk": "56785678"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("số dư")));
        Card stillActive = cardRepository.findByCardUid(uid).orElseThrow();
        assertThat(stillActive.getStatus()).isEqualTo("ACTIVE");
        assertThat(stillActive.getWalletBalance()).isEqualTo(50000L);
    }

    @Test
    void postUnblockPinReSyncsProfileFromDbAndOverwriteCardRotatesKeyAndUid() throws Exception {
        Cookie staffCookie = loginStaff();

        // Issue card 1
        mockMvc.perform(post("/api/card/reset").cookie(staffCookie).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        MvcResult issueRes = mockMvc.perform(post("/api/staff/issue")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "KH-REC1",
                                  "fullName": "Lê Hoàng Khôi",
                                  "dob": "10/10/1997",
                                  "idNumber": "001097555666",
                                  "tier": 1,
                                  "puk": "44556677"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String uid1 = objectMapper.readTree(issueRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();
        String pub1 = cardRepository.findByCardUid(uid1).orElseThrow().getPublicKey();

        // Customer sets PIN, locks PIN 3x
        mockMvc.perform(post("/api/card/disconnect").cookie(staffCookie).header("X-Kiosk-Side", "admin")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + uid1 + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").header("X-Kiosk-Side", "customer")).andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/create")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk());
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/pin/verify")
                            .header("X-Kiosk-Side", "customer")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pin\":\"000000\"}"))
                    .andExpect(status().isBadRequest());
        }

        // Staff unblocks with PUK (wipes old MK & encrypted info on chip)
        mockMvc.perform(post("/api/card/disconnect").header("X-Kiosk-Side", "customer")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim")
                        .cookie(staffCookie)
                        .header("X-Kiosk-Side", "admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardUid\":\"" + uid1 + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").cookie(staffCookie).header("X-Kiosk-Side", "admin")).andExpect(status().isOk());
        mockMvc.perform(post("/api/staff/unblock")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"puk\":\"44556677\"}"))
                .andExpect(status().isOk());

        // Customer sets NEW PIN -> Backend automatically re-syncs profile from DB under new Master Key!
        mockMvc.perform(post("/api/card/disconnect").cookie(staffCookie).header("X-Kiosk-Side", "admin")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").header("X-Kiosk-Side", "customer")).andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/create")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"654321\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/pin/verify")
                        .header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pin\":\"654321\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.info.fullName").value("Lê Hoàng Khôi"));

        // Now move card back to Staff counter and OVERWRITE it with a new customer
        mockMvc.perform(post("/api/card/disconnect").header("X-Kiosk-Side", "customer")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").cookie(staffCookie).header("X-Kiosk-Side", "admin")).andExpect(status().isOk());

        MvcResult ovRes = mockMvc.perform(post("/api/staff/cards/overwrite")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "KH-NEW1",
                                  "fullName": "Phạm Ngọc Mai",
                                  "dob": "12/12/2000",
                                  "idNumber": "001200777888",
                                  "tier": 2,
                                  "puk": "88990011"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.replacedCardUid").value(uid1))
                .andReturn();

        String uid2 = objectMapper.readTree(ovRes.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("issued").path("cardUid").asText();
        assertThat(uid2).isNotEqualTo(uid1);
        assertThat(cardRepository.findByCardUid(uid1).orElseThrow().getStatus()).isEqualTo("DELETED");

        Card newCard = cardRepository.findByCardUid(uid2).orElseThrow();
        assertThat(newCard.getStatus()).isEqualTo("ACTIVE");
        assertThat(newCard.getPublicKey()).isNotBlank().isNotEqualTo(pub1);
        assertThat(newCard.getPukCode()).startsWith("$2");

        // Staff card list only shows the new active card
        mockMvc.perform(get("/api/staff/cards").cookie(staffCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cards.length()").value(1))
                .andExpect(jsonPath("$.data.cards[0].cardUid").value(uid2));
    }
}
