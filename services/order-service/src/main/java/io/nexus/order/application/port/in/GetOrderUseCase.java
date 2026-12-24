package io.nexus.order.application.port.in;

import io.nexus.order.domain.model.PurchaseOrder;
import java.util.UUID;

public interface GetOrderUseCase {

  PurchaseOrder get(UUID id);
}
