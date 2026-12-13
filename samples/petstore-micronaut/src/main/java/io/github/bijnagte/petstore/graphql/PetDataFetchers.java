package io.github.bijnagte.petstore.graphql;

import bijnagte.recordbuf.graphql.Inputs;
import graphql.schema.DataFetchingEnvironment;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.UpdatePetRequest;
import jakarta.inject.Singleton;
import jakarta.validation.Validator;
import java.util.List;
import java.util.UUID;

/**
 * GraphQL queries and mutations for pets; the {@code Pet}, {@code PetDataInput} and {@code
 * UpdatePetRequestInput} types are generated from the proto. A mutation reads its {@code input}
 * argument straight into the record with {@link Inputs#argument}, then validates it with the app's
 * Jakarta {@link Validator}, since reading an argument enforces only {@code not_null}. A violation
 * becomes a GraphQL error through {@link GraphQlErrors}. {@link GraphQlConfig} wires each method to
 * its field.
 */
@Singleton
class PetDataFetchers {

  private final PetService pets;
  private final Validator validator;

  PetDataFetchers(PetService pets, Validator validator) {
    this.pets = pets;
    this.validator = validator;
  }

  List<Pet> pets(DataFetchingEnvironment env) {
    return pets.list();
  }

  Pet pet(DataFetchingEnvironment env) {
    return pets.get(id(env));
  }

  Pet createPet(DataFetchingEnvironment env) {
    PetData data = Inputs.argument(env, "input", PetData.class);
    return pets.create(GraphQlValidation.validated(validator, data));
  }

  /**
   * Like gRPC's {@code UpdatePet}: the flat input carries the pet's id and its new data, and the
   * request record is both a {@code PetIdView} and a {@code PetDataView}.
   */
  Pet updatePet(DataFetchingEnvironment env) {
    UpdatePetRequest request =
        GraphQlValidation.validated(
            validator, Inputs.argument(env, "input", UpdatePetRequest.class));
    return pets.update(request, request.toPetData());
  }

  boolean deletePet(DataFetchingEnvironment env) {
    pets.delete(id(env));
    return true;
  }

  private static PetId id(DataFetchingEnvironment env) {
    return PetId.builder().id(UUID.fromString(env.getArgument("id"))).build();
  }
}
