package iuh.fit.fashionwebsite.dto.request.user;

import iuh.fit.fashionwebsite.enums.AddressType;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserAddressUpdateRequest {

    // null = không cập nhật; nếu gửi lên thì không được rỗng/chỉ có khoảng trắng
    @Pattern(regexp = ".*\\S.*", message = "Địa chỉ chi tiết không được để trống")
    @Size(max = 500, message = "Địa chỉ chi tiết không được vượt quá 500 ký tự")
    private String fullAddress;

    @Pattern(regexp = ".*\\S.*", message = "Tỉnh / Thành phố không được để trống")
    @Size(max = 100, message = "Tên tỉnh/thành phố không được vượt quá 100 ký tự")
    private String provinceName;

    @Pattern(regexp = ".*\\S.*", message = "Phường / Xã không được để trống")
    @Size(max = 100, message = "Tên phường/xã không được vượt quá 100 ký tự")
    private String wardName;

    private AddressType addressType;

    private Boolean isDefault;
}
