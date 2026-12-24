package io.nexus.order.application.port.out;

import io.nexus.order.domain.model.PurchaseOrder;
import java.util.List;
import java.util.UUID;

public interface InventoryPort {

  boolean reserve(UUID orderId, List<PurchaseOrder.Item> items);

  void settle(UUID orderId, boolean approved);
}
