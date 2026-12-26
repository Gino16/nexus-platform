package io.nexus.order.application.port.out;

import io.nexus.order.application.model.OrderPage;
import io.nexus.order.domain.model.PurchaseOrder;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

public interface OrderStore {
  Optional<PurchaseOrder> find(UUID id);
  OrderPage findOrders(UUID customerId, PurchaseOrder.Status status, int offset, int limit);
  PurchaseOrder insertIfAbsent(PurchaseOrder order);
  List<UUID> pending();
  void advance(UUID id, UnaryOperator<PurchaseOrder> step);
  void defer(UUID id);
}
