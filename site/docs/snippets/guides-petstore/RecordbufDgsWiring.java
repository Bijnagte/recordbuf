package io.github.bijnagte.petstore.graphql;

import bijnagte.recordbuf.graphql.RecordbufGraphQl;
import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsFederationResolver;
import com.netflix.graphql.dgs.DgsRuntimeWiring;
import com.netflix.graphql.dgs.DgsTypeDefinitionRegistry;
import graphql.schema.DataFetcher;
import graphql.schema.TypeResolver;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import io.github.bijnagte.petstore.model.PetstoreGraphQlWiring;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.function.Supplier;

/**
 * Connects the generated GraphQL wiring to Netflix DGS. recordbuf generates the schema file and the
 * wiring; this class is everything the app adds to make them run under DGS: the runtime's shared
 * schema files, the generated data fetchers and scalars, and the federation entity plumbing.
 *
 * <p>DGS builds the schema itself and runs Apollo's federation transform inside that build, so
 * {@link RecordbufGraphQl#federated} cannot be the schema factory the way it is in Spring for
 * GraphQL (DGS's source builder ignores {@code schemaResources} and rejects {@code schemaFactory}).
 * The federation seam DGS does offer is {@link DgsFederationResolver}, the {@code _entities}
 * fetcher and the {@code _Entity} type resolver it plugs into its own transform. Those two are
 * {@link RecordbufGraphQl#entitiesFetcher} and {@link RecordbufGraphQl#entityTypeResolver}.
 */
@DgsComponent
public class RecordbufDgsWiring implements DgsFederationResolver {

  private static final PetstoreGraphQlWiring WIRING = new PetstoreGraphQlWiring();

  /**
   * Adds the two schema files the runtime ships, the scalar declarations and the federation {@code
   * @link}, to the registry DGS built from {@code dgs.graphql.schema-locations} (the hand-written
   * root types and the generated {@code petstore.graphqls}). The runtime keeps them under {@code
   * recordbuf/graphql/}, outside those locations, so they are loaded only here, by URL. DGS merges
   * what this method returns into the registry it built.
   */
  @DgsTypeDefinitionRegistry
  public TypeDefinitionRegistry sharedSchema() {
    TypeDefinitionRegistry shared = parse(RecordbufGraphQl::scalarsSchemaStream);
    shared.merge(parse(RecordbufGraphQl::federationSchemaStream));
    return shared;
  }

  /**
   * Registers the runtime scalars and the generated data fetchers, union resolvers and enums, and a
   * type resolver for each view interface ({@code PetIdView}, {@code PetDataView}, ...) that maps a
   * record to its object type by class.
   */
// --8<-- [start:wiring]
  @DgsRuntimeWiring
  public RuntimeWiring.Builder recordbuf(RuntimeWiring.Builder wiring) {
    return RecordbufGraphQl.configure(wiring, WIRING);
  }
// --8<-- [end:wiring]

  @Override
// --8<-- [start:entities]
  public DataFetcher<Object> entitiesFetcher() {
    return RecordbufGraphQl.entitiesFetcher(WIRING);
  }
// --8<-- [end:entities]

  @Override
// --8<-- [start:types]
  public TypeResolver typeResolver() {
    return RecordbufGraphQl.entityTypeResolver(WIRING);
  }
// --8<-- [end:types]

  private static TypeDefinitionRegistry parse(Supplier<InputStream> source) {
    try (InputStream in = source.get()) {
      return new SchemaParser().parse(in);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
