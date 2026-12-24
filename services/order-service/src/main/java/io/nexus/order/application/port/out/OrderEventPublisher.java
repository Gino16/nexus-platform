package io.nexus.order.application.port.out;

import io.nexus.order.domain.model.PurchaseOrder;
import java.time.OffsetDateTime;
import java.util.UUID;

public interface OrderEventPublisher {

  void publishPaymentRequested(PurchaseOrder order);

  void publishOrderEvent(UUID orderId, String eventType, OffsetDateTime occurredAt);
}
