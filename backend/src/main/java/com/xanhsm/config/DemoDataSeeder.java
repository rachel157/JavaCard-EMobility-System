package com.xanhsm.config;

import com.xanhsm.entity.AuthAuditLog;
import com.xanhsm.entity.Battery;
import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.RentalSession;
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
import com.xanhsm.service.ActivationCodeService;
import com.xanhsm.service.CardGatewayService;
import com.xanhsm.service.KioskService;
import com.xanhsm.service.PiiCryptoService;
import com.xanhsm.service.ReconciliationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Bộ seed dữ liệu minh họa trực quan CHỈ chạy ở profile {@code dev} (không chạy ở test/prod).
 *
 * Gồm 2 lớp:
 *   1) Dữ liệu nền & lịch sử đa trạm trong CSDL (idempotent qua restart): 5 trạm, 7 tài khoản nhân sự,
 *      12 xe điện đủ 3 trạng thái, tủ pin đủ 4 trạng thái + pin gần ngưỡng bảo trì, 10 chuyến đi chuẩn 400đ/phút,
 *      sổ đối soát ví đủ COMPLETED / PENDING_RECONCILIATION / RESOLVED, nhật ký kiểm toán & đăng nhập.
 *   2) 4 thẻ ảo jCardSim sống + 1 phôi trắng sẵn trong khay thẻ (ký RSA-1024 & mã hóa AES-128 thật trên chip)
 *      để trình diễn ngay mọi luồng tại Trạm Kiosk (/), Quầy Nhân viên (/staff) và App Khách hàng (/app).
 */
@Component
@Profile("dev")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    public static final String UID_LIVE_VIP = "ST01-260101-0001";
    public static final String UID_LIVE_RENTING = "ST01-260101-0002";
    public static final String UID_LIVE_NEW_NO_PIN = "ST01-260101-0003";
    public static final String UID_LIVE_PIN_LOCKED = "ST01-260101-0004";
    public static final String DEMO_ACTIVATION_CODE = "XSMDEV2345";
    public static final String DEMO_PIN = "123456";

    private static final String UID_RECON_VERIFIED = "ST01-260101-0005";
    private static final String UID_RECON_TAMPERED = "ST02-260101-0001";
    private static final String UID_HK_RENTING = "ST02-260101-0002";
    private static final String UID_MD_ACTIVE = "ST03-260101-0001";
    private static final String UID_DD_RESOLVED = "ST04-260101-0001";

    private final StationRepository stationRepository;
    private final StaffAccountRepository staffAccountRepository;
    private final CustomerRepository customerRepository;
    private final CardRepository cardRepository;
    private final VehicleRepository vehicleRepository;
    private final BatteryRepository batteryRepository;
    private final RentalSessionRepository rentalSessionRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final CardAuditLogRepository auditLogRepository;
    private final AuthAuditLogRepository authAuditLogRepository;
    private final CardGatewayService cardGateway;
    private final PiiCryptoService piiCrypto;
    private final PasswordEncoder passwordEncoder;
    private final PasswordEncoder secretCodeEncoder;
    private final boolean seedEnabled;

    public DemoDataSeeder(
            StationRepository stationRepository,
            StaffAccountRepository staffAccountRepository,
            CustomerRepository customerRepository,
            CardRepository cardRepository,
            VehicleRepository vehicleRepository,
            BatteryRepository batteryRepository,
            RentalSessionRepository rentalSessionRepository,
            WalletTransactionRepository walletTransactionRepository,
            CardAuditLogRepository auditLogRepository,
            AuthAuditLogRepository authAuditLogRepository,
            CardGatewayService cardGateway,
            PiiCryptoService piiCrypto,
            PasswordEncoder passwordEncoder,
            @Qualifier("secretCodeEncoder") PasswordEncoder secretCodeEncoder,
            @Value("${xanhsm.demo.seed-enabled:true}") boolean seedEnabled
    ) {
        this.stationRepository = stationRepository;
        this.staffAccountRepository = staffAccountRepository;
        this.customerRepository = customerRepository;
        this.cardRepository = cardRepository;
        this.vehicleRepository = vehicleRepository;
        this.batteryRepository = batteryRepository;
        this.rentalSessionRepository = rentalSessionRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.auditLogRepository = auditLogRepository;
        this.authAuditLogRepository = authAuditLogRepository;
        this.cardGateway = cardGateway;
        this.piiCrypto = piiCrypto;
        this.passwordEncoder = passwordEncoder;
        this.secretCodeEncoder = secretCodeEncoder;
        this.seedEnabled = seedEnabled;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!seedEnabled) {
            log.info("DemoDataSeeder: disabled via xanhsm.demo.seed-enabled=false.");
            return;
        }
        seedDemoData();
    }

    @Transactional
    public void seedDemoData() {
        Station stCg = stationRepository.findByCode("ST-HN-01").orElse(null);
        Station stHk = stationRepository.findByCode("ST-HN-02").orElse(null);
        Station stMd = stationRepository.findByCode("ST-HN-03").orElse(null);
        Station stDd = stationRepository.findByCode("ST-HN-04").orElse(null);
        Station stHt = stationRepository.findByCode("ST-HN-05").orElse(null);
        if (stCg == null || stHk == null || stMd == null || stDd == null || stHt == null) {
            return;
        }

        Instant now = Instant.now();
        LazyHash staffHash = new LazyHash(() -> passwordEncoder.encode("Staff@123"));
        LazyHash customerHash = new LazyHash(() -> passwordEncoder.encode("Customer@123"));

        // 1. Nhân sự đủ 5 trạm + 1 nhân sự bị khóa
        StaffAccount adminAcc = staffAccountRepository.findByUsername("admin").orElse(null);
        StaffAccount staffCg = staffAccountRepository.findByUsername("nhanvien").orElse(null);
        StaffAccount staffHk = ensureStaff("nhanvien_hk", staffHash, "Nhân viên Quầy Hoàn Kiếm", stHk, true);
        StaffAccount staffMd = ensureStaff("nhanvien_md", staffHash, "Nhân viên Quầy Mỹ Đình", stMd, true);
        StaffAccount staffDd = ensureStaff("nhanvien_dd", staffHash, "Nhân viên Quầy Đống Đa", stDd, true);
        ensureStaff("nhanvien_ht", staffHash, "Nhân viên Quầy Hồ Tây", stHt, true);
        ensureStaff("nhanvien_cu", staffHash, "Nhân viên Nghỉ Việc (Đã khóa)", stHk, false);

        // 2. Mở rộng đội xe lên 12 xe & bổ sung tủ pin đa trạng thái across 5 trạm
        ensureVehicleAndBattery("EV-HN-011", stDd, "VinFast Klara S", "BAT-2026-0011", (short) 93);
        ensureVehicleAndBattery("EV-HN-012", stHt, "Dat Bike Quantum", "BAT-2026-0012", (short) 90);
        seedBatteriesAcrossStations(stCg, stHk, stMd, stDd, stHt);

        // 3. Khách hàng (kèm ảnh đại diện Java2D nội bộ & khách chờ kích hoạt App)
        byte[] av1 = generateDemoAvatarJpeg("MA", new Color(0, 181, 173), new Color(15, 118, 110));
        byte[] av2 = generateDemoAvatarJpeg("GB", new Color(37, 99, 235), new Color(30, 64, 175));
        byte[] av3 = generateDemoAvatarJpeg("TH", new Color(217, 119, 6), new Color(180, 83, 9));
        byte[] av4 = generateDemoAvatarJpeg("QD", new Color(124, 58, 237), new Color(91, 33, 182));
        byte[] av5 = generateDemoAvatarJpeg("HL", new Color(220, 38, 38), new Color(153, 27, 27));
        byte[] av6 = generateDemoAvatarJpeg("MQ", new Color(14, 116, 144), new Color(21, 94, 117));
        byte[] av7 = generateDemoAvatarJpeg("HY", new Color(5, 150, 105), new Color(6, 95, 70));
        byte[] av8 = generateDemoAvatarJpeg("TK", new Color(71, 85, 105), new Color(30, 41, 59));
        byte[] av9 = generateDemoAvatarJpeg("TV", new Color(219, 39, 119), new Color(157, 23, 77));

        Customer c1 = ensureCustomer("KH-CG-0001", "Nguyễn Minh Anh", "12/04/1998", "001098001001",
                "0901000001", "minhanh@xanhsm.test", customerHash, null, av1);
        Customer c2 = ensureCustomer("KH-CG-0002", "Phạm Gia Bảo", "25/09/1995", "001095001002",
                "0901000002", "giabao@xanhsm.test", customerHash, null, av2);
        // Khách chưa kích hoạt App -> CCCD riêng biệt (001200001033) để không trùng dữ liệu seed cũ,
        // luôn có mã kích hoạt dùng 1 lần XSMDEV2345 (10 ký tự hợp lệ theo regex FE/BE)
        Customer c3 = ensureCustomer("KH-CG-0003", "Lê Thu Hà", "03/11/2000", "001200001033",
                null, null, null, DEMO_ACTIVATION_CODE, av3);
        Customer c4 = ensureCustomer("KH-CG-0004", "Trần Quốc Dũng", "14/03/1997", "001097001004",
                "0901000004", "quocdung@xanhsm.test", customerHash, null, av4);
        Customer c5 = ensureCustomer("KH-CG-0005", "Hoàng Thị Lan", "20/08/1996", "001096001005",
                "0901000005", "hoanglan@xanhsm.test", customerHash, null, av5);
        Customer c6 = ensureCustomer("KH-HK-0001", "Đỗ Minh Quân", "18/07/1997", "001097002001",
                "0902000001", "minhquan@xanhsm.test", customerHash, null, av6);
        Customer c7 = ensureCustomer("KH-HK-0002", "Nguyễn Hải Yến", "29/01/1999", "001099002002",
                "0902000002", "haiyen@xanhsm.test", customerHash, null, av7);
        Customer c8 = ensureCustomer("KH-MD-0001", "Vũ Tuấn Kiệt", "08/06/1996", "001096003001",
                "0903000001", "tuankiet@xanhsm.test", customerHash, null, av8);
        Customer c9 = ensureCustomer("KH-DD-0001", "Bùi Thảo Vy", "11/12/1998", "001098004001",
                "0904000001", "thaovy@xanhsm.test", customerHash, null, av9);

        // 4. Seed 4 thẻ ảo jCardSim sống + 1 phôi trắng và đồng bộ vào bảng cards
        List<WalletTransaction> liveSignedTxs = new ArrayList<>();
        Instant activeRent2At = now.minus(35, ChronoUnit.MINUTES);
        Instant activeRentHkAt = now.minus(2, ChronoUnit.HOURS);

        Card card1 = seedLiveCardVip(c1, stCg, staffCg, av1, now, liveSignedTxs);
        Card card2 = seedLiveCardRenting(c2, stCg, staffCg, av2, now, activeRent2At, liveSignedTxs);
        seedLiveCardNewNoPin(c3, stCg, staffCg);
        Card card4 = seedLiveCardPinLocked(c4, stCg, staffCg, av4, now, liveSignedTxs);
        ensureBlankSlotAndIdleReaders();

        // 5. Seed 5 thẻ đa trạm trong DB (gồm 2 thẻ khóa chờ đối soát & 1 thẻ đang thuê tại Hoàn Kiếm)
        Card card5ReconOk = ensureDbCard(UID_RECON_VERIFIED, c5, stCg, staffCg, (short) 2, "55667788",
                true, false, "LOCKED", 50_000L, 0L, 1L);
        Card card6ReconWarn = ensureDbCard(UID_RECON_TAMPERED, c6, stHk, staffHk, (short) 1, "66778899",
                true, false, "LOCKED", 30_000L, 10L, 2L);
        Card card7HkRent = ensureDbCard(UID_HK_RENTING, c7, stHk, staffHk, (short) 2, "77889900",
                true, false, "ACTIVE", 95_000L, 30L, 4L);
        Card card8Md = ensureDbCard(UID_MD_ACTIVE, c8, stMd, staffMd, (short) 0, "88990011",
                true, false, "ACTIVE", 60_000L, 10L, 2L);
        Card card9Dd = ensureDbCard(UID_DD_RESOLVED, c9, stDd, staffDd, (short) 1, "99001122",
                true, false, "ACTIVE", 40_000L, 0L, 3L);

        // Cập nhật trạng thái đội xe minh họa (2 đang thuê + 1 bảo trì)
        markVehicleRented("EV-HN-002", UID_LIVE_RENTING, activeRent2At);
        markVehicleRented("EV-HN-006", UID_HK_RENTING, activeRentHkAt);
        vehicleRepository.findById("EV-HN-004").ifPresent(v -> {
            if ("AVAILABLE".equalsIgnoreCase(v.getStatus()) && v.getCurrentCardUid() == null) {
                v.setStatus("MAINTENANCE");
                vehicleRepository.save(v);
            }
        });

        // 6. Lịch sử 10 chuyến đi chuẩn cước 400đ/phút (idempotent theo từng thẻ demo — chạy tốt cả trên DB có dữ liệu cũ)
        Instant twoDaysAgo = now.minus(2, ChronoUnit.DAYS);
        if (!rentalSessionRepository.existsByCardUid(card1.getCardUid())) {
            createCompletedTrip(c1, card1, "EV-HN-001", "BAT-2026-0001", stCg, stCg,
                    twoDaysAgo.minus(30, ChronoUnit.MINUTES), 25, (short) 2, (short) 40);
            createCompletedTrip(c1, card1, "EV-HN-001", "BAT-2026-0001", stCg, stHk,
                    now.minus(5, ChronoUnit.DAYS), 45, (short) 2, (short) 40);
            createCompletedTrip(c1, card1, "EV-HN-005", "BAT-2026-0005", stHk, stCg,
                    now.minus(4, ChronoUnit.DAYS), 30, (short) 2, (short) 40);
        }
        if (!rentalSessionRepository.existsByCardUid(card2.getCardUid())) {
            createCompletedTrip(c2, card2, "EV-HN-003", "BAT-2026-0003", stCg, stMd,
                    now.minus(3, ChronoUnit.DAYS), 40, (short) 1, (short) 20);
            createActiveTrip(c2, card2, "EV-HN-002", "BAT-2026-0002", stCg, activeRent2At);
        }
        if (!rentalSessionRepository.existsByCardUid(card7HkRent.getCardUid())) {
            createCompletedTrip(c7, card7HkRent, "EV-HN-005", "BAT-2026-0005", stHk, stHt,
                    now.minus(2, ChronoUnit.DAYS).minus(4, ChronoUnit.HOURS), 35, (short) 2, (short) 40);
            createActiveTrip(c7, card7HkRent, "EV-HN-006", "BAT-2026-0006", stHk, activeRentHkAt);
        }
        if (!rentalSessionRepository.existsByCardUid(card8Md.getCardUid())) {
            createCompletedTrip(c8, card8Md, "EV-HN-007", "BAT-2026-0007", stMd, stMd,
                    now.minus(1, ChronoUnit.DAYS).minus(5, ChronoUnit.HOURS), 28, (short) 0, (short) 0);
        }
        if (!rentalSessionRepository.existsByCardUid(card9Dd.getCardUid())) {
            createCompletedTrip(c9, card9Dd, "EV-HN-009", "BAT-2026-0009", stDd, stHk,
                    now.minus(1, ChronoUnit.DAYS).minus(2, ChronoUnit.HOURS), 25, (short) 1, (short) 20);
        }
        if (!rentalSessionRepository.existsByCardUid(card4.getCardUid())) {
            createCompletedTrip(c4, card4, "EV-HN-010", "BAT-2026-0010", stHt, stCg,
                    now.minus(14, ChronoUnit.HOURS), 20, (short) 1, (short) 20);
        }

        // 7. Sổ đối soát giao dịch ví (idempotent theo từng thẻ demo — luôn nạp đủ đối soát ngay cả trên DB đã có dữ liệu cũ)
        Map<String, List<WalletTransaction>> liveTxByCard = new java.util.LinkedHashMap<>();
        for (WalletTransaction tx : liveSignedTxs) {
            liveTxByCard.computeIfAbsent(tx.getCardUid(), k -> new ArrayList<>()).add(tx);
        }
        for (Map.Entry<String, List<WalletTransaction>> entry : liveTxByCard.entrySet()) {
            if (!walletTransactionRepository.existsByCardUid(entry.getKey())) {
                walletTransactionRepository.saveAll(entry.getValue());
            }
        }
        // Trường hợp slot thẻ ảo đã được nạp sẵn trong JVM nhưng bảng wallet_transactions vừa được làm trống
        if (!walletTransactionRepository.existsByCardUid(card1.getCardUid())) {
            saveDemoWalletTx(card1, stCg, staffCg, "TOPUP", 1L, 120_000, 0L, 120_000L,
                    twoDaysAgo.minus(2, ChronoUnit.HOURS), true, ReconciliationService.STATUS_COMPLETED);
            saveDemoWalletTx(card1, stCg, null, KioskService.TX_TYPE_ECO_REWARD, 2L, 10, 0L, 10L,
                    twoDaysAgo.minus(22, ChronoUnit.MINUTES), true, ReconciliationService.STATUS_COMPLETED);
            saveDemoWalletTx(card1, stCg, null, "PAY_RENTAL", 4L, 6_000, 120_000L, 114_000L,
                    twoDaysAgo.minus(5, ChronoUnit.MINUTES), true, ReconciliationService.STATUS_COMPLETED);
            saveDemoWalletTx(card1, stCg, null, "REDEEM_ECO", 5L, 5_000, 114_000L, 119_000L,
                    twoDaysAgo.minus(3, ChronoUnit.MINUTES), true, ReconciliationService.STATUS_COMPLETED);
        }
        if (!walletTransactionRepository.existsByCardUid(card2.getCardUid())) {
            saveDemoWalletTx(card2, stCg, staffCg, "TOPUP", 1L, 80_000, 0L, 80_000L,
                    now.minus(1, ChronoUnit.DAYS), true, ReconciliationService.STATUS_COMPLETED);
        }
        if (!walletTransactionRepository.existsByCardUid(card4.getCardUid())) {
            saveDemoWalletTx(card4, stCg, staffCg, "TOPUP", 1L, 45_000, 0L, 45_000L,
                    now.minus(1, ChronoUnit.DAYS).minus(2, ChronoUnit.HOURS), true, ReconciliationService.STATUS_COMPLETED);
        }
        if (!walletTransactionRepository.existsByCardUid(card7HkRent.getCardUid())) {
            saveDemoWalletTx(card7HkRent, stHk, staffHk, "TOPUP", 1L, 100_000, 0L, 100_000L,
                    now.minus(3, ChronoUnit.DAYS), true, ReconciliationService.STATUS_COMPLETED);
        }
        if (!walletTransactionRepository.existsByCardUid(card8Md.getCardUid())) {
            saveDemoWalletTx(card8Md, stMd, staffMd, "PAY_RENTAL", 2L, 11_200, 71_200L, 60_000L,
                    now.minus(1, ChronoUnit.DAYS).minus(4, ChronoUnit.HOURS), true, ReconciliationService.STATUS_COMPLETED);
        }
        // 1 giao dịch đã chốt đối soát xong (RESOLVED)
        if (!walletTransactionRepository.existsByCardUid(card9Dd.getCardUid())) {
            saveDemoWalletTx(card9Dd, stDd, null, "PAY_RENTAL", 3L, 8_000, 48_000L, 40_000L,
                    now.minus(1, ChronoUnit.DAYS).minus(1, ChronoUnit.HOURS), true, ReconciliationService.STATUS_RESOLVED);
        }
        // 2 giao dịch PENDING_RECONCILIATION để Admin demo ngay nút "Chốt đối soát":
        //   (a) Chữ ký RSA hợp lệ nhưng DB rollback (nên mở khóa thẻ sau khi khớp phiếu thu)
        if (!walletTransactionRepository.existsByCardUid(card5ReconOk.getCardUid())) {
            saveDemoWalletTx(card5ReconOk, stCg, staffCg, "TOPUP", 1L, 50_000, 0L, 50_000L,
                    now.minus(3, ChronoUnit.HOURS), true, ReconciliationService.STATUS_PENDING);
        }
        //   (b) Cảnh báo chữ ký RSA không hợp lệ (nghi vấn sửa đường truyền — mặc định giữ khóa điều tra)
        if (!walletTransactionRepository.existsByCardUid(card6ReconWarn.getCardUid())) {
            saveDemoWalletTx(card6ReconWarn, stHk, staffHk, "TOPUP", 3L, 200_000, 30_000L, 230_000L,
                    now.minus(1, ChronoUnit.HOURS), false, ReconciliationService.STATUS_PENDING);
        }

        // 8. Nhật ký kiểm toán (idempotent theo từng bản ghi demo)
        ensureAuditLog(UID_LIVE_VIP, staffCg, "ISSUE_CARD",
                "Phát hành thẻ " + UID_LIVE_VIP + " cho Nguyễn Minh Anh (KH-CG-0001) - Hạng VIP",
                now.minus(5, ChronoUnit.DAYS));
        ensureAuditLog(UID_LIVE_VIP, staffCg, "TOPUP",
                "Nạp 120.000 đ vào ví thẻ " + UID_LIVE_VIP + " (GD #1, chữ ký RSA hợp lệ)",
                now.minus(2, ChronoUnit.DAYS).minus(2, ChronoUnit.HOURS));
        ensureAuditLog(UID_LIVE_VIP, null, "CUSTOMER", "REDEEM_ECO",
                "Quy đổi 10 Eco-Points sang +5.000 đ vào ví (GD #5)",
                now.minus(2, ChronoUnit.DAYS));
        ensureAuditLog(UID_LIVE_RENTING, staffCg, "ISSUE_CARD",
                "Phát hành thẻ " + UID_LIVE_RENTING + " cho Phạm Gia Bảo (KH-CG-0002) - Hạng Vé tháng",
                now.minus(3, ChronoUnit.DAYS));
        ensureAuditLog(UID_LIVE_NEW_NO_PIN, staffCg, "ISSUE_CARD",
                "Phát hành thẻ " + UID_LIVE_NEW_NO_PIN + " cho Lê Thu Hà (KH-CG-0003) - Chờ tạo PIN & kích hoạt App",
                now.minus(12, ChronoUnit.HOURS));
        ensureAuditLog(UID_LIVE_PIN_LOCKED, staffCg, "RESET_PUK",
                "Cấp lại mã PUK mới cho thẻ " + UID_LIVE_PIN_LOCKED + " của Trần Quốc Dũng",
                now.minus(10, ChronoUnit.HOURS));
        ensureAuditLog(UID_HK_RENTING, staffHk, "OVERWRITE_CARD",
                "Ghi đè / Cấp lại thẻ " + UID_HK_RENTING + " cho Nguyễn Hải Yến tại Quầy Hoàn Kiếm",
                now.minus(2, ChronoUnit.DAYS));
        ensureAuditLog(null, adminAcc, "ADMIN", "FORCE_CLOSE_VEHICLE",
                "Đóng cưỡng chế chuyến xe EV-HN-004 để chuyển xe vào bảo trì định kỳ",
                now.minus(18, ChronoUnit.HOURS));
        ensureAuditLog(UID_DD_RESOLVED, adminAcc, "ADMIN", "RECONCILIATION_RESOLVED",
                "Chốt đối soát PAY_RENTAL TX #3 (RSA: Hợp lệ): Đã đối chiếu log EEPROM trên chip — đã mở khóa lại thẻ.",
                now.minus(16, ChronoUnit.HOURS));
        ensureAuditLog(UID_RECON_VERIFIED, staffCg, "LOCK_CARD",
                "Khóa tự động thẻ " + UID_RECON_VERIFIED + " do phát sinh giao dịch chờ đối soát",
                now.minus(3, ChronoUnit.HOURS));
        ensureAuditLog(UID_RECON_VERIFIED, null, "SYSTEM", "RECONCILIATION_REQUIRED",
                "Cần đối soát TOPUP TX #1: Lỗi kết nối CSDL sau khi chip đã ký hợp lệ (50.000 VND). Thẻ đã bị khóa.",
                now.minus(3, ChronoUnit.HOURS));
        ensureAuditLog(UID_RECON_TAMPERED, null, "SYSTEM", "RECONCILIATION_REQUIRED",
                "Cần đối soát TOPUP TX #3: Chữ ký số RSA-1024 biên lai không hợp lệ (báo 230.000 VND; giữ nguyên DB 30.000 VND). Thẻ đã bị khóa.",
                now.minus(1, ChronoUnit.HOURS));

        // 9. Nhật ký xác thực (auth_audit_logs) mẫu — idempotent theo identifier + action
        ensureAuthLog("STAFF", "admin", "LOGIN_SUCCESS", true, "127.0.0.1",
                "Đăng nhập Cổng Quản trị thành công");
        ensureAuthLog("STAFF", "nhanvien", "LOGIN_SUCCESS", true, "127.0.0.1",
                "Đăng nhập Quầy Nhân viên Cầu Giấy thành công");
        ensureAuthLog("STAFF", "nhanvien_cu", "LOGIN_FAILED", false, "127.0.0.1",
                "Tài khoản nhân sự đã bị vô hiệu hóa");
        ensureAuthLog("CUSTOMER", "0901000001", "LOGIN_SUCCESS", true, "127.0.0.1",
                "Khách hàng Nguyễn Minh Anh đăng nhập App thành công");
        ensureAuthLog("CUSTOMER", "0999888777", "LOGIN_THROTTLED", false, "127.0.0.1",
                "Bị tạm khóa 5 phút do nhập sai mật khẩu quá 5 lần liên tiếp");

        log.info("DemoDataSeeder: seeded 5 stations, 12 vehicles, 4 live jCardSim cards + 1 blank slot, and reconciliation demo data.");
    }

    // ------------------------------------------------------------------ Live jCardSim virtual cards

    private Card seedLiveCardVip(
            Customer c,
            Station st,
            StaffAccount issuer,
            byte[] avatarBytes,
            Instant now,
            List<WalletTransaction> outTxs
    ) {
        boolean alreadyInTray = cardGateway.isUidInTray(UID_LIVE_VIP);
        Card existing = cardRepository.findByCardUid(UID_LIVE_VIP).orElse(null);
        if (alreadyInTray && existing != null) {
            return existing;
        }
        if (existing != null && "DELETED".equalsIgnoreCase(existing.getStatus())) {
            return existing;
        }

        cardGateway.resetBlankCard("admin");
        cardGateway.issueCard("admin", 2, UID_LIVE_VIP, c.getFullName());
        String pubKey = cardGateway.getCardPublicKeyBase64("admin");
        cardGateway.createPin("admin", DEMO_PIN);
        cardGateway.verifyPin("admin", DEMO_PIN);
        cardGateway.saveInfo("admin", c.getCustomerCode(), c.getFullName(), c.getDob(), c.getIdNumber());
        cardGateway.setAvatar("admin", avatarBytes);

        // Chạy chu trình giao dịch thật trên chip tại thời điểm 2 ngày trước để log EEPROM đủ 4 loại
        // và không chiếm hạn mức 3 lần thưởng Eco-Points trong ngày hôm nay.
        Instant twoDaysAgo = now.minus(2, ChronoUnit.DAYS);
        Instant tTopup = twoDaysAgo.minus(2, ChronoUnit.HOURS);
        byte[] n1 = CardGatewayService.generateNonce8();
        Map<String, Object> topupRes = cardGateway.topUp("admin", 120_000L, tTopup.getEpochSecond(), n1);

        Instant tRent = twoDaysAgo.minus(30, ChronoUnit.MINUTES);
        cardGateway.rentVehicle("admin", "EV-HN-001", "BAT-2026-0001", tRent.getEpochSecond());

        Instant tSwap1 = tRent.plus(8, ChronoUnit.MINUTES);
        byte[] n2 = CardGatewayService.generateNonce8();
        Map<String, Object> swap1 = cardGateway.swapBattery("admin", "BAT-2026-0001", "BAT-CAB-0001", 32, tSwap1.getEpochSecond(), n2);

        Instant tSwap2 = tRent.plus(16, ChronoUnit.MINUTES);
        byte[] n3 = CardGatewayService.generateNonce8();
        Map<String, Object> swap2 = cardGateway.swapBattery("admin", "BAT-CAB-0001", "BAT-2026-0001", 28, tSwap2.getEpochSecond(), n3);

        Instant tRet = tRent.plus(25, ChronoUnit.MINUTES);
        byte[] n4 = CardGatewayService.generateNonce8();
        Map<String, Object> retRes = cardGateway.returnVehicle("admin", tRet.getEpochSecond(), n4);

        Instant tRedeem = tRet.plus(2, ChronoUnit.MINUTES);
        byte[] n5 = CardGatewayService.generateNonce8();
        Map<String, Object> redeemRes = cardGateway.redeemEcoPoints("admin", 10L, tRedeem.getEpochSecond(), n5);

        long finalBalance = ((Number) redeemRes.get("newBalance")).longValue();
        long finalEco = ((Number) redeemRes.get("remainingPoints")).longValue();
        long finalCounter = ((Number) redeemRes.get("txCounter")).longValue();

        cardGateway.logout("admin");
        cardGateway.disconnect("admin");

        Card saved = upsertLiveCardEntity(existing, UID_LIVE_VIP, c, st, issuer, (short) 2, "11223344",
                pubKey, true, false, (short) 3, true, finalBalance, finalEco, finalCounter);

        outTxs.add(buildSignedTx(saved, st, issuer, "TOPUP",
                ((Number) topupRes.get("txCounter")).longValue(), 120_000, 0L, 120_000L,
                tTopup, n1, String.valueOf(topupRes.get("signatureBase64"))));
        outTxs.add(buildSignedTx(saved, st, null, KioskService.TX_TYPE_ECO_REWARD,
                ((Number) swap1.get("txCounter")).longValue(), 10, 0L, 10L,
                tSwap1, n2, String.valueOf(swap1.get("signatureBase64"))));
        outTxs.add(buildSignedTx(saved, st, null, KioskService.TX_TYPE_ECO_REWARD,
                ((Number) swap2.get("txCounter")).longValue(), 10, 10L, 20L,
                tSwap2, n3, String.valueOf(swap2.get("signatureBase64"))));
        outTxs.add(buildSignedTx(saved, st, null, "PAY_RENTAL",
                ((Number) retRes.get("txCounter")).longValue(),
                ((Number) retRes.get("finalFee")).intValue(), 120_000L,
                ((Number) retRes.get("newBalance")).longValue(),
                tRet, n4, String.valueOf(retRes.get("rsaSignature"))));
        outTxs.add(buildSignedTx(saved, st, null, "REDEEM_ECO",
                finalCounter, 5_000, ((Number) retRes.get("newBalance")).longValue(), finalBalance,
                tRedeem, n5, String.valueOf(redeemRes.get("signatureBase64"))));
        return saved;
    }

    private Card seedLiveCardRenting(
            Customer c,
            Station st,
            StaffAccount issuer,
            byte[] avatarBytes,
            Instant now,
            Instant checkoutAt,
            List<WalletTransaction> outTxs
    ) {
        boolean alreadyInTray = cardGateway.isUidInTray(UID_LIVE_RENTING);
        Card existing = cardRepository.findByCardUid(UID_LIVE_RENTING).orElse(null);
        if (alreadyInTray && existing != null) {
            return existing;
        }
        if (existing != null && "DELETED".equalsIgnoreCase(existing.getStatus())) {
            return existing;
        }

        cardGateway.resetBlankCard("admin");
        cardGateway.issueCard("admin", 1, UID_LIVE_RENTING, c.getFullName());
        String pubKey = cardGateway.getCardPublicKeyBase64("admin");
        cardGateway.createPin("admin", DEMO_PIN);
        cardGateway.verifyPin("admin", DEMO_PIN);
        cardGateway.saveInfo("admin", c.getCustomerCode(), c.getFullName(), c.getDob(), c.getIdNumber());
        cardGateway.setAvatar("admin", avatarBytes);

        Instant tTopup = now.minus(1, ChronoUnit.DAYS);
        byte[] n = CardGatewayService.generateNonce8();
        Map<String, Object> topupRes = cardGateway.topUp("admin", 80_000L, tTopup.getEpochSecond(), n);
        cardGateway.rentVehicle("admin", "EV-HN-002", "BAT-2026-0002", checkoutAt.getEpochSecond());

        cardGateway.logout("admin");
        cardGateway.disconnect("admin");

        Card saved = upsertLiveCardEntity(existing, UID_LIVE_RENTING, c, st, issuer, (short) 1, "22334455",
                pubKey, true, false, (short) 3, true, 80_000L, 0L,
                ((Number) topupRes.get("txCounter")).longValue());

        outTxs.add(buildSignedTx(saved, st, issuer, "TOPUP",
                ((Number) topupRes.get("txCounter")).longValue(), 80_000, 0L, 80_000L,
                tTopup, n, String.valueOf(topupRes.get("signatureBase64"))));
        return saved;
    }

    private Card seedLiveCardNewNoPin(Customer c, Station st, StaffAccount issuer) {
        boolean alreadyInTray = cardGateway.isUidInTray(UID_LIVE_NEW_NO_PIN);
        Card existing = cardRepository.findByCardUid(UID_LIVE_NEW_NO_PIN).orElse(null);
        if (alreadyInTray && existing != null) {
            return existing;
        }
        if (existing != null && "DELETED".equalsIgnoreCase(existing.getStatus())) {
            return existing;
        }

        cardGateway.resetBlankCard("admin");
        cardGateway.issueCard("admin", 0, UID_LIVE_NEW_NO_PIN, c.getFullName());
        String pubKey = cardGateway.getCardPublicKeyBase64("admin");
        cardGateway.disconnect("admin");

        return upsertLiveCardEntity(existing, UID_LIVE_NEW_NO_PIN, c, st, issuer, (short) 0, "33445566",
                pubKey, false, false, (short) 3, false, 0L, 0L, 0L);
    }

    private Card seedLiveCardPinLocked(
            Customer c,
            Station st,
            StaffAccount issuer,
            byte[] avatarBytes,
            Instant now,
            List<WalletTransaction> outTxs
    ) {
        boolean alreadyInTray = cardGateway.isUidInTray(UID_LIVE_PIN_LOCKED);
        Card existing = cardRepository.findByCardUid(UID_LIVE_PIN_LOCKED).orElse(null);
        if (alreadyInTray && existing != null) {
            return existing;
        }
        if (existing != null && "DELETED".equalsIgnoreCase(existing.getStatus())) {
            return existing;
        }

        cardGateway.resetBlankCard("admin");
        cardGateway.issueCard("admin", 1, UID_LIVE_PIN_LOCKED, c.getFullName());
        String pubKey = cardGateway.getCardPublicKeyBase64("admin");
        cardGateway.createPin("admin", DEMO_PIN);
        cardGateway.verifyPin("admin", DEMO_PIN);
        cardGateway.saveInfo("admin", c.getCustomerCode(), c.getFullName(), c.getDob(), c.getIdNumber());
        cardGateway.setAvatar("admin", avatarBytes);

        Instant tTopup = now.minus(1, ChronoUnit.DAYS).minus(2, ChronoUnit.HOURS);
        byte[] n = CardGatewayService.generateNonce8();
        Map<String, Object> topupRes = cardGateway.topUp("admin", 45_000L, tTopup.getEpochSecond(), n);
        cardGateway.logout("admin");

        // Cố tình nhập sai PIN 3 lần để khóa PIN trên chip -> sẵn sàng demo mở khóa PUK (44556677) tại Quầy
        for (int i = 0; i < 3; i++) {
            try {
                cardGateway.verifyPin("admin", "000000");
            } catch (RuntimeException expected) {
                // Dự kiến sai PIN / khóa PIN
            }
        }
        cardGateway.disconnect("admin");

        Card saved = upsertLiveCardEntity(existing, UID_LIVE_PIN_LOCKED, c, st, issuer, (short) 1, "44556677",
                pubKey, true, true, (short) 0, true, 45_000L, 0L,
                ((Number) topupRes.get("txCounter")).longValue());

        outTxs.add(buildSignedTx(saved, st, issuer, "TOPUP",
                ((Number) topupRes.get("txCounter")).longValue(), 45_000, 0L, 45_000L,
                tTopup, n, String.valueOf(topupRes.get("signatureBase64"))));
        return saved;
    }

    private void ensureBlankSlotAndIdleReaders() {
        boolean hasBlank = cardGateway.listVirtualCards("admin").stream()
                .anyMatch(s -> String.valueOf(s.getOrDefault("cardUid", "")).isEmpty());
        if (!hasBlank) {
            cardGateway.resetBlankCard("admin");
            cardGateway.disconnect("admin");
        }
        if (cardGateway.isUidInTray(UID_LIVE_VIP) && !cardGateway.isConnected("customer")) {
            cardGateway.selectVirtualCard("customer", UID_LIVE_VIP);
            cardGateway.disconnect("customer");
        }
        cardGateway.disconnect("admin");
    }

    // ------------------------------------------------------------------ Entity helpers

    private Card upsertLiveCardEntity(
            Card existing,
            String uid,
            Customer customer,
            Station station,
            StaffAccount issuer,
            short tier,
            String rawPuk,
            String pubKey,
            boolean hasPin,
            boolean pinLocked,
            short pinTries,
            boolean hasAvatar,
            long balance,
            long ecoPoints,
            long txCounter
    ) {
        Card card = existing != null ? existing : new Card();
        if (existing == null) {
            card.setCardUid(uid);
            card.setCustomer(customer);
            card.setStation(station);
            card.setIssuedBy(issuer != null ? issuer.getId() : null);
            card.setTier(tier);
            card.setPukCode(secretCodeEncoder.encode(rawPuk));
            card.setStatus("ACTIVE");
        }
        card.setPublicKey(pubKey);
        card.setHasPin(hasPin);
        card.setPinLocked(pinLocked);
        card.setPinTries(pinTries);
        card.setHasAvatar(hasAvatar);
        card.setWalletBalance(balance);
        card.setEcoPoints(ecoPoints);
        card.setTxCounter(txCounter);
        return cardRepository.save(card);
    }

    private Card ensureDbCard(
            String uid,
            Customer customer,
            Station station,
            StaffAccount issuer,
            short tier,
            String rawPuk,
            boolean hasPin,
            boolean pinLocked,
            String status,
            long balance,
            long ecoPoints,
            long txCounter
    ) {
        return cardRepository.findByCardUid(uid).orElseGet(() -> {
            Card card = new Card();
            card.setCardUid(uid);
            card.setCustomer(customer);
            card.setStation(station);
            card.setIssuedBy(issuer != null ? issuer.getId() : null);
            card.setTier(tier);
            card.setPukCode(secretCodeEncoder.encode(rawPuk));
            card.setPublicKey(null);
            card.setHasPin(hasPin);
            card.setPinLocked(pinLocked);
            card.setPinTries((short) 3);
            card.setHasAvatar(false);
            card.setStatus(status);
            card.setWalletBalance(balance);
            card.setEcoPoints(ecoPoints);
            card.setTxCounter(txCounter);
            return cardRepository.save(card);
        });
    }

    private StaffAccount ensureStaff(
            String username,
            LazyHash passwordHash,
            String fullName,
            Station station,
            boolean active
    ) {
        return staffAccountRepository.findByUsername(username).orElseGet(() -> {
            StaffAccount acc = new StaffAccount();
            acc.setUsername(username);
            acc.setStaffCode("TMP-" + java.util.UUID.randomUUID().toString().substring(0, 12));
            acc.setPasswordHash(passwordHash.get());
            acc.setFullName(fullName);
            acc.setRole("STAFF");
            acc.setStation(station);
            acc.setActive(active);
            acc = staffAccountRepository.saveAndFlush(acc);
            acc.setStaffCode("NV-" + String.format("%04d", acc.getId()));
            return staffAccountRepository.save(acc);
        });
    }

    private Customer ensureCustomer(
            String code,
            String fullName,
            String dob,
            String idNumber,
            String phone,
            String email,
            LazyHash passwordHash,
            String rawActivationCode,
            byte[] avatarBytes
    ) {
        Customer existing = customerRepository.findByCustomerCode(code)
                .or(() -> customerRepository.findByIdNumberHmac(piiCrypto.blindIndex(idNumber)))
                .orElse(null);
        if (existing != null) {
            boolean dirty = false;
            if ((existing.getAvatarBytes() == null || existing.getAvatarBytes().length == 0)
                    && avatarBytes != null && avatarBytes.length > 0) {
                existing.setAvatarBytes(avatarBytes);
                dirty = true;
            }
            if (rawActivationCode != null
                    && (existing.getPasswordHash() == null || existing.getPasswordHash().isBlank())
                    && (existing.getActivationCodeHash() == null || existing.getActivationCodeHash().isBlank())) {
                existing.setActivationCodeHash(secretCodeEncoder.encode(ActivationCodeService.normalize(rawActivationCode)));
                existing.setActivationCodeExpiresAt(Instant.now().plus(ActivationCodeService.VALIDITY));
                dirty = true;
            }
            return dirty ? customerRepository.save(existing) : existing;
        }
        Customer c = new Customer();
        c.setCustomerCode(code);
        c.setFullName(fullName);
        c.setDob(dob);
        c.setIdNumber(idNumber);
        c.setPhone(phone);
        c.setEmail(email);
        if (passwordHash != null) {
            c.setPasswordHash(passwordHash.get());
        } else if (rawActivationCode != null) {
            c.setActivationCodeHash(secretCodeEncoder.encode(ActivationCodeService.normalize(rawActivationCode)));
            c.setActivationCodeExpiresAt(Instant.now().plus(ActivationCodeService.VALIDITY));
        }
        c.setAvatarBytes(avatarBytes);
        return customerRepository.save(c);
    }

    private void ensureVehicleAndBattery(String vehicleId, Station station, String model, String batterySerial, short soc) {
        if (vehicleRepository.findById(vehicleId).isEmpty()) {
            Vehicle v = new Vehicle();
            v.setVehicleId(vehicleId);
            v.setStation(station);
            v.setModel(model);
            v.setBatterySerial(batterySerial);
            v.setBatterySoc(soc);
            v.setStatus("AVAILABLE");
            vehicleRepository.save(v);
        }
        if (batteryRepository.findById(batterySerial).isEmpty()) {
            Battery b = new Battery();
            b.setBatterySerial(batterySerial);
            b.setStation(station);
            b.setSoc(soc);
            b.setStatus("IN_USE");
            b.setVehicleId(vehicleId);
            b.setCycleCount(42);
            batteryRepository.save(b);
        }
    }

    private void seedBatteriesAcrossStations(Station stCg, Station stHk, Station stMd, Station stDd, Station stHt) {
        // Cập nhật chu kỳ & trạng thái minh họa cho tủ pin Cầu Giấy (chỉ khi còn trạng thái nguyên thủy cycleCount == 0)
        configureExistingCabinetBattery("BAT-CAB-0001", (short) 100, "AVAILABLE", 18);
        configureExistingCabinetBattery("BAT-CAB-0002", (short) 100, "AVAILABLE", 34);
        configureExistingCabinetBattery("BAT-CAB-0003", (short) 98, "AVAILABLE", 62);
        configureExistingCabinetBattery("BAT-CAB-0004", (short) 96, "AVAILABLE", 945);
        configureExistingCabinetBattery("BAT-CAB-0005", (short) 42, "CHARGING", 210);
        configureExistingCabinetBattery("BAT-CAB-0006", (short) 28, "MAINTENANCE", 1000);

        configureExistingCabinetBattery("BAT-HK-0003", (short) 95, "AVAILABLE", 915);
        configureExistingCabinetBattery("BAT-HK-0004", (short) 64, "CHARGING", 150);
        configureExistingCabinetBattery("BAT-MD-0004", (short) 55, "CHARGING", 180);

        // Bổ sung tủ sạc cho Đống Đa & Hồ Tây để 5/5 trạm đều có pin dự phòng
        ensureCabinetBattery("BAT-DD-0001", stDd, (short) 100, "AVAILABLE", 24);
        ensureCabinetBattery("BAT-DD-0002", stDd, (short) 95, "AVAILABLE", 80);
        ensureCabinetBattery("BAT-HT-0001", stHt, (short) 100, "AVAILABLE", 15);
        ensureCabinetBattery("BAT-HT-0002", stHt, (short) 70, "CHARGING", 120);
    }

    private void configureExistingCabinetBattery(String serial, short soc, String status, int cycles) {
        batteryRepository.findById(serial).ifPresent(b -> {
            if (b.getCycleCount() == 0 && b.getVehicleId() == null && "AVAILABLE".equalsIgnoreCase(b.getStatus())) {
                b.setSoc(soc);
                b.setStatus(status);
                b.setCycleCount(cycles);
                batteryRepository.save(b);
            }
        });
    }

    private void ensureCabinetBattery(String serial, Station station, short soc, String status, int cycles) {
        if (batteryRepository.findById(serial).isEmpty()) {
            Battery b = new Battery();
            b.setBatterySerial(serial);
            b.setStation(station);
            b.setSoc(soc);
            b.setStatus(status);
            b.setVehicleId(null);
            b.setCycleCount(cycles);
            batteryRepository.save(b);
        }
    }

    private void markVehicleRented(String vehicleId, String cardUid, Instant rentedAt) {
        vehicleRepository.findById(vehicleId).ifPresent(v -> {
            if (("AVAILABLE".equalsIgnoreCase(v.getStatus()) && v.getCurrentCardUid() == null)
                    || cardUid.equals(v.getCurrentCardUid())) {
                v.setStatus("RENTED");
                v.setCurrentCardUid(cardUid);
                v.setRentedAt(rentedAt);
                vehicleRepository.save(v);
            }
        });
    }

    private void createCompletedTrip(
            Customer customer,
            Card card,
            String vehicleId,
            String batterySerial,
            Station startStation,
            Station endStation,
            Instant checkoutAt,
            int billedMinutes,
            short tierAtReturn,
            short discountPercent
    ) {
        int grossFee = billedMinutes * 400;
        int discountAmount = (grossFee * discountPercent) / 100;
        int finalFee = grossFee - discountAmount;

        RentalSession s = new RentalSession();
        s.setCustomerId(customer.getId());
        s.setCardUid(card.getCardUid());
        s.setVehicleId(vehicleId);
        s.setBatterySerial(batterySerial);
        s.setStartStationId(startStation.getId());
        s.setEndStationId(endStation.getId());
        s.setCheckoutAt(checkoutAt);
        s.setReturnAt(checkoutAt.plus(billedMinutes, ChronoUnit.MINUTES));
        s.setDurationSec(billedMinutes * 60);
        s.setBilledMinutes(billedMinutes);
        s.setTierAtReturn(tierAtReturn);
        s.setDiscountPercent(discountPercent);
        s.setGrossFee(grossFee);
        s.setDiscountAmount(discountAmount);
        s.setFinalFee(finalFee);
        s.setStatus("COMPLETED");
        rentalSessionRepository.save(s);
    }

    private void createActiveTrip(
            Customer customer,
            Card card,
            String vehicleId,
            String batterySerial,
            Station startStation,
            Instant checkoutAt
    ) {
        RentalSession s = new RentalSession();
        s.setCustomerId(customer.getId());
        s.setCardUid(card.getCardUid());
        s.setVehicleId(vehicleId);
        s.setBatterySerial(batterySerial);
        s.setStartStationId(startStation.getId());
        s.setCheckoutAt(checkoutAt);
        s.setStatus("ACTIVE");
        rentalSessionRepository.save(s);
    }

    private WalletTransaction buildSignedTx(
            Card card,
            Station station,
            StaffAccount actor,
            String txType,
            long txCounter,
            int amount,
            long before,
            long after,
            Instant ts,
            byte[] nonce,
            String sigBase64
    ) {
        WalletTransaction tx = new WalletTransaction();
        tx.setCardUid(card.getCardUid());
        tx.setCustomerId(card.getCustomer().getId());
        tx.setStationId(station != null ? station.getId() : null);
        tx.setActorStaffId(actor != null ? actor.getId() : null);
        tx.setTxType(txType);
        tx.setTxCounter(txCounter);
        tx.setAmount(amount);
        tx.setBalanceBefore(before);
        tx.setBalanceAfter(after);
        tx.setTxTimestamp(ts);
        tx.setServerNonceHex(CardGatewayService.toHex(nonce));
        tx.setRsaSignatureBase64(sigBase64 != null ? sigBase64 : "");
        tx.setSignatureVerified(true);
        tx.setStatus(ReconciliationService.STATUS_COMPLETED);
        return tx;
    }

    private void saveDemoWalletTx(
            Card card,
            Station station,
            StaffAccount actor,
            String txType,
            long txCounter,
            int amount,
            long before,
            long after,
            Instant ts,
            boolean signatureVerified,
            String status
    ) {
        WalletTransaction tx = new WalletTransaction();
        tx.setCardUid(card.getCardUid());
        tx.setCustomerId(card.getCustomer().getId());
        tx.setStationId(station != null ? station.getId() : null);
        tx.setActorStaffId(actor != null ? actor.getId() : null);
        tx.setTxType(txType);
        tx.setTxCounter(txCounter);
        tx.setAmount(amount);
        tx.setBalanceBefore(before);
        tx.setBalanceAfter(after);
        tx.setTxTimestamp(ts);
        tx.setServerNonceHex("DEMO" + String.format("%012X", txCounter));
        tx.setRsaSignatureBase64(signatureVerified ? "DEMO_VERIFIED_RECEIPT" : "DEMO_TAMPERED_RECEIPT");
        tx.setSignatureVerified(signatureVerified);
        tx.setStatus(status);
        walletTransactionRepository.save(tx);
    }

    private void ensureAuditLog(String cardUid, StaffAccount staff, String action, String details, Instant createdAt) {
        ensureAuditLog(cardUid, staff, staff != null ? staff.getRole() : "STAFF", action, details, createdAt);
    }

    private void ensureAuditLog(String cardUid, StaffAccount staff, String role, String action, String details, Instant createdAt) {
        boolean exists = (cardUid != null && !cardUid.isBlank())
                ? auditLogRepository.existsByCardUidAndAction(cardUid, action)
                : auditLogRepository.existsByActionAndDetails(action, details);
        if (exists) {
            return;
        }
        CardAuditLog entry = new CardAuditLog();
        entry.setCardUid(cardUid);
        entry.setActorStaffId(staff != null ? staff.getId() : null);
        entry.setActorRole(role);
        entry.setAction(action);
        entry.setDetails(details);
        entry.setCreatedAt(createdAt);
        auditLogRepository.save(entry);
    }

    private void ensureAuthLog(String type, String identifier, String action, boolean success, String ip, String details) {
        if (authAuditLogRepository.existsByIdentifierAndAction(identifier, action)) {
            return;
        }
        AuthAuditLog entry = new AuthAuditLog();
        entry.setPrincipalType(type);
        entry.setIdentifier(identifier);
        entry.setAction(action);
        entry.setSuccess(success);
        entry.setIpAddress(ip);
        entry.setDetails(details);
        authAuditLogRepository.save(entry);
    }

    /**
     * Sinh ảnh đại diện JPEG gọn (~2–3 KB < 8 KB giới hạn EEPROM chip) bằng Java2D để hiển thị đẹp
     * kể cả khi không bật Cloudflare R2.
     */
    private static byte[] generateDemoAvatarJpeg(String initials, Color topColor, Color bottomColor) {
        int size = 128;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            g.setPaint(new GradientPaint(0, 0, topColor, size, size, bottomColor));
            g.fillRect(0, 0, size, size);

            g.setColor(new Color(255, 255, 255, 70));
            g.setStroke(new BasicStroke(4f));
            g.drawOval(10, 10, size - 20, size - 20);

            g.setColor(Color.WHITE);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 44));
            FontMetrics fm = g.getFontMetrics();
            int x = (size - fm.stringWidth(initials)) / 2;
            int y = ((size - fm.getHeight()) / 2) + fm.getAscent();
            g.drawString(initials, x, y);
        } finally {
            g.dispose();
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(img, "jpg", out);
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể tạo ảnh đại diện demo.", ex);
        }
    }

    private static final class LazyHash {
        private final java.util.function.Supplier<String> supplier;
        private String cached;

        LazyHash(java.util.function.Supplier<String> supplier) {
            this.supplier = supplier;
        }

        String get() {
            if (cached == null) {
                cached = supplier.get();
            }
            return cached;
        }
    }
}
