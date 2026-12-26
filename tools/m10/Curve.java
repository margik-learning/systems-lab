/**
 * Fits the simplest scaling curve to measured points and predicts one more.
 *
 *   java Curve.java <users:rps> <users:rps> ... <users to predict>
 *
 * Curve:  rps(N) = r1 * N / (1 + s * (N - 1))      s = the share of the work that cannot be done side by side (Amdahl's law)
 */
public class Curve {
    public static void main(String[] a) {
        int n = a.length - 1; double[] u = new double[n], y = new double[n];
        for (int i = 0; i < n; i++) { String[] p = a[i].split(":"); u[i] = Double.parseDouble(p[0]); y[i] = Double.parseDouble(p[1]); }
        double best = Double.MAX_VALUE, r = 0, s = 0;
        for (double ss = 0; ss <= 1; ss += 0.0005) {              // try every s, and the best r1 for it
            double xy = 0, xx = 0, e = 0;
            for (int i = 0; i < n; i++) { double f = u[i] / (1 + ss * (u[i] - 1)) / y[i]; xy += f; xx += f * f; }
            double rr = xy / xx;
            for (int i = 0; i < n; i++) { double d = rr * u[i] / (1 + ss * (u[i] - 1)) / y[i] - 1; e += d * d; }
            if (e < best) { best = e; r = rr; s = ss; }
        }
        System.out.printf("one user: %.0f per second, share that cannot run side by side: %.1f%%, ceiling: %.0f per second%n", r, s * 100, r / s);
        for (int i = 0; i < n; i++) System.out.printf("%5.0f users  measured %6.0f  curve %6.0f%n", u[i], y[i], r * u[i] / (1 + s * (u[i] - 1)));
        double x = Double.parseDouble(a[n]); System.out.printf("%5.0f users  predicted %5.0f%n", x, r * x / (1 + s * (x - 1)));
    }
}
