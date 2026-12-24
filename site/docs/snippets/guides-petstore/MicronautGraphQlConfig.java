package io.github.bijnagte.petstore.graphql;

import bijnagte.recordbuf.graphql.RecordbufGraphQl;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import io.github.bijnagte.petstore.domain.OrderRepository;
import io.github.bijnagte.petstore.domain.PetRepository;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderId;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetId;
import io.github.bijnagte.petstore.model.PetstoreGraphQlWiring;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Prototype;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import org.dataloader.DataLoaderFactory;
import org.dataloader.DataLoaderRegistry;

/**
 * Connects the generated GraphQL wiring to Micronaut. recordbuf generates the schema file and the
 * wiring; this class is everything the app adds to make them run: the schema files, the runtime
 * wiring and federation transform, and one batch loader per entity that edges and entity lookups
 * read. {@link RecordbufGraphQl#configure} also gives each view interface ({@code PetIdView},
 * {@code PetDataView}, ...) a type resolver that maps a record to its object type by class. {@code
 * micronaut-graphql} serves the {@link GraphQL} bean over HTTP and, for subscriptions, over
 * graphql-ws.
 */
@Factory
class GraphQlConfig {

  private static final PetstoreGraphQlWiring WIRING = new PetstoreGraphQlWiring();

  /**
   * The schema files, as classpath resources: the runtime's two shared files, the file recordbuf
   * generated (the build packages it from the generator output, see {@code build.gradle}) and the
   * hand-written root types.
   */
  private static List<URL> schemaFiles() {
    ClassLoader loader = GraphQlConfig.class.getClassLoader();
// --8<-- [start:files]
    return List.of(
        RecordbufGraphQl.scalarsSchemaUrl(),
        RecordbufGraphQl.federationSchemaUrl(),
        loader.getResource("graphql/io/github/bijnagte/petstore/model/petstore.graphqls"),
        loader.getResource("graphql/schema.graphqls"));
// --8<-- [end:files]
  }

  /**
   * Builds the schema through the federation transform, so it answers {@code _entities} and {@code
   * _service}, and wires the app's root fields on top of the generated wiring.
   */
  @Singleton
  GraphQL graphQl(PetDataFetchers petFetchers, OrderDataFetchers orderFetchers) {
    TypeDefinitionRegistry registry = new TypeDefinitionRegistry();
    SchemaParser parser = new SchemaParser();
    for (URL file : schemaFiles()) {
      registry.merge(parse(parser, file));
    }
    RuntimeWiring.Builder wiring =
        RecordbufGraphQl.configure(RuntimeWiring.newRuntimeWiring(), WIRING)
            .type(
                "Query",
                query ->
                    query
                        .dataFetcher("pets", petFetchers::pets)
                        .dataFetcher("pet", petFetchers::pet)
                        .dataFetcher("order", orderFetchers::order))
            .type(
                "Mutation",
                mutation ->
                    mutation
                        .dataFetcher("createPet", petFetchers::createPet)
                        .dataFetcher("updatePet", petFetchers::updatePet)
                        .dataFetcher("deletePet", petFetchers::deletePet)
                        .dataFetcher("placeOrder", orderFetchers::placeOrder)
                        .dataFetcher("advanceOrder", orderFetchers::advanceOrder))
            .type(
                "Subscription",
                subscription -> subscription.dataFetcher("watchOrder", orderFetchers::watchOrder));
// --8<-- [start:schema]
    GraphQLSchema schema = RecordbufGraphQl.federated(registry, wiring.build(), WIRING);
    return GraphQL.newGraphQL(schema)
        .defaultDataFetcherExceptionHandler(new GraphQlErrors())
        .build();
// --8<-- [end:schema]
  }

  /**
   * A fresh registry for every call: {@code micronaut-graphql} asks for one per request (and per
   * subscription), which is what keeps a DataLoader's cache from outliving its request. The
   * generated wiring and the runtime's edge and entity helpers look a loader up by the record's
   * class name ({@code Class#getName()}), so that is the name each is registered under. Each loads
   * by the entity's id view ({@code PetId}, {@code OrderId}), which the generated wiring has
   * already passed through {@code toKey()}. An id with no record is simply left out of the result.
   */
  @Prototype
  DataLoaderRegistry dataLoaderRegistry(PetRepository pets, OrderRepository orders) {
    return DataLoaderRegistry.newRegistry()
        .register(
            Pet.class.getName(),
            DataLoaderFactory.<PetId, Pet>newMappedDataLoader(
                ids -> CompletableFuture.completedFuture(found(ids, pets::findById))))
        .register(
            Order.class.getName(),
            DataLoaderFactory.<OrderId, Order>newMappedDataLoader(
                ids -> CompletableFuture.completedFuture(found(ids, orders::findById))))
        .build();
  }

  /** The records that exist for {@code ids}; an id with no record is simply left out. */
  private static <K, T> Map<K, T> found(Set<K> ids, Function<K, Optional<T>> lookup) {
    Map<K, T> records = new HashMap<>();
    for (K id : ids) {
      lookup.apply(id).ifPresent(record -> records.put(id, record));
    }
    return records;
  }

  private static TypeDefinitionRegistry parse(SchemaParser parser, URL file) {
    try (InputStream in = file.openStream()) {
      return parser.parse(in);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
