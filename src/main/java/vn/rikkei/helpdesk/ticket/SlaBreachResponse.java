package vn.rikkei.helpdesk.ticket;

import java.time.LocalDateTime;

/** Thông tin một ticket đã vượt quá cam kết thời gian xử lý (SLA). */
public record SlaBreachResponse(
        Long id,
        String subject,
        String priority,
        String status,
        LocalDateTime createdAt,
        long hoursOpen,
        int slaHours) {
}
