package io.github.bijnagte.petstore.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.netflix.graphql.dgs.DgsQueryExecutor;
import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * The checks that need the app's internals: the federation SDL DGS serves after the recordbuf glue,
 * and how many times the {@code Pet} batch loader runs for a query over several orders. The
 * black-box GraphQL scenarios live in {@code samples/scenarios/src/graphql} and run through the
 * {@code DgsGraphQl*ScenariosTest} classes.
 */
@SpringBootTest
class DgsWiringTest {

  @Autowired DgsQueryExecutor graphQl;

  @Autowired PetService pets;

  @Autowired OrderService orders;

  @MockitoSpyBean PetLoader petLoader;

  private Pet newPet(String name) {
    return pets.create(
        PetData.builder()
            .name(name)
            .kind(Bird.builder().species("Parrot").canTalk(true).build())
            .build());
  }

  private Order placeOrder(Pet... ordered) {
    return orders.place(
        PlaceOrderRequest.builder()
            .petIds(List.of(ordered).stream().map(Pet::toPetId).toList())
            .build());
  }

  /**
   * Each entity is keyed by its id view's flat {@code id} and implements its view interfaces, which
   * the federation SDL lists in name order.
   */
  @Test
  void serviceSdlKeysPetAndOrderById() {
    String sdl = graphQl.executeAndExtractJsonPath("{ _service { sdl } }", "data._service.sdl");

    assertTrue(
        sdl.contains(
            "type Pet implements PetDataView & PetIdView & PetMetadataView @key(fields : \"id\""),
        sdl);
    assertTrue(
        sdl.contains(
            "type Order implements OrderDataView & OrderIdView & OrderMetadataView"
                + " @key(fields : \"id\""),
        sdl);
  }

  /**
   * The two orders are fetched as one list (an {@code _entities} lookup), so graphql-java batches
   * the {@code Order.pets} edges of both. Two sibling root fields would not share a batch: DGS
   * dispatches each one's loaders as it completes.
   */
  @Test
  void petsOfTwoOrdersResolveThroughOneBatchLoaderCall() {
    Pet rex = newPet("Rex");
    Pet tom = newPet("Tom");
    Pet polly = newPet("Polly");
    Order first = placeOrder(rex, tom);
    Order second = placeOrder(tom, polly);
    clearInvocations(petLoader);

    List<String> names =
        graphQl.executeAndExtractJsonPath(
            """
            { _entities(representations: [
                {__typename: "Order", id: "%s"}, {__typename: "Order", id: "%s"}]) {
                ... on Order { pets { name } } } }
            """
                .formatted(first.id(), second.id()),
            "$.data._entities[*].pets[*].name");

    assertEquals(List.of("Rex", "Tom", "Tom", "Polly"), names);
    verify(petLoader, times(1)).load(anySet());
  }
}
