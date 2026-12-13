package bijnagte.recordbuf.graphql;

import graphql.schema.idl.RuntimeWiring;
import java.util.Map;
import java.util.Set;

/**
 * The generated GraphQL wiring of one proto file: the interface the generated {@code
 * <FileStem>GraphQlWiring} class implements. {@link RecordbufGraphQl} applies any number of these
 * to a runtime wiring and merges their {@linkplain #entities() entity handlers}, and their
 * {@linkplain #interfaces() interfaces} and {@linkplain #interfaceImplementations() implementing
 * types} into one type resolver per interface.
 */
public interface GraphQlFileWiring {

  /**
   * Registers the file's type wirings (data fetchers), union type resolvers and enum value
   * providers.
   *
   * @param wiring the runtime wiring under construction
   */
  void configure(RuntimeWiring.Builder wiring);

  /**
   * Returns the file's federation entities.
   *
   * @return one handler per entity message, keyed by GraphQL type name; empty when the file has no
   *     entities
   */
  default Map<String, EntityHandler<?>> entities() {
    return Map.of();
  }

  /**
   * Returns the GraphQL interfaces the file declares: one per view message. An interface is open,
   * so its implementing types may be declared in other files; {@link RecordbufGraphQl#configure}
   * gives every interface of every file one type resolver over the {@linkplain
   * #interfaceImplementations() implementing types} of all files.
   *
   * @return the interface type names; empty when the file declares no interface
   */
  default Set<String> interfaces() {
    return Set.of();
  }

  /**
   * Returns the file's object types that implement a GraphQL interface, by the record class each
   * one serves.
   *
   * @return the GraphQL object type name of each record class; empty when no object type of the
   *     file implements an interface
   */
  default Map<Class<?>, String> interfaceImplementations() {
    return Map.of();
  }
}
