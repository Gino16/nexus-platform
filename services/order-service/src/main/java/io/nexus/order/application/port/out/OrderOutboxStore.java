package io.nexus.order.application.port.out;

public interface OrderOutboxStore {

  boolean publishNext(OrderEventPublisher publisher);
}
