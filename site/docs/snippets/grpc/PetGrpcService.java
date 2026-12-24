package io.github.bijnagte.petstore.grpc;

import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.DeletePetRequest;
import io.github.bijnagte.petstore.model.DeletePetResponse;
import io.github.bijnagte.petstore.model.GetPetRequest;
import io.github.bijnagte.petstore.model.ListPetsRequest;
import io.github.bijnagte.petstore.model.ListPetsResponse;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetServiceGrpc;
import io.github.bijnagte.petstore.model.UpdatePetRequest;
import io.grpc.stub.StreamObserver;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;

/**
 * The gRPC pet endpoints, on the server base class recordbuf generates from {@code service
 * PetService}. They call the same {@link PetService} as the REST controller. Each request that
 * names a pet flattens a {@code PetId}, so it is a {@code PetIdView} the service takes as is.
 */
// --8<-- [start:head]
@Component
public class PetGrpcService extends PetServiceGrpc.PetServiceImplBase {

  private final PetService pets;
  private final Validator validator; // (1)
// --8<-- [end:head]

  PetGrpcService(PetService pets, Validator validator) {
    this.pets = pets;
    this.validator = validator;
  }

  @Override
// --8<-- [start:create]
  public void createPet(PetData request, StreamObserver<Pet> responseObserver) {
    GrpcCalls.respond(responseObserver, () -> pets.create(GrpcCalls.validated(validator, request)));
  }
// --8<-- [end:create]

  @Override
// --8<-- [start:get]
  public void getPet(GetPetRequest request, StreamObserver<Pet> responseObserver) {
    GrpcCalls.respond(responseObserver, () -> pets.get(request)); // (2)
  }
// --8<-- [end:get]

  @Override
  public void listPets(ListPetsRequest request, StreamObserver<ListPetsResponse> responseObserver) {
    GrpcCalls.respond(responseObserver, () -> ListPetsResponse.builder().pets(pets.list()).build());
  }

  @Override
  public void updatePet(UpdatePetRequest request, StreamObserver<Pet> responseObserver) {
    GrpcCalls.respond(
        responseObserver,
        () -> pets.update(request, GrpcCalls.validated(validator, request).toPetData()));
  }

  @Override
  public void deletePet(
      DeletePetRequest request, StreamObserver<DeletePetResponse> responseObserver) {
    GrpcCalls.respond(
        responseObserver,
        () -> {
          pets.delete(request);
          return DeletePetResponse.builder().build();
        });
  }
}
