package io.github.bijnagte.petstore.graphql;

import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
import java.util.List;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

/** GraphQL queries for pets; the {@code Pet} type itself is generated from the proto. */
@Controller
class PetGraphQlController {

  private final PetService pets;

  PetGraphQlController(PetService pets) {
    this.pets = pets;
  }

  @QueryMapping
  List<Pet> pets() {
    return pets.list();
  }

  @QueryMapping
  Pet pet(@Argument UUID id) {
    return pets.get(id);
  }
}
