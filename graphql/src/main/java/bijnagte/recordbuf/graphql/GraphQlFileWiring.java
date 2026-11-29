package bijnagte.recordbuf.graphql;

import graphql.schema.idl.RuntimeWiring;
import java.util.Map;

/**
 * The generated GraphQL wiring of one proto file: the interface the generated {@code
 * <FileStem>GraphQlWiring} class implements. {@link RecordbufGraphQl} applies any number of these
 * to a runtime wiring and merges their {@linkplain #entities() entity handlers}.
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
}
