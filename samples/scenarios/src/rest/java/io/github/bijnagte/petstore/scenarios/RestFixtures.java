package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import java.net.URI;
import java.util.Arrays;
import java.util.UUID;

/**
 * Creates the data through the REST endpoints. A pet store that cannot serve the GraphQL mutations
 * uses this, so the scenarios whose subject is a query or a subscription still run.
 */
public final class RestFixtures implements PetStoreFixtures {

  private final HttpCalls http;

  /**
   * Creates the fixtures.
   *
   * @param httpBase the base URI of the HTTP server
   */
  public RestFixtures(URI httpBase) {
    this.http = new HttpCalls(httpBase);
  }

  @Override
  public String createPet(String name) {
    HttpCalls.Reply reply =
        http.post(
            "/pets",
            ScenarioJson.write(
                PetData.builder()
                    .name(name)
                    .kind(Bird.builder().species("Parrot").canTalk(true).build())
                    .build()));
    assertSuccess(reply);
    return reply.as(Pet.class).id().toString();
  }

  @Override
  public void deletePet(String petId) {
    assertSuccess(http.delete("/pets/" + petId));
  }

  @Override
  public String placeOrder(String... petIds) {
    HttpCalls.Reply reply =
        http.post(
            "/orders",
            ScenarioJson.write(
                PlaceOrderRequest.builder()
                    .petIds(
                        Arrays.stream(petIds)
                            .map(id -> PetId.builder().id(UUID.fromString(id)).build())
                            .toList())
                    .build()));
    assertSuccess(reply);
    return reply.as(Order.class).id().toString();
  }

  @Override
  public void advanceOrder(String orderId, String status) {
    assertSuccess(http.post("/orders/" + orderId + "/status", advanceBody(status)));
  }

  /**
   * The body of {@code POST /orders/{id}/status}: the {@code OrderStatusChange} JSON, just the
   * status. The order's id is the one in the path.
   *
   * @param status the proto enum name of the new status
   * @return the JSON body
   */
  static String advanceBody(String status) {
    return "{\"status\":\"" + status + "\"}";
  }

  private static void assertSuccess(HttpCalls.Reply reply) {
    assertTrue(reply.isSuccess(), reply.status() + " " + reply.body());
  }
}
