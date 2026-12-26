package lab.m04;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity(name = "EagerItem") @Table(name = "order_items")
public class EagerItem {
    @Id Long id;
    int quantity;
    BigDecimal price;
}
