package bijnagte.recordbuf.fixture.graphql;

import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.data;
import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.SchemaFile;
import bijnagte.recordbuf.fixture.sealed.rec.Cat;
import bijnagte.recordbuf.fixture.sealed.rec.CatPet;
import bijnagte.recordbuf.fixture.sealed.rec.DogPet;
import bijnagte.recordbuf.fixture.sealed.rec.DogPetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.Kennel;
import bijnagte.recordbuf.fixture.sealed.rec.OtherPet;
import bijnagte.recordbuf.fixture.sealed.rec.OtherPetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.Pet;
import bijnagte.recordbuf.fixture.sealed.rec.PetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.PlainPetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.SkuPet;
import bijnagte.recordbuf.fixture.sealed.rec.Visit;
import bijnagte.recordbuf.graphql.DataLoaders;
import bijnagte.recordbuf.graphql.Inputs;
import graphql.ExecutionResult;
import graphql.schema.GraphQLSchema;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.Test;

/** Sealed messages over GraphQL, whose schema has them as any other message. */
class SealedGraphQlTest {

  private static final Map<String, SchemaFile> FILES = GraphQlSchemas.generatedFiles();
  private static final SchemaFile FILE =
      FILES.get("graphql/bijnagte/recordbuf/fixture/sealed/rec/sealed.graphqls");

  private static final String ROOTS =
      """
      type Query { pets: [Pet!]! named: [PetDataView!]! visits: [Visit!]! }
      type Mutation {
        pet(input: PetInput!): Boolean
        kennel(input: KennelInput!): Boolean
        record(input: PetRecordInput!): Boolean
        plain(input: PlainPetRecordInput!): Boolean
        visit(input: VisitInput!): Boolean
      }
      """;

  private static final DogPet DOG = DogPet.builder().name("Rex").breed("Lab").build();
  private static final DogPetRecord RECORD =
      DogPetRecord.builder().id("1").name("Rex").breed("Lab").build();

  private final AtomicReference<Object> read = new AtomicReference<>();
  private final GraphQLSchema schema =
      GraphQlSchemas.build(
          GraphQlSchemas.withDependencies(FILE, FILES),
          ROOTS,
          wiring ->
              wiring
                  .type(
                      "Query",
                      type ->
                          type.dataFetcher(
                                  "pets",
                                  env ->
                                      List.of(
                                          DOG,
                                          SkuPet.builder().name("S").sku("A-1").build(),
                                          OtherPet.builder().name("O").build()))
                              .dataFetcher(
                                  "named",
                                  env ->
                                      List.of(
                                          RECORD,
                                          RECORD.data(),
                                          PlainPetRecord.builder().data(RECORD.data()).build()))
                              .dataFetcher(
                                  "visits",
                                  env ->
                                      List.of(
                                          Visit.builder().petId("1").patient(DOG).build(),
                                          Visit.builder()
                                              .petId("2")
                                              .patient(Cat.builder().build())
                                              .build())))
                  .type(
                      "Mutation",
                      type -> {
                        Map.of(
                                "pet", Pet.class,
                                "kennel", Kennel.class,
                                "record", PetRecord.class,
                                "plain", PlainPetRecord.class,
                                "visit", Visit.class)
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
          true);

  private ExecutionResult run(String query) {
    DataLoaderRegistry loaders =
        DataLoaders.<String, PetRecord>register(
            new DataLoaderRegistry(),
            PetRecord.class,
            ids ->
                CompletableFuture.completedFuture(
                    Map.of(
                        "1", RECORD, "2", OtherPetRecord.builder().id("2").name("O").build())));
    return GraphQlSchemas.execute(schema, loaders, query);
  }

  private void assertData(String expected, String query) {
    ExecutionResult result = run(query);
    assertEquals(List.of(), result.getErrors());
    assertEquals(json(expected), data(result));
  }

  private <T> T read(String field, String input, Class<T> type) {
    ExecutionResult result = run("mutation { " + field + "(input: " + input + ") }");
    assertEquals(List.of(), result.getErrors());
    return type.cast(Objects.requireNonNull(read.get()));
  }

  @Test
  void everyRecordIsOfTheMessagesType() {
    assertData(
        """
        {"pets": [
          {"__typename": "Pet", "name": "Rex", "kind": {"breed": "Lab"}},
          {"__typename": "Pet", "name": "S", "kind": {"value": "A-1"}},
          {"__typename": "Pet", "name": "O", "kind": null}]}
        """,
        "{ pets { __typename name kind { ... on Dog { breed } ... on PetKindSku { value } } } }");
  }

  @Test
  void aViewInterfaceResolvesSealedComposites() {
    assertData(
        """
        {"named": [
          {"__typename": "PetRecord", "name": "Rex"},
          {"__typename": "PetData", "name": "Rex"},
          {"__typename": "PlainPetRecord", "name": "Rex"}]}
        """,
        "{ named { __typename name } }");
  }

  @Test
  void anEdgeAndAUnionReachSealedMessages() {
    assertData(
        """
        {"visits": [
          {"record": {"id": "1", "kind": {"breed": "Lab"}}, "patient": {"name": "Rex"}},
          {"record": {"id": "2", "kind": null}, "patient": {"indoor": false}}]}
        """,
        "{ visits { record { id kind { ... on Dog { breed } } }"
            + " patient { ... on Pet { name } ... on Cat { indoor } } } }");
  }

  @Test
  void aSealedEntityIsFound() {
    assertData(
        "{\"_entities\": [{\"__typename\": \"PetRecord\", \"name\": \"Rex\"}]}",
        "{ _entities(representations: [{__typename: \"PetRecord\", id: \"1\"}])"
            + " { __typename ... on PetRecord { name } } }");
  }

  @Test
  void anInputMakesTheRecordOfItsMember() {
    assertEquals(
        DOG,
        read(
            "pet",
            "{name: \"Rex\", tags: [], mood: SIZE_UNSET, kind: {dog: {breed: \"Lab\", size: SIZE_UNSET,"
                + " tag: \"\", isGood: false}}}",
            Pet.class));
    assertInstanceOf(
        SkuPet.class,
        read("pet", "{name: \"S\", tags: [], mood: SIZE_UNSET, kind: {sku: \"A\"}}", Pet.class));
    assertInstanceOf(
        OtherPet.class, read("pet", "{name: \"O\", tags: [], mood: SIZE_UNSET}", Pet.class));
  }

  @Test
  void anInputInsideOthers() {
    String cat = "{name: \"Tom\", tags: [], mood: SIZE_UNSET, kind: {cat: {indoor: true}}}";

    Kennel kennel =
        read("kennel", "{pets: [" + cat + "], byName: [{key: \"k\", value: " + cat + "}]}", Kennel.class);
    assertTrue(assertInstanceOf(CatPet.class, kennel.pets().getFirst()).indoor());
    assertInstanceOf(CatPet.class, kennel.byName().get("k"));

    String record = "{id: \"1\", name: \"Tom\", kind: {cat: {indoor: true}}}";
    assertEquals(
        Cat.builder().indoor(true).build(), read("record", record, PetRecord.class).kind());
    assertEquals(
        Cat.builder().indoor(true).build(), read("plain", record, PlainPetRecord.class).kind());
    assertInstanceOf(
        CatPet.class,
        read("visit", "{petId: \"1\", patient: {pet: " + cat + "}}", Visit.class).patient());
  }
}
