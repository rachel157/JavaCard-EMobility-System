package com.xanhsm;

import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.WalletTransaction;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import com.xanhsm.service.ReconciliationService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminSecurityAndWalletAuditIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private StationRepository stationRepository;
    @Autowired private StaffAccountRepository staffAccountRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private CardRepository cardRepository;
    @Autowired private WalletTransactionRepository walletTransactionRepository;
    @Autowired private CardAuditLogRepository cardAuditLogRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @BeforeEach
    @AfterEach
    void cleanup() {
        walletTransactionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();
    }

    @Test
    void adminCanFilterWalletTransactionsAndInspectRsaVerificationSummary() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Cookie staffCookie = login("nhanvien", "Staff@123");
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();

        mockMvc.perform(get("/api/admin/wallet-transactions").cookie(staffCookie))
                .andExpect(status().isForbidden());

        Customer c1 = saveCustomer("KH-SEC-01", "Đinh Bảo Mật", "001094123123");
        saveCard("SECCARD01", c1, st1);

        Instant d1 = LocalDate.of(2026, 8, 10).atTime(9, 0).toInstant(ZoneOffset.UTC);
        Instant d2 = LocalDate.of(2026, 8, 12).atTime(14, 0).toInstant(ZoneOffset.UTC);

        saveTx("SECCARD01", c1.getId(), st1.getId(), "TOPUP", 1, 50000, 0, 50000, d1, true);
        saveTx("SECCARD01", c1.getId(), st1.getId(), "PAY_RENTAL", 2, 12000, 50000, 38000, d2, false);

        mockMvc.perform(get("/api/admin/wallet-transactions").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions.length()").value(2))
                .andExpect(jsonPath("$.data.summary.totalCount").value(2))
                .andExpect(jsonPath("$.data.summary.verifiedCount").value(1))
                .andExpect(jsonPath("$.data.summary.failedCount").value(1))
                .andExpect(jsonPath("$.data.summary.totalTopup").value(50000))
                .andExpect(jsonPath("$.data.summary.totalPaid").value(12000));

        mockMvc.perform(get("/api/admin/wallet-transactions")
                        .param("txType", "PAY_RENTAL")
                        .param("verified", "false")
                        .param("from", "2026-08-12")
                        .param("to", "2026-08-12")
                        .cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions.length()").value(1))
                .andExpect(jsonPath("$.data.transactions[0].txType").value("PAY_RENTAL"))
                .andExpect(jsonPath("$.data.transactions[0].signatureVerified").value(false));
    }

    @Test
    void adminSecurityCenterExposesIssuerPublicKeyInfoAndSensitiveLogsWithoutPrivateKey() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Cookie staffCookie = login("nhanvien", "Staff@123");
        StaffAccount adminAcc = staffAccountRepository.findByUsername("admin").orElseThrow();

        mockMvc.perform(get("/api/admin/security-center").cookie(staffCookie))
                .andExpect(status().isForbidden());

        CardAuditLog sensitive = new CardAuditLog();
        sensitive.setActorStaffId(adminAcc.getId());
        sensitive.setActorRole("ADMIN");
        sensitive.setAction("RESET_PUK");
        sensitive.setDetails("Cấp lại PUK khẩn cấp");
        cardAuditLogRepository.save(sensitive);

        CardAuditLog normal = new CardAuditLog();
        normal.setActorStaffId(adminAcc.getId());
        normal.setActorRole("ADMIN");
        normal.setAction("CREATE_BATTERY");
        normal.setDetails("Thêm pin mới");
        cardAuditLogRepository.save(normal);

        MvcResult res = mockMvc.perform(get("/api/admin/security-center").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.issuerKey.keyName").value("ISSUER_RSA_1024"))
                .andExpect(jsonPath("$.data.issuerKey.algorithm").value("RSA"))
                .andExpect(jsonPath("$.data.issuerKey.keySizeBits").value(1024))
                .andExpect(jsonPath("$.data.issuerKey.fingerprintSha256").isNotEmpty())
                .andExpect(jsonPath("$.data.recentSensitiveLogs.length()").value(1))
                .andExpect(jsonPath("$.data.recentSensitiveLogs[0].action").value("RESET_PUK"))
                .andReturn();

        String body = res.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).doesNotContain("privateKey");
        assertThat(body).doesNotContain("private_key");
    }

    @Test
    void unlockAndDeleteAreBlockedWhileCardHasPendingReconciliationUntilAdminResolves() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Cookie staffCookie = login("nhanvien", "Staff@123");
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();

        Customer c = saveCustomer("KH-REC-01", "Nguyễn Đối Soát", "001094123501");
        Card card = saveCardWithState("RECONCARD1", c, st1, "LOCKED", 0L, 0L);

        WalletTransaction tx1 = saveTxWithStatus("RECONCARD1", c.getId(), st1.getId(),
                "TOPUP", 1, 50000, 0, 50000, Instant.now(), true, ReconciliationService.STATUS_PENDING);
        WalletTransaction tx2 = saveTxWithStatus("RECONCARD1", c.getId(), st1.getId(),
                "TOPUP", 2, 100000, 50000, 150000, Instant.now(), false, ReconciliationService.STATUS_PENDING);

        // 1. Không cho STAFF hoặc ADMIN mở khóa / xóa thẻ khi còn PENDING_RECONCILIATION
        mockMvc.perform(post("/api/staff/cards/" + card.getCardUid() + "/unlock").cookie(staffCookie))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
        mockMvc.perform(post("/api/admin/cards/" + card.getCardUid() + "/unlock").cookie(adminCookie))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
        mockMvc.perform(delete("/api/staff/cards/" + card.getCardUid()).cookie(staffCookie))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
        mockMvc.perform(delete("/api/admin/cards/" + card.getCardUid()).cookie(adminCookie))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
        assertThat(cardRepository.findByCardUid("RECONCARD1").orElseThrow().getStatus()).isEqualTo("LOCKED");

        // 2. STAFF không có quyền gọi endpoint chốt đối soát của ADMIN
        mockMvc.perform(post("/api/admin/wallet-transactions/" + tx1.getId() + "/resolve")
                        .cookie(staffCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Staff thử chốt\",\"unlockCard\":true}"))
                .andExpect(status().isForbidden());

        // 3. Thiếu ghi chú -> 400 fieldErrors.note
        mockMvc.perform(post("/api/admin/wallet-transactions/" + tx1.getId() + "/resolve")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"  \",\"unlockCard\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.note").isNotEmpty());

        // 4. Chốt tx1 với unlockCard=true nhưng vẫn còn tx2 đang treo -> thẻ PHẢI giữ LOCKED
        mockMvc.perform(post("/api/admin/wallet-transactions/" + tx1.getId() + "/resolve")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Đã khớp phiếu thu nạp tiền đợt 1\",\"unlockCard\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transaction.status").value("RESOLVED"))
                .andExpect(jsonPath("$.data.remainingPending").value(true))
                .andExpect(jsonPath("$.data.cardUnlocked").value(false))
                .andExpect(jsonPath("$.data.cardStatus").value("LOCKED"));
        assertThat(cardRepository.findByCardUid("RECONCARD1").orElseThrow().getStatus()).isEqualTo("LOCKED");

        // 5. Chốt lại tx1 lần 2 -> 400
        mockMvc.perform(post("/api/admin/wallet-transactions/" + tx1.getId() + "/resolve")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Chốt trùng\",\"unlockCard\":false}"))
                .andExpect(status().isBadRequest());

        // 6. Chốt tx2 (chữ ký cảnh báo) với unlockCard=false -> giữ thẻ LOCKED nhưng hết pending
        mockMvc.perform(post("/api/admin/wallet-transactions/" + tx2.getId() + "/resolve")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Đã kiểm tra log chip, giữ khóa điều tra\",\"unlockCard\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transaction.status").value("RESOLVED"))
                .andExpect(jsonPath("$.data.remainingPending").value(false))
                .andExpect(jsonPath("$.data.cardUnlocked").value(false))
                .andExpect(jsonPath("$.data.cardStatus").value("LOCKED"));
        assertThat(cardRepository.findByCardUid("RECONCARD1").orElseThrow().getStatus()).isEqualTo("LOCKED");

        // 7. Hết giao dịch chờ đối soát -> mở khóa được bình thường, audit + summary phản ánh đầy đủ
        mockMvc.perform(get("/api/admin/wallet-transactions").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.pendingCount").value(0));

        mockMvc.perform(get("/api/admin/security-center").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recentSensitiveLogs[0].action").value("RECONCILIATION_RESOLVED"));

        mockMvc.perform(post("/api/admin/cards/" + card.getCardUid() + "/unlock").cookie(adminCookie))
                .andExpect(status().isOk());
        assertThat(cardRepository.findByCardUid("RECONCARD1").orElseThrow().getStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void adminResolveReconciliationWithUnlockTrueUnlocksCardWhenNoPendingRemains() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();

        Customer c = saveCustomer("KH-REC-02", "Trần Chốt Mở Thẻ", "001094123502");
        saveCardWithState("RECONCARD2", c, st1, "LOCKED", 50000L, 0L);
        WalletTransaction tx = saveTxWithStatus("RECONCARD2", c.getId(), st1.getId(),
                "TOPUP", 1, 50000, 0, 50000, Instant.now(), true, ReconciliationService.STATUS_PENDING);

        mockMvc.perform(post("/api/admin/wallet-transactions/" + tx.getId() + "/resolve")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Đã khớp log on-chip và chứng từ nạp ví\",\"unlockCard\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transaction.status").value("RESOLVED"))
                .andExpect(jsonPath("$.data.remainingPending").value(false))
                .andExpect(jsonPath("$.data.cardUnlocked").value(true))
                .andExpect(jsonPath("$.data.cardStatus").value("ACTIVE"));

        assertThat(walletTransactionRepository.findById(tx.getId()).orElseThrow().getStatus()).isEqualTo("RESOLVED");
        assertThat(cardRepository.findByCardUid("RECONCARD2").orElseThrow().getStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void staffCannotDeleteCardWithRemainingBalanceOrEcoPointsButAdminCanAfterSettlement() throws Exception {
        Cookie adminCookie = login("admin", "Admin@123");
        Cookie staffCookie = login("nhanvien", "Staff@123");
        Station st1 = stationRepository.findByCode("ST-HN-01").orElseThrow();

        Customer c = saveCustomer("KH-BAL-01", "Lê Còn Số Dư", "001094123503");
        saveCardWithState("BALCARD01", c, st1, "ACTIVE", 50000L, 10L);

        mockMvc.perform(delete("/api/staff/cards/BALCARD01").cookie(staffCookie))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
        assertThat(cardRepository.findByCardUid("BALCARD01").orElseThrow().getStatus()).isEqualTo("ACTIVE");

        mockMvc.perform(delete("/api/admin/cards/BALCARD01").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
        assertThat(cardRepository.findByCardUid("BALCARD01").orElseThrow().getStatus()).isEqualTo("DELETED");
        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc())
                .anySatisfy(log -> {
                    assertThat(log.getAction()).isEqualTo("DELETE_CARD");
                    assertThat(log.getCardUid()).isEqualTo("BALCARD01");
                    assertThat(log.getDetails()).contains("50");
                });
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return res.getResponse().getCookie("xanhsm_token");
    }

    private Customer saveCustomer(String code, String name, String idNum) {
        Customer c = new Customer();
        c.setCustomerCode(code);
        c.setFullName(name);
        c.setDob("01/01/1994");
        c.setIdNumber(idNum);
        return customerRepository.save(c);
    }

    private void saveCard(String uid, Customer c, Station st) {
        saveCardWithState(uid, c, st, "ACTIVE", 0L, 0L);
    }

    private Card saveCardWithState(String uid, Customer c, Station st, String status, long balance, long ecoPoints) {
        Card card = new Card();
        card.setCardUid(uid);
        card.setCustomer(c);
        card.setStation(st);
        card.setTier((short) 0);
        card.setPukCode(passwordEncoder.encode("12345678"));
        card.setStatus(status);
        card.setWalletBalance(balance);
        card.setEcoPoints(ecoPoints);
        return cardRepository.save(card);
    }

    private void saveTx(String cardUid, Long customerId, Long stationId, String txType, long counter,
                        int amount, long before, long after, Instant ts, boolean verified) {
        saveTxWithStatus(cardUid, customerId, stationId, txType, counter, amount, before, after, ts,
                verified, ReconciliationService.STATUS_COMPLETED);
    }

    private WalletTransaction saveTxWithStatus(String cardUid, Long customerId, Long stationId, String txType,
                                               long counter, int amount, long before, long after, Instant ts,
                                               boolean verified, String status) {
        WalletTransaction tx = new WalletTransaction();
        tx.setCardUid(cardUid);
        tx.setCustomerId(customerId);
        tx.setStationId(stationId);
        tx.setTxType(txType);
        tx.setTxCounter(counter);
        tx.setAmount(amount);
        tx.setBalanceBefore(before);
        tx.setBalanceAfter(after);
        tx.setTxTimestamp(ts);
        tx.setServerNonceHex("0102030405060708");
        tx.setRsaSignatureBase64("AAAA");
        tx.setSignatureVerified(verified);
        tx.setStatus(status);
        return walletTransactionRepository.save(tx);
    }
}
