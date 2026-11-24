package iuh.fit.fashionwebsite.dto.request.review;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AdminReviewAiSummaryRequest {

    @NotBlank(message = "Prompt phân tích không được để trống")
    @Size(max = 10000, message = "Prompt tối đa 10000 ký tự")
    private String prompt;
}
