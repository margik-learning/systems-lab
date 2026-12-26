package lab.jpa;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity @Table(name = "products")
public class ProductEntity {
    @Id Long id;
    String name;
    public Long getId() { return id; }
    public String getName() { return name; }
}
