package com.xanhsm.config;

import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.RentalSession;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.repository.StationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Component
@Profile("dev")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final StationRepository stationRepository;
    private final StaffAccountRepository staffAccountRepository;
    private final CustomerRepository customerRepository;
    private final CardRepository cardRepository;
    private final RentalSessionRepository rentalSessionRepository;
    private final CardAuditLogRepository auditLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordEncoder secretCodeEncoder;

    public DemoDataSeeder(
            StationRepository stationRepository,
            StaffAccountRepository staffAccountRepository,
            CustomerRepository customerRepository,
            CardRepository cardRepository,
            RentalSessionRepository rentalSessionRepository,
            CardAuditLogRepository auditLogRepository,
            PasswordEncoder passwordEncoder,
            @Qualifier("secretCodeEncoder") PasswordEncoder secretCodeEncoder
    ) {
        this.stationRepository = stationRepository;
        this.staffAccountRepository = staffAccountRepository;
        this.customerRepository = customerRepository;
        this.cardRepository = cardRepository;
        this.rentalSessionRepository = rentalSessionRepository;
        this.auditLogRepository = auditLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.secretCodeEncoder = secretCodeEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedDemoData();
    }

    @Transactional
    public void seedDemoData() {
        Station stCg = stationRepository.findByCode("ST-HN-01").orElse(null);
        Station stHk = stationRepository.findByCode("ST-HN-02").orElse(null);
        Station stMd = stationRepository.findByCode("ST-HN-03").orElse(null);
        if (stCg == null || stHk == null || stMd == null) {
            return;
        }

        // 1. Seed additional station staff accounts (idempotent)
        StaffAccount staffCg = staffAccountRepository.findByUsername("nhanvien").orElse(null);
        StaffAccount staffHk = ensureStaff("nhanvien_hk", "Staff@123", "Nhân viên Quầy Hoàn Kiếm", stHk);
        StaffAccount staffMd = ensureStaff("nhanvien_md", "Staff@123", "Nhân viên Quầy Mỹ Đình", stMd);

        // 2. Seed demo customers
        //    LƯU Ý (B1-8): các thẻ XSM0000x dưới đây CHỈ là hồ sơ minh họa trong CSDL — KHÔNG có chip thật/chip ảo
        //    tương ứng (khay thẻ ảo luôn khởi tạo phôi trắng), nên cố ý để public_key = NULL. Mọi giao dịch giá trị
        //    (thuê/trả/đổi pin/quy đổi/nạp tiền) với các thẻ này bị từ chối "Thẻ chưa đăng ký khóa công khai".
        //    Muốn demo giao dịch thật: phát hành thẻ mới tại Quầy Nhân viên (khóa công khai được lưu tự động). (with App login password Customer@123) and issued cards across 3 stations
        Customer c1 = ensureCustomer("KH-CG01", "Nguyễn Minh Anh", "12/04/1998", "001098001001",
                "0901000001", "minhanh@xanhsm.test");
        Customer c2 = ensureCustomer("KH-CG02", "Trần Quốc Bảo", "25/09/1995", "001095001002",
                "0901000002", "quocbao@xanhsm.test");
        Customer c3 = ensureCustomer("KH-CG03", "Lê Thu Hà", "03/11/2000", "001200001003",
                "0901000003", "thuha@xanhsm.test");
        Customer c4 = ensureCustomer("KH-HK01", "Phạm Đức Huy", "18/07/1997", "001097002001",
                "0902000001", "duchuy@xanhsm.test");
        Customer c5 = ensureCustomer("KH-HK02", "Hoàng Mai Linh", "29/01/1999", "001099002002",
                "0902000002", "mailinh@xanhsm.test");
        Customer c6 = ensureCustomer("KH-MD01", "Vũ Tuấn Kiệt", "08/06/1996", "001096003001",
                "0903000001", "tuankiet@xanhsm.test");

        Card card1 = ensureCard("XSM00001", c1, stCg, staffCg, (short) 2, "11223344", true, false, "ACTIVE");
        ensureCard("XSM00002", c2, stCg, staffCg, (short) 1, "22334455", true, false, "LOCKED");
        ensureCard("XSM00003", c3, stCg, staffCg, (short) 0, "33445566", false, false, "ACTIVE");
        Card card4 = ensureCard("XSM00004", c4, stHk, staffHk, (short) 2, "44556677", true, false, "ACTIVE");
        ensureCard("XSM00005", c5, stHk, staffHk, (short) 1, "55667788", true, false, "ACTIVE");
        Card card6 = ensureCard("XSM00006", c6, stMd, staffMd, (short) 0, "66778899", true, false, "ACTIVE");

        // 3. Seed completed rental history only when table is empty
        if (rentalSessionRepository.count() == 0) {
            Instant now = Instant.now();
            createCompletedTrip(c1, card1, "EV-HN-001", "BAT-2026-0001", stCg, stHk,
                    now.minus(2, ChronoUnit.DAYS), 24, (short) 2, (short) 40, 48000, 19200, 28800);
            createCompletedTrip(c4, card4, "EV-HN-005", "BAT-2026-0005", stHk, stCg,
                    now.minus(1, ChronoUnit.DAYS), 18, (short) 2, (short) 40, 36000, 14400, 21600);
            createCompletedTrip(c6, card6, "EV-HN-007", "BAT-2026-0007", stMd, stMd,
                    now.minus(6, ChronoUnit.HOURS), 15, (short) 0, (short) 0, 30000, 0, 30000);
        }

        // 4. Seed initial audit logs only when table is empty
        if (auditLogRepository.count() == 0) {
            writeLog("XSM00001", staffCg, "ISSUE_CARD", "Phát hành thẻ cho Nguyễn Minh Anh (KH-CG01) - Hạng VIP");
            writeLog("XSM00002", staffCg, "LOCK_CARD", "Khóa chủ động thẻ XSM00002 của Trần Quốc Bảo (dữ liệu mẫu)");
            writeLog("XSM00004", staffHk, "ISSUE_CARD", "Phát hành thẻ cho Phạm Đức Huy (KH-HK01) - Hạng VIP");
            writeLog("XSM00006", staffMd, "ISSUE_CARD", "Phát hành thẻ cho Vũ Tuấn Kiệt (KH-MD01) - Hạng Thường");
        }

        log.info("DemoDataSeeder: verified seed data across ST-HN-01, ST-HN-02, ST-HN-03.");
    }

    private StaffAccount ensureStaff(String username, String rawPassword, String fullName, Station station) {
        return staffAccountRepository.findByUsername(username).orElseGet(() -> {
            StaffAccount acc = new StaffAccount();
            acc.setUsername(username);
            acc.setStaffCode("TMP-" + java.util.UUID.randomUUID().toString().substring(0, 12));
            acc.setPasswordHash(passwordEncoder.encode(rawPassword));
            acc.setFullName(fullName);
            acc.setRole("STAFF");
            acc.setStation(station);
            acc.setActive(true);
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
            String email
    ) {
        return customerRepository.findByCustomerCode(code).orElseGet(() -> {
            Customer c = new Customer();
            c.setCustomerCode(code);
            c.setFullName(fullName);
            // R2-3: CCCD/ngày sinh được mã hóa AES-256-GCM khi lưu (converter) + chỉ mục mù id_number_hmac (listener)
            c.setDob(dob);
            c.setIdNumber(idNumber);
            c.setPhone(phone);
            c.setEmail(email);
            c.setPasswordHash(passwordEncoder.encode("Customer@123"));
            return customerRepository.save(c);
        });
    }

    private Card ensureCard(
            String uid,
            Customer customer,
            Station station,
            StaffAccount issuer,
            short tier,
            String puk,
            boolean hasPin,
            boolean pinLocked,
            String status
    ) {
        return cardRepository.findByCardUid(uid).orElseGet(() -> {
            Card card = new Card();
            card.setCardUid(uid);
            card.setCustomer(customer);
            card.setStation(station);
            card.setIssuedBy(issuer != null ? issuer.getId() : null);
            card.setTier(tier);
            card.setPukCode(secretCodeEncoder.encode(puk));
            card.setPublicKey(null); // không có chip đi kèm -> không thể giao dịch giá trị (xem ghi chú ở trên)
            card.setHasPin(hasPin);
            card.setPinLocked(pinLocked);
            card.setPinTries((short) 3);
            card.setHasAvatar(false);
            card.setStatus(status);
            return cardRepository.save(card);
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
            short discountPercent,
            int grossFee,
            int discountAmount,
            int finalFee
    ) {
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

    private void writeLog(String cardUid, StaffAccount staff, String action, String details) {
        CardAuditLog entry = new CardAuditLog();
        entry.setCardUid(cardUid);
        entry.setActorStaffId(staff != null ? staff.getId() : null);
        entry.setActorRole(staff != null ? staff.getRole() : "STAFF");
        entry.setAction(action);
        entry.setDetails(details);
        auditLogRepository.save(entry);
    }
}
