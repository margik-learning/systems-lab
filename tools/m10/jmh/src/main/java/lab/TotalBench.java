package lab;

import java.math.BigDecimal;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/** Adding up 1,000 prices: decimals, whole cents, and the decimals again under another name as a control. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime) @OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1) @Measurement(iterations = 5, time = 1) @Fork(2)
public class TotalBench {
    BigDecimal[] prices = new BigDecimal[1000];
    long[] cents = new long[1000];

    @Setup public void fill() {
        Random r = new Random(1);
        for (int i = 0; i < 1000; i++) { cents[i] = 500 + r.nextInt(9500); prices[i] = BigDecimal.valueOf(cents[i], 2); }
    }
    @Benchmark public BigDecimal decimals() { BigDecimal t = BigDecimal.ZERO; for (BigDecimal p : prices) t = t.add(p); return t; }
    @Benchmark public BigDecimal decimalsAgain() { BigDecimal t = BigDecimal.ZERO; for (BigDecimal p : prices) t = t.add(p); return t; }
    @Benchmark public long cents() { long t = 0; for (long c : cents) t += c; return t; }
}
