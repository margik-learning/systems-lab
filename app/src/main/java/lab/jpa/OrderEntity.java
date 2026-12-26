package lab.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.List;

@Entity @Table(name = "orders")
public class OrderEntity {
    @Id Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "customer_id") CustomerEntity customer;
    String status;
    @Column(name = "placed_at") LocalDateTime placedAt;
    @OneToMany(mappedBy = "order") List<OrderItemEntity> items;
    public Long getId() { return id; }
    public CustomerEntity getCustomer() { return customer; }
    public String getStatus() { return status; }
    public LocalDateTime getPlacedAt() { return placedAt; }
    public List<OrderItemEntity> getItems() { return items; }
}
