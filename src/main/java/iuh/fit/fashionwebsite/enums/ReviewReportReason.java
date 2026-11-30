package iuh.fit.fashionwebsite.enums;

import lombok.Getter;

@Getter
public enum ReviewReportReason {
    SPAM("Spam / Quảng cáo"),
    OFFENSIVE("Ngôn từ phản cảm, xúc phạm"),
    IRRELEVANT("Nội dung không liên quan sản phẩm"),
    FALSE_INFO("Thông tin sai sự thật / Gây hiểu lầm"),
    OTHER("Khác");

    private final String displayName;

    ReviewReportReason(String displayName) {
        this.displayName = displayName;
    }
}
