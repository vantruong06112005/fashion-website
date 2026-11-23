package iuh.fit.fashionwebsite.dto.request.user;

import iuh.fit.fashionwebsite.enums.Gender;
import iuh.fit.fashionwebsite.enums.RoleUser;
import iuh.fit.fashionwebsite.validator.anotation.ValidDateOfBirth;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
public class UserCreationRequest {

    @NotBlank(message = "Tên đăng nhập không được để trống")
    @Size(min = 3, max = 50,
            message = "Tên đăng nhập phải có từ 3 đến 50 ký tự")
    private String username;

    @NotBlank(message = "Mật khẩu không được để trống")
    @Size(min = 6, max = 100,
            message = "Mật khẩu phải có độ dài từ 6 đến 100 ký tự")
    private String password;

    @NotBlank(message = "Họ và tên không được để trống")
    @Size(max = 100,
            message = "Họ và tên không được vượt quá 100 ký tự")
    private String fullname;

    @NotNull(message = "Giới tính không được để trống")
    private Gender gender;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    @ValidDateOfBirth
    private LocalDate dateOfBirth;

    @NotBlank(message = "Email không được để trống")
    @Email(message = "Email không đúng định dạng")
    @Size(max = 100,
            message = "Email không được vượt quá 100 ký tự")
    private String email;

    @NotBlank(message = "Số điện thoại không được để trống")
    @Pattern(regexp = "^(0|\\+84)[0-9]{9}$",
            message = "Số điện thoại phải là số điện thoại Việt Nam hợp lệ gồm 10 chữ số (bắt đầu bằng 0 hoặc +84)")
    @Size(max = 20,
            message = "Số điện thoại không được vượt quá 20 ký tự")
    private String phone;

    @Size(max = 500, message = "Đường dẫn ảnh đại diện không được vượt quá 500 ký tự")
    private String avt;
    private RoleUser role;
}