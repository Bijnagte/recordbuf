package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderEvent;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The Avro event log: a placed order shows up at {@code GET /events}, decoded from Avro. */
public abstract class EventScenarios {

  /**
   * The app under test.
   *
   * @return the target
   */
  protected abstract PetStoreTarget target();

  private HttpCalls http() {
    return new HttpCalls(target());
  }

  private Pet createPet() {
    HttpCalls.Reply reply =
        http()
            .post(
                "/pets",
                ScenarioJson.write(
                    PetData.builder()
                        .name("Eventful")
                        .kind(Bird.builder().species("Parrot").canTalk(true).build())
                        .build()));
    assertTrue(reply.isSuccess(), reply.status() + " " + reply.body());
    return reply.as(Pet.class);
  }

  private List<OrderEvent> events() {
    return http().get("/events").asList(OrderEvent.class);
  }

  /** Covers AE2 over REST. */
  @Test
  void placedOrderShowsUpAsADecodedEvent() {
    Pet pet = createPet();

    HttpCalls.Reply placed =
        http()
            .post(
                "/orders",
                ScenarioJson.write(
                    PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build()));
    assertTrue(placed.isSuccess(), placed.body());
    Order order = placed.as(Order.class);

    List<OrderEvent> forOrder = events().stream().filter(e -> order.id().equals(e.id())).toList();
    assertEquals(1, forOrder.size());
    assertEquals(order, forOrder.get(0).order());
  }

  /** A rejected order leaves no event: this one comes in over REST. */
  @Test
  void orderRejectedOverRestIsNotLogged() {
    int before = events().size();

    HttpCalls.Reply overRest =
        http()
            .post(
                "/orders",
                ScenarioJson.write(PlaceOrderRequest.builder().petIds(List.of()).build()));

    assertEquals(400, overRest.status(), overRest.body());
    assertEquals(before, events().size());
  }

  /** A rejected order leaves no event: this one comes in over GraphQL. */
  @Test
  void orderRejectedOverGraphQlIsNotLogged() {
    int before = events().size();

    GraphQlClient.Response overGraphQl =
        new GraphQlClient(target())
            .execute(
                "mutation($input: PlaceOrderRequestInput!) { placeOrder(input: $input) { id } }",
                Map.of("input", Map.of("petIds", List.of())));

    assertEquals(1, overGraphQl.errors().size(), overGraphQl.body().toString());
    assertEquals(before, events().size());
  }
}
