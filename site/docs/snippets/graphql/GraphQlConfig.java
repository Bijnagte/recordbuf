package io.github.bijnagte.petstore.graphql;

import bijnagte.recordbuf.graphql.RecordbufGraphQl;
import io.github.bijnagte.petstore.domain.OrderRepository;
import io.github.bijnagte.petstore.domain.PetRepository;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderId;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.PetstoreGraphQlWiring;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.UrlResource;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.graphql.execution.RuntimeWiringConfigurer;
import reactor.core.publisher.Mono;

/**
 * Connects the generated GraphQL wiring to Spring for GraphQL. recordbuf generates the schema file
 * and the wiring; this class is everything the app adds to make them run: the shared runtime schema
 * files, the federation transform, and one batch loader per entity that edges and entity lookups
 * read.
 */
@Configuration(proxyBeanMethods = false)
class GraphQlConfig {

  private static final PetstoreGraphQlWiring WIRING = new PetstoreGraphQlWiring();

  /** Registers the runtime scalars and the generated fetchers and union resolvers. */
// --8<-- [start:config]
  @Bean
  RuntimeWiringConfigurer recordbufWiring() {
    return wiring -> RecordbufGraphQl.configure(wiring, WIRING); // (1)
  }

  /**
   * Adds the two schema files the runtime ships (the scalar declarations and the federation {@code
   * @link}) to the generated {@code petstore.graphqls} and the hand-written root types that
   * Spring's default scan of {@code graphql/} finds, and builds the schema through
   * the federation transform, so it answers {@code _entities} and {@code _service}. The runtime
   * keeps its two files under {@code recordbuf/graphql/}, outside the default scan, so they are
   * loaded only here.
   */
  @Bean
  GraphQlSourceBuilderCustomizer federatedSchema() {
    return builder ->
        builder
            .schemaResources(
                new UrlResource(RecordbufGraphQl.scalarsSchemaUrl()), // (2)
                new UrlResource(RecordbufGraphQl.federationSchemaUrl()))
            .schemaFactory(
                (registry, wiring) -> RecordbufGraphQl.federated(registry, wiring, WIRING)); // (3)
  }

// --8<-- [end:config]
  /**
   * Pet batch loader: serves {@code Order.pets} and {@code _entities} lookups of {@code Pet}. Both
   * load by {@code PetId}, the pet's id view, which the generated wiring has already passed through
   * {@code toKey()}.
   */
// --8<-- [start:loader]
  @Autowired
  void petLoader(BatchLoaderRegistry registry, PetRepository pets) {
    registry
        .forTypePair(PetId.class, Pet.class) // (1)
        .registerMappedBatchLoader(
            (ids, environment) -> Mono.fromSupplier(() -> found(ids, pets::findById)));
  }
// --8<-- [end:loader]

  /** Order batch loader: serves {@code _entities} lookups of {@code Order}. */
  @Autowired
  void orderLoader(BatchLoaderRegistry registry, OrderRepository orders) {
    registry
        .forTypePair(OrderId.class, Order.class)
        .registerMappedBatchLoader(
            (ids, environment) -> Mono.fromSupplier(() -> found(ids, orders::findById)));
  }

  /** The records that exist for {@code ids}; an id with no record is simply left out. */
  private static <K, T> Map<K, T> found(Set<K> ids, Function<K, Optional<T>> lookup) {
    Map<K, T> records = new HashMap<>();
    for (K id : ids) {
      lookup.apply(id).ifPresent(record -> records.put(id, record));
    }
    return records;
  }
}
