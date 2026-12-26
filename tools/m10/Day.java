import java.util.Arrays;
import java.util.Random;

/**
 * Plays one simulated day of arrivals and shows how far the peaks are above the average.
 *
 *   java Day.java <requests per day> <share of the day's requests in the busiest hour, percent>
 *
 * A simulation, not a measurement: the shape of the day is a smooth wave, and people arrive at random around it.
 */
public class Day {
    public static void main(String[] a) {
        double perDay = Double.parseDouble(a[0]), peakShare = Double.parseDouble(a[1]) / 100;
        double flat = 1 / 24.0, height = peakShare / flat - 1;               // 0 means every hour is the same
        Random r = new Random(7);
        int[] second = new int[86_400];
        double[] wave = new double[86_400];
        for (int s = 0; s < 86_400; s++) wave[s] = Math.max(0.05, 1 + height * Math.cos((s - 20.5 * 3600) / 86_400.0 * 2 * Math.PI));   // busiest at 20:30
        double all = Arrays.stream(wave).sum();
        for (int s = 0; s < 86_400; s++) {
            double rate = perDay * wave[s] / all;
            second[s] = (int) Math.max(0, Math.round(rate + Math.sqrt(rate) * r.nextGaussian()));   // close to random arrivals
        }
        System.out.printf("average over the day     %7.0f per second%n", Arrays.stream(second).average().orElse(0));
        System.out.printf("busiest hour, average    %7.0f per second%n", best(second, 3600));
        System.out.printf("busiest minute, average  %7.0f per second%n", best(second, 60));
        System.out.printf("busiest second           %7.0f%n", best(second, 1));
    }
    static double best(int[] s, int width) {
        double sum = 0, best = 0;
        for (int i = 0; i < s.length; i++) { sum += s[i]; if (i >= width) sum -= s[i - width]; if (i >= width - 1) best = Math.max(best, sum); }
        return best / width;
    }
}
