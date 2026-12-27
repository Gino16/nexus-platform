package io.nexus.inventory.infrastructure.config;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

@Singleton
public class MicrometerConfig {

  @Produces
  @Singleton
  public MeterFilter commonPodTag() {
    String podName = System.getenv("POD_NAME");
    if (podName == null || podName.isBlank()) {
      podName = System.getenv("HOSTNAME");
    }
    if (podName == null || podName.isBlank()) {
      podName = "local";
    }
    return MeterFilter.commonTags(Tags.of("pod", podName));
  }

  @Produces
  @Singleton
  public MeterFilter enableHttpServerHistograms() {
    return new MeterFilter() {
      @Override
      public DistributionStatisticConfig configure(
          Meter.Id id, DistributionStatisticConfig config) {
        if ("http.server.requests".equals(id.getName())) {
          return DistributionStatisticConfig.builder()
              .percentilesHistogram(true)
              .build()
              .merge(config);
        }
        return config;
      }
    };
  }
}
