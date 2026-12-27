package io.nexus.order.infrastructure.adapter.in.scheduler;

import io.nexus.order.application.port.in.ProcessOrderUseCase;
import io.nexus.order.application.port.in.PublishOrderOutboxUseCase;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@ApplicationScoped
public class OrderProcessingScheduler {

  private static final Logger LOG = LoggerFactory.getLogger(OrderProcessingScheduler.class);

  private final ScheduledExecutorService worker = Executors.newScheduledThreadPool(2);
  private final ProcessOrderUseCase processOrder;
  private final PublishOrderOutboxUseCase publishOrderOutbox;

  @Inject
  public OrderProcessingScheduler(ProcessOrderUseCase processOrder,
      PublishOrderOutboxUseCase publishOrderOutbox) {
    this.processOrder = processOrder;
    this.publishOrderOutbox = publishOrderOutbox;
  }

  void start(@Observes StartupEvent event) {
    worker.scheduleWithFixedDelay(this::processPendingOrders, 0, 1, TimeUnit.SECONDS);
    worker.scheduleWithFixedDelay(this::publishPendingOutbox, 0, 1, TimeUnit.SECONDS);
  }

  void stop(@Observes ShutdownEvent event) {
    worker.shutdownNow();
  }

  private void processPendingOrders() {
    try {
      for (var id : processOrder.findPendingOrders()) {
        try (var ignoredOrder = MDC.putCloseable("orderId", id.toString());
             var ignoredCorrelation = MDC.putCloseable("correlationId", id.toString())) {
          processOrder.process(id);
        } catch (RuntimeException exception) {
          LOG.warn("Order {} will be retried", id, exception);
          processOrder.defer(id);
        }
      }
    } catch (RuntimeException exception) {
      LOG.error("Order processing cycle failed", exception);
    }
  }

  private void publishPendingOutbox() {
    try {
      for (int sent = 0; sent < 20; sent++) {
        if (!publishOrderOutbox.publishNext()) {
          return;
        }
      }
    } catch (RuntimeException exception) {
      LOG.warn("Kafka publication failed; the outbox event will be retried", exception);
    }
  }
}
