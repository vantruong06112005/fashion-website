package iuh.fit.fashionwebsite.service.returns;

import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.returns.ReturnRequestErrorCode;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Bảng quy chuẩn ngân hàng Việt Nam dùng chung cho đối chiếu mã BIN VietQR
 * và kiểm tra độ dài số tài khoản hợp lệ theo từng ngân hàng (Cách 1: hỗ trợ cả độ dài chuẩn
 * lẫn biến thể tài khoản số điện thoại / tài khoản cũ, đồng thời chặn nhập nhầm số thẻ ATM 16–19 số).
 */
public final class ReturnBankCatalog {

    public record BankRule(String vietQrBin, Set<Integer> allowedLengths) {
    }

    private static final BankRule VIETCOMBANK = new BankRule("970436", Set.of(10, 13));
    private static final BankRule MB_BANK = new BankRule("970422", Set.of(9, 10, 12, 13));
    private static final BankRule TECHCOMBANK = new BankRule("970407", Set.of(10, 12, 14));
    private static final BankRule VIETINBANK = new BankRule("970415", Set.of(10, 12));
    private static final BankRule BIDV = new BankRule("970418", Set.of(10, 14));
    private static final BankRule ACB = new BankRule("970416", Set.of(8, 9, 10));
    private static final BankRule TPBANK = new BankRule("970423", Set.of(10, 11));
    private static final BankRule VPBANK = new BankRule("970432", Set.of(8, 9, 10));
    private static final BankRule SACOMBANK = new BankRule("970403", Set.of(10, 12));
    private static final BankRule AGRIBANK = new BankRule("970405", Set.of(10, 13));
    private static final BankRule HDBANK = new BankRule("970437", Set.of(10, 15));
    private static final BankRule VIB = new BankRule("970441", Set.of(9, 10, 15));
    private static final BankRule SHB = new BankRule("970443", Set.of(10, 11));
    private static final BankRule MSB = new BankRule("970426", Set.of(10, 14));
    private static final BankRule OCB = new BankRule("970448", Set.of(10, 13));
    private static final BankRule SEABANK = new BankRule("970440", Set.of(10, 14));
    private static final BankRule EXIMBANK = new BankRule("970431", Set.of(10, 15));
    private static final BankRule LPBANK = new BankRule("970449", Set.of(10, 12));

    private static final Map<String, BankRule> RULES = Map.ofEntries(
            Map.entry("vietcombank", VIETCOMBANK),
            Map.entry("vcb", VIETCOMBANK),
            Map.entry("mbbank", MB_BANK),
            Map.entry("mb", MB_BANK),
            Map.entry("techcombank", TECHCOMBANK),
            Map.entry("tcb", TECHCOMBANK),
            Map.entry("vietinbank", VIETINBANK),
            Map.entry("ctg", VIETINBANK),
            Map.entry("icb", VIETINBANK),
            Map.entry("bidv", BIDV),
            Map.entry("acb", ACB),
            Map.entry("tpbank", TPBANK),
            Map.entry("tpb", TPBANK),
            Map.entry("vpbank", VPBANK),
            Map.entry("vpb", VPBANK),
            Map.entry("sacombank", SACOMBANK),
            Map.entry("stb", SACOMBANK),
            Map.entry("agribank", AGRIBANK),
            Map.entry("vba", AGRIBANK),
            Map.entry("hdbank", HDBANK),
            Map.entry("hdb", HDBANK),
            Map.entry("vib", VIB),
            Map.entry("shb", SHB),
            Map.entry("msb", MSB),
            Map.entry("ocb", OCB),
            Map.entry("seabank", SEABANK),
            Map.entry("eximbank", EXIMBANK),
            Map.entry("eib", EXIMBANK),
            Map.entry("lpbank", LPBANK),
            Map.entry("lienvietpostbank", LPBANK)
    );

    private ReturnBankCatalog() {
    }

    /**
     * Trả về mã BIN 6 chữ số chuẩn Napas/VietQR ứng với tên ngân hàng, hoặc {@code null} nếu chưa hỗ trợ.
     */
    public static String resolveVietQrBin(String bankName) {
        BankRule rule = findRule(bankName);
        return rule == null ? null : rule.vietQrBin();
    }

    /**
     * Kiểm tra số tài khoản theo từng ngân hàng:
     * - Chặn dải 16–19 chữ số vì đây là độ dài số thẻ ATM in nổi, dễ gây nhầm lẫn khi hoàn tiền.
     * - Nếu ngân hàng thuộc danh sách 18 ngân hàng hỗ trợ, bắt buộc độ dài nằm trong tập hợp lệ của ngân hàng đó.
     * - Nếu ngân hàng ngoài danh sách, vẫn cho phép 6–30 chữ số (trừ 16–19 số thẻ ATM).
     */
    public static void validateBankAccountNumber(String bankName, String accountNumber) {
        if (accountNumber == null || accountNumber.isBlank()) {
            return;
        }
        String digits = accountNumber.trim();
        if (!digits.matches("^[0-9]{6,30}$")) {
            throw new AppException(ReturnRequestErrorCode.INVALID_BANK_ACCOUNT_NUMBER);
        }
        if (digits.length() >= 16 && digits.length() <= 19) {
            throw new AppException(ReturnRequestErrorCode.ATM_CARD_NUMBER_NOT_ALLOWED);
        }
        BankRule rule = findRule(bankName);
        if (rule != null && !rule.allowedLengths().contains(digits.length())) {
            throw new AppException(ReturnRequestErrorCode.INVALID_BANK_ACCOUNT_NUMBER);
        }
    }

    private static BankRule findRule(String bankName) {
        if (bankName == null || bankName.isBlank()) {
            return null;
        }
        String normalized = bankName.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s._-]+", "");
        return RULES.get(normalized);
    }
}
