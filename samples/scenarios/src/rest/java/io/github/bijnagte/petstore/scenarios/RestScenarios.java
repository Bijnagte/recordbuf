package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.model.Cat;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The REST surface: CRUD with the records as JSON, the {@code Invalid request} problem body, and
 * {@code AdvanceOrder} as {@code POST /orders/{id}/status}. Every scenario creates its own data.
 */
public abstract class RestScenarios {

  /**
   * The app under test.
   *
   * @return the target
   */
  protected abstract PetStoreTarget target();

  private HttpCalls http() {
    return new HttpCalls(target());
  }

  private Pet createCat() {
    Pet cat =
        Pet.builder()
            .name("Felix")
            .kind(Cat.builder().breed("Siamese").indoor(true).build())
            .build();
    HttpCalls.Reply reply = http().post("/pets", ScenarioJson.write(cat));
    assertEquals(201, reply.status(), reply.body());
    return reply.as(Pet.class);
  }

  private Order placeOrder(Pet pet) {
    HttpCalls.Reply reply =
        http()
            .post(
                "/orders",
                ScenarioJson.write(PlaceOrderRequest.builder().petIds(List.of(pet.id())).build()));
    assertEquals(201, reply.status(), reply.body());
    return reply.as(Order.class);
  }

  @Test
  void createdPetComesBackAsJsonWithDiscriminatorAndIsoTimestamp() {
    Pet created = createCat();

    assertNotNull(created.id());
    HttpCalls.Reply reply = http().get("/pets/" + created.id());
    assertEquals(200, reply.status(), reply.body());
    assertTrue(reply.body().contains("\"cat\""), reply.body());
    assertTrue(reply.body().contains("\"addedAt\":\"20"), reply.body());
    assertEquals(created, reply.as(Pet.class));
  }

  @Test
  void listUpdateAndDelete() {
    Pet created = createCat();

    List<Pet> pets = http().get("/pets").asList(Pet.class);
    assertTrue(pets.stream().anyMatch(p -> p.id().equals(created.id())));

    HttpCalls.Reply updated =
        http()
            .put(
                "/pets/" + created.id(),
                ScenarioJson.write(created.toBuilder().name("Garfield").build()));
    assertEquals(200, updated.status(), updated.body());
    assertEquals("Garfield", updated.as(Pet.class).name());

    HttpCalls.Reply deleted = http().delete("/pets/" + created.id());
    assertEquals(204, deleted.status(), deleted.body());
    assertEquals("", deleted.body());
    assertEquals(404, http().get("/pets/" + created.id()).status());
  }

  @Test
  void malformedBodyIsABadRequest() {
    assertEquals(400, http().post("/pets", "{not json").status());
  }

  @Test
  void blankNameIsRejectedWithItsFieldName() {
    assertViolationOn(
        http().post("/pets", ScenarioJson.write(Pet.builder().name(" ").build())), "name");
  }

  @Test
  void negativePriceIsRejectedWithItsFieldName() {
    assertViolationOn(
        http()
            .post("/pets", ScenarioJson.write(Pet.builder().name("Cheap").priceCents(-1).build())),
        "priceCents");
  }

  /** The record's decode, not a Validator, reports a value that is not a number. */
  @Test
  void unparseableValueIsRejectedWithItsFieldName() {
    assertViolationOn(
        http().post("/pets", "{\"name\":\"x\",\"priceCents\":\"abc\"}"), "priceCents");
  }

  @Test
  void orderWithoutPetsIsRejected() {
    assertViolationOn(
        http()
            .post(
                "/orders",
                ScenarioJson.write(PlaceOrderRequest.builder().petIds(List.of()).build())),
        "petIds");
  }

  /** Pet ids are UUIDs in the record, so a string that is not one is rejected by the decode. */
  @Test
  void orderWithAPetIdThatIsNotAUuidIsRejectedWithItsFieldName() {
    assertViolationOn(http().post("/orders", "{\"petIds\":[\"nope\"]}"), "petIds");
  }

  @Test
  void advancingAnOrderReturnsItWithTheNewStatus() {
    Order order = placeOrder(createCat());

    HttpCalls.Reply reply =
        http().post("/orders/" + order.id() + "/status", "{\"status\":\"ORDER_STATUS_SHIPPED\"}");
    assertEquals(200, reply.status(), reply.body());
    Order advanced = reply.as(Order.class);

    assertEquals(OrderStatus.ORDER_STATUS_SHIPPED, advanced.status());
    assertEquals(order.toBuilder().status(OrderStatus.ORDER_STATUS_SHIPPED).build(), advanced);
    assertEquals(advanced, http().get("/orders/" + order.id()).as(Order.class));
  }

  @Test
  void advancingAnUnknownOrderIsNotFound() {
    assertEquals(
        404,
        http()
            .post(
                "/orders/" + UUID.randomUUID() + "/status", "{\"status\":\"ORDER_STATUS_SHIPPED\"}")
            .status());
  }

  /** The ids are UUIDs in the record; on the wire and in JSON they stay plain strings. */
  @Test
  void orderPetIdsAreStringsInJson() {
    Pet pet = createCat();

    HttpCalls.Reply reply = http().post("/orders", "{\"petIds\":[\"" + pet.id() + "\"]}");

    assertEquals(201, reply.status(), reply.body());
    assertTrue(reply.body().contains("\"petIds\":[\"" + pet.id() + "\"]"), reply.body());
  }

  @Test
  void unknownJsonPropertiesAreAcceptedAndKept() {
    Pet pet = ScenarioJson.read("{\"name\":\"Odd\",\"mystery\":42}", Pet.class);
    assertEquals("Odd", pet.name());
    assertEquals(42, pet.jsonExtras().get("mystery").asInt());

    HttpCalls.Reply created = http().post("/pets", "{\"name\":\"Odd\",\"mystery\":42}");
    assertEquals(201, created.status(), created.body());
    Pet stored = http().get("/pets/" + created.as(Pet.class).id()).as(Pet.class);
    assertEquals("Odd", stored.name());
    assertEquals(42, stored.jsonExtras().get("mystery").asInt());
  }

  /**
   * Asserts the one error shape: a 400 {@code application/problem+json} "Invalid request" whose
   * violations name the field.
   */
  private static void assertViolationOn(HttpCalls.Reply bad, String field) {
    assertEquals(400, bad.status(), bad.body());
    String contentType = bad.header("Content-Type");
    assertNotNull(contentType, "Content-Type of " + bad.body());
    assertTrue(contentType.startsWith("application/problem+json"), contentType);
    JsonNode problem = bad.json();
    assertEquals(400, problem.get("status").asInt(), problem.toString());
    assertEquals("Invalid request", problem.get("title").asString());
    List<String> fields = new ArrayList<>();
    problem.get("violations").forEach(v -> fields.add(v.get("field").asString()));
    assertTrue(fields.contains(field), problem.toString());
  }
}
