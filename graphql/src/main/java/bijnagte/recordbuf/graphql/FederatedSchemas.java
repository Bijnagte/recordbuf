package bijnagte.recordbuf.graphql;

import com.apollographql.federation.graphqljava.Federation;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.TypeDefinitionRegistry;
import java.util.Map;

/**
 * The only class that touches the Apollo federation library. {@link RecordbufGraphQl} checks the
 * library is on the classpath before it loads this class.
 */
final class FederatedSchemas {

  private FederatedSchemas() {}

  static GraphQLSchema build(
      TypeDefinitionRegistry registry,
      RuntimeWiring wiring,
      Map<String, EntityHandler<?>> handlers) {
    return Federation.transform(registry, wiring)
        .fetchEntities(Entities.fetcher(handlers))
        .resolveEntityType(Entities.resolver(handlers))
        .build();
  }
}
