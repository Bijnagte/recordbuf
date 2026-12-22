package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetId;
import jakarta.validation.Valid;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponseSchema;
import org.jboss.resteasy.reactive.ResponseStatus;
import org.jboss.resteasy.reactive.RestPath;

/**
 * REST endpoints for pets. The request and response bodies are the generated recordbuf records;
 * Jackson reads and writes them through the annotations recordbuf generated on them, and
 * {@code @Valid} runs Hibernate Validator over the constraints recordbuf mirrored onto them. A
 * client sends a pet's {@link PetData} and gets back the {@link Pet}, whose JSON is the same flat
 * object with the server's {@code id} and {@code addedAt} added.
 */
@Path("/pets")
@Produces(MediaType.APPLICATION_JSON)
class PetResource {

  private final PetService pets;

  PetResource(PetService pets) {
    this.pets = pets;
  }

  @GET
  public List<Pet> list() {
    return pets.list();
  }

  @GET
  @Path("/{id}")
  public Pet get(@RestPath UUID id) {
    return pets.get(petId(id));
  }

  @POST
  @ResponseStatus(201)
  @APIResponseSchema(value = Pet.class, responseCode = "201")
  public Pet create(@Valid PetData data) {
    return pets.create(data);
  }

  @PUT
  @Path("/{id}")
  public Pet update(@RestPath UUID id, @Valid PetData data) {
    return pets.update(petId(id), data);
  }

  @DELETE
  @Path("/{id}")
  @ResponseStatus(204)
  public void delete(@RestPath UUID id) {
    pets.delete(petId(id));
  }

  private static PetId petId(UUID id) {
    return PetId.builder().id(id).build();
  }
}
