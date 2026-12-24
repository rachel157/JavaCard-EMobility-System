package com.xanhsm;

import com.xanhsm.entity.Card;
import com.xanhsm.entity.Customer;
import com.xanhsm.entity.RentalSession;
import com.xanhsm.entity.Station;
import com.xanhsm.entity.Vehicle;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.RentalSessionRepository;
import com.xanhsm.repository.StationRepository;
import com.xanhsm.repository.VehicleRepository;
import com.xanhsm.security.JwtCookieFilter;
import com.xanhsm.service.ActivationCodeService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CustomerAppIntegrationTest {

    private static final Set<String> SEED_VEHICLES = Set.of("EV-HN-001", "EV-HN-002", "EV-HN-003", "EV-HN-004");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardAuditLogRepository cardAuditLogRepository;

    @Autowired
    private RentalSessionRepository rentalSessionRepository;

    @Autowired
    private StationRepository stationRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private ActivationCodeService activationCodeService;

    @BeforeEach
    void resetState() {
        rentalSessionRepository.deleteAll();
        cardAuditLogRepository.deleteAll();
        cardRepository.deleteAll();
        customerRepository.deleteAll();

        for (Vehicle v : vehicleRepository.findAll()) {
            if (!SEED_VEHICLES.contains(v.getVehicleId())) {
                vehicleRepository.delete(v);
            } else {
                v.setStatus("AVAILABLE");
                v.setCurrentCardUid(null);
                v.setRentedAt(null);
                vehicleRepository.save(v);
            }
        }
    }

    @Test
    void unauthenticatedCannotAccessCustomerMeReturns401() throws Exception {
        mockMvc.perform(get("/api/customer/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void staffCookieCannotAccessCustomerMeReturns401() throws Exception {
        MvcResult staffLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nhanvien\",\"password\":\"Staff@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andReturn();

        Cookie staffCookie = extractCookie(
                staffLogin.getResponse().getHeader(HttpHeaders.SET_COOKIE),
                JwtCookieFilter.COOKIE_NAME
        );

        mockMvc.perform(get("/api/customer/me").cookie(staffCookie))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.ok").value(false));
    }

    @Test
    void registerSelfServiceProfileChangePasswordLogoutAndLoginFlow() throws Exception {
        MvcResult registerResult = mockMvc.perform(post("/api/customer-auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Trần Minh Khôi\",\"dob\":\"20/05/1998\",\"idNumber\":\"001098012345\",\"phone\":\"0912345678\",\"email\":\"khoi.tran@example.com\",\"password\":\"Customer@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.fullName").value("Trần Minh Khôi"))
                .andExpect(jsonPath("$.data.phone").value("0912345678"))
                .andReturn();

        String setCookie = registerResult.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
                .isNotNull()
                .contains(JwtCookieFilter.CUSTOMER_COOKIE_NAME + "=")
                .contains("HttpOnly")
                .contains("Path=/")
                .contains("SameSite=Lax");

        Cookie customerCookie = extractCookie(setCookie, JwtCookieFilter.CUSTOMER_COOKIE_NAME);

        // GET /api/customer/me
        mockMvc.perform(get("/api/customer/me").cookie(customerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.profile.fullName").value("Trần Minh Khôi"))
                .andExpect(jsonPath("$.data.profile.phone").value("0912345678"))
                .andExpect(jsonPath("$.data.profile.email").value("khoi.tran@example.com"))
                .andExpect(jsonPath("$.data.cards.length()").value(0))
                .andExpect(jsonPath("$.data.stats.totalTrips").value(0));

        // GET /api/customer/avatar returns 404 when no avatar is stored
        mockMvc.perform(get("/api/customer/avatar").cookie(customerCookie))
                .andExpect(status().isNotFound());

        // GET /api/customer/stations returns ST-HN-01 with 4 vehicles
        mockMvc.perform(get("/api/customer/stations").cookie(customerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data[0].code").value("ST-HN-01"))
                .andExpect(jsonPath("$.data[0].totalCount").value(4))
                .andExpect(jsonPath("$.data[0].availableCount").value(4))
                .andExpect(jsonPath("$.data[0].vehicles.length()").value(4));

        // PUT /api/customer/profile
        mockMvc.perform(put("/api/customer/profile")
                        .cookie(customerCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Trần Minh Khôi Updated\",\"dob\":\"20/05/1998\",\"phone\":\"0987654321\",\"email\":\"khoi.new@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.profile.fullName").value("Trần Minh Khôi Updated"))
                .andExpect(jsonPath("$.data.profile.phone").value("0987654321"))
                .andExpect(jsonPath("$.data.profile.email").value("khoi.new@example.com"));

        // POST /api/customer/change-password
        mockMvc.perform(post("/api/customer/change-password")
                        .cookie(customerCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"Customer@123\",\"newPassword\":\"NewPass@456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data").value(true));

        // Logout clears customer cookie
        MvcResult logoutResult = mockMvc.perform(post("/api/customer-auth/logout").cookie(customerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data").value(true))
                .andReturn();

        String clearedCookie = logoutResult.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(clearedCookie)
                .isNotNull()
                .contains(JwtCookieFilter.CUSTOMER_COOKIE_NAME + "=")
                .contains("Max-Age=0");

        // Old password fails
        mockMvc.perform(post("/api/customer-auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"0987654321\",\"password\":\"Customer@123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.ok").value(false));

        // Login with new password succeeds
        MvcResult loginResult = mockMvc.perform(post("/api/customer-auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"0987654321\",\"password\":\"NewPass@456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.fullName").value("Trần Minh Khôi Updated"))
                .andReturn();

        Cookie reloginCookie = extractCookie(
                loginResult.getResponse().getHeader(HttpHeaders.SET_COOKIE),
                JwtCookieFilter.CUSTOMER_COOKIE_NAME
        );

        mockMvc.perform(get("/api/customer/me").cookie(reloginCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profile.phone").value("0987654321"));
    }

    @Test
    void activateExistingCardCustomerLinksCardAndTrips() throws Exception {
        Station station = stationRepository.findByCode("ST-HN-01").orElseThrow();
        Vehicle vehicle = vehicleRepository.findById("EV-HN-001").orElseThrow();

        Instant now = Instant.now();
        Customer existing = new Customer();
        existing.setCustomerCode("KH-CARD-001");
        existing.setFullName("Lê Thị Hoa");
        existing.setDob("10/10/1995");
        existing.setIdNumber("001095009999");
        existing.setCreatedAt(now);
        existing.setUpdatedAt(now);
        // B1-11: mã kích hoạt 1 lần do quầy cấp khi phát hành thẻ
        String activationCode = activationCodeService.issueFor(existing);
        existing = customerRepository.save(existing);

        Card card = new Card();
        card.setCardUid("E0040100AABBCCDD");
        card.setCustomer(existing);
        card.setTier((short) 1);
        card.setPukCode("12345678");
        card.setHasPin(true);
        card.setPinLocked(false);
        card.setPinTries((short) 3);
        card.setStatus("ACTIVE");
        card.setIssuedAt(now);
        card = cardRepository.save(card);

        RentalSession trip = new RentalSession();
        trip.setCardUid(card.getCardUid());
        trip.setCustomerId(existing.getId());
        trip.setVehicleId(vehicle.getVehicleId());
        trip.setStartStationId(station.getId());
        trip.setEndStationId(station.getId());
        trip.setBatterySerial(vehicle.getBatterySerial());
        trip.setCheckoutAt(now.minusSeconds(1800));
        trip.setReturnAt(now.minusSeconds(600));
        trip.setDurationSec(1200);
        trip.setBilledMinutes(20);
        trip.setTierAtReturn((short) 1);
        trip.setDiscountPercent((short) 10);
        trip.setGrossFee(20000);
        trip.setDiscountAmount(2000);
        trip.setFinalFee(18000);
        trip.setStatus("COMPLETED");
        rentalSessionRepository.save(trip);

        MvcResult activateResult = mockMvc.perform(post("/api/customer-auth/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerCode\":\"KH-CARD-001\",\"idNumber\":\"001095009999\",\"activationCode\":\"" + activationCode + "\",\"phone\":\"0909123456\",\"email\":\"hoa.le@example.com\",\"password\":\"Activate@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.customerCode").value("KH-CARD-001"))
                .andExpect(jsonPath("$.data.fullName").value("Lê Thị Hoa"))
                .andReturn();

        Cookie customerCookie = extractCookie(
                activateResult.getResponse().getHeader(HttpHeaders.SET_COOKIE),
                JwtCookieFilter.CUSTOMER_COOKIE_NAME
        );

        // GET /api/customer/me returns linked card and trip stats
        mockMvc.perform(get("/api/customer/me").cookie(customerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.profile.customerCode").value("KH-CARD-001"))
                .andExpect(jsonPath("$.data.cards.length()").value(1))
                .andExpect(jsonPath("$.data.cards[0].cardUid").value("E0040100AABBCCDD"))
                .andExpect(jsonPath("$.data.cards[0].tier").value(1))
                .andExpect(jsonPath("$.data.stats.totalTrips").value(1))
                .andExpect(jsonPath("$.data.stats.completedTrips").value(1))
                .andExpect(jsonPath("$.data.stats.totalSpent").value(18000))
                .andExpect(jsonPath("$.data.stats.totalSaved").value(2000));

        // GET /api/customer/trips returns the linked trip
        mockMvc.perform(get("/api/customer/trips").cookie(customerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].cardUid").value("E0040100AABBCCDD"))
                .andExpect(jsonPath("$.data[0].vehicleId").value("EV-HN-001"))
                .andExpect(jsonPath("$.data[0].finalFee").value(18000))
                .andExpect(jsonPath("$.data[0].status").value("COMPLETED"));
    }

    private Cookie extractCookie(String setCookieHeader, String expectedName) {
        assertThat(setCookieHeader).isNotNull();
        String firstPart = setCookieHeader.split(";")[0].trim();
        int eq = firstPart.indexOf('=');
        assertThat(eq).isGreaterThan(0);
        String name = firstPart.substring(0, eq);
        String value = firstPart.substring(eq + 1);
        assertThat(name).isEqualTo(expectedName);
        assertThat(value).isNotBlank();
        return new Cookie(name, value);
    }
}
