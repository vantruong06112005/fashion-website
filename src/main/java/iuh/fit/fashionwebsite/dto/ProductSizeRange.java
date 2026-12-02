package iuh.fit.fashionwebsite.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record ProductSizeRange(
        @NotBlank @Size(max = 20) String size,
        BigDecimal minHeightCm,
        BigDecimal maxHeightCm,
        BigDecimal minWeightKg,
        BigDecimal maxWeightKg
) {
    @JsonIgnore
    @AssertTrue(message = "Provide at least one complete, positive height or weight range")
    public boolean isValidRange() {
        return (minHeightCm != null || minWeightKg != null)
                && validPair(minHeightCm, maxHeightCm)
                && validPair(minWeightKg, maxWeightKg);
    }

    private static boolean validPair(BigDecimal min, BigDecimal max) {
        return min == null && max == null
                || min != null && max != null && min.signum() > 0 && min.compareTo(max) <= 0;
    }
}
