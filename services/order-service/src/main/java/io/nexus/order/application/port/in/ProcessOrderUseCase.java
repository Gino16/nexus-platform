package io.nexus.order.application.port.in;

import java.util.List;
import java.util.UUID;

public interface ProcessOrderUseCase {

  List<UUID> findPendingOrders();

  void process(UUID id);

  void defer(UUID id);
}
