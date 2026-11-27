package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BookingApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Showtime createShowtime(long price, int seats) {
        Showtime s = new Showtime();
        s.setMovie(movieRepository.findById(1L).orElseThrow());
        s.setRoom(roomRepository.findById(1L).orElseThrow());
        s.setStartTime(LocalDateTime.of(2026, 12, 10, 20, 0));
        s.setPrice(price);
        s.setAvailableSeats(seats);
        return showtimeRepository.saveAndFlush(s);
    }

    @Test
    void datVeThanhCong_standardVaGoldGiam10PhanTram() throws Exception {
        Showtime s = createShowtime(100_000L, 10);

        // Customer 2 là STANDARD
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":" + s.getId() + ",\"quantity\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(2))
                .andExpect(jsonPath("$.showtimeId").value(s.getId()))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(200000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        // Customer 1 là GOLD -> giảm 10%
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":1,\"showtimeId\":" + s.getId() + ",\"quantity\":3}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(270000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        Showtime updated = showtimeRepository.findById(s.getId()).orElseThrow();
        assertEquals(5, updated.getAvailableSeats());
    }

    @Test
    void datVeDuLieuSaiVaKhongTonTai_tra400Va404() throws Exception {
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":null,\"showtimeId\":1,\"quantity\":11}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details").isArray())
                .andExpect(jsonPath("$.details.length()").value(2));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":99999,\"showtimeId\":1,\"quantity\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":1,\"showtimeId\":99999,\"quantity\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void datVeVuotSoGhe_tra409VaGiuNguyenDuLieu() throws Exception {
        Showtime s = createShowtime(100_000L, 3);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":" + s.getId() + ",\"quantity\":4}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        assertEquals(3, showtimeRepository.findById(s.getId()).orElseThrow().getAvailableSeats());
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ?", Integer.class, s.getId());
        assertEquals(0, count);
    }

    @Test
    void thanhToanBiTuChoi_tra402VaHoanTacDuLieu() throws Exception {
        Showtime s = createShowtime(200_000L, 10);

        // 6 * 200.000 = 1.200.000 > 1.000.000 -> FakePaymentGateway từ chối
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":" + s.getId() + ",\"quantity\":6}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        Showtime after = showtimeRepository.findById(s.getId()).orElseThrow();
        assertEquals(10, after.getAvailableSeats());
        Integer confirmed = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, s.getId());
        assertEquals(0, confirmed);
    }

    @Test
    void huyVeConfirmed_tra200VaTraLaiGhe_huyLanHaiTra409() throws Exception {
        Showtime s = createShowtime(100_000L, 5);

        MvcResult res = mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":" + s.getId() + ",\"quantity\":2}"))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode node = objectMapper.readTree(res.getResponse().getContentAsString());
        long bookingId = node.get("id").asLong();
        assertEquals(3, showtimeRepository.findById(s.getId()).orElseThrow().getAvailableSeats());

        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(bookingId))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertEquals(5, showtimeRepository.findById(s.getId()).orElseThrow().getAvailableSeats());

        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        mvc.perform(post("/api/bookings/999999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void datVeDongThoiMotSuat_lanThanhToanLoi_khongBanVuot() throws Exception {
        int initialSeats = 10;
        Showtime s = createShowtime(200_000L, initialSeats);

        int validThreads = 10;     // mỗi luồng đặt 2 vé -> 400.000đ (thanh toán hợp lệ)
        int failingThreads = 6;    // mỗi luồng đặt 6 vé -> 1.200.000đ (thanh toán bị từ chối)
        int totalThreads = validThreads + failingThreads;

        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();

        for (int i = 0; i < validThreads; i++) {
            tasks.add(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":" + s.getId() + ",\"quantity\":2}"))
                        .andReturn().getResponse().getStatus();
            });
        }
        for (int i = 0; i < failingThreads; i++) {
            tasks.add(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":" + s.getId() + ",\"quantity\":6}"))
                        .andReturn().getResponse().getStatus();
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> t : tasks) {
            futures.add(pool.submit(t));
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();

        int ok201 = 0;
        int conflict409 = 0;
        int failed402 = 0;
        for (Future<Integer> f : futures) {
            int code = f.get(30, TimeUnit.SECONDS);
            if (code == 201) {
                ok201++;
            } else if (code == 409) {
                conflict409++;
            } else if (code == 402) {
                failed402++;
            } else {
                throw new AssertionError("Mã HTTP không mong đợi: " + code);
            }
        }
        pool.shutdown();

        Showtime after = showtimeRepository.findById(s.getId()).orElseThrow();
        assertTrue(after.getAvailableSeats() >= 0);

        Integer soldSeats = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, s.getId());
        assertNotNull(soldSeats);
        assertEquals(initialSeats, after.getAvailableSeats() + soldSeats);
        assertEquals(ok201 * 2, soldSeats);
        assertTrue(soldSeats <= initialSeats);
        assertEquals(totalThreads, ok201 + conflict409 + failed402);

        Integer missingRef = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED' AND (payment_ref IS NULL OR payment_ref = '')",
                Integer.class, s.getId());
        assertEquals(0, missingRef);
        assertFalse(after.getAvailableSeats() >= 2 && ok201 < 5, "Còn đủ ghế nhưng đặt hợp lệ bị từ chối nhầm");
    }

    @Test
    void datVeDongThoiHaiSuat_khongBanVuotVaSoGheKhop() throws Exception {
        Showtime s1 = createShowtime(100_000L, 6);
        Showtime s2 = createShowtime(100_000L, 8);

        int threadsPerShowtime = 10;
        int totalThreads = threadsPerShowtime * 2;
        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threadsPerShowtime; i++) {
            final long sid1 = s1.getId();
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":" + sid1 + ",\"quantity\":2}"))
                        .andReturn().getResponse().getStatus();
            }));
            final long sid2 = s2.getId();
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":" + sid2 + ",\"quantity\":2}"))
                        .andReturn().getResponse().getStatus();
            }));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        for (Future<Integer> f : futures) {
            int code = f.get(30, TimeUnit.SECONDS);
            assertTrue(code == 201 || code == 409);
        }
        pool.shutdown();

        Showtime a1 = showtimeRepository.findById(s1.getId()).orElseThrow();
        Showtime a2 = showtimeRepository.findById(s2.getId()).orElseThrow();
        Integer sold1 = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, s1.getId());
        Integer sold2 = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, s2.getId());

        assertEquals(0, a1.getAvailableSeats());
        assertEquals(6, sold1);
        assertEquals(0, a2.getAvailableSeats());
        assertEquals(8, sold2);
    }
}
