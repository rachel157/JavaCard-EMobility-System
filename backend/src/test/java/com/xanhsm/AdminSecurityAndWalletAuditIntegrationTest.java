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
        Card card = new Card();
        card.setCardUid(uid);
        card.setCustomer(c);
        card.setStation(st);
        card.setTier((short) 0);
        card.setPukCode(passwordEncoder.encode("12345678"));
        card.setStatus("ACTIVE");
        cardRepository.save(card);
    }

    private void saveTx(String cardUid, Long customerId, Long stationId, String txType, long counter,
                        int amount, long before, long after, Instant ts, boolean verified) {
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
        walletTransactionRepository.save(tx);
    }
}
