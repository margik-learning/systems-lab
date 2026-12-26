package lab.m09;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import lab.Orders;
import org.springframework.stereotype.Component;

/** Marks the products on a receipt that need a note, such as "fragile". The rules are text patterns. */
@Component
class Receipts {
    record Line(String product, int quantity, boolean note) {}

    private static final List<String> RULES = new ArrayList<>();
    static { for (int i = 0; i < 600; i++) RULES.add("(?i)^product\\s+(" + i * 7 + "|" + (i + 5000) + ")(-[a-z]{2,8})?$"); }
    private static final List<Pattern> READY = RULES.stream().map(Pattern::compile).toList();

    /** The version in production. */
    List<Line> print(Orders.Order o) {
        return o.items().stream().map(i -> new Line(i.product(), i.quantity(), needsNote(i.product()))).toList();
    }

    private boolean needsNote(String product) {
        for (String rule : RULES) if (product.matches(rule)) return true;
        return false;
    }

    /** The same answer. Each rule is prepared once, when the app starts. */
    List<Line> printReady(Orders.Order o) {
        return o.items().stream().map(i -> new Line(i.product(), i.quantity(), needsNoteReady(i.product()))).toList();
    }

    private boolean needsNoteReady(String product) {
        for (Pattern rule : READY) if (rule.matcher(product).matches()) return true;
        return false;
    }
}
