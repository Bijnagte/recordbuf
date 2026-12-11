package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PetId;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Delete;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.PathVariable;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.annotation.Put;
import io.micronaut.http.annotation.Status;
import jakarta.validation.Validator;
import java.util.List;
import java.util.UUID;

/**
 * REST endpoints for pets. The request and response bodies are the generated recordbuf records;
 * Jackson reads and writes them through the annotations recordbuf generated on them. A client sends
 * a pet's {@link PetData} and gets back the {@link Pet}, whose JSON is the same flat object with
 * the server's {@code id} and {@code addedAt} added.
 */
@Controller("/pets")
class PetController {

  private final PetService pets;
  private final Validator validator;

  PetController(PetService pets, Validator validator) {
    this.pets = pets;
    this.validator = validator;
  }

  @Get
  List<Pet> list() {
    return pets.list();
  }

  @Get("/{id}")
  Pet get(@PathVariable String id) {
    return pets.get(petId(id));
  }

  @Post
  @Status(HttpStatus.CREATED)
  Pet create(@Body PetData data) {
    return pets.create(RestValidation.validated(validator, data));
  }

  @Put("/{id}")
  Pet update(@PathVariable String id, @Body PetData data) {
    return pets.update(petId(id), RestValidation.validated(validator, data));
  }

  @Delete("/{id}")
  @Status(HttpStatus.NO_CONTENT)
  void delete(@PathVariable String id) {
    pets.delete(petId(id));
  }

  private static PetId petId(String id) {
    return PetId.builder().id(UUID.fromString(id)).build();
  }
}
