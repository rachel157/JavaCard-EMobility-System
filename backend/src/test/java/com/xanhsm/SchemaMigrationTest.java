package com.xanhsm;

import com.xanhsm.entity.Card;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.VehicleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class SchemaMigrationTest {

    @Autowired
    private StationRepository stationRepository;

    @Autowired
    private StaffAccountRepository staffAccountRepository;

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

    @Test
    void flywaySeedsDefaultStation() {
        Station station = stationRepository.findByCode("ST-HN-01").orElseThrow();
        assertThat(station.getName()).isEqualTo("Trạm Xanh-SM Cầu Giấy");
        assertThat(station.getAddress()).isEqualTo("144 Xuân Thủy, Cầu Giấy, Hà Nội");
        assertThat(station.getStatus()).isEqualTo("ACTIVE");
        assertThat(station.getLatitude()).isEqualTo(21.0368);
        assertThat(station.getLongitude()).isEqualTo(105.7826);
    }

    @Test
    void flywaySeedsStaffAccountsWithValidBcryptHashes() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

        StaffAccount admin = staffAccountRepository.findByUsername("admin").orElseThrow();
        assertThat(admin.getRole()).isEqualTo("ADMIN");
        assertThat(admin.isActive()).isTrue();
        assertThat(admin.getStation()).isNull();
        assertThat(encoder.matches("Admin@123", admin.getPasswordHash())).isTrue();

        StaffAccount staff = staffAccountRepository.findByUsername("nhanvien").orElseThrow();
        assertThat(staff.getRole()).isEqualTo("STAFF");
        assertThat(staff.isActive()).isTrue();
        assertThat(staff.getStation()).isNotNull();
        assertThat(encoder.matches("Staff@123", staff.getPasswordHash())).isTrue();

        assertThat(staffAccountRepository.findAllByOrderByIdAsc()).hasSize(2);
    }

    @Test
    void flywaySeedsFourAvailableVehicles() {
        Station station = stationRepository.findByCode("ST-HN-01").orElseThrow();
        List<Vehicle> vehicles = vehicleRepository.findByStationIdOrderByVehicleIdAsc(station.getId());

        assertThat(vehicles).hasSize(4);
        assertThat(vehicles)
                .extracting(Vehicle::getVehicleId)
                .containsExactly("EV-HN-001", "EV-HN-002", "EV-HN-003", "EV-HN-004");
        assertThat(vehicles).allMatch(v -> "AVAILABLE".equals(v.getStatus()));
        assertThat(vehicleRepository.findByBatterySerial("BAT-2026-0001")).isPresent();
        assertThat(rentalSessionRepository.findAllByOrderByCheckoutAtDesc()).isEmpty();
        assertThat(cardAuditLogRepository.findTop100ByOrderByCreatedAtDesc()).isEmpty();
    }

    @Test
    @Transactional
    void customerSupportsMultipleCardsAndRejectsDuplicateCustomerCode() {
        Customer customer = new Customer();
        customer.setCustomerCode("KH20260001");
        customer.setFullName("Nguyễn Văn A");
        customer.setDob("1999-05-15");
        customer.setIdNumber("001099012345");
        customer.setPhone("0912345678");
        customer.setEmail("nguyenvana@example.com");
        Customer savedCustomer = customerRepository.saveAndFlush(customer);

        Station station = stationRepository.findByCode("ST-HN-01").orElseThrow();

        Card card1 = new Card();
        card1.setCardUid("CARD-UID-0001");
        card1.setCustomer(savedCustomer);
        card1.setStation(station);
        card1.setPukCode("12345678");
        card1.setTier((short) 1);
        cardRepository.saveAndFlush(card1);

        Card card2 = new Card();
        card2.setCardUid("CARD-UID-0002");
        card2.setCustomer(savedCustomer);
        card2.setStation(station);
        card2.setPukCode("87654321");
        card2.setTier((short) 2);
        card2.setStatus("DELETED");
        cardRepository.saveAndFlush(card2);

        assertThat(cardRepository.findByCardUid("CARD-UID-0001")).isPresent();
        assertThat(cardRepository.findByCardUid("CARD-UID-0002")).isPresent();
        assertThat(cardRepository.findByStationIdAndStatusNotOrderByIssuedAtDesc(station.getId(), "DELETED"))
                .extracting(Card::getCardUid)
                .containsExactly("CARD-UID-0001");
        assertThat(cardRepository.countByStatus("ACTIVE")).isEqualTo(1);

        Customer duplicate = new Customer();
        duplicate.setCustomerCode("KH20260001");
        duplicate.setFullName("Trần Văn B");
        duplicate.setDob("2000-01-01");
        duplicate.setIdNumber("001200099999");

        assertThatThrownBy(() -> customerRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
