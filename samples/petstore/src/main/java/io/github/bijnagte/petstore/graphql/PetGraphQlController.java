package io.github.bijnagte.petstore.graphql;

import bijnagte.recordbuf.graphql.Inputs;
import graphql.schema.DataFetchingEnvironment;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
import jakarta.validation.Validator;
import java.util.List;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

/**
 * GraphQL queries and mutations for pets; the {@code Pet} and {@code PetInput} types are generated
 * from the proto. A mutation reads its {@code input} argument straight into the {@code Pet} record
 * with {@link Inputs#argument}, then validates it as the gRPC service does.
 */
@Controller
class PetGraphQlController {

  private final PetService pets;
  private final Validator validator;

  PetGraphQlController(PetService pets, Validator validator) {
    this.pets = pets;
    this.validator = validator;
  }

  @QueryMapping
  List<Pet> pets() {
    return pets.list();
  }

  @QueryMapping
  Pet pet(@Argument UUID id) {
    return pets.get(id);
  }

  @MutationMapping
  Pet createPet(DataFetchingEnvironment env) {
    return pets.create(validated(Inputs.argument(env, "input", Pet.class)));
  }

  /** Like gRPC's {@code UpdatePet}, the id inside the pet picks which pet is replaced. */
  @MutationMapping
  Pet updatePet(DataFetchingEnvironment env) {
    Pet pet = validated(Inputs.argument(env, "input", Pet.class));
    return pets.update(pet.id(), pet);
  }

  @MutationMapping
  boolean deletePet(@Argument UUID id) {
    pets.delete(id);
    return true;
  }

  /**
   * Runs the application's {@link Validator} on the record, since reading an argument enforces only
   * {@code not_null}. A violation becomes a GraphQL error through {@link GraphQlErrorAdvice}.
   */
  private Pet validated(Pet pet) {
    return GraphQlValidation.validated(validator, pet);
  }
}
