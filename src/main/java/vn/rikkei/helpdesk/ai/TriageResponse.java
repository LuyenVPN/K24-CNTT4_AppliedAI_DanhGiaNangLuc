package vn.rikkei.helpdesk.ai;

import java.util.List;

/** Kết quả gợi ý phân loại ticket từ trợ lý AI (đã được kiểm tra và chuẩn hoá). */
public record TriageResponse(
        String category,
        String priority,
        List<SuggestedArticle> articles,
        String replyDraft,
        boolean needsReview,
        String model) {

    public record SuggestedArticle(Long id, String title) {
    }
}
