package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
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
 * Jackson reads and writes them through the annotations recordbuf generated on them.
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
    return pets.get(UUID.fromString(id));
  }

  @Post
  @Status(HttpStatus.CREATED)
  Pet create(@Body Pet pet) {
    return pets.create(RestValidation.validated(validator, pet));
  }

  @Put("/{id}")
  Pet update(@PathVariable String id, @Body Pet pet) {
    return pets.update(UUID.fromString(id), RestValidation.validated(validator, pet));
  }

  @Delete("/{id}")
  @Status(HttpStatus.NO_CONTENT)
  void delete(@PathVariable String id) {
    pets.delete(UUID.fromString(id));
  }
}
