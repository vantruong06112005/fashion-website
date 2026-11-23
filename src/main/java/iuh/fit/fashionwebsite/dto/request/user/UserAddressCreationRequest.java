package iuh.fit.fashionwebsite.dto.request.user;

import iuh.fit.fashionwebsite.enums.AddressType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserAddressCreationRequest {

    @NotBlank(message = "Địa chỉ chi tiết không được để trống")
    @Size(max = 500, message = "Địa chỉ chi tiết không được vượt quá 500 ký tự")
    private String fullAddress;

    @NotBlank(message = "Tỉnh / Thành phố không được để trống")
    @Size(max = 100, message = "Tên tỉnh/thành phố không được vượt quá 100 ký tự")
    private String provinceName;

    @NotBlank(message = "Phường / Xã không được để trống")
    @Size(max = 100, message = "Tên phường/xã không được vượt quá 100 ký tự")
    private String wardName;

    @NotNull(message = "Loại địa chỉ không được để trống")
    private AddressType addressType;

    @Builder.Default
    private Boolean isDefault = false;
}
