package vn.rikkei.helpdesk.ticket;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Yêu cầu phân công nhân viên xử lý ticket. */
public record AssignTicketRequest(
        @NotBlank(message = "assignee là bắt buộc")
        @Email(message = "assignee phải đúng định dạng email")
        @Size(max = 150, message = "assignee tối đa 150 ký tự")
        String assignee) {
}
