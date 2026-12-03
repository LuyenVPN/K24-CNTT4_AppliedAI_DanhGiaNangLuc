package vn.rikkei.helpdesk;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import vn.rikkei.helpdesk.ticket.Ticket;
import vn.rikkei.helpdesk.ticket.TicketRepository;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class TicketApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TicketRepository ticketRepository;

    @Test
    void b1_danhSachMoiNhatTruocVaGiamDanTheoIdKhiCungCreatedAt() throws Exception {
        // Dữ liệu mẫu: id 4 (-2h), id 2 (-6h), id 1 (-30h), id 3 (-80h)
        mvc.perform(get("/api/tickets?status=&priority=&page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", contains(4, 2, 1, 3)));

        // Tạo 2 ticket cùng thời điểm -> id lớn hơn đứng trước
        LocalDateTime sameTime = LocalDateTime.now().plusMinutes(1).withNano(0);
        Ticket t1 = new Ticket();
        t1.setCustomerEmail("a@example.com");
        t1.setSubject("Ticket A");
        t1.setBody("Noi dung A");
        t1.setPriority("LOW");
        t1.setStatus("OPEN");
        t1.setCreatedAt(sameTime);
        Ticket saved1 = ticketRepository.save(t1);

        Ticket t2 = new Ticket();
        t2.setCustomerEmail("b@example.com");
        t2.setSubject("Ticket B");
        t2.setBody("Noi dung B");
        t2.setPriority("LOW");
        t2.setStatus("OPEN");
        t2.setCreatedAt(sameTime);
        Ticket saved2 = ticketRepository.save(t2);

        mvc.perform(get("/api/tickets?page=0&size=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(saved2.getId()))
                .andExpect(jsonPath("$.content[1].id").value(saved1.getId()));
    }

    @Test
    void b2_b3_chuyenTrangThaiVaCapNhatResolvedAtDungQuyTac() throws Exception {
        // B2: OPEN -> CLOSED bị chặn 409 INVALID_TRANSITION
        mvc.perform(patch("/api/tickets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "CLOSED"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_TRANSITION"));

        // OPEN -> IN_PROGRESS -> RESOLVED ghi resolvedAt != null (B3)
        mvc.perform(patch("/api/tickets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "IN_PROGRESS"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        mvc.perform(patch("/api/tickets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "RESOLVED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedAt", notNullValue()));

        // Mở lại RESOLVED -> IN_PROGRESS phải xoá resolvedAt về null
        mvc.perform(patch("/api/tickets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "IN_PROGRESS"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.resolvedAt", nullValue()));
    }

    @Test
    void assign_phanCongDungQuyTacVaCacMaLoi() throws Exception {
        // OPEN -> chuyển sang IN_PROGRESS và lưu email chữ thường
        mvc.perform(post("/api/tickets/1/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "CS5@HelpDesk.VN"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.assignee").value("cs5@helpdesk.vn"));

        // Đang IN_PROGRESS -> giữ trạng thái, đổi người phụ trách
        mvc.perform(post("/api/tickets/1/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "cs9@helpdesk.vn"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.assignee").value("cs9@helpdesk.vn"));

        // Email sai định dạng -> 400 VALIDATION_FAILED
        mvc.perform(post("/api/tickets/1/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "khong-phai-email"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value("assignee"));

        // Không tìm thấy ticket -> 404 NOT_FOUND
        mvc.perform(post("/api/tickets/9999/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "cs5@helpdesk.vn"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Ticket đã RESOLVED -> 409 INVALID_STATE
        mvc.perform(post("/api/tickets/3/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "cs5@helpdesk.vn"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        // Chuyển ticket 3 sang CLOSED -> cũng bị 409 INVALID_STATE
        mvc.perform(patch("/api/tickets/3/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "CLOSED"}
                                """))
                .andExpect(status().isOk());

        mvc.perform(post("/api/tickets/3/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "cs5@helpdesk.vn"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));
    }

    @Test
    void slaBreaches_locVaSapXepDungMucTre() throws Exception {
        // Thêm 1 ticket HIGH mở 26h (trễ 2h, bằng với ticket id=2 URGENT 4h mở 6h -> trễ 2h)
        // Vì cùng mức trễ 2h, id=2 đứng trước id=5
        Ticket tie = new Ticket();
        tie.setCustomerEmail("tie@example.com");
        tie.setSubject("Trễ bằng nhau");
        tie.setBody("Kiểm tra sắp xếp cùng mức trễ");
        tie.setPriority("HIGH");
        tie.setStatus("OPEN");
        tie.setCreatedAt(LocalDateTime.now().minusHours(26).minusMinutes(10));
        Ticket savedTie = ticketRepository.save(tie);

        // Dữ liệu mẫu: id=1 (HIGH 24h, mở 30h -> trễ 6h), id=2 (URGENT 4h, mở 6h -> trễ 2h)
        // id=3 đã RESOLVED nên bỏ qua; id=4 (LOW 168h, mở 2h) chưa trễ
        mvc.perform(get("/api/tickets/sla-breaches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].subject").value("Không đăng nhập được"))
                .andExpect(jsonPath("$[0].priority").value("HIGH"))
                .andExpect(jsonPath("$[0].status").value("OPEN"))
                .andExpect(jsonPath("$[0].slaHours").value(24))
                .andExpect(jsonPath("$[0].hoursOpen").value(30))
                .andExpect(jsonPath("$[1].id").value(2))
                .andExpect(jsonPath("$[1].slaHours").value(4))
                .andExpect(jsonPath("$[1].hoursOpen").value(6))
                .andExpect(jsonPath("$[2].id").value(savedTie.getId()))
                .andExpect(jsonPath("$[2].slaHours").value(24))
                .andExpect(jsonPath("$[2].hoursOpen").value(26));
    }

    @Test
    void stats_traDuTongVaBonKhoaTrongMoiNhom() throws Exception {
        mvc.perform(get("/api/tickets/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.byStatus.OPEN").value(2))
                .andExpect(jsonPath("$.byStatus.IN_PROGRESS").value(1))
                .andExpect(jsonPath("$.byStatus.RESOLVED").value(1))
                .andExpect(jsonPath("$.byStatus.CLOSED").value(0))
                .andExpect(jsonPath("$.byPriority.LOW").value(1))
                .andExpect(jsonPath("$.byPriority.MEDIUM").value(1))
                .andExpect(jsonPath("$.byPriority.HIGH").value(1))
                .andExpect(jsonPath("$.byPriority.URGENT").value(1));
    }
}
