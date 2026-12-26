package lab.m04;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.util.List;

/** The orders table again, mapped with EAGER items, to see what EAGER really does. */
@Entity(name = "EagerOrder") @Table(name = "orders")
public class EagerOrder {
    @Id Long id;
    @jakarta.persistence.Column(name = "customer_id") Long customerId;
    String status;
    @OneToMany(fetch = FetchType.EAGER) @JoinColumn(name = "order_id") List<EagerItem> items;
}
