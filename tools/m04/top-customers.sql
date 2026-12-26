SELECT o.customer_id, sum(i.quantity * i.price) AS spent FROM orders o JOIN order_items i ON i.order_id = o.id GROUP BY o.customer_id ORDER BY spent DESC LIMIT 10;
