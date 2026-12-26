package io.nexus.order.application.model;

import io.nexus.order.domain.model.PurchaseOrder;
import java.util.List;

public record OrderPage(List<PurchaseOrder> orders, long totalRecords, boolean hasNext) {

  public OrderPage {
    orders = List.copyOf(orders);
  }
}
