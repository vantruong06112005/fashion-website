package iuh.fit.fashionwebsite.dto.request.review;

import iuh.fit.fashionwebsite.enums.ReviewReportReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReportReviewRequest {

    @NotNull(message = "Vui lòng chọn lý do báo cáo")
    private ReviewReportReason reason;

    @Size(max = 500, message = "Mô tả chi tiết báo cáo không được vượt quá 500 ký tự")
    private String note;
}
