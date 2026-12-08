package io.github.bijnagte.petstore.graphql;

import bijnagte.recordbuf.graphql.Inputs;
import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsMutation;
import com.netflix.graphql.dgs.DgsQuery;
import com.netflix.graphql.dgs.InputArgument;
import graphql.schema.DataFetchingEnvironment;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
import jakarta.validation.Validator;
import java.util.List;
import java.util.UUID;

/**
 * GraphQL queries and mutations for pets; the {@code Pet} and {@code PetInput} types are generated
 * from the proto. A mutation reads its {@code input} argument straight into the {@code Pet} record
 * with {@link Inputs#argument}, then validates it with the app's Jakarta {@link Validator}, since
 * reading an argument enforces only {@code not_null}. A violation becomes a GraphQL error through
 * {@link GraphQlErrors}.
 */
@DgsComponent
class PetDataFetchers {

  private final PetService pets;
  private final Validator validator;

  PetDataFetchers(PetService pets, Validator validator) {
    this.pets = pets;
    this.validator = validator;
  }

  @DgsQuery
  List<Pet> pets() {
    return pets.list();
  }

  @DgsQuery
  Pet pet(@InputArgument UUID id) {
    return pets.get(id);
  }

  @DgsMutation
  Pet createPet(DataFetchingEnvironment env) {
    return pets.create(validated(Inputs.argument(env, "input", Pet.class)));
  }

  /** Like gRPC's {@code UpdatePet}, the id inside the pet picks which pet is replaced. */
  @DgsMutation
  Pet updatePet(DataFetchingEnvironment env) {
    Pet pet = validated(Inputs.argument(env, "input", Pet.class));
    return pets.update(pet.id(), pet);
  }

  @DgsMutation
  boolean deletePet(@InputArgument UUID id) {
    pets.delete(id);
    return true;
  }

  private Pet validated(Pet pet) {
    return GraphQlValidation.validated(validator, pet);
  }
}
