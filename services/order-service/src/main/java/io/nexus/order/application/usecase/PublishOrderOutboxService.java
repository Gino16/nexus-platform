package io.nexus.order.application.usecase;

import io.nexus.order.application.port.in.PublishOrderOutboxUseCase;
import io.nexus.order.application.port.out.OrderEventPublisher;
import io.nexus.order.application.port.out.OrderOutboxStore;

public class PublishOrderOutboxService implements PublishOrderOutboxUseCase {

  private final OrderOutboxStore outboxStore;
  private final OrderEventPublisher eventPublisher;

  public PublishOrderOutboxService(OrderOutboxStore outboxStore,
      OrderEventPublisher eventPublisher) {
    this.outboxStore = outboxStore;
    this.eventPublisher = eventPublisher;
  }

  @Override
  public boolean publishNext() {
    return outboxStore.publishNext(eventPublisher);
  }
}
