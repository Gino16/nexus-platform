package io.nexus.order.application.port.in;

import io.nexus.order.domain.model.PurchaseOrder;
import io.nexus.order.domain.model.PurchaseOrder.Item;
import io.nexus.order.domain.model.PurchaseOrder.PaymentOutcome;
import java.util.List;
import java.util.UUID;

public interface SubmitOrderUseCase {

  PurchaseOrder submit(UUID id, UUID customer, PaymentOutcome payment, List<Item> requested);
}
