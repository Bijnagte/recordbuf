package io.github.bijnagte.petstore.graphql;

import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.Id;
import org.eclipse.microprofile.graphql.Mutation;
import org.eclipse.microprofile.graphql.Name;
import org.eclipse.microprofile.graphql.NonNull;
import org.eclipse.microprofile.graphql.Query;

/**
 * The pet part of the GraphQL API, written code-first: SmallRye reads the signatures below and the
 * generated {@code Pet} record, and builds the schema from them. There is no {@code .graphqls}
 * file. See the README for what SmallRye cannot build from the generated records ({@code kind}, and
 * every mutation that takes a record).
 */
@GraphQLApi
public class PetGraphQlApi {

  private final PetService pets;

  PetGraphQlApi(PetService pets) {
    this.pets = pets;
  }

  /**
   * Lists the pets.
   *
   * @return every pet
   */
  @Query
  public @NonNull List<@NonNull Pet> pets() {
    return pets.list();
  }

  /**
   * Finds a pet.
   *
   * @param id the pet id. SmallRye 3.0.0.Beta9 does not coerce an {@code ID} into a {@code UUID}
   *     (it rejects the string as "not a valid 'String'"), so the argument is a {@code String}.
   * @return the pet
   */
  @Query
  public Pet pet(@Name("id") @NonNull @Id String id) {
    return pets.get(UUID.fromString(id));
  }

  /**
   * Deletes a pet. The one pet mutation SmallRye can build: the others take a record as input.
   *
   * @param id the pet id
   * @return {@code true}
   */
  @Mutation
  public boolean deletePet(@Name("id") @NonNull @Id String id) {
    pets.delete(UUID.fromString(id));
    return true;
  }
}
