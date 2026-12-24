package io.nexus.order.infrastructure.adapter.out.persistence;

import io.nexus.order.domain.model.PurchaseOrder;
import java.util.Comparator;

final class OrderPersistenceMapper {

  private OrderPersistenceMapper() {}

  static PurchaseOrder toDomain(OrderEntity entity) {
    var lines = entity.lines.stream()
        .sorted(Comparator.comparing(OrderEntity.Line::productId))
        .map(line -> new PurchaseOrder.Line(
            new PurchaseOrder.Item(line.productId(), line.quantity()), line.unitPrice()))
        .toList();
    return new PurchaseOrder(
        entity.id,
        entity.customerId,
        PurchaseOrder.PaymentOutcome.valueOf(entity.paymentOutcome),
        entity.createdAt,
        PurchaseOrder.Status.valueOf(entity.status),
        entity.rejectionReason,
        lines,
        entity.paymentRequested,
        entity.paymentResult == null ? null : PurchaseOrder.PaymentOutcome.valueOf(entity.paymentResult));
  }

  static OrderEntity.Line toEntityLine(PurchaseOrder.Line line) {
    return new OrderEntity.Line(line.item().productId(), line.item().quantity(), line.unitPrice());
  }
}
