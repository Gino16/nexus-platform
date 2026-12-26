package io.nexus.order.application.port.in;

import io.nexus.order.domain.exception.OrderFailure;
import io.nexus.order.domain.exception.OrderFailure.Reason;
import io.nexus.order.domain.model.PurchaseOrder;
import java.util.UUID;

public record OrderSearch(int page, int size, UUID customerId, PurchaseOrder.Status status) {

  public OrderSearch {
    if (page < 0 || page > 1_000_000 || size < 1 || size > 100) {
      throw new OrderFailure(Reason.INVALID_ORDER, "Invalid page or size");
    }
  }
}
