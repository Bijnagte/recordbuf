package bijnagte.recordbuf.plugin.core;

import static bijnagte.recordbuf.plugin.core.ViewSchemas.SHOP;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.compileAndRun;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.field;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.flat;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.generate;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.message;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.messageField;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.oneLine;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.shop;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.view;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.withOneof;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import recordbuf.FieldConstraints;
import recordbuf.RecordbufOptions;

/**
 * U5 of the message view composition plan: a composite's Jackson JSON is flat (R16, KTD6). Every
 * leaf of its view tree is a property of the composite, written through the flat accessor with the
 * leaf's own Jackson annotations, and read back by the composite's creator, which builds each view
 * through its builder: a not_null view always, a nullable one when any of its properties is
 * present. A view oneof is written through its discriminator and per-member getters (R35, AE8).
 * Only the composite keeps unknown properties (R34).
 */
@SuppressWarnings("BadImport")
class CompositeJsonTest {

  private static final String TIMESTAMP = "google/protobuf/timestamp.proto";

  /**
   * The shop file plus {@code Dog}/{@code Cat}, the view {@code Animal} with the identity oneof
   * {@code kind { Dog dog; Cat cat; }}, {@code Adoption} (requires {@code PetId} and {@code
   * Animal}), the view {@code Stamp} (a {@code java.util.UUID} leaf and a {@code Timestamp} leaf)
   * with {@code Stamped}, and the view {@code Badge} (a {@code not_null} leaf) with {@code Badged},
   * which flattens it as a nullable field, and {@code Certified}, which requires it, and the view
   * {@code Token} (one nullable UUID leaf), required by the view {@code TokenRef}, required by
   * {@code Tokened}.
   */
  private static FileDescriptorProto zoo() {
    DescriptorProto.Builder animal =
        withOneof(
            view("Animal", field("name", 1, Type.TYPE_STRING)),
            "kind",
            messageField("dog", 2, "Dog"),
            messageField("cat", 3, "Cat"));
    return shop().toBuilder()
        .addDependency(TIMESTAMP)
        .addMessageType(message("Dog", field("breed", 1, Type.TYPE_STRING)))
        .addMessageType(message("Cat", field("lives", 1, Type.TYPE_INT32)))
        .addMessageType(animal)
        .addMessageType(
            message(
                "Adoption", flat("pet_id", 1, "PetId", true), flat("animal", 2, "Animal", true)))
        .addMessageType(
            view(
                "Stamp",
                field("ref", 1, Type.TYPE_STRING)
                    .setOptions(
                        FieldOptions.newBuilder()
                            .setExtension(RecordbufOptions.javaType, "java.util.UUID")),
                field("at", 2, Type.TYPE_MESSAGE).setTypeName(".google.protobuf.Timestamp")))
        .addMessageType(
            message("Stamped", flat("stamp", 1, "Stamp", true), field("note", 2, Type.TYPE_STRING)))
        .addMessageType(
            view(
                "Badge",
                field("code", 1, Type.TYPE_STRING)
                    .setOptions(
                        FieldOptions.newBuilder()
                            .setExtension(
                                RecordbufOptions.constraints,
                                FieldConstraints.newBuilder().setNotNull(true).build())),
                field("level", 2, Type.TYPE_INT32)))
        .addMessageType(
            message(
                "Badged", flat("badge", 1, "Badge", false), field("other", 2, Type.TYPE_STRING)))
        .addMessageType(message("Certified", flat("badge", 1, "Badge", true)))
        .addMessageType(
            view(
                "Token",
                field("ref", 1, Type.TYPE_STRING)
                    .setOptions(
                        FieldOptions.newBuilder()
                            .setExtension(RecordbufOptions.javaType, "java.util.UUID"))))
        .addMessageType(view("TokenRef", flat("token", 1, "Token", true)))
        .addMessageType(
            message(
                "Tokened",
                flat("token_ref", 1, "TokenRef", true),
                field("note", 2, Type.TYPE_STRING)))
        .build();
  }

  private static FileDescriptorProto timestamp() {
    return FileDescriptorProto.newBuilder()
        .setName(TIMESTAMP)
        .setPackage("google.protobuf")
        .setSyntax("proto3")
        .addMessageType(DescriptorProto.newBuilder().setName("Timestamp"))
        .build();
  }

  private static Map<String, String> generateZoo(String parameter) {
    return generate(parameter, List.of(timestamp(), zoo()), SHOP);
  }

  private static String record(Map<String, String> sources, String name) {
    String source = sources.get("shop/" + name + ".java");
    assertNotNull(source, "no " + name + " in " + sources.keySet());
    return oneLine(source);
  }

  // --- the emitted surface ---

  @Test
  void viewComponentsAreIgnoredAndTheFlatAccessorsCarryTheLeafProperties() {
    String pet = record(generateZoo("avro=off"), "Pet");

    assertTrue(pet.contains("@JsonIgnore @NotNull PetId petId,"), pet);
    assertTrue(pet.contains("@JsonIgnore @Nullable PetMetadata metadata,"), pet);
    assertTrue(
        pet.contains(
            "@Override @JsonProperty(\"name\") public String name() { return data.name();"),
        pet);
    assertTrue(
        pet.contains(
            "@JsonProperty(\"addedAt\") @Nullable public Long addedAt() { return metadata == null"),
        pet);
  }

  @Test
  void theCreatorTakesTheFlatLeavesAndNoViewHolderOrCarrier() {
    String pet = record(generateZoo("avro=off"), "Pet");

    assertTrue(
        pet.contains(
            "public static Pet fromJson( @JsonProperty(\"id\") @Nullable String id,"
                + " @JsonProperty(\"name\") @Nullable String name,"
                + " @JsonProperty(\"legs\") @Nullable Integer legs,"
                + " @JsonProperty(\"kind\") @Discriminator({\"sku\", \"tagNumber\"})"
                + " @Nullable String kindType,"
                + " @JsonProperty(\"sku\") @Nullable String sku,"
                + " @JsonProperty(\"tagNumber\") @Nullable Integer tagNumber,"
                + " @JsonProperty(\"addedAt\") @Nullable Long addedAt,"
                + " @JsonProperty(\"version\") @Nullable Long version) {"),
        pet);
    assertFalse(pet.contains("@JsonProperty(\"petId\")"), pet);
    assertFalse(pet.contains("@JsonProperty(\"data\")"), pet);
  }

  @Test
  void aJavaTypeAndATimestampLeafCarryTheViewsSerializers() {
    String stamped = record(generateZoo("avro=off"), "Stamped");

    assertTrue(
        stamped.contains(
            "@Override @JsonProperty(\"ref\") @JsonSerialize(using = FormatSerializer.class,"
                + " contentUsing = FormatSerializer.class) @JsonDeserialize(using ="
                + " FormatDeserializer.class, contentUsing = FormatDeserializer.class) @Nullable"
                + " public UUID ref()"),
        stamped);
    assertTrue(
        stamped.contains(
            "@JsonProperty(\"at\") @JsonSerialize( using = JavaTimeTemporal.InstantIsoSerializer"),
        stamped);
  }

  @Test
  void micronautSerdeKeepsTheExtrasCreatorParameterAndDropsTheSerializers() {
    String pet = record(generateZoo("avro=off,micronaut_serde=on"), "Pet");
    String stamped = record(generateZoo("avro=off,micronaut_serde=on"), "Stamped");

    assertTrue(
        pet.contains(
            "@JsonProperty(\"version\") @Nullable Long version,"
                + " @JsonAnySetter @Nullable Map<String, JsonNode> jsonExtras) {"),
        pet);
    assertTrue(pet.contains("@JsonIgnore @NotNull PetId petId,"), pet);
    assertTrue(pet.contains("@JsonProperty(\"sku\") @Nullable public String sku()"), pet);
    assertFalse(stamped.contains("JsonSerialize"), stamped);
    assertTrue(stamped.contains("@JsonProperty(\"ref\") @Nullable public UUID ref()"), stamped);
  }

  @Test
  void aMessageWithoutFlattenedFieldsKeepsItsJsonSurface() {
    String data = record(generateZoo("avro=off"), "PetData");

    assertTrue(data.contains("@JsonUnwrapped @JsonProperty(\"kind$\") @Nullable Kind kind,"), data);
    assertTrue(
        data.contains(
            "public static PetData fromJson( @JsonProperty(\"name\") @Nullable String name,"
                + " @JsonProperty(\"legs\") int legs,"),
        data);
  }

  // --- compiled and run ---

  /** Writes and reads composites with plain Jackson and reports what it saw. */
  private static final String DRIVER =
"""
      package e2e;

      import bijnagte.recordbuf.runtime.validation.RecordViolationException;
      import java.time.Instant;
      import java.util.LinkedHashMap;
      import java.util.Map;
      import java.util.UUID;
      import shop.Adoption;
      import shop.Animal;
      import shop.Badged;
      import shop.Certified;
      import shop.Dog;
      import shop.Listing;
      import shop.OrderId;
      import shop.OrderLine;
      import shop.OrderLineId;
      import shop.Pet;
      import shop.PetData;
      import shop.PetId;
      import shop.PetMetadata;
      import shop.Stamp;
      import shop.Stamped;
      import shop.Token;
      import shop.TokenRef;
      import shop.Tokened;
      import tools.jackson.databind.json.JsonMapper;

      public final class Driver {
        private Driver() {}

        private static final JsonMapper JSON = JsonMapper.builder().build();

        private static String failure(Runnable read) {
          try {
            read.run();
            return "read";
          } catch (RuntimeException e) {
            Throwable cause = e;
            while (cause.getCause() != null && !(cause instanceof RecordViolationException)) {
              cause = cause.getCause();
            }
            return cause.getClass().getSimpleName() + ": " + cause.getMessage();
          }
        }

        public static Map<String, Object> run() throws Exception {
          Map<String, Object> out = new LinkedHashMap<>();
          PetData data =
              PetData.builder().name("Rex").legs(4).kind(new PetData.Kind.SkuValue("S-1")).build();
          Pet pet =
              Pet.builder()
                  .petId(PetId.builder().id("p1").build())
                  .data(data)
                  .metadata(PetMetadata.builder().addedAt(7L).version(2L).build())
                  .build();
          String petJson = JSON.writeValueAsString(pet);
          out.put("ae3Json", petJson);
          out.put("ae3RoundTrips", JSON.readValue(petJson, Pet.class).equals(pet));

          Pet noMetadata = pet.toBuilder().metadata(null).build();
          String noMetadataJson = JSON.writeValueAsString(noMetadata);
          out.put("dataJson", JSON.writeValueAsString(data));
          out.put("noMetadataJson", noMetadataJson);
          Pet noMetadataBack = JSON.readValue(noMetadataJson, Pet.class);
          out.put("noMetadataReadsNull", String.valueOf(noMetadataBack.metadata()));
          out.put("noMetadataRoundTrips", noMetadataBack.equals(noMetadata));

          Pet emptyMetadata = pet.toBuilder().metadata(PetMetadata.builder().build()).build();
          out.put("emptyMetadataJson", JSON.writeValueAsString(emptyMetadata));

          out.put(
              "missingPetId",
              JSON.readValue("{\\"name\\":\\"Rex\\"}", Pet.class)
                  .petId()
                  .equals(PetId.builder().build()));

          Pet unknown =
              JSON.readValue("{\\"id\\":\\"p1\\",\\"extra\\":42,\\"name\\":\\"Rex\\"}", Pet.class);
          out.put("unknownExtras", String.valueOf(unknown.jsonExtras()));
          out.put("unknownPetIdExtras", unknown.petId().jsonExtras().size());
          out.put("unknownDataExtras", unknown.data().jsonExtras().size());
          out.put("unknownJson", JSON.writeValueAsString(unknown));

          Animal animal =
              Animal.builder().name("Fido").kind(Dog.builder().breed("lab").build()).build();
          Adoption adoption =
              Adoption.builder().petId(PetId.builder().id("p2").build()).animal(animal).build();
          String adoptionJson = JSON.writeValueAsString(adoption);
          out.put("animalJson", JSON.writeValueAsString(animal));
          out.put("adoptionJson", adoptionJson);
          out.put("adoptionRoundTrips", JSON.readValue(adoptionJson, Adoption.class).equals(adoption));

          Stamp stamp =
              Stamp.builder()
                  .ref(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"))
                  .at(Instant.ofEpochSecond(1_700_000_000L, 5_000_000L))
                  .build();
          Stamped stamped = Stamped.builder().stamp(stamp).note("n").build();
          String stampedJson = JSON.writeValueAsString(stamped);
          out.put("stampJson", JSON.writeValueAsString(stamp));
          out.put("stampedJson", stampedJson);
          out.put("stampedRoundTrips", JSON.readValue(stampedJson, Stamped.class).equals(stamped));
          Tokened emptyToken =
              Tokened.builder()
                  .tokenRef(TokenRef.builder().token(Token.builder().build()).build())
                  .note("n")
                  .build();
          String emptyTokenJson = JSON.writeValueAsString(emptyToken);
          out.put("emptyTokenJson", emptyTokenJson);
          out.put(
              "emptyTokenRoundTrips",
              JSON.readValue(emptyTokenJson, Tokened.class).equals(emptyToken));

          Badged noBadge = JSON.readValue("{\\"other\\":\\"x\\"}", Badged.class);
          out.put("noBadge", String.valueOf(noBadge.badge()));
          out.put(
              "badgeWithoutCode",
              failure(() -> JSON.readValue("{\\"level\\":3}", Badged.class)));
          out.put(
              "certifiedWithoutCode",
              failure(() -> JSON.readValue("{}", Certified.class)));
          out.put(
              "badgeLevel",
              JSON.readValue("{\\"code\\":\\"c\\",\\"level\\":3}", Badged.class).badge().level());

          Listing titled = JSON.readValue("{\\"title\\":\\"t\\"}", Listing.class);
          out.put("listingMetadata", String.valueOf(titled.summary().metadata()));
          Listing added = JSON.readValue("{\\"addedAt\\":5,\\"title\\":\\"t\\"}", Listing.class);
          out.put("listingAddedAt", added.addedAt());

          OrderLine line = OrderLine.builder().order("o1").line(2).quantity(5).build();
          String lineJson = JSON.writeValueAsString(line);
          out.put("lineJson", lineJson);
          out.put("lineRoundTrips", JSON.readValue(lineJson, OrderLine.class).equals(line));
          OrderLine lineWithoutOrder =
              JSON.readValue("{\\"line\\":2,\\"quantity\\":5}", OrderLine.class);
          out.put(
              "lineWithoutOrder",
              lineWithoutOrder.equals(
                  OrderLine.builder()
                      .orderLineId(
                          OrderLineId.builder().orderId(OrderId.builder().build()).line(2).build())
                      .quantity(5)
                      .build()));
          return out;
        }
      }
""";

  private static Map<?, ?> run(String parameter) throws Exception {
    return compileAndRun(generateZoo(parameter), DRIVER);
  }

  @Test
  void compositesWriteAndReadFlatJackson() throws Exception {
    assertFlatJackson(run("avro=off"));
  }

  /**
   * The Serde shape cannot run under Micronaut Serialization here (it is not on this module's
   * classpath; the Micronaut sample runs it), so it is read and written with plain Jackson, which
   * must see the same JSON.
   */
  @Test
  void theMicronautSerdeShapeWritesAndReadsTheSameJson() throws Exception {
    assertFlatJackson(run("avro=off,micronaut_serde=on"));
  }

  private static String text(Map<?, ?> out, String key) {
    return String.valueOf(Objects.requireNonNull(out.get(key), key));
  }

  private static void assertFlatJackson(Map<?, ?> out) {
    // AE3: the leaves are top-level properties, and the JSON reads back equal.
    assertEquals(
        "{\"id\":\"p1\",\"name\":\"Rex\",\"legs\":4,\"kind\":\"sku\",\"sku\":\"S-1\","
            + "\"addedAt\":7,\"version\":2}",
        out.get("ae3Json"));
    assertEquals(true, out.get("ae3RoundTrips"));
    // AE8 (wrapper cases): the view's leaves and oneof are written exactly as the view writes them.
    String dataJson = text(out, "dataJson");
    assertEquals("{\"id\":\"p1\"," + dataJson.substring(1), out.get("noMetadataJson"));
    assertEquals("null", out.get("noMetadataReadsNull"));
    assertEquals(true, out.get("noMetadataRoundTrips"));
    assertEquals(
        "{\"id\":\"p1\",\"name\":\"Rex\",\"legs\":4,\"kind\":\"sku\",\"sku\":\"S-1\","
            + "\"addedAt\":0,\"version\":0}",
        out.get("emptyMetadataJson"));
    // A not_null view is always built: with none of its properties present it reads as empty.
    assertEquals(true, out.get("missingPetId"));
    // R34: only the composite keeps an unknown property, and writes it back.
    assertEquals("{extra=42}", out.get("unknownExtras"));
    assertEquals(0, out.get("unknownPetIdExtras"));
    assertEquals(0, out.get("unknownDataExtras"));
    assertEquals(
        "{\"id\":\"p1\",\"name\":\"Rex\",\"legs\":0,\"extra\":42}", out.get("unknownJson"));
    // AE8 (identity cases): the discriminator and the dog member as the view writes them.
    String animalJson = text(out, "animalJson");
    assertEquals("{\"name\":\"Fido\",\"kind\":\"dog\",\"dog\":{\"breed\":\"lab\"}}", animalJson);
    assertEquals("{\"id\":\"p2\"," + animalJson.substring(1), out.get("adoptionJson"));
    assertEquals(true, out.get("adoptionRoundTrips"));
    // A java_type leaf and a Timestamp leaf write the same text as on the view's own JSON.
    String stampJson = text(out, "stampJson");
    assertEquals(
        stampJson.substring(0, stampJson.length() - 1) + ",\"note\":\"n\"}",
        out.get("stampedJson"));
    assertEquals(true, out.get("stampedRoundTrips"));
    // Empty not_null views, nested, write no property and read back present and empty.
    assertEquals("{\"note\":\"n\"}", out.get("emptyTokenJson"));
    assertEquals(true, out.get("emptyTokenRoundTrips"));
    // A nullable view with none of its properties reads as null; a present one checks its leaves.
    assertEquals("null", out.get("noBadge"));
    String badgeWithoutCode = text(out, "badgeWithoutCode");
    assertTrue(badgeWithoutCode.startsWith("RecordViolationException"), badgeWithoutCode);
    assertTrue(badgeWithoutCode.contains("code"), badgeWithoutCode);
    assertEquals(3, out.get("badgeLevel"));
    // An empty not_null view reports its own missing not_null leaf.
    String certifiedWithoutCode = text(out, "certifiedWithoutCode");
    assertTrue(certifiedWithoutCode.startsWith("RecordViolationException"), certifiedWithoutCode);
    assertTrue(certifiedWithoutCode.contains("code"), certifiedWithoutCode);
    // A view of a view: the inner nullable view is present only when one of its leaves is.
    assertEquals("null", out.get("listingMetadata"));
    assertEquals(5L, out.get("listingAddedAt"));
    assertEquals("{\"order\":\"o1\",\"line\":2,\"quantity\":5}", out.get("lineJson"));
    assertEquals(true, out.get("lineRoundTrips"));
    // A nested not_null view with none of its properties reads as empty too.
    assertEquals(true, out.get("lineWithoutOrder"));
  }

  /** The composite's mapper reads the oneof of a view whose own file has no Jackson. */
  @Test
  void aViewWithoutJacksonKeepsAnUnknownMemberOfItsComposite() throws Exception {
    FileDescriptorProto.Builder views =
        FileDescriptorProto.newBuilder()
            .setName("views.proto")
            .setPackage("shop")
            .setSyntax("proto3")
            .addMessageType(withOneof(view("Kinds"), "kind", field("dog", 1, Type.TYPE_STRING)));
    views.getOptionsBuilder().setExtension(RecordbufOptions.jackson, false);
    FileDescriptorProto shop =
        FileDescriptorProto.newBuilder()
            .setName(SHOP)
            .setPackage("shop")
            .setSyntax("proto3")
            .addDependency("views.proto")
            .addMessageType(message("Item", flat("kinds", 1, "Kinds", true)))
            .build();

    Map<?, ?> out =
        compileAndRun(
            generate("avro=off", List.of(views.build(), shop), "views.proto", SHOP),
            """
            package e2e;

            import bijnagte.recordbuf.json.RecordbufJsonModule;
            import java.util.Map;
            import shop.Item;
            import tools.jackson.databind.json.JsonMapper;

            public class Driver {
              public static Map<String, String> run() {
                JsonMapper mapper =
                    JsonMapper.builder()
                        .addModule(RecordbufJsonModule.keepUnknowns(u -> {}))
                        .build();
                Item item = mapper.readValue("{\\"kind\\":\\"fish\\",\\"fish\\":1}", Item.class);
                return Map.of(
                    "json", mapper.writeValueAsString(item),
                    "unknowns", item.unknowns().toString());
              }
            }
            """);

    assertEquals("{\"kind\":\"fish\",\"fish\":1}", out.get("json"));
    assertEquals("[kinds.kind = fish]", out.get("unknowns"));
  }
}
