package io.nexus.order.infrastructure.config;

import io.nexus.order.application.port.in.GetOrderUseCase;
import io.nexus.order.application.port.in.ListOrdersUseCase;
import io.nexus.order.application.port.in.ProcessOrderUseCase;
import io.nexus.order.application.port.in.PublishOrderOutboxUseCase;
import io.nexus.order.application.port.in.RecordPaymentResultUseCase;
import io.nexus.order.application.port.in.SubmitOrderUseCase;
import io.nexus.order.application.port.out.CatalogPort;
import io.nexus.order.application.port.out.InventoryPort;
import io.nexus.order.application.port.out.OrderEventPublisher;
import io.nexus.order.application.port.out.OrderOutboxStore;
import io.nexus.order.application.port.out.OrderStore;
import io.nexus.order.application.usecase.OrderService;
import io.nexus.order.application.usecase.PublishOrderOutboxService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

@ApplicationScoped
public class OrderConfiguration {

  @Produces
  @ApplicationScoped
  SubmitOrderUseCase submitOrderUseCase(OrderStore store, CatalogPort catalog,
      InventoryPort inventory) {
    return new OrderService(store, catalog, inventory);
  }

  @Produces
  @ApplicationScoped
  GetOrderUseCase getOrderUseCase(OrderStore store, CatalogPort catalog, InventoryPort inventory) {
    return new OrderService(store, catalog, inventory);
  }

  @Produces
  @ApplicationScoped
  ListOrdersUseCase listOrdersUseCase(OrderStore store, CatalogPort catalog,
      InventoryPort inventory) {
    return new OrderService(store, catalog, inventory);
  }

  @Produces
  @ApplicationScoped
  ProcessOrderUseCase processOrderUseCase(OrderStore store, CatalogPort catalog,
      InventoryPort inventory) {
    return new OrderService(store, catalog, inventory);
  }

  @Produces
  @ApplicationScoped
  RecordPaymentResultUseCase recordPaymentResultUseCase(OrderStore store, CatalogPort catalog,
      InventoryPort inventory) {
    return new OrderService(store, catalog, inventory);
  }

  @Produces
  @ApplicationScoped
  PublishOrderOutboxUseCase publishOrderOutboxUseCase(OrderOutboxStore outboxStore,
      OrderEventPublisher eventPublisher) {
    return new PublishOrderOutboxService(outboxStore, eventPublisher);
  }
}
