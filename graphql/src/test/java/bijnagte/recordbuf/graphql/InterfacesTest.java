package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import graphql.ExecutionResult;
import graphql.schema.idl.RuntimeWiring;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.Test;

class InterfacesTest {

  record PetId(String id) {}

  record Pet(String id, String name) {}

  record Stray(String id) {}

  private static final String SDL =
      """
      type Query { identified: [PetIdView!]! }
      interface PetIdView { id: String! }
      type PetId implements PetIdView { id: String! }
      type Pet implements PetIdView { id: String! name: String! }
      """;

  /** The view's own file: declares the interface, and its own record implements it. */
  private static final class ViewFile implements GraphQlFileWiring {
    @Override
    public void configure(RuntimeWiring.Builder wiring) {
      wiring.type(
          "PetId", type -> type.dataFetcher("id", env -> Sources.source(env, PetId.class).id()));
    }

    @Override
    public Set<String> interfaces() {
      return Set.of("PetIdView");
    }

    @Override
    public Map<Class<?>, String> interfaceImplementations() {
      return Map.of(PetId.class, "PetId");
    }
  }

  /** A composite's file: implements the interface another file declares. */
  private static final class CompositeFile implements GraphQlFileWiring {
    private final List<Object> identified;

    CompositeFile(List<Object> identified) {
      this.identified = identified;
    }

    @Override
    public void configure(RuntimeWiring.Builder wiring) {
      wiring
          .type("Query", type -> type.dataFetcher("identified", env -> identified))
          .type(
              "Pet",
              type ->
                  type.dataFetcher("id", env -> Sources.source(env, Pet.class).id())
                      .dataFetcher("name", env -> Sources.source(env, Pet.class).name()));
    }

    @Override
    public Map<Class<?>, String> interfaceImplementations() {
      return Map.of(Pet.class, "Pet");
    }
  }

  private static ExecutionResult query(List<Object> identified) {
    return TestGraphQl.execute(
        TestGraphQl.schema(SDL, new ViewFile(), new CompositeFile(identified)),
        new DataLoaderRegistry(),
        "{ identified { __typename id ... on Pet { name } } }");
  }

  @Test
  void anInterfaceResolvesImplementingTypesDeclaredInOtherFilesByRecordClass() {
    ExecutionResult result = query(List.of(new PetId("p1"), new Pet("p2", "Rex")));

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        TestGraphQl.json(
            """
            [{"__typename":"PetId","id":"p1"},{"__typename":"Pet","id":"p2","name":"Rex"}]
            """),
        TestGraphQl.data(result).at("/identified"));
  }

  @Test
  void aValueOfARecordWithoutAnImplementingTypeFailsNamingItsClass() {
    // As a union's generated type resolver does, the resolver fails loudly on an unknown value.
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> query(List.of(new Stray("s1"))));

    assertTrue(String.valueOf(e.getMessage()).contains(Stray.class.getName()), e.getMessage());
  }

  @Test
  void mergingRejectsARecordClassMappedToTwoTypes() {
    GraphQlFileWiring first = new ImplementationWiring(Pet.class, "Pet");
    GraphQlFileWiring second = new ImplementationWiring(Pet.class, "Animal");

    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> Interfaces.merge(first, second));
    assertTrue(String.valueOf(e.getMessage()).contains(Pet.class.getName()), e.getMessage());
  }

  @Test
  void mergingCombinesTheImplementingTypesOfEveryFile() {
    Map<Class<?>, String> merged =
        Interfaces.merge(
            new ImplementationWiring(Pet.class, "Pet"),
            new ImplementationWiring(PetId.class, "PetId"),
            new ImplementationWiring(Pet.class, "Pet"));

    assertEquals(Map.of(Pet.class, "Pet", PetId.class, "PetId"), merged);
  }

  /** A file wiring that only declares one implementing type. */
  private record ImplementationWiring(Class<?> recordClass, String typeName)
      implements GraphQlFileWiring {
    @Override
    public void configure(RuntimeWiring.Builder wiring) {}

    @Override
    public Map<Class<?>, String> interfaceImplementations() {
      return Map.of(recordClass, typeName);
    }
  }
}
