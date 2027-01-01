package com.xanhsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.config.migration.V15__EncryptCustomerPii;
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
import com.xanhsm.security.PukUnblockThrottleService;
import com.xanhsm.service.CardGatewayService;
import com.xanhsm.service.KioskService;
import com.xanhsm.service.PiiCryptoService;
import com.xanhsm.service.ReconciliationService;
import jakarta.servlet.http.Cookie;
import org.flywaydb.core.api.configuration.Configuration;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kiểm thử đối kháng cho đợt R2 (R2-1 … R2-5): dò PUK, biên lai SWAP chưa ký, PII bản rõ, Kiosk với thẻ lạ,
 * BCrypt cost mật khẩu.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ResidualHardeningR2IntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @SpyBean private CardGatewayService cardGatewayService;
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
    @Autowired private PukUnblockThrottleService pukThrottle;
    @Autowired private PiiCryptoService piiCrypto;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        resetFleet();
        cleanDatabase();
    }

    @AfterEach
    void tearDown() {
        Mockito.reset(cardGatewayService);
        resetFleet();
        cleanDatabase();
        staffAccountRepository.findByUsername("probe_rehash").ifPresent(staffAccountRepository::delete);
        pukThrottle.useClock(Clock.systemUTC());
        pukThrottle.resetAll();
    }

    // ------------------------------------------------------------------ R2-1 PUK brute force

    @Test
    void sixthPukAttemptIsThrottledEvenWithCorrectPukAndUnlocksAfterFifteenMinutes() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-24T08:00:00Z"));
        pukThrottle.useClock(clock);
        Cookie staff = login("nhanvien", "Staff@123");
        JsonNode issued = issueCardViaStaff(staff, "Phan Dò Puk", "001098223001");
        String uid = issued.path("issued").path("cardUid").asText();
        String puk = issued.path("issuedPukOnce").asText();
        // khách tạo PIN tại Kiosk, rồi mang thẻ về quầy để mở khóa
        moveCardToKioskAndLogin(uid, staff);
        moveCardToCounter(uid, staff);

        String wrong = puk.equals("00000000") ? "11111111" : "00000000";
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(unblock(staff, wrong)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.puk").isNotEmpty());
        }
        // lần sai thứ 5 kích hoạt khóa
        mockMvc.perform(unblock(staff, wrong)).andExpect(status().isTooManyRequests());
        // lần thứ 6 — PUK ĐÚNG — vẫn bị 429, thẻ không bị mở khóa
        mockMvc.perform(unblock(staff, puk))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.startsWith(PukUnblockThrottleService.MSG_LOCKED_PREFIX)));
        assertThat(cardGatewayService.getCardStatus("admin").get("hasPin")).isEqualTo(true);

        // Nhân viên khác cũng không mở khóa được thẻ này (khóa theo UID thẻ)
        Cookie admin = login("admin", "Admin@123");
        mockMvc.perform(unblock(admin, puk)).andExpect(status().isTooManyRequests());

        List<String> actions = cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc().stream()
                .filter(e -> uid.equals(e.getCardUid())).map(CardAuditLog::getAction).toList();
        assertThat(actions).contains("PUK_UNBLOCK_FAILED", "PUK_UNBLOCK_LOCKED", "PUK_UNBLOCK_THROTTLED");

        clock.advance(Duration.ofMinutes(14));
        mockMvc.perform(unblock(staff, puk)).andExpect(status().isTooManyRequests());
        clock.advance(Duration.ofMinutes(2));
        mockMvc.perform(unblock(staff, puk)).andExpect(status().isOk());
        assertThat(cardGatewayService.getCardStatus("admin").get("hasPin")).isEqualTo(false);
    }

    // ------------------------------------------------------------------ R2-2 Signed SWAP receipt

    @Test
    void swapReceiptIsCardSignedStoredAsEcoRewardAndTamperedReceiptGoesToReconciliation() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String uid = issueCardViaStaff(staff, "Vũ Biên Lai", "001098223002").path("issued").path("cardUid").asText();
        prepareWalletAndRent(staff, uid);
        String pub = cardRepository.findByCardUid(uid).orElseThrow().getPublicKey();

        // 1. Đổi pin hợp lệ: biên lai ký số loại 0x04, lưu ECO_REWARD đã xác minh
        AtomicReference<Map<String, Object>> captured = new AtomicReference<>();
        AtomicReference<Object[]> capturedArgs = new AtomicReference<>();
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) inv.callRealMethod();
            captured.set(new java.util.LinkedHashMap<>(m));
            capturedArgs.set(inv.getArguments());
            return m;
        }).when(cardGatewayService).swapBattery(any(), any(), any(), anyInt(), anyLong(), any());
        mockMvc.perform(swap("BAT-2026-0001", "BAT-CAB-0001", 50))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.earnedPoints").value(10))
                .andExpect(jsonPath("$.data.txCounter").value(2))
                .andExpect(jsonPath("$.data.signatureVerified").value(true));
        List<WalletTransaction> eco = walletTransactionRepository.findByCardUidOrderByIdAsc(uid).stream()
                .filter(t -> KioskService.TX_TYPE_ECO_REWARD.equals(t.getTxType())).toList();
        assertThat(eco).hasSize(1);
        WalletTransaction row = eco.get(0);
        assertThat(row.isSignatureVerified()).isTrue();
        assertThat(row.getStatus()).isEqualTo(ReconciliationService.STATUS_COMPLETED);
        assertThat(row.getAmount()).isEqualTo(10);
        assertThat(row.getBalanceBefore()).isEqualTo(0L);
        assertThat(row.getBalanceAfter()).isEqualTo(10L);
        assertThat(row.getTxCounter()).isEqualTo(2L);
        Card mirror = cardRepository.findByCardUid(uid).orElseThrow();
        assertThat(mirror.getEcoPoints()).isEqualTo(10L);
        assertThat(mirror.getTxCounter()).isEqualTo(2L);

        // The stored receipt re-verifies; any tampering of the "unsigned-looking" fields is detected
        byte[] sig = (byte[]) captured.get().get("signatureBytes");
        long ts = (Long) capturedArgs.get()[4];
        byte[] nonce = (byte[]) capturedArgs.get()[5];
        assertThat(row.getServerNonceHex()).isEqualTo(CardGatewayService.toHex(nonce));
        assertThat(cardGatewayService.verifyTransactionSignature(pub, uid, (byte) 0x04, 2L, 10L, 10L, ts, nonce, sig)).isTrue();
        assertThat(cardGatewayService.verifyTransactionSignature(pub, uid, (byte) 0x04, 2L, 1000L, 1000L, ts, nonce, sig)).isFalse();
        assertThat(cardGatewayService.verifyTransactionSignature(pub, uid, (byte) 0x03, 2L, 10L, 10L, ts, nonce, sig)).isFalse();
        assertThat(cardGatewayService.verifyTransactionSignature(pub, uid, (byte) 0x04, 2L, 10L, 10L, ts + 1, nonce, sig)).isFalse();

        // 2. Biên lai bị sửa trên đường truyền (chip đã cộng điểm): fail-closed -> PENDING_RECONCILIATION + khóa thẻ
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) inv.callRealMethod();
            byte[] s = ((byte[]) m.get("signatureBytes")).clone();
            s[7] ^= 0x01;
            m.put("signatureBytes", s);
            m.put("signatureBase64", java.util.Base64.getEncoder().encodeToString(s));
            return m;
        }).when(cardGatewayService).swapBattery(any(), any(), any(), anyInt(), anyLong(), any());
        // Đẩy log đổi pin trước đó lùi quá 5 phút để qua cooldown đổi pin
        cardAuditLogRepository.findAll().forEach(log -> {
            if ("SWAP_BATTERY".equals(log.getAction())) {
                log.setCreatedAt(Instant.now().minusSeconds(600));
                cardAuditLogRepository.save(log);
            }
        });
        // < 15% => không vướng cooldown thưởng; chip vẫn tăng txCounter và ký biên lai
        mockMvc.perform(swap("BAT-CAB-0001", "BAT-CAB-0002", 10))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
        List<WalletTransaction> all = walletTransactionRepository.findByCardUidOrderByIdAsc(uid).stream()
                .filter(t -> KioskService.TX_TYPE_ECO_REWARD.equals(t.getTxType())).toList();
        assertThat(all).hasSize(2);
        WalletTransaction pending = all.get(1);
        assertThat(pending.getStatus()).isEqualTo(ReconciliationService.STATUS_PENDING);
        assertThat(pending.isSignatureVerified()).isFalse();
        assertThat(pending.getTxCounter()).isEqualTo(3L);
        Card locked = cardRepository.findByCardUid(uid).orElseThrow();
        assertThat(locked.getStatus()).isEqualTo("LOCKED");
        // Biên lai chưa xác thực -> giữ nguyên txCounter/ecoPoints/walletBalance đã xác thực trước đó trong DB
        assertThat(locked.getTxCounter()).isEqualTo(2L);
        assertThat(locked.getEcoPoints()).isEqualTo(10L);
        assertThat(locked.getWalletBalance()).isEqualTo(50_000L); // ví VND không bị ghi đè bởi tổng điểm
        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .extracting(CardAuditLog::getAction).contains("RECONCILIATION_REQUIRED");
    }

    @Test
    void swapRejectsAndTriggersReconciliationWhenCardGrantsPointsDespiteDailyLimitSuppression() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String uid = issueCardViaStaff(staff, "Ngô Vượt Hạn Mức", "001098223099").path("issued").path("cardUid").asText();
        prepareWalletAndRent(staff, uid);

        // Giả lập khách đã nhận thưởng Eco-Points 3 lần trong ngày hôm nay => allowReward phải là false
        Card cardEntity = cardRepository.findByCardUid(uid).orElseThrow();
        Instant todayTs = Instant.now();
        for (int i = 0; i < 3; i++) {
            WalletTransaction priorReward = new WalletTransaction();
            priorReward.setCardUid(uid);
            priorReward.setCustomerId(cardEntity.getCustomer().getId());
            priorReward.setStationId(cardEntity.getStation().getId());
            priorReward.setTxType(KioskService.TX_TYPE_ECO_REWARD);
            priorReward.setTxCounter(50L + i);
            priorReward.setAmount(10);
            priorReward.setBalanceBefore(i * 10L);
            priorReward.setBalanceAfter((i + 1) * 10L);
            priorReward.setTxTimestamp(todayTs);
            priorReward.setServerNonceHex("000000000000000" + i);
            priorReward.setRsaSignatureBase64("PRIOR_SIG_" + i);
            priorReward.setSignatureVerified(true);
            priorReward.setStatus(ReconciliationService.STATUS_COMPLETED);
            walletTransactionRepository.save(priorReward);
        }

        // Giả lập chip/đường truyền vẫn trả về biên lai ký hợp lệ nhưng earnedPoints = 10 dù server yêu cầu allowReward = false
        doAnswer(inv -> cardGatewayService.swapBattery(
                inv.getArgument(0),
                inv.getArgument(1),
                inv.getArgument(2),
                inv.getArgument(3),
                inv.getArgument(4),
                inv.getArgument(5),
                true
        )).when(cardGatewayService).swapBattery(any(), any(), any(), anyInt(), anyLong(), any(), eq(false));

        mockMvc.perform(swap("BAT-2026-0001", "BAT-CAB-0001", 40))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));

        List<WalletTransaction> ecoTxs = walletTransactionRepository.findByCardUidOrderByIdAsc(uid).stream()
                .filter(t -> KioskService.TX_TYPE_ECO_REWARD.equals(t.getTxType())).toList();
        assertThat(ecoTxs).hasSize(4);
        WalletTransaction pending = ecoTxs.get(3);
        assertThat(pending.getStatus()).isEqualTo(ReconciliationService.STATUS_PENDING);
        assertThat(pending.isSignatureVerified()).isTrue(); // chữ ký biên lai từ chip thật hợp lệ nhưng vi phạm hạn mức
        assertThat(pending.getAmount()).isEqualTo(10);

        Card locked = cardRepository.findByCardUid(uid).orElseThrow();
        assertThat(locked.getStatus()).isEqualTo("LOCKED");
        assertThat(locked.getEcoPoints()).isEqualTo(10L);
        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .extracting(CardAuditLog::getAction).contains("RECONCILIATION_REQUIRED");
    }

    @Test
    void topUpRejectsClonedCardBeforeSendingTopUpApduWithoutLockingOrPoisoningDb() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String uid = issueCardViaStaff(staff, "Lê Chống Giả Thẻ", "001098223097").path("issued").path("cardUid").asText();

        // Giả lập thẻ giả mạo UID: khóa công khai trong DB là của thẻ thật, không khớp chip đang cắm
        Card realCard = cardRepository.findByCardUid(uid).orElseThrow();
        java.security.KeyPairGenerator kpg = java.security.KeyPairGenerator.getInstance("RSA");
        kpg.initialize(1024);
        realCard.setPublicKey(java.util.Base64.getEncoder().encodeToString(kpg.generateKeyPair().getPublic().getEncoded()));
        cardRepository.save(realCard);

        mockMvc.perform(post("/api/staff/topup").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":20000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));

        // Tuyệt đối không gửi INS_TOPUP xuống thẻ giả, không khóa và không sửa số dư của thẻ thật trong DB
        verify(cardGatewayService, never()).topUp(any(), anyLong(), anyLong(), any());
        Card reloaded = cardRepository.findByCardUid(uid).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("ACTIVE");
        assertThat(reloaded.getWalletBalance()).isEqualTo(0L);
        assertThat(reloaded.getTxCounter()).isEqualTo(0L);
        assertThat(walletTransactionRepository.findByCardUidOrderByIdAsc(uid)).isEmpty();
    }

    @Test
    void topUpWithTamperedReceiptLocksCardForReconciliationWithoutPoisoningDbBalance() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String uid = issueCardViaStaff(staff, "Trịnh Chống Đầu Độc", "001098223098").path("issued").path("cardUid").asText();

        // Thẻ thật vượt qua verifyCardChallenge, nhưng phản hồi TOPUP bị sửa số dư thành 99,000,000₫ -> chữ ký sai
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) inv.callRealMethod();
            m.put("newBalance", 99_000_000L);
            m.put("txCounter", 999L);
            return m;
        }).when(cardGatewayService).topUp(any(), anyLong(), anyLong(), any());

        mockMvc.perform(post("/api/staff/topup").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":20000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));

        List<WalletTransaction> txs = walletTransactionRepository.findByCardUidOrderByIdAsc(uid);
        assertThat(txs).hasSize(1);
        assertThat(txs.get(0).getStatus()).isEqualTo(ReconciliationService.STATUS_PENDING);
        assertThat(txs.get(0).isSignatureVerified()).isFalse();

        // Thẻ bị khóa chờ đối soát nhưng số dư & txCounter trong DB KHÔNG bị ghi đè bởi dữ liệu chưa xác thực
        Card locked = cardRepository.findByCardUid(uid).orElseThrow();
        assertThat(locked.getStatus()).isEqualTo("LOCKED");
        assertThat(locked.getWalletBalance()).isEqualTo(0L);
        assertThat(locked.getTxCounter()).isEqualTo(0L);
        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .extracting(CardAuditLog::getAction).contains("RECONCILIATION_REQUIRED");
    }

    // ------------------------------------------------------------------ R2-3 PII at rest

    @Test
    void customerIdNumberAndDobAreEncryptedAtRestButLookupsAndUniquenessStillWork() throws Exception {
        Cookie staff = login("nhanvien", "Staff@123");
        String cccd = "001098223003";
        JsonNode issued = issueCardViaStaff(staff, "Lê Bảo Mật", cccd);
        String customerCode = issued.path("issued").path("customerId").asText();
        String activation = issued.path("issuedActivationCodeOnce").asText();

        // DB row contains no plaintext CCCD / DOB in ANY column
        Map<String, Object> dbRow = jdbc.queryForMap("SELECT * FROM customers WHERE customer_code = ?", customerCode);
        assertThat(dbRow.keySet()).doesNotContain("id_number", "dob");
        for (Map.Entry<String, Object> e : dbRow.entrySet()) {
            String v = e.getValue() instanceof byte[] b ? new String(b, StandardCharsets.ISO_8859_1) : String.valueOf(e.getValue());
            assertThat(v).as(e.getKey()).doesNotContain(cccd).doesNotContain("10/10/1998");
        }
        assertThat(String.valueOf(dbRow.get("id_number_enc"))).startsWith("enc:");
        assertThat(String.valueOf(dbRow.get("dob_enc"))).startsWith("enc:");
        assertThat(String.valueOf(dbRow.get("id_number_hmac"))).matches("[0-9a-f]{64}").isEqualTo(piiCrypto.blindIndex(cccd));
        // Application layer still sees plaintext
        Customer c = customerRepository.findByCustomerCode(customerCode).orElseThrow();
        assertThat(c.getIdNumber()).isEqualTo(cccd);
        assertThat(c.getDob()).isEqualTo("10/10/1998");
        assertThat(customerRepository.findByIdNumberHmac(piiCrypto.blindIndex(cccd))).isPresent();
        // ciphertext is bound to its column (AAD): swapping the columns does not decrypt
        assertThatThrownBy(() -> piiCrypto.decrypt(PiiCryptoService.CTX_DOB, String.valueOf(dbRow.get("id_number_enc"))))
                .isInstanceOf(IllegalStateException.class);

        // Duplicate CCCD still rejected: self-registration, staff issue with another customer code, raw insert
        mockMvc.perform(post("/api/customer-auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Kẻ Trùng\",\"dob\":\"20/05/1998\",\"idNumber\":\"" + cccd
                                + "\",\"phone\":\"0912000001\",\"password\":\"Customer123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.idNumber").isNotEmpty());
        mockMvc.perform(post("/api/card/reset").cookie(staff).header("X-Kiosk-Side", "admin")).andExpect(status().isOk());
        mockMvc.perform(post("/api/staff/issue").cookie(staff).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"KH-DUP-0001\",\"fullName\":\"Kẻ Trùng\",\"dob\":\"10/10/1998\",\"idNumber\":\""
                                + cccd + "\",\"tier\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.idNumber").isNotEmpty());
        Customer dup = new Customer();
        dup.setCustomerCode("KH-DUP-0002");
        dup.setFullName("Kẻ Trùng");
        dup.setDob("01/01/1990");
        dup.setIdNumber(" " + cccd + " ");
        assertThatThrownBy(() -> customerRepository.saveAndFlush(dup)).isInstanceOf(DataIntegrityViolationException.class);

        // Activation: wrong CCCD rejected, correct CCCD works
        String base = "{\"customerCode\":\"" + customerCode + "\",\"phone\":\"0911000099\",\"password\":\"Activate123\","
                + "\"activationCode\":\"" + activation + "\",\"idNumber\":\"%s\"}";
        mockMvc.perform(post("/api/customer-auth/activate").contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(base, "001098223999")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.activationCode").isNotEmpty());
        mockMvc.perform(post("/api/customer-auth/activate").contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(base, cccd)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerCode").value(customerCode));
    }

    @Test
    void v15JavaMigrationEncryptsLegacyPlaintextRows() throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:h2:mem:r2_v15_" + System.nanoTime() + ";MODE=PostgreSQL", "sa", "")) {
            try (Statement st = conn.createStatement()) {
                st.execute("CREATE TABLE customers (id BIGINT PRIMARY KEY, id_number VARCHAR(20), dob VARCHAR(12),"
                        + " id_number_enc TEXT, dob_enc TEXT, id_number_hmac VARCHAR(64))");
                st.execute("INSERT INTO customers (id, id_number, dob) VALUES (1, '001099000111', '01/02/1999')");
                st.execute("INSERT INTO customers (id, id_number, dob) VALUES (2, '001099000222', '03/04/1990')");
            }
            new V15__EncryptCustomerPii(piiCrypto).migrate(new Context() {
                @Override public Configuration getConfiguration() { return null; }
                @Override public Connection getConnection() { return conn; }
            });
            try (Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT id, id_number_enc, dob_enc, id_number_hmac FROM customers ORDER BY id")) {
                assertThat(rs.next()).isTrue();
                assertThat(piiCrypto.decrypt(PiiCryptoService.CTX_ID_NUMBER, rs.getString(2))).isEqualTo("001099000111");
                assertThat(piiCrypto.decrypt(PiiCryptoService.CTX_DOB, rs.getString(3))).isEqualTo("01/02/1999");
                assertThat(rs.getString(4)).isEqualTo(piiCrypto.blindIndex("001099000111"));
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(2)).startsWith("enc:").doesNotContain("001099000222");
            }
        }
    }

    @Test
    void piiSecretsFailFastWhenMissingShortOrShared() {
        String good = "a-sufficiently-long-pii-secret-0123456789";
        String other = "another-sufficiently-long-index-secret-0123";
        assertThatThrownBy(() -> new PiiCryptoService("", other)).hasMessageContaining("PII_KEY_SECRET");
        assertThatThrownBy(() -> new PiiCryptoService(good, "")).hasMessageContaining("PII_INDEX_SECRET");
        assertThatThrownBy(() -> new PiiCryptoService("too-short", other)).hasMessageContaining("32");
        assertThatThrownBy(() -> new PiiCryptoService(good, good)).hasMessageContaining("khác nhau");
        PiiCryptoService a = new PiiCryptoService(good, other);
        PiiCryptoService b = new PiiCryptoService(good + "x", other);
        String sealed = a.encrypt(PiiCryptoService.CTX_ID_NUMBER, "001098000001");
        assertThat(sealed).isNotEqualTo(a.encrypt(PiiCryptoService.CTX_ID_NUMBER, "001098000001")); // random IV
        assertThatThrownBy(() -> b.decrypt(PiiCryptoService.CTX_ID_NUMBER, sealed)).isInstanceOf(IllegalStateException.class);
        assertThat(a.blindIndex("001098000001")).isEqualTo(b.blindIndex(" 001098000001 ")); // index key only
    }

    // ------------------------------------------------------------------ R2-4 Kiosk fail-closed for unknown cards

    @Test
    void unregisteredOrKeylessCardIsRefusedForPinAndProfileOpsWithoutTouchingPinCounter() throws Exception {
        cardGatewayService.connect("customer", null);
        String uid = cardGatewayService.issueCard("customer", 0, null, "Thẻ Lạ");
        assertThat(cardRepository.findByCardUid(uid)).isEmpty();

        mockMvc.perform(post("/api/pin/create").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"123456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(KioskService.ERR_CARD_NOT_REGISTERED));
        assertThat(cardGatewayService.getCardStatus("customer").get("hasPin")).isEqualTo(false);

        // Chip already has a PIN (set out-of-band): wrong-PIN guessing via the kiosk must not burn tries
        cardGatewayService.createPin("customer", "123456");
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"99999" + i + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value(KioskService.ERR_CARD_NOT_REGISTERED));
        }
        assertThat(cardGatewayService.getCardStatus("customer").get("pinTries")).isEqualTo(3);
        mockMvc.perform(post("/api/pin/change").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"oldPin\":\"123456\",\"newPin\":\"654321\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(KioskService.ERR_CARD_NOT_REGISTERED));
        mockMvc.perform(post("/api/info").header("X-Kiosk-Side", "customer").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Nguyễn Văn Lạ\",\"dob\":\"15/07/2000\",\"idNumber\":\"001200001234\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(KioskService.ERR_CARD_NOT_REGISTERED));
        // status read stays available
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/state")
                        .header("X-Kiosk-Side", "customer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.card.isIssued").value(true));

        // Registered card WITHOUT a public key (e.g. legacy/demo record) is refused as well
        Customer c = new Customer();
        c.setCustomerCode("KH-R2-NOKEY");
        c.setFullName("Không Khóa");
        c.setDob("01/01/1995");
        c.setIdNumber("001095223004");
        c = customerRepository.save(c);
        Card card = new Card();
        card.setCardUid(uid);
        card.setCustomer(c);
        card.setStation(stationRepository.findByCode("ST-HN-01").orElseThrow());
        card.setPukCode("x");
        card.setStatus("ACTIVE");
        card = cardRepository.save(card);
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"000000\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(KioskService.ERR_NO_PUBLIC_KEY));
        assertThat(cardGatewayService.getCardStatus("customer").get("pinTries")).isEqualTo(3);

        // Registered under a FOREIGN public key (cloned/fake card) -> AUTH challenge fails, PIN untouched
        java.security.KeyPairGenerator kpg = java.security.KeyPairGenerator.getInstance("RSA");
        kpg.initialize(1024);
        card.setPublicKey(java.util.Base64.getEncoder().encodeToString(kpg.generateKeyPair().getPublic().getEncoded()));
        card = cardRepository.save(card);
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"000000\"}"))
                .andExpect(status().isBadRequest());
        assertThat(cardGatewayService.getCardStatus("customer").get("pinTries")).isEqualTo(3);

        // With the genuine key the same card works
        card.setPublicKey(cardGatewayService.getCardPublicKeyBase64("customer"));
        cardRepository.save(card);
        mockMvc.perform(post("/api/pin/verify").header("X-Kiosk-Side", "customer")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"123456\"}"))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ R2-5 BCrypt cost

    @Test
    void legacyLowCostPasswordHashStillVerifiesAndIsRehashedOnLogin() throws Exception {
        StaffAccount acc = new StaffAccount();
        acc.setUsername("probe_rehash");
        acc.setStaffCode("PRB-rehash");
        acc.setPasswordHash(new BCryptPasswordEncoder(4).encode("Probe@1234"));
        acc.setFullName("Nhân Viên Băm Lại");
        acc.setRole("STAFF");
        acc.setStation(stationRepository.findByCode("ST-HN-01").orElseThrow());
        acc.setActive(true);
        staffAccountRepository.save(acc);

        login("probe_rehash", "Probe@1234");
        String upgraded = staffAccountRepository.findByUsername("probe_rehash").orElseThrow().getPasswordHash();
        // test profile cost (xanhsm.security.password.bcrypt-cost=10); dev/prod default 12 (DevProfileDefaultsTest)
        assertThat(upgraded).startsWith("$2a$10$");
        assertThat(passwordEncoder.matches("Probe@1234", upgraded)).isTrue();
        login("probe_rehash", "Probe@1234");
    }

    // ================================================================== helpers

    private org.springframework.test.web.servlet.RequestBuilder unblock(Cookie actor, String puk) {
        return post("/api/staff/unblock").cookie(actor)
                .contentType(MediaType.APPLICATION_JSON).content("{\"puk\":\"" + puk + "\"}");
    }

    private org.springframework.test.web.servlet.RequestBuilder swap(String oldBat, String newBat, int soc) {
        return post("/api/rental/swap-battery").header("X-Kiosk-Side", "customer")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"oldBatterySerial\":\"" + oldBat + "\",\"newBatterySerial\":\"" + newBat + "\",\"returnedSoc\":" + soc + "}");
    }

    private void prepareWalletAndRent(Cookie staff, String uid) throws Exception {
        mockMvc.perform(post("/api/staff/topup").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":50000}"))
                .andExpect(status().isOk());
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

    private void moveCardToCounter(String uid, Cookie staff) throws Exception {
        mockMvc.perform(post("/api/card/disconnect").header("X-Kiosk-Side", "customer")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/select-sim").cookie(staff).header("X-Kiosk-Side", "admin")
                .contentType(MediaType.APPLICATION_JSON).content("{\"cardUid\":\"" + uid + "\"}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/card/connect").cookie(staff).header("X-Kiosk-Side", "admin")).andExpect(status().isOk());
    }

    private JsonNode issueCardViaStaff(Cookie staff, String fullName, String idNumber) throws Exception {
        mockMvc.perform(post("/api/card/reset").cookie(staff).header("X-Kiosk-Side", "admin"))
                .andExpect(status().isOk());
        MvcResult res = mockMvc.perform(post("/api/staff/issue").cookie(staff)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"" + fullName + "\",\"dob\":\"10/10/1998\",\"idNumber\":\"" + idNumber + "\",\"tier\":0}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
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
        Station home = stationRepository.findByCode("ST-HN-01").orElseThrow();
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
}
