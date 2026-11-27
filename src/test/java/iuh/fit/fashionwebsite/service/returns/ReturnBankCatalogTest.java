package iuh.fit.fashionwebsite.service.returns;

import iuh.fit.fashionwebsite.exception.AppException;
import iuh.fit.fashionwebsite.exception.returns.ReturnRequestErrorCode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReturnBankCatalogTest {

    @Test
    void acceptsStandardAndPhoneVariantsPerBank() {
        assertDoesNotThrow(() -> ReturnBankCatalog.validateBankAccountNumber("Vietcombank", "0011001234567")); // 13 số
        assertDoesNotThrow(() -> ReturnBankCatalog.validateBankAccountNumber("VCB", "0901234567")); // 10 số (SĐT)
        assertDoesNotThrow(() -> ReturnBankCatalog.validateBankAccountNumber("BIDV", "1234567890")); // 10 số mới
        assertDoesNotThrow(() -> ReturnBankCatalog.validateBankAccountNumber("BIDV", "12345678901234")); // 14 số cũ
        assertDoesNotThrow(() -> ReturnBankCatalog.validateBankAccountNumber("Techcombank", "19031234567890")); // 14 số
        assertDoesNotThrow(() -> ReturnBankCatalog.validateBankAccountNumber("ACB", "12345678")); // 8 số
        assertDoesNotThrow(() -> ReturnBankCatalog.validateBankAccountNumber("ACB", "123456789")); // 9 số
        assertDoesNotThrow(() -> ReturnBankCatalog.validateBankAccountNumber("TPBank", "02012345678")); // 11 số
        assertDoesNotThrow(() -> ReturnBankCatalog.validateBankAccountNumber("Ngân hàng Khác", "12345678")); // Ngoài danh sách
    }

    @Test
    void rejectsWrongLengthForKnownBank() {
        AppException vcbEx = assertThrows(AppException.class,
                () -> ReturnBankCatalog.validateBankAccountNumber("Vietcombank", "123456789012")); // 12 số sai cho VCB
        assertEquals(ReturnRequestErrorCode.INVALID_BANK_ACCOUNT_NUMBER, vcbEx.getErrorCode());

        AppException acbEx = assertThrows(AppException.class,
                () -> ReturnBankCatalog.validateBankAccountNumber("ACB", "1234567890123")); // 13 số sai cho ACB
        assertEquals(ReturnRequestErrorCode.INVALID_BANK_ACCOUNT_NUMBER, acbEx.getErrorCode());
    }

    @Test
    void rejectsAtmCardLength16To19Digits() {
        AppException card16 = assertThrows(AppException.class,
                () -> ReturnBankCatalog.validateBankAccountNumber("Vietcombank", "9704361234567890"));
        assertEquals(ReturnRequestErrorCode.ATM_CARD_NUMBER_NOT_ALLOWED, card16.getErrorCode());

        AppException card19 = assertThrows(AppException.class,
                () -> ReturnBankCatalog.validateBankAccountNumber("Ngân hàng Khác", "9704001234567890123"));
        assertEquals(ReturnRequestErrorCode.ATM_CARD_NUMBER_NOT_ALLOWED, card19.getErrorCode());
    }
}
