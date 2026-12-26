CREATE INDEX purchase_orders_created_idx
    ON purchase_orders (created_at DESC, id DESC);

CREATE INDEX purchase_orders_customer_created_idx
    ON purchase_orders (customer_id, created_at DESC, id DESC);
