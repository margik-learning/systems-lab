/**
 * What a page costs in a month. The prices are examples: put in your own provider's prices before you decide anything.
 *
 *   java Bill.java <average requests per second> <CPU ms per request, app and database> <bytes sent> [price per core hour] [price per GB sent] [average use of the cores, percent]
 */
public class Bill {
    public static void main(String[] a) {
        double rps = d(a, 0, 0), cpu = d(a, 1, 0), bytes = d(a, 2, 0), core = d(a, 3, 0.04), gb = d(a, 4, 0.09), use = d(a, 5, 30) / 100;
        double requests = rps * 730 * 3600;                       // a month has about 730 hours
        double busy = requests * cpu / 1000 / 3600, paid = busy / use, sent = requests * bytes / 1e9;
        System.out.printf("requests a month     %,12.0f%n", requests);
        System.out.printf("core hours used      %,12.0f     core hours paid for %,.0f%n", busy, paid);
        System.out.printf("compute              %,12.2f%n", paid * core);
        System.out.printf("data sent            %,12.0f GB%n", sent);
        System.out.printf("network              %,12.2f%n", sent * gb);
        System.out.printf("total                %,12.2f   = %.2f per million requests%n", paid * core + sent * gb, (paid * core + sent * gb) / requests * 1e6);
    }
    static double d(String[] a, int i, double other) { return a.length > i ? Double.parseDouble(a[i]) : other; }
}
