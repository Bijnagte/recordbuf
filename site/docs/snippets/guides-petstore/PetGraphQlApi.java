package io.github.bijnagte.petstore.graphql;

import io.github.bijnagte.petstore.config.ValidationConfig.GrpcValidator;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.UpdatePetRequest;
import io.smallrye.graphql.api.federation.Resolver;
import jakarta.validation.Validator;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.Id;
import org.eclipse.microprofile.graphql.Mutation;
import org.eclipse.microprofile.graphql.Name;
import org.eclipse.microprofile.graphql.NonNull;
import org.eclipse.microprofile.graphql.Query;
import org.eclipse.microprofile.graphql.Source;

/**
 * The pet part of the GraphQL API, written code-first: SmallRye reads the signatures below and the
 * generated records (annotated from the sample's proto), and builds the schema from them. There is
 * no {@code .graphqls} file. {@code Pet}'s fields are its flat accessors, which the proto marks
 * {@code @Query}, and each view interface it implements ({@code PetIdView}, {@code PetDataView},
 * {@code PetMetadataView}) is a GraphQL interface. The mutations take the view records as input
 * types: {@code createPet} a {@code PetData}, {@code updatePet} an {@code UpdatePetRequest}. See
 * the README for what SmallRye cannot build from them.
 */
@GraphQLApi
public class PetGraphQlApi {

  private final PetService pets;
  private final Validator validator;

  PetGraphQlApi(PetService pets, @GrpcValidator Validator validator) {
    this.pets = pets;
    this.validator = validator;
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
    return pets.get(petId(id));
  }

  /**
   * The {@code Pet.kind} field. The record's oneof accessor is not a GraphQL field (it carries no
   * {@code @Query}, and the oneof holder is {@code @JsonIgnore}), so this method adds the field
   * back, typed as the {@code @Union} on the sealed interface.
   *
   * @param pet the pet
   * @return the set case, or {@code null} when the oneof is unset
   */
  public PetData.Kind kind(@Source Pet pet) {
    return pet.kind();
  }

  /**
   * Resolves a {@code Pet} for a federation {@code _entities} lookup. The argument names the key
   * fields of the record's {@code @Key}; {@code @Resolver} adds no field to {@code Query}.
   *
   * @param id the pet id, as the router sends it in the representation
   * @return the pet
   */
  @Resolver
  public Pet resolvePet(@Name("id") @NonNull @Id String id) {
    return pets.get(petId(id));
  }

  /**
   * Adds a pet. The input is the generated {@code PetDataInput}: SmallRye reads the parameters of
   * {@code PetData}'s public {@code @JsonCreator}. {@code PetData} carries no {@code @Key}, so it
   * can be an input type where {@code Pet} cannot.
   *
   * @param input what the client says about the pet
   * @return the stored pet
   * @throws IllegalArgumentException when the input violates a constraint
   */
// --8<-- [start:create]
  @Mutation
  public Pet createPet(@Name("input") @NonNull PetData input) {
    return pets.create(GraphQlValidation.validated(validator, input));
  }
// --8<-- [end:create]

  /**
   * Replaces a pet's data, like gRPC's {@code UpdatePet}: the flat {@code UpdatePetRequestInput}
   * carries the pet's {@code id} and its new data, and the request record is both a {@code
   * PetIdView} and a {@code PetDataView}.
   *
   * @param input the pet's id and its new data
   * @return the stored pet
   * @throws IllegalArgumentException when the input violates a constraint
   */
  @Mutation
  public Pet updatePet(@Name("input") @NonNull UpdatePetRequest input) {
    UpdatePetRequest request = GraphQlValidation.validated(validator, input);
    return pets.update(request, request.toPetData());
  }

  /**
   * Deletes a pet.
   *
   * @param id the pet id
   * @return {@code true}
   */
  @Mutation
  public boolean deletePet(@Name("id") @NonNull @Id String id) {
    pets.delete(petId(id));
    return true;
  }

  private static PetId petId(String id) {
    return PetId.builder().id(UUID.fromString(id)).build();
  }
}
