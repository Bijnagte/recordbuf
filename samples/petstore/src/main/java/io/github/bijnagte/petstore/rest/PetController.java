package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Pet;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for pets. The request and response bodies are the generated recordbuf records;
 * Jackson reads and writes them through the annotations recordbuf generated on them.
 */
@RestController
@RequestMapping("/pets")
public class PetController {

  private final PetService pets;

  PetController(PetService pets) {
    this.pets = pets;
  }

  @GetMapping
  List<Pet> list() {
    return pets.list();
  }

  @GetMapping("/{id}")
  Pet get(@PathVariable String id) {
    return pets.get(UUID.fromString(id));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Pet create(@Valid @RequestBody Pet pet) {
    return pets.create(pet);
  }

  @PutMapping("/{id}")
  Pet update(@PathVariable String id, @Valid @RequestBody Pet pet) {
    return pets.update(UUID.fromString(id), pet);
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(@PathVariable String id) {
    pets.delete(UUID.fromString(id));
  }
}
