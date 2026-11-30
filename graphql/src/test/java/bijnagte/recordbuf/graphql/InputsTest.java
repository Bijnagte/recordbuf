package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.json.FormatDeserializer;
import bijnagte.recordbuf.json.FormatSerializer;
import bijnagte.recordbuf.json.JavaTimeTemporal;
import bijnagte.recordbuf.json.JsonOneof;
import bijnagte.recordbuf.runtime.validation.ViolationCollector;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.GraphQLError;
import graphql.GraphqlErrorException;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@link Inputs} against real queries: an input type written the way the generator writes one
 * (KTD5), a record annotated the way generated records are, and a fetcher that reads its argument
 * with one call.
 */
class InputsTest {

  private static final String SDL =
      """
      type Query {
        ping(input: PingInput): String
        probe: String
      }
      type Mutation {
        savePet(input: PetInput!): String
        maybePet(input: PetInput): String
        strict(input: StrictInput!): String
        register(input: RegistryInput): String
      }
      enum Kind { KIND_UNSPECIFIED DOG CAT }
      input PetInput {
        name: String
        kind: Kind
        ownerId: String
        born: Date
        seenAt: DateTime
        offsetAt: DateTime
        weight: Long
        tags: [String!]
        labels: [PetLabelsEntryInput!]
        others: [AddressInput!]
        contact: PetContactInput
        meta: JSON
      }
      input PetLabelsEntryInput @recordbufMapEntry { key: String! value: Int }
      input PetContactInput @oneOf { email: String address: AddressInput }
      input AddressInput { street: String city: String }
      input RegistryInput {
        byCode: [RegistryByCodeEntryInput!]
        byKind: [RegistryByKindEntryInput!]
      }
      input RegistryByCodeEntryInput @recordbufMapEntry { key: Int! value: AddressInput }
      input RegistryByKindEntryInput @recordbufMapEntry { key: Kind! value: AddressInput }
      input StrictInput { code: String! }
      input PingInput { _: Boolean }
      """;

  private static final String REGISTER =
      "mutation($input: RegistryInput) { register(input: $input) }";

  private static final String SAVE = "mutation($input: PetInput!) { savePet(input: $input) }";

  private static final AtomicReference<@Nullable Object> SEEN = new AtomicReference<>();

  private static final AtomicReference<@Nullable RuntimeException> PROBED = new AtomicReference<>();

  private static final GraphQLSchema SCHEMA =
      new SchemaGenerator()
          .makeExecutableSchema(
              TestGraphQl.registry(SDL),
              RecordbufGraphQl.configure(RuntimeWiring.newRuntimeWiring())
                  .type("Kind", type -> type.enumValues(name -> Kind.valueOf(name)))
                  .type(
                      "Query",
                      type ->
                          type.dataFetcher("ping", env -> remember(env, "input", Ping.class))
                              .dataFetcher("probe", InputsTest::probeAnUndeclaredArgument))
                  .type(
                      "Mutation",
                      type ->
                          type.dataFetcher("savePet", env -> remember(env, "input", Pet.class))
                              .dataFetcher("maybePet", env -> remember(env, "input", Pet.class))
                              .dataFetcher("strict", env -> "strict")
                              .dataFetcher(
                                  "register", env -> remember(env, "input", Registry.class)))
                  .build());

  private static final GraphQL GRAPHQL = GraphQL.newGraphQL(SCHEMA).build();

  private static final UUID OWNER = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

  @BeforeEach
  void forgetTheLastRead() {
    SEEN.set(null);
    PROBED.set(null);
  }

  private static String probeAnUndeclaredArgument(DataFetchingEnvironment env) {
    try {
      Inputs.argument(env, "missing", Ping.class);
    } catch (RuntimeException e) {
      PROBED.set(e);
    }
    return "probed";
  }

  private static String remember(DataFetchingEnvironment env, String name, Class<?> type) {
    SEEN.set(Inputs.argument(env, name, type));
    return "ok";
  }

  private static ExecutionResult run(String query, Map<String, Object> variables) {
    return GRAPHQL.execute(
        ExecutionInput.newExecutionInput().query(query).variables(variables).build());
  }

  private static ExecutionResult save(Map<String, Object> input) {
    return run(SAVE, Map.of("input", input));
  }

  private static Pet saved(Map<String, Object> input) {
    ExecutionResult result = save(input);
    assertTrue(result.getErrors().isEmpty(), () -> result.getErrors().toString());
    return assertInstanceOf(Pet.class, SEEN.get());
  }

  private static Pet defaults() {
    return new Pet(
        "",
        Kind.KIND_UNSPECIFIED,
        null,
        null,
        null,
        null,
        0L,
        List.of(),
        Map.of(),
        List.of(),
        null,
        null);
  }

  private static Map<String, Object> mapOf(Object... keysAndValues) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < keysAndValues.length; i += 2) {
      map.put((String) keysAndValues[i], keysAndValues[i + 1]);
    }
    return map;
  }

  private static GraphQLError onlyError(ExecutionResult result) {
    assertEquals(1, result.getErrors().size(), () -> result.getErrors().toString());
    return result.getErrors().get(0);
  }

  @Test
  void aNestedInputReadsIntoAnEqualRecord() {
    JsonNode meta = TestGraphQl.json("{\"k\": [1, true]}");

    Pet pet =
        saved(
            mapOf(
                "name",
                "rex",
                "kind",
                "DOG",
                "ownerId",
                OWNER.toString(),
                "born",
                "2020-02-29",
                "seenAt",
                "2020-02-29T10:00:00Z",
                "offsetAt",
                "2020-02-29T10:00:00Z",
                "weight",
                9007199254740993L,
                "tags",
                List.of("a", "b"),
                "labels",
                List.of(mapOf("key", "x", "value", 1)),
                "others",
                List.of(mapOf("street", "2 Side", "city", "Bergen")),
                "contact",
                mapOf("address", mapOf("street", "1 Main", "city", "Oslo")),
                "meta",
                Map.of("k", List.of(1, true))));

    assertEquals(
        new Pet(
            "rex",
            Kind.DOG,
            OWNER,
            LocalDate.of(2020, 2, 29),
            Instant.parse("2020-02-29T10:00:00Z"),
            OffsetDateTime.parse("2020-02-29T10:00:00Z"),
            9007199254740993L,
            List.of("a", "b"),
            Map.of("x", 1),
            List.of(new Address("2 Side", "Bergen")),
            new Address("1 Main", "Oslo"),
            (ObjectNode) meta),
        pet);
  }

  @Test
  void omittedFieldsGiveTheDefaultsAndAnOmittedListIsEmpty() {
    assertEquals(defaults(), saved(Map.of()));
  }

  @Test
  void anExplicitNullOnAnUnconstrainedFieldGivesTheDefault() {
    Map<String, Object> nulls = new HashMap<>();
    for (String field :
        List.of(
            "name",
            "kind",
            "ownerId",
            "born",
            "seenAt",
            "offsetAt",
            "weight",
            "tags",
            "labels",
            "others",
            "contact",
            "meta")) {
      nulls.put(field, null);
    }

    assertEquals(defaults(), saved(nulls));
  }

  @Test
  void aOneOfScalarMemberSelectsThatCase() {
    Pet pet = saved(Map.of("contact", Map.of("email", "a@b.c")));

    assertEquals(new EmailValue("a@b.c"), pet.contact());
  }

  @Test
  void aOneOfMessageMemberSelectsThatCase() {
    Pet pet = saved(Map.of("contact", Map.of("address", Map.of("street", "1 Main"))));

    assertEquals(new Address("1 Main", ""), pet.contact());
  }

  @Test
  void aMapEntryListBecomesAMapAndTheLaterDuplicateKeyWins() {
    Pet pet =
        saved(
            Map.of(
                "labels",
                List.of(
                    mapOf("key", "x", "value", 1),
                    mapOf("key", "y", "value", 2),
                    mapOf("key", "x", "value", 3))));

    assertEquals(Map.of("x", 3, "y", 2), pet.labels());
  }

  @Test
  void aDateTimeWithAnOffsetReadsIntoAnInstantFieldAsTheSameInstant() {
    Pet pet = saved(Map.of("seenAt", "2020-02-29T12:00:00+02:00"));

    assertEquals(Instant.parse("2020-02-29T10:00:00Z"), pet.seenAt());
  }

  @Test
  void aDateTimeWithAnOffsetKeepsItsOffsetInAnOffsetDateTimeField() {
    Pet pet = saved(Map.of("offsetAt", "2020-02-29T12:00:00+02:00"));

    OffsetDateTime read = Objects.requireNonNull(pet.offsetAt());
    assertEquals(OffsetDateTime.parse("2020-02-29T12:00:00+02:00"), read);
    assertEquals("+02:00", read.getOffset().getId());
  }

  @Test
  void aJsonInputReadsIntoTheRecordsNodeType() {
    Pet pet = saved(Map.of("meta", Map.of("a", List.of(1, Map.of("b", "c")), "n", 2.5)));

    assertEquals(TestGraphQl.json("{\"a\": [1, {\"b\": \"c\"}], \"n\": 2.5}"), pet.meta());
  }

  @Test
  void aJsonInputOfTheWrongShapeFailsNamingThePath() {
    ExecutionResult result = save(Map.of("meta", List.of(1)));

    assertTrue(
        onlyError(result).getMessage().contains("input.meta:"), result.getErrors().toString());
  }

  @Test
  void aMalformedUuidIsAGraphQlErrorNamingTheInputPath() {
    ExecutionResult result = save(Map.of("name", "rex", "ownerId", "not-a-uuid"));

    GraphQLError error = onlyError(result);
    assertTrue(error.getMessage().contains("input.ownerId:"), error.getMessage());
    assertEquals(List.of("savePet"), error.getPath());
    assertFalse(Objects.requireNonNull(error.getLocations()).isEmpty());
    assertEquals(
        List.of("input.ownerId"), Objects.requireNonNull(error.getExtensions()).get("inputPaths"));
    assertNull(SEEN.get());
  }

  @Test
  void aPathInsideAListNamesTheElement() {
    ExecutionResult result =
        save(Map.of("others", List.of(Map.of("street", "ok"), Map.of("city", "no street"))));

    assertTrue(
        onlyError(result).getMessage().contains("input.others[1].street:"),
        result.getErrors().toString());
  }

  @Test
  void aNotNullFieldSentAsNullIsRejectedByGraphQlBeforeTheRead() {
    Map<String, Object> input = new HashMap<>();
    input.put("code", null);

    ExecutionResult result =
        run("mutation($input: StrictInput!) { strict(input: $input) }", Map.of("input", input));

    assertEquals(1, result.getErrors().size());
    assertEquals("ValidationError", result.getErrors().get(0).getErrorType().toString());
  }

  @Test
  void aFailureInsideAOneofMemberIsPathedFromTheRecordsJsonShapeWithoutTheOneofSegment() {
    ExecutionResult result = save(Map.of("contact", Map.of("address", Map.of("city", "Oslo"))));

    // The path comes from Jackson after the oneof was flattened: the member sits directly under
    // the parent, so the input's own "contact" segment is not in it.
    GraphQLError error = onlyError(result);
    assertTrue(error.getMessage().contains("input.address.street:"), error.getMessage());
    assertNull(SEEN.get());
  }

  @Test
  void aMapWithAnIntKeyAndAnEnumKeyReadsMessageValuesIntoAnEqualRecord() {
    ExecutionResult result =
        run(
            REGISTER,
            Map.of(
                "input",
                mapOf(
                    "byCode",
                    List.of(
                        mapOf("key", 1, "value", mapOf("street", "1 Main")),
                        mapOf("key", 2, "value", mapOf("street", "2 Side", "city", "Bergen"))),
                    "byKind",
                    List.of(mapOf("key", "CAT", "value", mapOf("street", "3 Park"))))));

    assertTrue(result.getErrors().isEmpty(), () -> result.getErrors().toString());
    assertEquals(
        new Registry(
            Map.of(1, new Address("1 Main", ""), 2, new Address("2 Side", "Bergen")),
            Map.of(Kind.CAT, new Address("3 Park", ""))),
        SEEN.get());
  }

  @Test
  void aMapEntryWithoutAValueFailsNamingTheEntryValuePath() {
    ExecutionResult result =
        run(REGISTER, Map.of("input", Map.of("byCode", List.of(Map.of("key", 1)))));

    GraphQLError error = onlyError(result);
    assertTrue(error.getMessage().contains("input.byCode[0].value:"), error.getMessage());
    assertEquals(
        List.of("input.byCode[0].value"),
        Objects.requireNonNull(error.getExtensions()).get("inputPaths"));
    assertNull(SEEN.get());
  }

  @Test
  void aMapEntryWithANullValueFailsInsteadOfStoringANull() {
    Map<String, Object> entry = new HashMap<>();
    entry.put("key", 1);
    entry.put("value", null);

    ExecutionResult result = run(REGISTER, Map.of("input", Map.of("byCode", List.of(entry))));

    assertTrue(
        onlyError(result).getMessage().contains("input.byCode[0].value: a map value is required"),
        result.getErrors().toString());
    assertNull(SEEN.get());
  }

  @Test
  void aReadFailureWithoutAPropertyPathNamesTheInputRoot() {
    GraphQLInputObjectType type = (GraphQLInputObjectType) SCHEMA.getType("PetInput");

    GraphqlErrorException e =
        assertThrows(
            GraphqlErrorException.class,
            () -> Inputs.read(Map.of("name", "rex"), Objects.requireNonNull(type), Integer.class));

    assertTrue(Objects.requireNonNull(e.getMessage()).startsWith("input: "), e.getMessage());
    assertEquals(List.of("input"), Objects.requireNonNull(e.getExtensions()).get("inputPaths"));
  }

  @Test
  void anUndeclaredArgumentNameIsAnIllegalArgument() {
    ExecutionResult result = run("{ probe }", Map.of());

    assertTrue(result.getErrors().isEmpty(), () -> result.getErrors().toString());
    IllegalArgumentException e = assertInstanceOf(IllegalArgumentException.class, PROBED.get());
    assertEquals("field probe declares no argument missing", e.getMessage());
  }

  @Test
  void theEmptyInputPlaceholderIsIgnored() {
    ExecutionResult result = run("{ ping(input: {_: true}) }", Map.of());

    assertTrue(result.getErrors().isEmpty(), () -> result.getErrors().toString());
    assertEquals(new Ping(), SEEN.get());
  }

  @Test
  void anOmittedArgumentReadsAsNull() {
    ExecutionResult result = run("mutation { maybePet }", Map.of());

    assertTrue(result.getErrors().isEmpty(), () -> result.getErrors().toString());
    assertNull(SEEN.get());
  }

  @Test
  void readFollowsAnInputTypeWithoutADataFetchingEnvironment() {
    GraphQLInputObjectType type = (GraphQLInputObjectType) SCHEMA.getType("PetInput");

    Pet pet =
        Inputs.read(
            Map.of(
                "kind",
                "CAT",
                "contact",
                Map.of("email", "a@b.c"),
                "born",
                LocalDate.of(2021, 1, 2)),
            Objects.requireNonNull(type),
            Pet.class);

    assertEquals(Kind.CAT, Objects.requireNonNull(pet).kind());
    assertEquals(new EmailValue("a@b.c"), pet.contact());
    assertEquals(LocalDate.of(2021, 1, 2), pet.born());
    assertNull(Inputs.read(null, type, Pet.class));
  }

  @Test
  void readFailureIsAGraphqlErrorExceptionNamingThePathFromInput() {
    GraphQLInputObjectType type = (GraphQLInputObjectType) SCHEMA.getType("PetInput");

    GraphqlErrorException e =
        assertThrows(
            GraphqlErrorException.class,
            () -> Inputs.read(Map.of("ownerId", "nope"), Objects.requireNonNull(type), Pet.class));

    assertTrue(Objects.requireNonNull(e.getMessage()).startsWith("input.ownerId:"), e.getMessage());
  }

  /** A record annotated the way a generated one is. */
  @NullUnmarked
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record Pet(
      @JsonProperty("name") String name,
      @JsonProperty("kind") Kind kind,
      @JsonProperty("ownerId")
          @JsonSerialize(using = FormatSerializer.class, contentUsing = FormatSerializer.class)
          @JsonDeserialize(
              using = FormatDeserializer.class,
              contentUsing = FormatDeserializer.class)
          @Nullable UUID ownerId,
      @JsonProperty("born")
          @JsonSerialize(using = FormatSerializer.class, contentUsing = FormatSerializer.class)
          @JsonDeserialize(
              using = FormatDeserializer.class,
              contentUsing = FormatDeserializer.class)
          @Nullable LocalDate born,
      @JsonProperty("seenAt")
          @JsonSerialize(
              using = JavaTimeTemporal.InstantIsoSerializer.class,
              contentUsing = JavaTimeTemporal.InstantIsoSerializer.class)
          @JsonDeserialize(
              using = JavaTimeTemporal.InstantIsoDeserializer.class,
              contentUsing = JavaTimeTemporal.InstantIsoDeserializer.class)
          @Nullable Instant seenAt,
      @JsonProperty("offsetAt")
          @JsonSerialize(using = FormatSerializer.class, contentUsing = FormatSerializer.class)
          @JsonDeserialize(
              using = FormatDeserializer.class,
              contentUsing = FormatDeserializer.class)
          @Nullable OffsetDateTime offsetAt,
      @JsonProperty("weight") @JsonSetter(nulls = Nulls.AS_EMPTY) long weight,
      @JsonProperty("tags") List<String> tags,
      @JsonProperty("labels") Map<String, Integer> labels,
      @JsonProperty("others") List<Address> others,
      @JsonIgnore @JsonProperty("contact$") @Nullable Contact contact,
      @JsonProperty("meta") @Nullable ObjectNode meta) {

    Pet {
      name = name == null ? "" : name;
      kind = kind == null ? Kind.KIND_UNSPECIFIED : kind;
      tags = tags == null ? List.of() : tags;
      labels = labels == null ? Map.of() : labels;
      others = others == null ? List.of() : others;
    }

    @JsonCreator
    static Pet fromJson(
        @JsonProperty("name") @Nullable String name,
        @JsonProperty("kind") @Nullable Kind kind,
        @JsonProperty("ownerId") @Nullable UUID ownerId,
        @JsonProperty("born") @Nullable LocalDate born,
        @JsonProperty("seenAt") @Nullable Instant seenAt,
        @JsonProperty("offsetAt") @Nullable OffsetDateTime offsetAt,
        @JsonProperty("weight") long weight,
        @JsonProperty("tags") @Nullable List<String> tags,
        @JsonProperty("labels") @Nullable Map<String, Integer> labels,
        @JsonProperty("others") @Nullable List<Address> others,
        @JsonProperty("contact") @Nullable String contactType,
        @JsonProperty("email") @Nullable String email,
        @JsonProperty("address") @Nullable Address address,
        @JsonProperty("meta") @Nullable ObjectNode meta) {
      Contact contact =
          switch (JsonOneof.select(
              "contact", contactType, List.of("email", "address"), email, address)) {
            case 0 -> new EmailValue(Objects.requireNonNull(email));
            case 1 -> Objects.requireNonNull(address);
            default -> null;
          };
      return new Pet(
          name, kind, ownerId, born, seenAt, offsetAt, weight, tags, labels, others, contact, meta);
    }
  }

  enum Kind {
    KIND_UNSPECIFIED,
    DOG,
    CAT
  }

  sealed interface Contact permits EmailValue, Address {}

  record EmailValue(@JsonProperty("email") String value) implements Contact {}

  /** Its {@code street} is required, which the nullable input field cannot say. */
  @NullUnmarked
  record Address(@JsonProperty("street") String street, @JsonProperty("city") String city)
      implements Contact {

    Address {
      if (street == null) {
        throw ViolationCollector.notNull(null, Address.class, "street").toException();
      }
      city = city == null ? "" : city;
    }

    @JsonCreator
    static Address fromJson(
        @JsonProperty("street") @Nullable String street,
        @JsonProperty("city") @Nullable String city) {
      return new Address(street, city);
    }
  }

  /** Maps of message values under a number key and an enum key. */
  @NullUnmarked
  record Registry(
      @JsonProperty("byCode") Map<Integer, Address> byCode,
      @JsonProperty("byKind") Map<Kind, Address> byKind) {

    Registry {
      byCode = byCode == null ? Map.of() : byCode;
      byKind = byKind == null ? Map.of() : byKind;
    }
  }

  /** A message with no fields. */
  record Ping() {}
}
