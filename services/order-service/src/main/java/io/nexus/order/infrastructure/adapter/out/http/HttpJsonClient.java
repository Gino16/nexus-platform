package io.nexus.order.infrastructure.adapter.out.http;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.nexus.order.domain.exception.OrderFailure;
import io.nexus.order.domain.exception.OrderFailure.Reason;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@ApplicationScoped
class HttpJsonClient {

  private final HttpClient client = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(2))
      .build();
  private final ObjectMapper json;

  @Inject
  HttpJsonClient(ObjectMapper json) {
    this.json = json;
  }

  HttpResponse<String> send(String url, String method, Object payload) {
    try {
      var builder = HttpRequest.newBuilder(URI.create(url))
          .timeout(Duration.ofSeconds(5))
          .header("Accept", "application/json");
      var content = HttpRequest.BodyPublishers.noBody();
      if (payload != null) {
        builder.header("Content-Type", "application/json");
        content = HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload));
      }
      return client.send(builder.method(method, content).build(), HttpResponse.BodyHandlers.ofString());
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE, "Commerce request interrupted", exception);
    } catch (IOException exception) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE, "Commerce service unavailable", exception);
    }
  }

  JsonNode body(HttpResponse<String> response) {
    try {
      return json.reader()
          .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
          .readTree(response.body());
    } catch (IOException exception) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE, "Invalid commerce response", exception);
    }
  }

  void requireOk(HttpResponse<String> response) {
    if (response.statusCode() != 200) {
      throw new OrderFailure(Reason.DEPENDENCY_UNAVAILABLE,
          "Unexpected response from commerce service: " + response.statusCode());
    }
  }
}
