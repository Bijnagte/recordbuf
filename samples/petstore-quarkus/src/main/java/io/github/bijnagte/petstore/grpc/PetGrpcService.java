package io.github.bijnagte.petstore.grpc;

import io.github.bijnagte.petstore.config.ValidationConfig.GrpcValidator;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.DeletePetRequest;
import io.github.bijnagte.petstore.model.DeletePetResponse;
import io.github.bijnagte.petstore.model.GetPetRequest;
import io.github.bijnagte.petstore.model.ListPetsRequest;
import io.github.bijnagte.petstore.model.ListPetsResponse;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetServiceGrpc;
import io.grpc.stub.StreamObserver;
import io.quarkus.grpc.GrpcService;
import jakarta.validation.Validator;

/**
 * The gRPC pet endpoints, on the server base class recordbuf generates from {@code service
 * PetService}. They call the same {@link PetService} as the REST controller.
 */
@GrpcService
public class PetGrpcService extends PetServiceGrpc.PetServiceImplBase {

  private final PetService pets;
  private final Validator validator;

  PetGrpcService(PetService pets, @GrpcValidator Validator validator) {
    this.pets = pets;
    this.validator = validator;
  }

  @Override
  public void createPet(Pet request, StreamObserver<Pet> responseObserver) {
    GrpcCalls.respond(responseObserver, () -> pets.create(GrpcCalls.validated(validator, request)));
  }

  @Override
  public void getPet(GetPetRequest request, StreamObserver<Pet> responseObserver) {
    GrpcCalls.respond(responseObserver, () -> pets.get(request.id()));
  }

  @Override
  public void listPets(ListPetsRequest request, StreamObserver<ListPetsResponse> responseObserver) {
    GrpcCalls.respond(responseObserver, () -> ListPetsResponse.builder().pets(pets.list()).build());
  }

  @Override
  public void updatePet(Pet request, StreamObserver<Pet> responseObserver) {
    GrpcCalls.respond(
        responseObserver, () -> pets.update(request.id(), GrpcCalls.validated(validator, request)));
  }

  @Override
  public void deletePet(
      DeletePetRequest request, StreamObserver<DeletePetResponse> responseObserver) {
    GrpcCalls.respond(
        responseObserver,
        () -> {
          pets.delete(request.id());
          return DeletePetResponse.builder().build();
        });
  }
}
