package io.github.bijnagte.petstore.domain;

import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Cat;
import io.github.bijnagte.petstore.model.Dog;
import io.github.bijnagte.petstore.model.PetData;
import io.micronaut.context.event.StartupEvent;
import io.micronaut.runtime.event.annotation.EventListener;
import jakarta.inject.Singleton;
import java.util.List;

/** Adds a few pets at startup so the endpoints have something to show. */
@Singleton
public class SeedData {

  private final PetService petService;

  /**
   * Creates the seeder.
   *
   * @param petService the service the pets are added through
   */
  public SeedData(PetService petService) {
    this.petService = petService;
  }

  /**
   * The pets added at startup.
   *
   * @return the data of each seed pet; the service assigns the ids
   */
  static List<PetData> pets() {
    return List.of(
        PetData.builder()
            .name("Rex")
            .kind(Dog.builder().breed("Labrador").goodBoy(true).build())
            .tags(List.of("friendly", "energetic"))
            .priceCents(25_000)
            .build(),
        PetData.builder()
            .name("Tom")
            .kind(Cat.builder().breed("Tabby").indoor(true).build())
            .tags(List.of("calm"))
            .priceCents(18_000)
            .build(),
        PetData.builder()
            .name("Tweety")
            .kind(Bird.builder().species("Canary").canTalk(false).build())
            .priceCents(4_500)
            .build());
  }

  /**
   * Adds the seed pets once the application has started.
   *
   * @param event the startup event
   */
  @EventListener
  void onStartup(StartupEvent event) {
    pets().forEach(petService::create);
  }
}
