package com.tradewise.fundamentals;

import com.tradewise.fundamentals.PointInTimeFundamentals.Fact;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Reads the checked-in sample file. It is not a licensed vendor feed and it is not loaded at startup. */
public final class SampleFundamentals {

    private SampleFundamentals() {
    }

    public static List<Fact> read(Reader reader) throws IOException {
        BufferedReader lines = new BufferedReader(reader);
        lines.readLine();
        List<Fact> facts = new ArrayList<>();
        String line;
        while ((line = lines.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            String[] column = line.split(",");
            facts.add(new Fact(column[0], column[1], new BigDecimal(column[2]), LocalDate.parse(column[3]),
                    Instant.parse(column[4])));
        }
        return List.copyOf(facts);
    }
}
