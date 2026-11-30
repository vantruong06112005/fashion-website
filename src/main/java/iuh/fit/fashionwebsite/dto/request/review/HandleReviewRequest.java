package iuh.fit.fashionwebsite.dto.request.review;

import iuh.fit.fashionwebsite.enums.ReviewHandleAction;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class HandleReviewRequest {

    @NotNull(message = "Vui lòng chọn thao tác xử lý")
    private ReviewHandleAction action;

    @Size(max = 500, message = "Ghi chú xử lý không được vượt quá 500 ký tự")
    private String note;
}
