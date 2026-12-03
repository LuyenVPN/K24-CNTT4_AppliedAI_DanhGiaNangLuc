package vn.rikkei.helpdesk.ticket;

import java.util.Map;

/** Thống kê số lượng ticket tổng thể, theo trạng thái và theo mức độ ưu tiên. */
public record TicketStatsResponse(
        long total,
        Map<String, Long> byStatus,
        Map<String, Long> byPriority) {
}
