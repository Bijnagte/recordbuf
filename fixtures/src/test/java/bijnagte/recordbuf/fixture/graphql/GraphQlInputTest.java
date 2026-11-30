package bijnagte.recordbuf.fixture.graphql;

import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.data;
import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.SchemaFile;
import bijnagte.recordbuf.fixture.graphqlinputs.parts.rec.Location;
import bijnagte.recordbuf.fixture.graphqlinputs.rec.Category;
import bijnagte.recordbuf.fixture.graphqlinputs.rec.CreatePetRequest;
import bijnagte.recordbuf.fixture.graphqlinputs.rec.Pet;
import bijnagte.recordbuf.fixture.graphqlinputs.rec.Phone;
import bijnagte.recordbuf.fixture.graphqlinputs.rec.RenamePetRequest;
import bijnagte.recordbuf.fixture.graphqlinputs.rec.Species;
import bijnagte.recordbuf.graphql.Inputs;
import bijnagte.recordbuf.runtime.Bytes;
import graphql.ExecutionResult;
import graphql.GraphQLError;
import graphql.schema.GraphQLSchema;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * GraphQL input types (U5): a real mutation over {@code graphql_inputs.proto} sends an input
 * argument through {@link Inputs#argument} into the generated records. Covers an input-only request
 * holding a both-ways message, an undeclared message of another file, maps, a {@code @oneOf} oneof,
 * a recursive message, an rpc request type that is not declared, and the failure paths.
 */
class GraphQlInputTest {

  private static final Map<String, SchemaFile> FILES = GraphQlSchemas.generatedFiles();

  private static final SchemaFile INPUTS =
      FILES.get("graphql/bijnagte/recordbuf/fixture/graphqlinputs/rec/graphql_inputs.graphqls");

  private static final String ROOTS =
      """
      type Query { ping: Boolean }
      type Mutation {
        createPet(input: CreatePetRequestInput!): Pet
        categoryOf(input: CreatePetRequestInput!): Category
        rename(input: RenamePetRequestInput!): Pet
      }
      """;

  private static final UUID REX = UUID.fromString("00000000-0000-0000-0000-000000000001");

  private final AtomicReference<CreatePetRequest> created = new AtomicReference<>();
  private final AtomicReference<RenamePetRequest> renamed = new AtomicReference<>();
  private final AtomicInteger fetches = new AtomicInteger();
  private GraphQLSchema schema;

  @BeforeEach
  void buildSchema() {
    schema =
        GraphQlSchemas.build(
            GraphQlSchemas.withDependencies(INPUTS, FILES),
            ROOTS,
            wiring ->
                wiring.type(
                    "Mutation",
                    type ->
                        type.dataFetcher(
                                "createPet",
                                env -> {
                                  fetches.incrementAndGet();
                                  CreatePetRequest request =
                                      Inputs.argument(env, "input", CreatePetRequest.class);
                                  created.set(request);
                                  return request == null ? null : request.pet();
                                })
                            .dataFetcher(
                                "categoryOf",
                                env -> {
                                  fetches.incrementAndGet();
                                  CreatePetRequest request =
                                      Inputs.argument(env, "input", CreatePetRequest.class);
                                  created.set(request);
                                  return request == null ? null : request.category();
                                })
                            .dataFetcher(
                                "rename",
                                env -> {
                                  fetches.incrementAndGet();
                                  RenamePetRequest request =
                                      Inputs.argument(env, "input", RenamePetRequest.class);
                                  renamed.set(request);
                                  return request == null
                                      ? null
                                      : Pet.builder().id(request.id()).name(request.name()).build();
                                })),
            false);
  }

  private ExecutionResult run(String mutation) {
    return GraphQlSchemas.execute(schema, new DataLoaderRegistry(), mutation);
  }

  private static final String FULL_PET_INPUT =
      """
      {
        id: "00000000-0000-0000-0000-000000000001"
        name: "Rex"
        addedAt: "2020-02-29T10:15:30Z"
        bornOn: "2019-06-01"
        species: SPECIES_DOG
        tags: ["a", "b"]
        labels: [{ key: "color", value: "brown" }, { key: "size", value: "large" }]
        locations: [{ key: "work", value: { street: "Main 1", city: "Oslo" } }]
        home: { street: "Elm 2", city: "Bergen" }
        contact: { phone: { number: "555" } }
        lifespan: "PT1H30M"
        avatar: "AQID"
      }
      """;

  // --- the schema ---

  @Test
  void anInputOnlyMessageHasAnInputTypeAndNoObjectTypeAndTheOthersHaveBoth() {
    assertNull(schema.getType("CreatePetRequest"), "input-only: no regular type");
    assertNotNull(schema.getType("CreatePetRequestInput"));
    assertNotNull(schema.getType("Pet"));
    assertNotNull(schema.getType("PetInput"));
    assertNotNull(schema.getType("Location"), "the parts file's message keeps its regular type");
    assertNotNull(schema.getType("LocationInput"), "and gets an input type in its own file");
    assertNotNull(schema.getType("RenamePetRequest"), "an rpc request type is used both ways");
    assertNotNull(schema.getType("RenamePetRequestInput"));
    assertNotNull(schema.getType("CategoryInput"), "reached from the request");
    assertNotNull(schema.getType("PetContactInput"));
  }

  // --- reading arguments ---

  @Test
  void aFullNestedInputReadsIntoTheRecordAndComesBackThroughTheOutputType() {
    ExecutionResult result =
        run(
            """
            mutation { createPet(input: { pet: %s }) {
              id name addedAt bornOn species tags lifespan avatar
              labels { key value }
              locations { key value { street city } }
              home { street city }
              contact { __typename ... on Phone { number } }
            } }
            """
                .formatted(FULL_PET_INPUT));

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    JsonNode pet = data(result).at("/createPet");
    assertEquals("00000000-0000-0000-0000-000000000001", pet.at("/id").asString());
    assertEquals("Rex", pet.at("/name").asString());
    assertEquals("2019-06-01", pet.at("/bornOn").asString());
    assertEquals("SPECIES_DOG", pet.at("/species").asString());
    assertEquals("PT1H30M", pet.at("/lifespan").asString());
    assertEquals("AQID", pet.at("/avatar").asString());
    assertEquals(json("[\"a\",\"b\"]"), pet.at("/tags"));
    assertEquals(
        json("[{\"key\":\"color\",\"value\":\"brown\"},{\"key\":\"size\",\"value\":\"large\"}]"),
        pet.at("/labels"));
    assertEquals(
        json("[{\"key\":\"work\",\"value\":{\"street\":\"Main 1\",\"city\":\"Oslo\"}}]"),
        pet.at("/locations"));
    assertEquals(json("{\"street\":\"Elm 2\",\"city\":\"Bergen\"}"), pet.at("/home"));
    assertEquals(json("{\"__typename\":\"Phone\",\"number\":\"555\"}"), pet.at("/contact"));
  }

  @Test
  void theFetcherReceivesAnEqualRecord() {
    ExecutionResult result =
        run("mutation { createPet(input: { pet: %s }) { name } }".formatted(FULL_PET_INPUT));

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    Map<String, String> labels = new LinkedHashMap<>();
    labels.put("color", "brown");
    labels.put("size", "large");
    Pet expected =
        Pet.builder()
            .id(REX)
            .name("Rex")
            .addedAt(Instant.parse("2020-02-29T10:15:30Z"))
            .bornOn(LocalDate.parse("2019-06-01"))
            .species(Species.SPECIES_DOG)
            .tags(List.of("a", "b"))
            .labels(labels)
            .locations(Map.of("work", Location.builder().street("Main 1").city("Oslo").build()))
            .home(Location.builder().street("Elm 2").city("Bergen").build())
            .contact(Phone.builder().number("555").build())
            .lifespan(Duration.ofMinutes(90))
            .avatar(Bytes.of(new byte[] {1, 2, 3}))
            .build();
    assertEquals(CreatePetRequest.builder().pet(expected).build(), created.get());
  }

  @Test
  void theScalarMemberOfAOneofIsSelected() {
    ExecutionResult result =
        run(
            """
            mutation { createPet(input: { pet: { name: "Tom", contact: { email: "tom@example.com" } } }) {
              contact { __typename ... on PetContactEmail { value } }
            } }
            """);

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        json("{\"__typename\":\"PetContactEmail\",\"value\":\"tom@example.com\"}"),
        data(result).at("/createPet/contact"));
    assertEquals("tom@example.com", created.get().pet().email());
  }

  @Test
  void aRecursiveInputReadsEveryLevel() {
    ExecutionResult result =
        run(
            """
            mutation { categoryOf(input: { category: {
              name: "dogs" parent: { name: "animals" parent: { name: "life" } } } }) {
              name parent { name parent { name parent { name } } }
            } }
            """);

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        json(
            "{\"name\":\"dogs\",\"parent\":{\"name\":\"animals\","
                + "\"parent\":{\"name\":\"life\",\"parent\":null}}}"),
        data(result).at("/categoryOf"));
    Category life = Category.builder().name("life").build();
    Category animals = Category.builder().name("animals").parent(life).build();
    assertEquals(Category.builder().name("dogs").parent(animals).build(), created.get().category());
  }

  @Test
  void anRpcRequestTypeIsAnArgumentWithoutADeclaration() {
    ExecutionResult result =
        run(
            """
            mutation { rename(input: { id: "00000000-0000-0000-0000-000000000001", name: "Max" }) {
              id name
            } }
            """);

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        json("{\"id\":\"00000000-0000-0000-0000-000000000001\",\"name\":\"Max\"}"),
        data(result).at("/rename"));
    assertEquals(RenamePetRequest.builder().id(REX).name("Max").build(), renamed.get());
  }

  // --- failures ---

  @Test
  void anInvalidUuidInANestedInputIsAnErrorNamingThePathAndNoData() {
    ExecutionResult result =
        run("mutation { createPet(input: { pet: { id: \"nope\", name: \"Rex\" } }) { name } }");

    assertEquals(1, result.getErrors().size(), result.getErrors().toString());
    GraphQLError error = result.getErrors().get(0);
    assertTrue(error.getMessage().contains("input.pet.id"), error.getMessage());
    assertTrue(data(result).at("/createPet").isNull(), "no data for the field");
    assertNull(created.get());
  }

  @Test
  void aOneofInputWithTwoMembersSetIsRejectedBeforeTheFetcherRuns() {
    ExecutionResult result =
        run(
            """
            mutation { createPet(input: { pet: { name: "Rex", contact: {
              phone: { number: "555" }, email: "rex@example.com" } } }) { name } }
            """);

    assertFalse(result.getErrors().isEmpty());
    assertEquals(0, fetches.get(), "validation rejects it before any fetcher");
    assertTrue(
        result.getErrors().get(0).getMessage().contains("Exactly one key must be specified"),
        result.getErrors().get(0).getMessage());
  }
}
