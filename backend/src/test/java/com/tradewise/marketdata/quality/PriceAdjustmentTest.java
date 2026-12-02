package com.tradewise.marketdata.quality;

import static org.assertj.core.api.Assertions.assertThat;

import com.tradewise.marketdata.quality.PriceAdjustment.Action;
import com.tradewise.marketdata.quality.PriceAdjustment.ActionType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PriceAdjustmentTest {

    @Test
    void relianceBonusAndDrReddysSplitMatchTheExchangeRatios() {
        // NSE/FAOP/35751: RELIANCE bonus 1:1, ex-date 7 Sep 2017. Price factor is 1/2.
        BigDecimal reliance = PriceAdjustment.factor(ActionType.BONUS, new BigDecimal("1"), new BigDecimal("1"));
        assertThat(reliance).isEqualByComparingTo("0.5");
        assertThat(PriceAdjustment.adjust(new BigDecimal("1600.0000"), LocalDate.of(2017, 9, 6),
                List.of(new Action(ActionType.BONUS, LocalDate.of(2017, 9, 7), reliance))))
                .isEqualByComparingTo("800.0000");

        // DRREDDY face value ₹5 to ₹1, ex-date 28 Oct 2024: 1 share becomes 5, price factor 1/5.
        BigDecimal drReddy = PriceAdjustment.factor(ActionType.SPLIT, new BigDecimal("1"), new BigDecimal("5"));
        assertThat(drReddy).isEqualByComparingTo("0.2");
        assertThat(PriceAdjustment.adjust(new BigDecimal("6500.0000"), LocalDate.of(2024, 10, 25),
                List.of(new Action(ActionType.SPLIT, LocalDate.of(2024, 10, 28), drReddy))))
                .isEqualByComparingTo("1300.0000");
    }

    @Test
    void laterActionsCompoundAndTheExDateBarIsNotAdjusted() {
        List<Action> actions = List.of(
                new Action(ActionType.BONUS, LocalDate.of(2017, 9, 7), new BigDecimal("0.5")),
                new Action(ActionType.BONUS, LocalDate.of(2024, 10, 28), new BigDecimal("0.5")));

        assertThat(PriceAdjustment.adjust(new BigDecimal("1600"), LocalDate.of(2017, 9, 6), actions))
                .isEqualByComparingTo("400.0000");
        assertThat(PriceAdjustment.adjust(new BigDecimal("800"), LocalDate.of(2017, 9, 7), actions))
                .isEqualByComparingTo("400.0000");
    }
}
