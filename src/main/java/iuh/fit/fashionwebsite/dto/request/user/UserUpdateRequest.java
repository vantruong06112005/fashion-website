package iuh.fit.fashionwebsite.dto.request.user;

import iuh.fit.fashionwebsite.enums.Gender;
import iuh.fit.fashionwebsite.enums.RoleUser;
import iuh.fit.fashionwebsite.enums.StatusUser;
import iuh.fit.fashionwebsite.validator.anotation.ValidDateOfBirth;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.*;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@Builder
public class UserUpdateRequest {

    @Size(min = 6, max = 100,
            message = "Mật khẩu phải có độ dài từ 6 đến 100 ký tự")
    private String password;

    @Size(max = 100,
            message = "Họ và tên không được vượt quá 100 ký tự")
    private String fullname;

    private Gender gender;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    @ValidDateOfBirth
    private LocalDate dateOfBirth;

    @Email(message = "Email không đúng định dạng")
    @Size(max = 100,
            message = "Email không được vượt quá 100 ký tự")
    private String email;

    @Pattern(regexp = "^(0|\\+84)[0-9]{9}$",
            message = "Số điện thoại phải là số điện thoại Việt Nam hợp lệ gồm 10 chữ số (bắt đầu bằng 0 hoặc +84)")
    @Size(max = 20,
            message = "Số điện thoại không được vượt quá 20 ký tự")
    private String phone;

    @Size(max = 500, message = "Đường dẫn ảnh đại diện không được vượt quá 500 ký tự")
    private String avt;

    private RoleUser role;

    private StatusUser status;
}
