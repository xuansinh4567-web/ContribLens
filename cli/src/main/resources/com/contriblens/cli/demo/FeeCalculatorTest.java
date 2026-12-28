package clinic;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FeeCalculatorTest {
    private final FeeCalculator fees = new FeeCalculator();

    @Test
    void weekdayCostsTheBaseFee() {
        LocalDateTime monday = LocalDateTime.of(2026, 9, 21, 9, 0);
        assertEquals(200_000, fees.fee(monday, 30, false));
    }

    @Test
    void sundayEveningAddsBothSurcharges() {
        LocalDateTime sunday = LocalDateTime.of(2026, 9, 27, 18, 0);
        assertEquals(350_000, fees.fee(sunday, 30, false));
    }

    @Test
    void insuranceCoversMostOfTheFee() {
        LocalDateTime monday = LocalDateTime.of(2026, 9, 21, 9, 0);
        assertEquals(40_000, fees.fee(monday, 30, true));
    }
}
