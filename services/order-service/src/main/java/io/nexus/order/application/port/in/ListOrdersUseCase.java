package io.nexus.order.application.port.in;

import io.nexus.order.application.model.OrderPage;

public interface ListOrdersUseCase {

  OrderPage list(OrderSearch search);
}
