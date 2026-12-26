package bijnagte.recordbuf.fixture.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.SchemaFile;
import bijnagte.recordbuf.fixture.inline.rec.Cat;
import bijnagte.recordbuf.fixture.inline.rec.Curl;
import bijnagte.recordbuf.fixture.inline.rec.Dog;
import bijnagte.recordbuf.fixture.inline.rec.Horse;
import bijnagte.recordbuf.fixture.inline.rec.Kennel;
import bijnagte.recordbuf.fixture.inline.rec.MaybePet;
import bijnagte.recordbuf.fixture.inline.rec.NestedPet;
import bijnagte.recordbuf.fixture.inline.rec.Pet;
import bijnagte.recordbuf.fixture.inline.rec.PetData;
import bijnagte.recordbuf.fixture.inline.rec.Size;
import bijnagte.recordbuf.fixture.inline.rec.Stable;
import bijnagte.recordbuf.fixture.inline.rec.Text;
import bijnagte.recordbuf.graphql.Inputs;
import graphql.ExecutionResult;
import graphql.schema.GraphQLSchema;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.Test;

/**
 * A oneof whose members are inline in JSON is a {@code @oneOf} input in GraphQL like any other, and
 * reads the same.
 */
class InlineOneofInputTest {

  private static final Map<String, SchemaFile> FILES = GraphQlSchemas.generatedFiles();
  private static final SchemaFile FILE =
      FILES.get("graphql/bijnagte/recordbuf/fixture/inline/rec/inline_oneof.graphqls");

  private static final String ROOTS =
      """
      type Query { ping: Boolean }
      type Mutation {
        pet(input: PetInput!): Boolean
        nested(input: NestedPetInput!): Boolean
        kennel(input: KennelInput!): Boolean
        maybe(input: MaybePetInput!): Boolean
        stable(input: StableInput!): Boolean
      }
      """;

  private final AtomicReference<Object> read = new AtomicReference<>();
  private final GraphQLSchema schema =
      GraphQlSchemas.build(
          GraphQlSchemas.withDependencies(FILE, FILES),
          ROOTS,
          wiring ->
              wiring.type(
                  "Mutation",
                  type -> {
                    Map.of(
                            "pet", Pet.class,
                            "nested", NestedPet.class,
                            "kennel", Kennel.class,
                            "maybe", MaybePet.class,
                            "stable", Stable.class)
                        .forEach(
                            (field, record) ->
                                type.dataFetcher(
                                    field,
                                    env -> {
                                      read.set(Inputs.argument(env, "input", record));
                                      return true;
                                    }));
                    return type;
                  }),
          false);

  private ExecutionResult run(String field, String input) {
    read.set(null);
    return GraphQlSchemas.execute(
        schema, new DataLoaderRegistry(), "mutation { " + field + "(input: " + input + ") }");
  }

  private <T> T read(String field, String input, Class<T> type) {
    ExecutionResult result = run(field, input);
    assertEquals(List.of(), result.getErrors());
    return type.cast(Objects.requireNonNull(read.get()));
  }

  @Test
  void aMemberReadsFromTheOneOfInput() {
    Pet pet =
        read("pet", "{name: \"Rex\", kind: {dog: {breed: \"Lab\", size: SIZE_BIG}}}", Pet.class);

    assertEquals(Dog.builder().breed("Lab").size(Size.SIZE_BIG).build(), pet.kind());
    assertEquals(Map.of(), pet.jsonExtras());
  }

  @Test
  void aMemberWithAFieldOfItsNameOrNoneOrItsOwnProperty() {
    assertEquals(
        Text.builder().text("hi").build(),
        read("pet", "{name: \"\", kind: {text: {text: \"hi\"}}}", Pet.class).kind());
    assertEquals(
        new Pet.Kind.SkuValue("A-1"),
        read("pet", "{name: \"\", kind: {sku: \"A-1\"}}", Pet.class).kind());
    assertNull(read("pet", "{name: \"Rex\"}", Pet.class).kind());
    assertNull(read("maybe", "{id: \"1\"}", MaybePet.class).data());
  }

  @Test
  void membersInsideListsMapsAndViews() {
    Kennel kennel =
        read(
            "kennel",
            "{pets: [{name: \"a\"}, {name: \"b\", kind: {cat: {indoor: true}}}],"
                + " byName: [{key: \"k\", value: {name: \"c\", kind: {dog: {breed: \"Lab\"}}}}]}",
            Kennel.class);
    assertEquals(Cat.builder().indoor(true).build(), kennel.pets().get(1).kind());
    assertEquals(
        Dog.builder().breed("Lab").build(), Objects.requireNonNull(kennel.byName().get("k")).kind());

    assertEquals(
        PetData.builder().kind(Cat.builder().indoor(true).build()).build(),
        read("maybe", "{id: \"1\", kind: {cat: {indoor: true}}}", MaybePet.class).data());

    Stable stable =
        read(
            "stable",
            "{label: \"n\", animal: {horse: {height: 3, coat: {curl: {radius: 2}}}}}",
            Stable.class);
    assertEquals(
        Horse.builder().height(3).coat(Curl.builder().radius(2).build()).build(),
        stable.animal());
  }

  @Test
  void anErrorHasThePathOfTheInput() {
    for (String field : List.of("pet", "nested")) {
      ExecutionResult result =
          run(field, "{name: \"\", kind: {dog: {breed: \"\", chip: \"no-uuid\"}}}");

      String message = result.getErrors().getFirst().getMessage();
      assertTrue(message.contains("input.dog.chip: "), field + ": " + message);
      assertEquals(
          List.of("input.dog.chip"), result.getErrors().getFirst().getExtensions().get("inputPaths"));
    }
  }

  @Test
  void twoMembersFailInTheSchema() {
    ExecutionResult result = run("pet", "{name: \"\", kind: {sku: \"A-1\", cat: {indoor: true}}}");

    assertEquals(1, result.getErrors().size());
    assertNull(read.get());
  }
}
