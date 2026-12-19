package io.github.bijnagte.petstore.graphql;

import bijnagte.recordbuf.graphql.Inputs;
import graphql.schema.DataFetchingEnvironment;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.UpdatePetRequest;
import jakarta.validation.Validator;
import java.util.List;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

/**
 * GraphQL queries and mutations for pets; the {@code Pet}, {@code PetDataInput} and {@code
 * UpdatePetRequestInput} types are generated from the proto. A mutation reads its {@code input}
 * argument straight into the record with {@link Inputs#argument}, then validates it as the gRPC
 * service does.
 */
// --8<-- [start:head]
@Controller
class PetGraphQlController {

  private final PetService pets;
  private final Validator validator;
// --8<-- [end:head]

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
    return pets.get(PetId.builder().id(id).build());
  }

// --8<-- [start:create]
  @MutationMapping
  Pet createPet(DataFetchingEnvironment env) {
    PetData data = Inputs.argument(env, "input", PetData.class);
    return pets.create(GraphQlValidation.validated(validator, data));
  }
// --8<-- [end:create]

  /**
   * Like gRPC's {@code UpdatePet}: the flat input carries the pet's id and its new data, and the
   * request record is both a {@code PetIdView} and a {@code PetDataView}.
   */
  @MutationMapping
  Pet updatePet(DataFetchingEnvironment env) {
    UpdatePetRequest request =
        GraphQlValidation.validated(
            validator, Inputs.argument(env, "input", UpdatePetRequest.class));
    return pets.update(request, request.toPetData());
  }

  @MutationMapping
  boolean deletePet(@Argument UUID id) {
    pets.delete(PetId.builder().id(id).build());
    return true;
  }
}
