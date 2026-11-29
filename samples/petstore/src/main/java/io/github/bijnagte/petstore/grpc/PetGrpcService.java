package io.github.bijnagte.petstore.grpc;

import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.DeletePetResponse;
import io.github.bijnagte.petstore.model.ListPetsResponse;
import io.github.bijnagte.petstore.model.Pet;
import io.grpc.BindableService;
import io.grpc.ServerServiceDefinition;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Set;
import org.springframework.stereotype.Component;

/** The gRPC pet endpoints. They call the same {@link PetService} as the REST controller. */
@Component
public class PetGrpcService implements BindableService {

  private final ServerServiceDefinition definition;

  PetGrpcService(PetService pets, Validator validator) {
    this.definition =
        ServiceDefinitions.service(PetStoreMethods.PET_SERVICE)
            .unary(PetStoreMethods.CREATE_PET, pet -> pets.create(validated(validator, pet)))
            .unary(PetStoreMethods.GET_PET, request -> pets.get(request.id()))
            .unary(
                PetStoreMethods.LIST_PETS,
                request -> ListPetsResponse.builder().pets(pets.list()).build())
            .unary(
                PetStoreMethods.UPDATE_PET, pet -> pets.update(pet.id(), validated(validator, pet)))
            .unary(
                PetStoreMethods.DELETE_PET,
                request -> {
                  pets.delete(request.id());
                  return DeletePetResponse.builder().build();
                })
            .build()
            .bindService();
  }

  /**
   * Runs the application's {@link Validator} on a request. recordbuf never does this itself: decode
   * reports what the wire could not carry, and the constraints on the record are enforced by
   * whoever holds a {@code Validator}. Spring does that for REST through {@code @Valid}; on gRPC
   * the service calls it.
   */
  private static Pet validated(Validator validator, Pet pet) {
    Set<ConstraintViolation<Pet>> violations = validator.validate(pet);
    if (!violations.isEmpty()) {
      throw new ConstraintViolationException(violations);
    }
    return pet;
  }

  @Override
  public ServerServiceDefinition bindService() {
    return definition;
  }
}
