package lab.jpa;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity @Table(name = "order_items")
public class OrderItemEntity {
    @Id Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "order_id") OrderEntity order;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "product_id") ProductEntity product;
    int quantity;
    BigDecimal price;
    public Long getId() { return id; }
    public ProductEntity getProduct() { return product; }
    public int getQuantity() { return quantity; }
    public BigDecimal getPrice() { return price; }
}
