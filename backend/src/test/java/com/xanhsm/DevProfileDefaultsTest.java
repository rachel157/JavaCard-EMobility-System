package com.xanhsm;

import com.xanhsm.config.DefaultAccountGuard;
import com.xanhsm.config.DemoDataSeeder;
import com.xanhsm.entity.Battery;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.RentalSession;
import com.xanhsm.entity.StaffAccount;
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
import com.xanhsm.service.ActivationCodeService;
import com.xanhsm.service.CardGatewayService;
import com.xanhsm.service.ReconciliationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Profile dev phải chạy được ngay không cần biến môi trường mới, và khóa dẫn xuất bảo vệ khóa Issuer
 * phải GIỐNG HỆT trước đây (trước kia lấy từ JWT secret) để dữ liệu dev cũ vẫn giải mã được.
 * Dùng CSDL H2 riêng để DemoDataSeeder (dev) không ảnh hưởng các test khác.
 */
@SpringBootTest
@ActiveProfiles("dev")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:xanh_sm_dev_smoke;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "xanhsm.storage.r2.enabled=false"
})
class DevProfileDefaultsTest {

    @Autowired private Environment env;
    @Autowired private ApplicationContext context;
    @Autowired private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    @Autowired private DemoDataSeeder demoDataSeeder;
    @Autowired private CardGatewayService cardGatewayService;
    @Autowired private ActivationCodeService activationCodeService;
    @Autowired private StationRepository stationRepository;
    @Autowired private StaffAccountRepository staffAccountRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private CardRepository cardRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private BatteryRepository batteryRepository;
    @Autowired private RentalSessionRepository rentalSessionRepository;
    @Autowired private WalletTransactionRepository walletTransactionRepository;
    @Autowired private CardAuditLogRepository cardAuditLogRepository;
    @Autowired private AuthAuditLogRepository authAuditLogRepository;

    @Test
    void devProfileStartsWithDevOnlyDefaultsAndKeepsLegacyIssuerKeyDerivation() {
        assertThat(env.getProperty("xanhsm.kiosk.api-key")).isNotBlank();
        assertThat(env.getProperty("xanhsm.cookie.secure", Boolean.class)).isFalse();
        assertThat(env.getProperty("xanhsm.issuer.key-secret")).isEqualTo(env.getProperty("xanhsm.jwt.secret"));
        assertThat(context.getBeansOfType(DefaultAccountGuard.class)).isEmpty();
        // R2-5: mật khẩu nhân viên/khách hàng băm BCrypt cost 12 ngoài profile test; hash cost 10 cũ vẫn hợp lệ
        assertThat(passwordEncoder.encode("Dev@12345")).startsWith("$2a$12$");
        String legacy = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(10).encode("Legacy@123");
        assertThat(passwordEncoder.matches("Legacy@123", legacy)).isTrue();
        assertThat(passwordEncoder.upgradeEncoding(legacy)).isTrue();
        // R2-3: dev có khóa PII mặc định (khác nhau, >= 32 ký tự)
        assertThat(env.getProperty("xanhsm.pii.key-secret")).hasSizeGreaterThanOrEqualTo(32)
                .isNotEqualTo(env.getProperty("xanhsm.pii.index-secret"));
    }

    @Test
    void demoDataSeederPopulatesLiveVirtualCardsMultiStationAssetsAndReconciliationDataIdempotently() {
        // 1. 5 trạm đều có nhân sự + 1 nhân sự bị khóa
        assertThat(stationRepository.count()).isEqualTo(5);
        List<StaffAccount> allStaff = staffAccountRepository.findAll();
        assertThat(allStaff).extracting(StaffAccount::getUsername)
                .contains("admin", "nhanvien", "nhanvien_hk", "nhanvien_md", "nhanvien_dd", "nhanvien_ht", "nhanvien_cu");
        assertThat(staffAccountRepository.findByUsername("nhanvien_cu").orElseThrow().isActive()).isFalse();

        // 2. Khay thẻ ảo jCardSim có 4 thẻ sống + 1 phôi trắng; cả 2 đầu đọc đều đang ngắt kết nối
        assertThat(cardGatewayService.isConnected("customer")).isFalse();
        assertThat(cardGatewayService.isConnected("admin")).isFalse();
        List<Map<String, Object>> slots = cardGatewayService.listVirtualCards("customer");
        assertThat(slots).hasSize(5);
        assertThat(cardGatewayService.isUidInTray("ST01-260101-0001")).isTrue();
        assertThat(cardGatewayService.isUidInTray("ST01-260101-0002")).isTrue();
        assertThat(cardGatewayService.isUidInTray("ST01-260101-0003")).isTrue();
        assertThat(cardGatewayService.isUidInTray("ST01-260101-0004")).isTrue();

        // Kiểm tra từng thẻ sống khớp khóa công khai chip & trạng thái demo
        Card card1 = cardRepository.findByCardUid("ST01-260101-0001").orElseThrow();
        assertThat(card1.getPublicKey()).isNotBlank();
        assertThat(card1.isHasPin()).isTrue();
        assertThat(card1.isHasAvatar()).isTrue();
        assertThat(card1.getWalletBalance()).isEqualTo(119_000L);
        assertThat(card1.getEcoPoints()).isEqualTo(10L);
        Customer c1 = customerRepository.findById(card1.getCustomer().getId()).orElseThrow();
        assertThat(c1.getAvatarBytes()).isNotEmpty();

        cardGatewayService.selectVirtualCard("customer", "ST01-260101-0001");
        cardGatewayService.verifyCardChallenge("customer", "ST01-260101-0001", card1.getPublicKey());
        cardGatewayService.verifyPin("customer", "123456");
        List<Map<String, Object>> onChipLogs = cardGatewayService.getOnCardTxLogs("customer");
        assertThat(onChipLogs).extracting(m -> String.valueOf(m.get("txType")))
                .contains("TOPUP", "ECO_REWARD", "PAY_RENTAL", "REDEEM_ECO");
        cardGatewayService.logout("customer");
        cardGatewayService.disconnect("customer");

        Card card2 = cardRepository.findByCardUid("ST01-260101-0002").orElseThrow();
        assertThat(card2.getPublicKey()).isNotBlank();
        assertThat(card2.getWalletBalance()).isEqualTo(80_000L);
        cardGatewayService.selectVirtualCard("customer", "ST01-260101-0002");
        cardGatewayService.verifyCardChallenge("customer", "ST01-260101-0002", card2.getPublicKey());
        cardGatewayService.verifyPin("customer", "123456");
        Map<String, Object> rental2 = cardGatewayService.getRentalState("customer");
        assertThat(rental2.get("renting")).isEqualTo(true);
        assertThat(rental2.get("vehicleId")).isEqualTo("EV-HN-002");
        cardGatewayService.logout("customer");
        cardGatewayService.disconnect("customer");

        Card card3 = cardRepository.findByCardUid("ST01-260101-0003").orElseThrow();
        assertThat(card3.getPublicKey()).isNotBlank();
        assertThat(card3.isHasPin()).isFalse();
        assertThat(card3.isHasAvatar()).isFalse();
        Customer c3 = customerRepository.findById(card3.getCustomer().getId()).orElseThrow();
        assertThat(c3.getAvatarBytes()).isNotEmpty();
        assertThat(c3.getPasswordHash()).isNull();
        assertThat(activationCodeService.matches(c3, "XSMDEV2345")).isTrue();

        Card card4 = cardRepository.findByCardUid("ST01-260101-0004").orElseThrow();
        assertThat(card4.getPublicKey()).isNotBlank();
        assertThat(card4.isPinLocked()).isTrue();
        assertThat(card4.getPinTries()).isEqualTo((short) 0);
        assertThat(card4.getWalletBalance()).isEqualTo(45_000L);

        // 3. Đội xe 12 xe đủ 3 trạng thái & tủ pin đủ 4 trạng thái + pin gần ngưỡng bảo trì
        List<Vehicle> vehicles = vehicleRepository.findAll();
        assertThat(vehicles).hasSize(12);
        assertThat(vehicles).extracting(Vehicle::getStatus)
                .contains("AVAILABLE", "RENTED", "MAINTENANCE");

        List<Battery> batteries = batteryRepository.findAll();
        assertThat(batteries).extracting(Battery::getStatus)
                .contains("AVAILABLE", "IN_USE", "CHARGING", "MAINTENANCE");
        assertThat(batteries).anyMatch(b -> "AVAILABLE".equals(b.getStatus()) && b.getCycleCount() >= 900);

        // 4. Lịch sử chuyến đi đủ 10 chuyến với công thức cước chuẩn 400đ/phút
        List<RentalSession> trips = rentalSessionRepository.findAll();
        assertThat(trips).hasSizeGreaterThanOrEqualTo(10);
        assertThat(trips).filteredOn(t -> "ACTIVE".equals(t.getStatus())).hasSize(2);
        assertThat(trips).filteredOn(t -> "COMPLETED".equals(t.getStatus()))
                .allSatisfy(t -> assertThat(t.getGrossFee()).isEqualTo(t.getBilledMinutes() * 400));

        // 5. Giao dịch ví đủ 4 loại & 3 trạng thái (gồm 2 PENDING_RECONCILIATION: 1 hợp lệ + 1 cảnh báo, và 1 RESOLVED)
        List<WalletTransaction> txs = walletTransactionRepository.findAll();
        assertThat(txs).extracting(WalletTransaction::getTxType)
                .contains("TOPUP", "PAY_RENTAL", "ECO_REWARD", "REDEEM_ECO");
        List<WalletTransaction> pending = txs.stream()
                .filter(t -> ReconciliationService.STATUS_PENDING.equals(t.getStatus())).toList();
        assertThat(pending).hasSize(2);
        assertThat(pending).anyMatch(WalletTransaction::isSignatureVerified);
        assertThat(pending).anyMatch(t -> !t.isSignatureVerified());
        assertThat(txs).anyMatch(t -> ReconciliationService.STATUS_RESOLVED.equals(t.getStatus()));

        // 6. Nhật ký kiểm toán & bảo mật phong phú
        assertThat(cardAuditLogRepository.findAll()).extracting(CardAuditLog::getAction)
                .contains("ISSUE_CARD", "LOCK_CARD", "RESET_PUK", "OVERWRITE_CARD",
                        "FORCE_CLOSE_VEHICLE", "RECONCILIATION_REQUIRED", "RECONCILIATION_RESOLVED");
        assertThat(authAuditLogRepository.count()).isGreaterThanOrEqualTo(3);

        // 7. Gọi lại seedDemoData() lần 2 phải hoàn toàn idempotent
        long cardCount = cardRepository.count();
        long tripCount = rentalSessionRepository.count();
        long txCount = walletTransactionRepository.count();
        long auditCount = cardAuditLogRepository.count();
        long authCount = authAuditLogRepository.count();

        demoDataSeeder.seedDemoData();

        assertThat(cardRepository.count()).isEqualTo(cardCount);
        assertThat(rentalSessionRepository.count()).isEqualTo(tripCount);
        assertThat(walletTransactionRepository.count()).isEqualTo(txCount);
        assertThat(cardAuditLogRepository.count()).isEqualTo(auditCount);
        assertThat(authAuditLogRepository.count()).isEqualTo(authCount);
        assertThat(cardGatewayService.listVirtualCards("customer")).hasSize(5);
    }
}
