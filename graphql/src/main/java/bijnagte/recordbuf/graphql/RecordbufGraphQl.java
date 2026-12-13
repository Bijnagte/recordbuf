package bijnagte.recordbuf.graphql;

import graphql.schema.DataFetcher;
import graphql.schema.GraphQLSchema;
import graphql.schema.TypeResolver;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.TypeDefinitionRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.util.Objects;

/**
 * The entry point of the recordbuf GraphQL runtime: applies the shared {@linkplain Scalars scalars}
 * and the generated file wirings to a runtime wiring, exposes the shared schema resources, and
 * assembles a federated schema.
 *
 * <p>An app loads the generated {@code .graphqls} files, plus {@link #scalarsSchemaUrl()} (the
 * scalar declarations every generated file shares) and, when it serves federation entities, {@link
 * #federationSchemaUrl()}. Federated apps add {@code
 * com.apollographql.federation:federation-graphql-java-support} themselves; this module only
 * compiles against it.
 */
public final class RecordbufGraphQl {

  private static final String SCALARS_RESOURCE = "recordbuf/graphql/scalars.graphqls";
  private static final String FEDERATION_RESOURCE = "recordbuf/graphql/federation.graphqls";
  private static final String FEDERATION_ENTRY_CLASS =
      "com.apollographql.federation.graphqljava.Federation";

  private RecordbufGraphQl() {}

  /**
   * Adds the shared scalars to {@code wiring}, applies each file wiring to it, and gives each
   * interface the file wirings declare a type resolver that maps a record to its object type by
   * class, over the implementing types of all {@code fileWirings}. An interface's implementing
   * types can be declared in other files, so pass the wirings of every file of the schema in one
   * call.
   *
   * @param wiring the runtime wiring under construction
   * @param fileWirings the generated wirings of the schema's files
   * @return {@code wiring}, for chaining
   * @throws IllegalArgumentException when two file wirings map one record class to different object
   *     types
   */
  public static RuntimeWiring.Builder configure(
      RuntimeWiring.Builder wiring, GraphQlFileWiring... fileWirings) {
    Scalars.all().forEach(wiring::scalar);
    for (GraphQlFileWiring fileWiring : fileWirings) {
      fileWiring.configure(wiring);
    }
    Interfaces.register(wiring, fileWirings);
    return wiring;
  }

  /**
   * Returns the shared scalar declarations ({@code Long}, {@code DateTime}, {@code Duration},
   * {@code Bytes}, {@code JSON}, {@code Date}, {@code LocalTime}, {@code LocalDateTime}, {@code
   * DecimalString}, {@code IntegerString}), declared once here rather than in each generated file.
   *
   * @return the {@code recordbuf/graphql/scalars.graphqls} classpath resource
   */
  public static URL scalarsSchemaUrl() {
    return resource(SCALARS_RESOURCE);
  }

  /**
   * Opens the shared scalar declarations; see {@link #scalarsSchemaUrl()}.
   *
   * @return a new stream the caller closes
   */
  public static InputStream scalarsSchemaStream() {
    return open(scalarsSchemaUrl());
  }

  /**
   * Returns the Apollo Federation v2 schema extension ({@code extend schema @link(...)}). Load it
   * only when the schema is built through {@link #federated}; without the federation transform it
   * fails to build.
   *
   * @return the {@code recordbuf/graphql/federation.graphqls} classpath resource
   */
  public static URL federationSchemaUrl() {
    return resource(FEDERATION_RESOURCE);
  }

  /**
   * Opens the federation schema extension; see {@link #federationSchemaUrl()}.
   *
   * @return a new stream the caller closes
   */
  public static InputStream federationSchemaStream() {
    return open(federationSchemaUrl());
  }

  /**
   * Builds a federated schema: runs Apollo's {@code Federation.transform} over {@code registry} and
   * {@code wiring}, with one {@code _entities} fetcher and type resolver merged from the entity
   * handlers of {@code fileWirings}. {@code wiring} should already carry the scalars and the file
   * wirings, as built by {@link #configure}.
   *
   * @param registry the parsed schema files, including {@link #scalarsSchemaUrl()} and {@link
   *     #federationSchemaUrl()}
   * @param wiring the runtime wiring
   * @param fileWirings the generated wirings whose entities the schema serves
   * @return the federated schema, with {@code _entities} and {@code _service}
   * @throws IllegalStateException when the federation library is not on the classpath
   * @throws IllegalArgumentException when two file wirings claim the same entity type
   */
  public static GraphQLSchema federated(
      TypeDefinitionRegistry registry, RuntimeWiring wiring, GraphQlFileWiring... fileWirings) {
    requireFederationLibrary();
    return FederatedSchemas.build(registry, wiring, Entities.merge(fileWirings));
  }

  /**
   * Returns the {@code _entities} fetcher {@link #federated} installs, for a framework that runs
   * {@code Federation.transform} itself (for example a Netflix DGS {@code DgsFederationResolver}).
   * It resolves each representation through the entity handler of its {@code __typename}, batched
   * through the DataLoaders the app registers. Merging follows the same rules as {@link
   * #federated}. It does not touch the federation library, which the framework brings.
   *
   * @param fileWirings the generated wirings whose entities the schema serves
   * @return the merged {@code _entities} fetcher
   * @throws IllegalArgumentException when two file wirings claim the same entity type
   */
  public static DataFetcher<Object> entitiesFetcher(GraphQlFileWiring... fileWirings) {
    return Entities.fetcher(Entities.merge(fileWirings));
  }

  /**
   * Returns the {@code _Entity} type resolver {@link #federated} installs, for a framework that
   * runs {@code Federation.transform} itself (for example a Netflix DGS {@code
   * DgsFederationResolver}). It maps a resolved record to its GraphQL type by class. Merging
   * follows the same rules as {@link #federated}. It does not touch the federation library, which
   * the framework brings.
   *
   * @param fileWirings the generated wirings whose entities the schema serves
   * @return the merged {@code _Entity} type resolver
   * @throws IllegalArgumentException when two file wirings claim the same entity type
   */
  public static TypeResolver entityTypeResolver(GraphQlFileWiring... fileWirings) {
    return Entities.resolver(Entities.merge(fileWirings));
  }

  private static void requireFederationLibrary() {
    try {
      Class.forName(FEDERATION_ENTRY_CLASS, false, RecordbufGraphQl.class.getClassLoader());
    } catch (ClassNotFoundException | LinkageError e) {
      throw new IllegalStateException(
          "RecordbufGraphQl.federated needs the Apollo federation library on the classpath: add"
              + " com.apollographql.federation:federation-graphql-java-support",
          e);
    }
  }

  private static URL resource(String name) {
    return Objects.requireNonNull(
        RecordbufGraphQl.class.getClassLoader().getResource(name), "missing resource " + name);
  }

  private static InputStream open(URL url) {
    try {
      return url.openStream();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
