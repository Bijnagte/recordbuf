package bijnagte.recordbuf.plugin.writer;

import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withEntity;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJavaType;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJsonIgnored;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJsonName;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withRef;
import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.enumField;
import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.enumType;
import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.messageField;
import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.repeated;
import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.scalar;
import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.shopFile;
import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.withJsonOneof;
import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.withMap;
import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.withOneof;
import static bijnagte.recordbuf.plugin.writer.GraphQlFixtures.withOptional;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.graphql.RecordbufGraphQl;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.SourceCodeInfo;
import com.google.protobuf.DescriptorProtos.SourceCodeInfo.Location;
import graphql.language.AstPrinter;
import graphql.language.EnumTypeDefinition;
import graphql.language.FieldDefinition;
import graphql.language.ObjectTypeDefinition;
import graphql.language.TypeName;
import graphql.language.UnionTypeDefinition;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * U3 of the GraphQL bridge plan: the {@code .graphqls} emitted for a file parses with graphql-java,
 * builds into a schema next to the runtime's shared scalars, and has the KTD6/KTD7/R7 shapes.
 */
@SuppressWarnings("BadImport")
class GraphQlSchemaGeneratorTest {

  private static final String FEDERATION_KEY =
      "directive @key(fields: String!, resolvable: Boolean = true) repeatable on OBJECT | INTERFACE\n";

  private static String sdl(FileDescriptorProto target, FileDescriptorProto... files) {
    var all = new FileDescriptorProto[files.length + 1];
    all[0] = target;
    System.arraycopy(files, 0, all, 1, files.length);
    var table = GraphQlFixtures.table(all);
    return GraphQlSchemaGenerator.generate(GraphQlFixtures.load(target, all), table);
  }

  private static String failureOf(FileDescriptorProto target, FileDescriptorProto... files) {
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> sdl(target, files));
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  private static String scalars() {
    try (InputStream stream = RecordbufGraphQl.scalarsSchemaStream()) {
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Parses the SDL next to the runtime's scalars and the federation directive. */
  private static TypeDefinitionRegistry parse(String... sdls) {
    String all =
        scalars()
            + "\n"
            + FEDERATION_KEY
            + String.join("\n", sdls)
            + "\ntype Query { _unused: Boolean }\n";
    return new SchemaParser().parse(new StringReader(all));
  }

  private static ObjectTypeDefinition object(TypeDefinitionRegistry registry, String name) {
    return Objects.requireNonNull(
        registry.getTypeOrNull(name, ObjectTypeDefinition.class), name + " is not an object type");
  }

  private static String fieldType(ObjectTypeDefinition type, String field) {
    return type.getFieldDefinitions().stream()
        .filter(f -> f.getName().equals(field))
        .map(f -> AstPrinter.printAst(f.getType()))
        .findFirst()
        .orElseThrow(() -> new AssertionError(type.getName() + " has no field " + field));
  }

  private static List<String> fieldNames(ObjectTypeDefinition type) {
    return type.getFieldDefinitions().stream().map(FieldDefinition::getName).toList();
  }

  // --- parse and build ---

  @Test
  void theShopSchemaParsesAndBuildsNextToTheRuntimeScalars() {
    String shop = sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile());
    String other = sdl(GraphQlFixtures.otherFile());

    TypeDefinitionRegistry registry = parse(shop, other);

    assertDoesNotThrow(
        () -> new SchemaGenerator().makeExecutableSchema(registry, RuntimeWiring.MOCKED_WIRING));
  }

  @Test
  void theSchemaDeclaresNeitherScalarsNorTheFederationLink() {
    String shop = sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile());

    assertFalse(shop.contains("scalar "), shop);
    assertFalse(shop.contains("@link"), shop);
    assertFalse(shop.contains("extend schema"), shop);
  }

  @Test
  void typesAreWrittenInDeclarationOrderWithEnumsFirst() {
    String shop = sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile());

    int enumAt = shop.indexOf("enum PetStatus");
    int dogAt = shop.indexOf("type Dog ");
    int petAt = shop.indexOf("type Pet ");
    int orderAt = shop.indexOf("type Order ");
    int unionAt = shop.indexOf("union PetKind");
    int entryAt = shop.indexOf("type OrderAttributesEntry");
    assertTrue(0 < enumAt && enumAt < dogAt, shop);
    assertTrue(dogAt < petAt && petAt < orderAt, shop);
    assertTrue(orderAt < unionAt && unionAt < entryAt, shop);
  }

  // --- oneofs (AE1) ---

  @Test
  void aOneofIsAUnionOfItsMessagesAndWrapperTypes() {
    TypeDefinitionRegistry registry =
        parse(
            sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile()),
            sdl(GraphQlFixtures.otherFile()));

    UnionTypeDefinition union = registry.getTypeOrNull("PetKind", UnionTypeDefinition.class);

    assertNotNull(union);
    assertEquals(
        List.of("Dog", "Cat", "Bird", "PetKindSku", "PetKindCondition", "Badge"),
        union.getMemberTypes().stream().map(t -> ((TypeName) t).getName()).toList());
    assertEquals("PetKind", fieldType(object(registry, "Pet"), "kind"));
  }

  @Test
  void aOneofWithJsonOneofNamesItsUnionFieldAfterIt() {
    DescriptorProto.Builder holder =
        withOneof(
            message("Holder"),
            "choice",
            messageField("dog", 1, ".shop.Dog"),
            messageField("cat", 2, ".shop.Cat"));
    withJsonOneof(holder, "choice", "pick");
    FileDescriptorProto file =
        shopFile(
            List.of(),
            message("Dog", stringField("breed", 1)),
            message("Cat", scalar("indoor", 1, Type.TYPE_BOOL)),
            holder);

    ObjectTypeDefinition type = object(parse(sdl(file)), "Holder");

    assertEquals(List.of("pick"), fieldNames(type));
    assertEquals("HolderChoice", fieldType(type, "pick"));
  }

  @Test
  void aOneofWithoutJsonOneofNamesItsUnionFieldAfterTheOneof() {
    DescriptorProto.Builder holder =
        withOneof(
            message("Holder"),
            "choice",
            messageField("dog", 1, ".shop.Dog"),
            messageField("cat", 2, ".shop.Cat"));
    FileDescriptorProto file =
        shopFile(
            List.of(),
            message("Dog", stringField("breed", 1)),
            message("Cat", scalar("indoor", 1, Type.TYPE_BOOL)),
            holder);

    assertEquals(List.of("choice"), fieldNames(object(parse(sdl(file)), "Holder")));
  }

  @Test
  void aScalarCaseIsAWrapperObjectWithASingleValueField() {
    TypeDefinitionRegistry registry =
        parse(
            sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile()),
            sdl(GraphQlFixtures.otherFile()));

    ObjectTypeDefinition sku = object(registry, "PetKindSku");
    ObjectTypeDefinition condition = object(registry, "PetKindCondition");

    assertEquals(List.of("value"), fieldNames(sku));
    assertEquals("String!", fieldType(sku, "value"));
    assertEquals("PetStatus!", fieldType(condition, "value"));
  }

  @Test
  void theSameMessageInTwoCasesWrapsBothCases() {
    DescriptorProto.Builder holder = message("Holder");
    withOneof(
        holder,
        "contact",
        messageField("home", 1, ".other.Badge"),
        messageField("work", 2, ".other.Badge"));
    FileDescriptorProto file = shopFile(List.of(), holder);

    TypeDefinitionRegistry registry =
        parse(sdl(file, GraphQlFixtures.otherFile()), sdl(GraphQlFixtures.otherFile()));

    UnionTypeDefinition union = registry.getTypeOrNull("HolderContact", UnionTypeDefinition.class);
    assertNotNull(union);
    assertEquals(
        List.of("HolderContactHome", "HolderContactWork"),
        union.getMemberTypes().stream().map(t -> ((TypeName) t).getName()).toList());
    assertEquals("Badge!", fieldType(object(registry, "HolderContactHome"), "value"));
  }

  @Test
  void theSameMessageInTwoIdentityCasesFailsGeneration() {
    // Both cases are identity subtypes of the one message, so the Java type does not say which
    // case a value is, and a GraphQL type resolver could not either.
    DescriptorProto.Builder holder = message("Holder");
    withOneof(
        holder,
        "contact",
        messageField("home", 1, ".shop.Address"),
        messageField("work", 2, ".shop.Address"));
    FileDescriptorProto file =
        shopFile(List.of(), message("Address", stringField("street", 1)), holder);

    String failure = failureOf(file);

    assertTrue(failure.contains("shop.Address"), failure);
    assertTrue(failure.contains("identity subtype"), failure);
  }

  @Test
  void aJsonIgnoredCaseIsLeftOutOfTheUnion() {
    DescriptorProto.Builder holder = message("Holder");
    withOneof(
        holder,
        "contact",
        withJsonIgnored(messageField("home", 1, ".shop.Address")),
        messageField("work", 2, ".shop.Address"));
    FileDescriptorProto file =
        shopFile(List.of(), message("Address", stringField("street", 1)), holder);

    TypeDefinitionRegistry registry = parse(sdl(file));

    UnionTypeDefinition union = registry.getTypeOrNull("HolderContact", UnionTypeDefinition.class);
    assertNotNull(union);
    assertEquals(
        List.of("Address"),
        union.getMemberTypes().stream().map(t -> ((TypeName) t).getName()).toList());
  }

  // --- maps ---

  @Test
  void aMapIsANonNullListOfNonNullEntryObjects() {
    TypeDefinitionRegistry registry =
        parse(
            sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile()),
            sdl(GraphQlFixtures.otherFile()));

    ObjectTypeDefinition order = object(registry, "Order");
    ObjectTypeDefinition attributes = object(registry, "OrderAttributesEntry");

    assertEquals("[OrderAttributesEntry!]!", fieldType(order, "attributes"));
    assertEquals("String!", fieldType(attributes, "key"));
    assertEquals("String!", fieldType(attributes, "value"));
  }

  @Test
  void aMapWithMessageValuesHasANullableEntryValue() {
    TypeDefinitionRegistry registry =
        parse(
            sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile()),
            sdl(GraphQlFixtures.otherFile()));

    assertEquals("Cat", fieldType(object(registry, "OrderCatsEntry"), "value"));
  }

  // --- nullability and leaves (R7, KTD7) ---

  @Test
  void nullabilityFollowsProtoPresence() {
    TypeDefinitionRegistry registry =
        parse(
            sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile()),
            sdl(GraphQlFixtures.otherFile()));
    ObjectTypeDefinition pet = object(registry, "Pet");

    assertEquals("String!", fieldType(pet, "displayName"));
    assertEquals("String", fieldType(pet, "nickname"));
    assertEquals("String", fieldType(pet, "id"));
    assertEquals("PetStatus!", fieldType(pet, "status"));
    assertEquals("DateTime", fieldType(pet, "addedAt"));
    assertEquals("[String!]!", fieldType(pet, "tags"));
    assertEquals("[Float!]!", fieldType(object(registry, "Specimen"), "scores"));
  }

  @Test
  void leavesMapPerKtd7() {
    TypeDefinitionRegistry registry =
        parse(
            sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile()),
            sdl(GraphQlFixtures.otherFile()));
    ObjectTypeDefinition pet = object(registry, "Pet");
    ObjectTypeDefinition specimen = object(registry, "Specimen");

    assertEquals("Long!", fieldType(pet, "priceCents"));
    assertEquals("String", fieldType(pet, "id"));
    assertEquals("Int!", fieldType(specimen, "legs"));
    assertEquals("Int", fieldType(specimen, "rating"));
    assertEquals("[String!]", fieldType(specimen, "mask"));
    assertEquals("JSON", fieldType(specimen, "extra"));
    assertEquals("Bytes!", fieldType(specimen, "avatar"));
    assertEquals("Duration", fieldType(specimen, "lifespan"));
  }

  // --- names (AE4) ---

  @Test
  void jsonNameOverridesTheFieldName() {
    TypeDefinitionRegistry registry =
        parse(
            sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile()),
            sdl(GraphQlFixtures.otherFile()));
    ObjectTypeDefinition pet = object(registry, "Pet");

    assertTrue(fieldNames(pet).contains("displayName"));
    assertFalse(fieldNames(pet).contains("name"));
  }

  @Test
  void aJsonIgnoredFieldIsAbsentAndAMessageOfOnlyIgnoredFieldsGetsAPlaceholder() {
    FileDescriptorProto file =
        shopFile(
            List.of(),
            message("Hidden", withJsonIgnored(stringField("secret", 1))),
            message("Mixed", withJsonIgnored(stringField("secret", 1)), stringField("shown", 2)));

    TypeDefinitionRegistry registry = parse(sdl(file));

    assertEquals(List.of("_"), fieldNames(object(registry, "Hidden")));
    assertEquals("Boolean", fieldType(object(registry, "Hidden"), "_"));
    assertEquals(List.of("shown"), fieldNames(object(registry, "Mixed")));
  }

  // --- edges ---

  @Test
  void aRepeatedRefAddsAToManyEdgeRightAfterItsIdField() {
    TypeDefinitionRegistry registry =
        parse(
            sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile()),
            sdl(GraphQlFixtures.otherFile()));
    ObjectTypeDefinition order = object(registry, "Order");

    List<String> names = fieldNames(order);

    assertEquals(names.indexOf("petIds") + 1, names.indexOf("pets"));
    assertEquals("[String!]!", fieldType(order, "petIds"));
    assertEquals("[Pet]!", fieldType(order, "pets"));
  }

  @Test
  void aSingularRefAddsANullableToOneEdge() {
    TypeDefinitionRegistry registry =
        parse(
            sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile()),
            sdl(GraphQlFixtures.otherFile()));
    ObjectTypeDefinition order = object(registry, "Order");

    List<String> names = fieldNames(order);

    assertEquals(names.indexOf("customerId") + 1, names.indexOf("customer"));
    assertEquals("Customer", fieldType(order, "customer"));
  }

  // --- federation ---

  @Test
  void anEntityIsMarkedWithAKeyOnItsJsonName() {
    String shop = sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile());

    assertTrue(shop.contains("type Pet @key(fields: \"id\") {"), shop);
    assertTrue(shop.contains("type Order @key(fields: \"id\") {"), shop);
  }

  @Test
  void aStubEntityIsKeyedAsNonResolvable() {
    String shop = sdl(GraphQlFixtures.shop(), GraphQlFixtures.otherFile());

    assertTrue(shop.contains("type Customer @key(fields: \"id\", resolvable: false) {"), shop);
  }

  @Test
  void aFileWithoutEntitiesHasNoFederationMarkup() {
    String other = sdl(GraphQlFixtures.otherFile());

    assertFalse(other.contains("@key"), other);
    assertFalse(other.contains("federation"), other);
  }

  // --- descriptions ---

  @Test
  void commentsBecomeDescriptions() {
    // Comments ride source_code_info; build one for the Dog message.
    FileDescriptorProto file =
        GraphQlFixtures.shopFile(List.of(), message("Dog", stringField("breed", 1))).toBuilder()
            .setSourceCodeInfo(
                SourceCodeInfo.newBuilder()
                    .addLocation(
                        Location.newBuilder()
                            .addAllPath(List.of(4, 0))
                            .setLeadingComments(" A good \"\"\"boy\"\"\".\n Really.\n")))
            .build();

    String sdl = sdl(file);

    assertTrue(
        sdl.contains("\"\"\"\nA good \\\"\"\"boy\\\"\"\".\nReally.\n\"\"\"\ntype Dog {"), sdl);
    assertDoesNotThrow(() -> parse(sdl));
  }

  // --- naming errors (KTD6) ---

  @Test
  void aNestedTypeThatCollidesWithATopLevelTypeFailsGeneration() {
    DescriptorProto.Builder outer =
        message("Outer").addNestedType(message("Inner", stringField("a", 1)));
    FileDescriptorProto file =
        shopFile(List.of(), outer, message("OuterInner", stringField("b", 1)));

    String failure = failureOf(file);

    assertTrue(failure.contains("OuterInner"), failure);
    assertTrue(failure.contains("message Outer.Inner"), failure);
  }

  @Test
  void aMessageNamedLikeAGraphQlBuiltInOrRootTypeFailsGeneration() {
    for (String reserved : List.of("Query", "Int", "Long", "JSON", "Duration")) {
      FileDescriptorProto file = shopFile(List.of(), message(reserved, stringField("a", 1)));

      String failure = failureOf(file);

      assertTrue(failure.contains("\"" + reserved + "\""), failure);
      assertTrue(failure.contains("rename the message or enum"), failure);
    }
  }

  @Test
  void anEnumNamedLikeASharedScalarFailsGeneration() {
    FileDescriptorProto file =
        shopFile(
            List.of(enumType("Bytes", "BYTES_UNSPECIFIED")), message("Pet", stringField("a", 1)));

    assertTrue(failureOf(file).contains("enum Bytes"));
  }

  @Test
  void aJsonNameStartingWithTwoUnderscoresFailsGeneration() {
    FileDescriptorProto file =
        shopFile(List.of(), message("Pet", withJsonName(stringField("name", 1), "__name")));

    assertTrue(failureOf(file).contains("__name"));
  }

  @Test
  void aJsonNameThatIsNotAGraphQlNameFailsGeneration() {
    FileDescriptorProto file =
        shopFile(List.of(), message("Pet", withJsonName(stringField("name", 1), "display-name")));

    assertTrue(failureOf(file).contains("display-name"));
  }

  @Test
  void anEnumValueNamedNullIsUpperCasedIntoAValidConstant() {
    // The loader names a constant by upper-casing the proto value, so a reserved lower-case value
    // such as "null" is written as NULL; GraphQlNames still rejects a reserved name outright.
    EnumDescriptorProto.Builder color = enumType("Color", "RED", "null");
    FileDescriptorProto file = shopFile(List.of(color), message("Pet", stringField("name", 1)));

    assertTrue(sdl(file).contains("  NULL\n"));
  }

  @Test
  void anEntityKeyThatIsJsonIgnoredFailsGeneration() {
    FileDescriptorProto file =
        shopFile(
            List.of(),
            withEntity(message("Pet", withJsonIgnored(stringField("id", 1))), "id", null));

    assertTrue(failureOf(file).contains("json_ignored"));
  }

  @Test
  void aFileWithOnlyEnumsStillYieldsASchema() {
    FileDescriptorProto file = shopFile(List.of(enumType("Color", "RED", "GREEN")));

    String sdl = sdl(file);

    assertTrue(sdl.contains("enum Color {"), sdl);
    assertEquals(
        List.of("RED", "GREEN"),
        Objects.requireNonNull(parse(sdl).getTypeOrNull("Color", EnumTypeDefinition.class))
            .getEnumValueDefinitions()
            .stream()
            .map(v -> v.getName())
            .collect(Collectors.toList()));
  }

  @Test
  void aFormatKeyedRefTypeMismatchStillFailsInTheModel() {
    // The model layer owns relationship validation; the schema generator never sees a bad ref.
    DescriptorProto.Builder pet =
        message("Pet", withJavaType(stringField("id", 1), GraphQlFixtures.UUID));
    DescriptorProto.Builder order =
        message("Order", withRef(stringField("pet_id", 1), "Pet", "pet", null));

    assertThrows(IllegalStateException.class, () -> sdl(shopFile(List.of(), pet, order)));
  }

  @Test
  void anOptionalScalarAndAnEnumRepeatKeepTheirShapes() {
    DescriptorProto.Builder m = message("Sample", enumField("grade", 1, ".shop.Grade"));
    m.addField(repeated("grades", 2, Type.TYPE_ENUM).setTypeName(".shop.Grade"));
    withOptional(m, scalar("note", 3, Type.TYPE_STRING));
    FileDescriptorProto file = shopFile(List.of(enumType("Grade", "LOW", "HIGH")), m);

    ObjectTypeDefinition sample = object(parse(sdl(file)), "Sample");

    assertEquals("Grade!", fieldType(sample, "grade"));
    assertEquals("[Grade!]!", fieldType(sample, "grades"));
    assertEquals("String", fieldType(sample, "note"));
  }

  @Test
  void formatFieldsOfKnownJdkTypesGetPreciseScalarsAndOthersStayStrings() {
    DescriptorProto.Builder m = message("Sample");
    String[][] fields = {
      {"day", "java.time.LocalDate"},
      {"at", "java.time.LocalTime"},
      {"local", "java.time.LocalDateTime"},
      {"instant", "java.time.Instant"},
      {"offset", "java.time.OffsetDateTime"},
      {"span", "java.time.Duration"},
      {"amount", "java.math.BigDecimal"},
      {"serial", "java.math.BigInteger"},
      {"zone", "java.time.ZoneId"},
      {"mine", "com.acme.Ulid"}
    };
    int number = 1;
    for (String[] f : fields) {
      m.addField(withJavaType(stringField(f[0], number++), f[1]));
    }
    m.addField(withJavaType(repeated("days", number, Type.TYPE_STRING), "java.time.LocalDate"));

    ObjectTypeDefinition sample = object(parse(sdl(shopFile(List.of(), m))), "Sample");

    assertEquals("Date", fieldType(sample, "day"));
    assertEquals("LocalTime", fieldType(sample, "at"));
    assertEquals("LocalDateTime", fieldType(sample, "local"));
    assertEquals("DateTime", fieldType(sample, "instant"));
    assertEquals("DateTime", fieldType(sample, "offset"));
    assertEquals("Duration", fieldType(sample, "span"));
    assertEquals("DecimalString", fieldType(sample, "amount"));
    assertEquals("IntegerString", fieldType(sample, "serial"));
    assertEquals("String", fieldType(sample, "zone"));
    assertEquals("String", fieldType(sample, "mine"));
    assertEquals("[Date!]!", fieldType(sample, "days"));
  }

  @Test
  void typesInThePlainListStayStringsAndTheRestKeepTheirScalars() {
    DescriptorProto.Builder m = message("Sample");
    m.addField(withJavaType(stringField("day", 1), "java.time.LocalDate"));
    m.addField(withJavaType(stringField("amount", 2), "java.math.BigDecimal"));
    m.addField(withJavaType(stringField("instant", 3), "java.time.Instant"));
    FileDescriptorProto file = shopFile(List.of(), m);

    String sdl =
        GraphQlSchemaGenerator.generate(
            GraphQlFixtures.load(file, file),
            GraphQlFixtures.table(file),
            Set.of("java.time.LocalDate", "java.math.BigDecimal"));
    ObjectTypeDefinition sample = object(parse(sdl), "Sample");

    assertEquals("String", fieldType(sample, "day"));
    assertEquals("String", fieldType(sample, "amount"));
    assertEquals("DateTime", fieldType(sample, "instant"));
  }

  @Test
  void aMapFieldIsRegisteredEvenWhenItsKeyIsAnInteger() {
    DescriptorProto.Builder m = message("Sample");
    withMap(m, "counts", 1, Type.TYPE_INT32, Type.TYPE_INT64, null);
    FileDescriptorProto file = shopFile(List.of(), m);

    TypeDefinitionRegistry registry = parse(sdl(file));

    assertEquals("Int!", fieldType(object(registry, "SampleCountsEntry"), "key"));
    assertEquals("Long!", fieldType(object(registry, "SampleCountsEntry"), "value"));
  }
}
