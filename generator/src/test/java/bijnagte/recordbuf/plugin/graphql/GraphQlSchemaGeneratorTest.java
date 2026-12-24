package bijnagte.recordbuf.plugin.graphql;

import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.enumField;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.enumType;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.messageField;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.repeated;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.scalar;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.shopFile;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withJsonOneof;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withMap;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withNotNull;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withOneof;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withOptional;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withUsage;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withEntity;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJavaType;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJsonName;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withRef;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.graphql.RecordbufGraphQl;
import bijnagte.recordbuf.plugin.core.ViewSchemas;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.SourceCodeInfo;
import com.google.protobuf.DescriptorProtos.SourceCodeInfo.Location;
import com.google.protobuf.TimestampProto;
import graphql.language.AstPrinter;
import graphql.language.DirectivesContainer;
import graphql.language.EnumTypeDefinition;
import graphql.language.FieldDefinition;
import graphql.language.InputObjectTypeDefinition;
import graphql.language.InputValueDefinition;
import graphql.language.InterfaceTypeDefinition;
import graphql.language.NamedNode;
import graphql.language.ObjectTypeDefinition;
import graphql.language.TypeName;
import graphql.language.UnionTypeDefinition;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import recordbuf.RecordbufOptions;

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
  void theSameMessageInTwoCasesIsAUnionOfWrappers() {
    // The Java type does not say which case a value is, so neither case is an identity subtype.
    DescriptorProto.Builder holder = message("Holder");
    withOneof(
        holder,
        "contact",
        messageField("home", 1, ".shop.Address"),
        messageField("work", 2, ".shop.Address"));
    FileDescriptorProto file =
        shopFile(List.of(), message("Address", stringField("street", 1)), holder);

    TypeDefinitionRegistry registry = parse(sdl(file));

    UnionTypeDefinition union = registry.getTypeOrNull("HolderContact", UnionTypeDefinition.class);
    assertNotNull(union);
    assertEquals(
        List.of("HolderContactHome", "HolderContactWork"),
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

  /** The record cannot be made without the value, so the schema promises it. */
  @Test
  void aNotNullFieldIsNonNull() {
    FileDescriptorProto file =
        shopFile(
            List.of(),
            message("Dog", stringField("breed", 1)),
            withEntity(message("Owner", stringField("id", 1)), "id", true),
            message(
                "Sample",
                withNotNull(withJavaType(stringField("id", 1), GraphQlFixtures.UUID)),
                withNotNull(messageField("added_at", 2, GraphQlFixtures.TIMESTAMP)),
                withNotNull(messageField("dog", 3, ".shop.Dog")),
                withNotNull(messageField("mask", 4, ".google.protobuf.FieldMask")),
                messageField("updated_at", 5, GraphQlFixtures.TIMESTAMP),
                withNotNull(
                    withRef(
                        withJavaType(stringField("owner_id", 6), "java.lang.String"),
                        "Owner",
                        "owner",
                        null))));

    ObjectTypeDefinition sample = object(parse(sdl(file)), "Sample");

    assertEquals("String!", fieldType(sample, "id"));
    assertEquals("DateTime!", fieldType(sample, "addedAt"));
    assertEquals("Dog!", fieldType(sample, "dog"));
    assertEquals("[String!]!", fieldType(sample, "mask"));
    assertEquals("DateTime", fieldType(sample, "updatedAt"));
    assertEquals("Owner", fieldType(sample, "owner"), "a loader can miss, whatever the id");
  }

  private static FieldDescriptorProto.Builder deprecated(FieldDescriptorProto.Builder f) {
    return f.setOptions(f.getOptions().toBuilder().setDeprecated(true));
  }

  @Test
  void aDeprecatedFieldOrEnumValueIsMarked() {
    EnumDescriptorProto.Builder color = enumType("Color", "RED", "BLUE");
    color.getValueBuilder(1).getOptionsBuilder().setDeprecated(true);
    DescriptorProto.Builder sample =
        withOneof(
            message(
                "Sample",
                stringField("name", 1),
                deprecated(stringField("old_name", 2)),
                deprecated(withRef(stringField("owner_id", 3), "Owner", "owner", null)),
                deprecated(withNotNull(stringField("code", 4))),
                enumField("color", 5, ".shop.Color")),
            "kind",
            deprecated(scalar("sku", 6, Type.TYPE_STRING)),
            scalar("tag", 7, Type.TYPE_INT32));
    withMap(sample, "labels", 8, Type.TYPE_STRING, Type.TYPE_STRING, null);
    sample.getFieldBuilder(sample.getFieldCount() - 1).getOptionsBuilder().setDeprecated(true);
    FileDescriptorProto file =
        shopFile(List.of(color), message("Owner", stringField("id", 1)), withUsage(sample, BOTH));
    String sdl = sdlWithInputs(file);

    TypeDefinitionRegistry registry = parse(sdl);

    assertEquals(
        Set.of("oldName", "ownerId", "owner", "code", "labels"),
        deprecatedNames(object(registry, "Sample").getFieldDefinitions()));
    // GraphQL has no deprecated required input, and code is not_null.
    assertEquals(
        Set.of("oldName", "ownerId", "labels"),
        deprecatedNames(input(registry, "SampleInput").getInputValueDefinitions()));
    assertEquals(
        Set.of("sku"),
        deprecatedNames(input(registry, "SampleKindInput").getInputValueDefinitions()));
    EnumTypeDefinition colors =
        Objects.requireNonNull(registry.getTypeOrNull("Color", EnumTypeDefinition.class));
    assertEquals(Set.of("BLUE"), deprecatedNames(colors.getEnumValueDefinitions()));
    assertDoesNotThrow(() -> build(sdl, "find(filter: SampleInput): Sample"));
  }

  private static <T extends DirectivesContainer<?> & NamedNode<?>> Set<String> deprecatedNames(
      List<T> nodes) {
    return nodes.stream()
        .filter(n -> n.hasDirective("deprecated"))
        .map(NamedNode::getName)
        .collect(Collectors.toSet());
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
  void anEmptyMessageGetsAPlaceholder() {
    FileDescriptorProto file = shopFile(List.of(), message("Empty"));

    TypeDefinitionRegistry registry = parse(sdl(file));

    assertEquals(List.of("_"), fieldNames(object(registry, "Empty")));
    assertEquals("Boolean", fieldType(object(registry, "Empty"), "_"));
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

  // --- input types ---

  private static final long INPUT = 2;
  private static final long BOTH = 3;

  /** The schema of {@code target} in a request that generates {@code files}, inputs included. */
  private static String sdlWithInputs(FileDescriptorProto target, FileDescriptorProto... files) {
    return GraphQlSchemaGenerator.generate(
        GraphQlFixtures.load(target, files),
        GraphQlFixtures.table(files),
        Set.of(),
        GraphQlFixtures.inputs(files));
  }

  private static String sdlWithInputs(FileDescriptorProto file) {
    return sdlWithInputs(file, file);
  }

  private static InputObjectTypeDefinition input(TypeDefinitionRegistry registry, String name) {
    return Objects.requireNonNull(
        registry.getTypeOrNull(name, InputObjectTypeDefinition.class),
        name + " is not an input type");
  }

  private static String inputFieldType(InputObjectTypeDefinition type, String field) {
    return type.getInputValueDefinitions().stream()
        .filter(f -> f.getName().equals(field))
        .map(f -> AstPrinter.printAst(f.getType()))
        .findFirst()
        .orElseThrow(() -> new AssertionError(type.getName() + " has no field " + field));
  }

  private static List<String> inputFieldNames(InputObjectTypeDefinition type) {
    return type.getInputValueDefinitions().stream().map(InputValueDefinition::getName).toList();
  }

  /**
   * Builds the schema (scalars included) with a Query that takes {@code argType} as an argument.
   */
  private static GraphQLSchema build(String sdl, String queryField) {
    String all = scalars() + "\n" + sdl + "\ntype Query { " + queryField + " }\n";
    TypeDefinitionRegistry registry = new SchemaParser().parse(new StringReader(all));
    return new SchemaGenerator().makeExecutableSchema(registry, RuntimeWiring.MOCKED_WIRING);
  }

  @Test
  void anInputOnlyMessageRendersItsInputTypeAndNoObjectType() {
    FileDescriptorProto file =
        shopFile(List.of(), withUsage(message("CreatePetRequest", stringField("name", 1)), INPUT));

    TypeDefinitionRegistry registry = parse(sdlWithInputs(file));

    assertEquals(List.of("name"), inputFieldNames(input(registry, "CreatePetRequestInput")));
    assertNull(registry.getTypeOrNull("CreatePetRequest"), "no object type");
  }

  @Test
  void anInputOnlyMessageDropsItsUnionWrappersAndEntryTypesButKeepsTheirInputs() {
    DescriptorProto.Builder m =
        withOneof(
            message("Create", stringField("name", 1)),
            "kind",
            scalar("sku", 2, Type.TYPE_STRING),
            scalar("code", 3, Type.TYPE_INT32));
    withMap(m, "labels", 4, Type.TYPE_STRING, Type.TYPE_STRING, null);
    FileDescriptorProto file = shopFile(List.of(), withUsage(m, INPUT));

    String sdl = sdlWithInputs(file);

    assertFalse(sdl.contains("type "), sdl);
    assertFalse(sdl.contains("union "), sdl);
    assertTrue(sdl.contains("input CreateInput"), sdl);
    assertTrue(sdl.contains("input CreateKindInput @oneOf"), sdl);
    assertTrue(sdl.contains("input CreateLabelsEntryInput"), sdl);
  }

  @Test
  void aBothMessageRendersBothTypesWithTheSameFieldNames() {
    FileDescriptorProto file =
        shopFile(
            List.of(),
            withUsage(
                message(
                    "Pet",
                    withJsonName(stringField("name", 1), "displayName"),
                    scalar("age", 2, Type.TYPE_INT32)),
                BOTH));

    TypeDefinitionRegistry registry = parse(sdlWithInputs(file));

    assertEquals(fieldNames(object(registry, "Pet")), inputFieldNames(input(registry, "PetInput")));
    assertEquals(List.of("displayName", "age"), inputFieldNames(input(registry, "PetInput")));
  }

  @Test
  void anOutputOnlyMessageHasNoInputType() {
    FileDescriptorProto file = shopFile(List.of(), message("Plain", stringField("name", 1)));

    String sdl = sdlWithInputs(file);

    assertFalse(sdl.contains("input "), sdl);
  }

  @Test
  void inputFieldsAreNullableUnlessNotNullAndListsAreOptionalListsOfNonNull() {
    FileDescriptorProto file =
        shopFile(
            List.of(enumType("Color", "RED", "BLUE")),
            withUsage(
                message(
                    "Sample",
                    stringField("name", 1),
                    withNotNull(stringField("required", 2)),
                    repeated("tags", 3, Type.TYPE_STRING),
                    enumField("color", 5, ".shop.Color"),
                    scalar("count", 6, Type.TYPE_INT64),
                    messageField("when", 7, GraphQlFixtures.TIMESTAMP),
                    messageField("mask", 8, ".google.protobuf.FieldMask")),
                INPUT));

    InputObjectTypeDefinition sample = input(parse(sdlWithInputs(file)), "SampleInput");

    assertEquals("String", inputFieldType(sample, "name"));
    assertEquals("String!", inputFieldType(sample, "required"));
    assertEquals("[String!]", inputFieldType(sample, "tags"));
    assertEquals("Color", inputFieldType(sample, "color"));
    assertEquals("Long", inputFieldType(sample, "count"));
    assertEquals("DateTime", inputFieldType(sample, "when"));
    assertEquals("[String!]", inputFieldType(sample, "mask"));
  }

  @Test
  void aMessageFieldIsTheTargetsInputTypeAcrossFiles() {
    FileDescriptorProto lib =
        GraphQlFixtures.file("lib/lib.proto", "lib", null, null)
            .addMessageType(message("Address", stringField("street", 1)))
            .build();
    FileDescriptorProto shop =
        shopFile(
            List.of(),
            withUsage(
                withMap(
                    message(
                        "Create",
                        messageField("home", 1, ".lib.Address"),
                        repeated("tags", 2, Type.TYPE_STRING)),
                    "by_name",
                    3,
                    Type.TYPE_STRING,
                    Type.TYPE_MESSAGE,
                    ".lib.Address"),
                INPUT));

    TypeDefinitionRegistry registry =
        parse(sdlWithInputs(shop, shop, lib), sdlWithInputs(lib, shop, lib));

    assertEquals("AddressInput", inputFieldType(input(registry, "CreateInput"), "home"));
    assertEquals(
        "AddressInput", inputFieldType(input(registry, "CreateByNameEntryInput"), "value"));
    assertEquals(List.of("street"), inputFieldNames(input(registry, "AddressInput")));
    assertNotNull(registry.getTypeOrNull("Address"), "its object type stays");
  }

  @Test
  void aMapFieldIsAnOptionalListOfEntryInputsMarkedAsMapEntries() {
    DescriptorProto.Builder m = message("Sample");
    withMap(m, "attributes", 1, Type.TYPE_STRING, Type.TYPE_STRING, null);
    withMap(m, "counts", 2, Type.TYPE_STRING, Type.TYPE_MESSAGE, ".shop.Sample");
    FileDescriptorProto file = shopFile(List.of(), withUsage(m, INPUT));

    String sdl = sdlWithInputs(file);
    TypeDefinitionRegistry registry = parse(sdl);

    InputObjectTypeDefinition sample = input(registry, "SampleInput");
    assertEquals("[SampleAttributesEntryInput!]", inputFieldType(sample, "attributes"));
    InputObjectTypeDefinition entry = input(registry, "SampleAttributesEntryInput");
    assertEquals("String!", inputFieldType(entry, "key"));
    assertEquals("String!", inputFieldType(entry, "value"));
    assertEquals("SampleInput", inputFieldType(input(registry, "SampleCountsEntryInput"), "value"));
    assertTrue(sdl.contains("input SampleAttributesEntryInput @recordbufMapEntry {"), sdl);
    assertTrue(sdl.contains("input SampleCountsEntryInput @recordbufMapEntry {"), sdl);
  }

  @Test
  void aOneofIsAOneOfInputObjectWithOneNullableFieldPerMember() {
    DescriptorProto.Builder m =
        withOneof(
            message("Owner"),
            "kind",
            messageField("dog", 1, ".shop.Dog"),
            scalar("sku", 2, Type.TYPE_STRING),
            withJsonName(scalar("code", 3, Type.TYPE_INT32), "serial"),
            messageField("when", 4, GraphQlFixtures.TIMESTAMP));
    FileDescriptorProto file =
        shopFile(List.of(), message("Dog", stringField("breed", 1)), withUsage(m, INPUT));

    String sdl = sdlWithInputs(file);
    TypeDefinitionRegistry registry = parse(sdl);

    InputObjectTypeDefinition owner = input(registry, "OwnerInput");
    assertEquals("OwnerKindInput", inputFieldType(owner, "kind"));
    InputObjectTypeDefinition kind = input(registry, "OwnerKindInput");
    assertEquals(List.of("dog", "sku", "serial", "when"), inputFieldNames(kind));
    assertEquals("DogInput", inputFieldType(kind, "dog"));
    assertEquals("String", inputFieldType(kind, "sku"));
    assertEquals("Int", inputFieldType(kind, "serial"));
    assertEquals("DateTime", inputFieldType(kind, "when"));
    assertTrue(sdl.contains("input OwnerKindInput @oneOf {"), sdl);
    assertFalse(sdl.contains("type Owner"), sdl);
  }

  @Test
  void aJsonOneofNamesTheInputField() {
    DescriptorProto.Builder m =
        withJsonOneof(
            withOneof(message("Owner"), "kind", scalar("sku", 1, Type.TYPE_STRING)),
            "kind",
            "variant");
    FileDescriptorProto file = shopFile(List.of(), withUsage(m, INPUT));

    InputObjectTypeDefinition owner = input(parse(sdlWithInputs(file)), "OwnerInput");

    assertEquals(List.of("variant"), inputFieldNames(owner));
    assertEquals("OwnerKindInput", inputFieldType(owner, "variant"));
  }

  @Test
  void anInputOmitsRefEdgesAndTheEntityKey() {
    FileDescriptorProto file =
        shopFile(
            List.of(),
            withUsage(
                withEntity(
                    message(
                        "Order",
                        stringField("id", 1),
                        withRef(stringField("customer_id", 2), "Customer", "customer", null),
                        stringField("note", 4)),
                    "id",
                    null),
                BOTH),
            withEntity(message("Customer", stringField("id", 1)), "id", false));

    String sdl = sdlWithInputs(file);
    TypeDefinitionRegistry registry = parse(sdl);

    assertEquals(
        List.of("id", "customerId", "note"), inputFieldNames(input(registry, "OrderInput")));
    assertTrue(fieldNames(object(registry, "Order")).contains("customer"), sdl);
    assertFalse(sdl.contains("input OrderInput @key"), sdl);
    assertFalse(sdl.contains("input CustomerInput"), sdl);
  }

  @Test
  void aJavaTypeFieldIsItsScalarOnInputAndAStringWhenPlain() {
    DescriptorProto.Builder m =
        withUsage(
            message("Sample", withJavaType(stringField("day", 1), "java.time.LocalDate")), INPUT);
    FileDescriptorProto file = shopFile(List.of(), m);

    String sdl = sdlWithInputs(file);
    String plain =
        GraphQlSchemaGenerator.generate(
            GraphQlFixtures.load(file, file),
            GraphQlFixtures.table(file),
            Set.of("java.time.LocalDate"),
            GraphQlFixtures.inputs(file));

    assertEquals("Date", inputFieldType(input(parse(sdl), "SampleInput"), "day"));
    assertEquals("String", inputFieldType(input(parse(plain), "SampleInput"), "day"));
  }

  @Test
  void anInputNameThatAnotherMessageHoldsFailsGeneration() {
    FileDescriptorProto file =
        shopFile(
            List.of(),
            withUsage(message("Pet", stringField("name", 1)), BOTH),
            message("PetInput", stringField("name", 1)));

    IllegalStateException e = assertThrows(IllegalStateException.class, () -> sdlWithInputs(file));

    String failure = Objects.requireNonNull(e.getMessage());
    assertTrue(failure.contains("PetInput"), failure);
    assertTrue(failure.contains("both map to the GraphQL type name"), failure);
  }

  @Test
  void anInputMessageWithoutFieldsGetsThePlaceholder() {
    FileDescriptorProto file = shopFile(List.of(), withUsage(message("ListPetsRequest"), INPUT));

    String sdl = sdlWithInputs(file);
    TypeDefinitionRegistry registry = parse(sdl);

    assertEquals(List.of("_"), inputFieldNames(input(registry, "ListPetsRequestInput")));
    assertEquals("Boolean", inputFieldType(input(registry, "ListPetsRequestInput"), "_"));
    assertDoesNotThrow(() -> build(sdl, "x(a: ListPetsRequestInput): Boolean"));
  }

  @Test
  void aRecursiveInputReferencesItselfAndTheSchemaBuilds() {
    FileDescriptorProto file =
        shopFile(
            List.of(),
            withUsage(
                message(
                    "Node",
                    stringField("name", 1),
                    messageField("next", 2, ".shop.Node"),
                    repeated("children", 3, Type.TYPE_MESSAGE).setTypeName(".shop.Node")),
                INPUT));

    String sdl = sdlWithInputs(file);
    InputObjectTypeDefinition node = input(parse(sdl), "NodeInput");

    assertEquals("NodeInput", inputFieldType(node, "next"));
    assertEquals("[NodeInput!]", inputFieldType(node, "children"));
    assertDoesNotThrow(() -> build(sdl, "x(node: NodeInput): Boolean"));
  }

  @Test
  void aNestedMessageGetsAnInputNamedAfterItsOutputName() {
    FileDescriptorProto file =
        shopFile(
            List.of(),
            withUsage(
                message("Outer", messageField("inner", 1, ".shop.Outer.Inner"))
                    .addNestedType(message("Inner", stringField("a", 1))),
                INPUT));

    TypeDefinitionRegistry registry = parse(sdlWithInputs(file));

    assertEquals("OuterInnerInput", inputFieldType(input(registry, "OuterInput"), "inner"));
    assertEquals(List.of("a"), inputFieldNames(input(registry, "OuterInnerInput")));
  }

  @Test
  void aSchemaWithEveryInputShapeParsesAndBuildsWithTheSharedScalars() {
    DescriptorProto.Builder everything =
        withOneof(
            message(
                "Everything",
                stringField("name", 1),
                withNotNull(scalar("count", 2, Type.TYPE_INT32)),
                repeated("tags", 3, Type.TYPE_STRING),
                messageField("home", 4, ".shop.Dog"),
                messageField("when", 5, GraphQlFixtures.TIMESTAMP),
                messageField("mask", 6, ".google.protobuf.FieldMask"),
                enumField("color", 7, ".shop.Color"),
                withJavaType(stringField("day", 8), "java.time.LocalDate")),
            "kind",
            messageField("dog", 9, ".shop.Dog"),
            scalar("sku", 10, Type.TYPE_STRING));
    withMap(everything, "labels", 11, Type.TYPE_STRING, Type.TYPE_STRING, null);
    withMap(everything, "dogs", 12, Type.TYPE_STRING, Type.TYPE_MESSAGE, ".shop.Dog");
    FileDescriptorProto file =
        shopFile(
            List.of(enumType("Color", "RED", "BLUE")),
            message("Dog", stringField("breed", 1)),
            withUsage(everything, BOTH));

    String sdl = sdlWithInputs(file);

    assertDoesNotThrow(() -> build(sdl, "find(filter: EverythingInput): Everything"));
  }

  // --- views (U7 of the view composition plan) ---

  private static final String SHOP_SDL = "graphql/shop/shop.graphqls";
  private static final String ZOO_SDL = "graphql/zoo/zoo.graphqls";

  private static String viewSdl(
      String path, List<FileDescriptorProto> files, String... generating) {
    return Objects.requireNonNull(
        GraphQlFixtures.generateViews(files, generating).get(path), path + " is generated");
  }

  private static String shopSdl() {
    return viewSdl(SHOP_SDL, List.of(ViewSchemas.shop()), ViewSchemas.SHOP);
  }

  private static InterfaceTypeDefinition iface(TypeDefinitionRegistry registry, String name) {
    return Objects.requireNonNull(
        registry.getTypeOrNull(name, InterfaceTypeDefinition.class), name + " is no interface");
  }

  private static List<String> implemented(List<?> implemented) {
    return implemented.stream().map(t -> ((TypeName) t).getName()).toList();
  }

  private static List<String> implemented(ObjectTypeDefinition type) {
    return implemented(type.getImplements());
  }

  private static String ifaceFieldType(InterfaceTypeDefinition type, String field) {
    return type.getFieldDefinitions().stream()
        .filter(f -> f.getName().equals(field))
        .map(f -> AstPrinter.printAst(f.getType()))
        .findFirst()
        .orElseThrow(() -> new AssertionError(type.getName() + " has no field " + field));
  }

  @Test
  void aCompositeIsFlatAndImplementsTheInterfaceOfEachRequiredView() {
    String sdl = shopSdl();
    ObjectTypeDefinition pet = object(parse(sdl), "Pet");

    assertTrue(sdl.contains("type Pet implements PetIdView & PetDataView {"), sdl);
    assertEquals(List.of("PetIdView", "PetDataView"), implemented(pet));
    assertEquals(List.of("id", "name", "legs", "kind", "addedAt", "version"), fieldNames(pet));
    assertEquals("String!", fieldType(pet, "id"));
    assertEquals("Int!", fieldType(pet, "legs"));
    // AE8: the view's oneof is the view's own union, declared once in the view's file.
    assertEquals("PetDataKind", fieldType(pet, "kind"));
    assertFalse(sdl.contains("union PetKind"), sdl);
    assertEquals(1, sdl.split("union PetDataKind ", -1).length - 1, sdl);
  }

  @Test
  void aViewInterfaceDeclaresTheViewsLeavesAndItsOneofUnion() {
    TypeDefinitionRegistry registry = parse(shopSdl());
    InterfaceTypeDefinition data = iface(registry, "PetDataView");

    assertEquals(
        List.of("name", "legs", "kind"),
        data.getFieldDefinitions().stream().map(FieldDefinition::getName).toList());
    assertEquals("String!", ifaceFieldType(data, "name"));
    assertEquals("PetDataKind", ifaceFieldType(data, "kind"));
    assertEquals(List.of(), implemented(data.getImplements()));
  }

  @Test
  void aViewsOwnOutputTypeImplementsItsInterface() {
    TypeDefinitionRegistry registry = parse(shopSdl());

    assertEquals(List.of("PetDataView"), implemented(object(registry, "PetData")));
    assertEquals(List.of("PetIdView"), implemented(object(registry, "PetId")));
    assertEquals(List.of("PetMetadataView"), implemented(object(registry, "PetMetadata")));
  }

  @Test
  void aNullableViewMakesItsLeavesNullableAndAddsNoInterface() {
    TypeDefinitionRegistry registry = parse(shopSdl());
    ObjectTypeDefinition pet = object(registry, "Pet");

    assertEquals("Long", fieldType(pet, "addedAt"));
    assertEquals("Long", fieldType(pet, "version"));
    assertFalse(implemented(pet).contains("PetMetadataView"));
    assertEquals(List.of(), implemented(object(registry, "Holder")));
    assertEquals("String", fieldType(object(registry, "Holder"), "label"));
  }

  @Test
  void aNotNullLeafIsNonNullUnlessItsViewCanBeAbsent() {
    FileDescriptorProto file =
        FileDescriptorProto.newBuilder()
            .setName(ViewSchemas.SHOP)
            .setPackage("shop")
            .setSyntax("proto3")
            .addDependency("google/protobuf/timestamp.proto")
            .addMessageType(
                ViewSchemas.view(
                    "Audit", withNotNull(messageField("at", 1, GraphQlFixtures.TIMESTAMP))))
            .addMessageType(
                ViewSchemas.message("Audited", ViewSchemas.flat("audit", 1, "Audit", true)))
            .addMessageType(
                ViewSchemas.message("MaybeAudited", ViewSchemas.flat("audit", 1, "Audit", false)))
            .build();
    String sdl =
        viewSdl(
            SHOP_SDL, List.of(TimestampProto.getDescriptor().toProto(), file), ViewSchemas.SHOP);
    TypeDefinitionRegistry registry = parse(sdl);

    assertEquals("DateTime!", ifaceFieldType(iface(registry, "AuditView"), "at"));
    assertEquals("DateTime!", fieldType(object(registry, "Audited"), "at"));
    assertEquals(List.of("AuditView"), implemented(object(registry, "Audited")));
    assertEquals("DateTime", fieldType(object(registry, "MaybeAudited"), "at"));
    assertDoesNotThrow(() -> build(sdl, "audited: Audited"), "the type satisfies its interface");
  }

  @Test
  void aViewThatFlattensANullableViewDeclaresItsLeavesNullable() {
    TypeDefinitionRegistry registry = parse(shopSdl());
    InterfaceTypeDefinition summary = iface(registry, "PetSummaryView");

    assertEquals("Long", ifaceFieldType(summary, "addedAt"));
    assertEquals("String!", ifaceFieldType(summary, "title"));
    assertEquals(List.of(), implemented(summary.getImplements()));
    assertEquals(List.of("PetSummaryView"), implemented(object(registry, "Listing")));
    assertEquals(List.of("addedAt", "version", "title"), fieldNames(object(registry, "Listing")));
  }

  @Test
  void nestedRequiredViewsAreImplementedTransitively() {
    String sdl = shopSdl();
    TypeDefinitionRegistry registry = parse(sdl);
    InterfaceTypeDefinition lineId = iface(registry, "OrderLineIdView");

    assertTrue(sdl.contains("type OrderLine implements OrderLineIdView & OrderIdView {"), sdl);
    assertEquals(List.of("order", "line", "quantity"), fieldNames(object(registry, "OrderLine")));
    assertEquals(List.of("OrderIdView"), implemented(lineId.getImplements()));
    assertEquals(
        List.of("order", "line"),
        lineId.getFieldDefinitions().stream().map(FieldDefinition::getName).toList());
    assertEquals(
        List.of("OrderLineIdView", "OrderIdView"), implemented(object(registry, "OrderLineId")));
  }

  @Test
  void aNestedViewsInterfaceIsNamedAfterItsPath() {
    TypeDefinitionRegistry registry = parse(shopSdl());

    assertNotNull(iface(registry, "OuterInnerView"));
    assertEquals(List.of("OuterInnerView"), implemented(object(registry, "OuterInner")));
    assertEquals(List.of("OuterInnerView"), implemented(object(registry, "OuterSibling")));
    assertEquals(List.of(), implemented(object(registry, "Outer")));
  }

  @Test
  void theViewSchemaBuildsIntoAnExecutableSchema() {
    String sdl = shopSdl();

    assertDoesNotThrow(
        () -> build(sdl, "pets: [Pet!]! ids: [PetIdView!]! lines: [OrderLineIdView!]!"));
  }

  @Test
  void aCompositeInAnotherFileImplementsTheViewsInterfacesButDoesNotDeclareThem() {
    List<FileDescriptorProto> files = List.of(ViewSchemas.shop(), GraphQlFixtures.viewZoo());
    String zoo = viewSdl(ZOO_SDL, files, ViewSchemas.SHOP, GraphQlFixtures.ZOO_FILE);
    String shop = viewSdl(SHOP_SDL, files, ViewSchemas.SHOP, GraphQlFixtures.ZOO_FILE);

    assertTrue(zoo.contains("type Animal implements PetIdView & PetDataView {"), zoo);
    assertFalse(zoo.contains("interface "), zoo);
    assertFalse(zoo.contains("union "), zoo);
    ObjectTypeDefinition animal = object(parse(shop, zoo), "Animal");
    assertEquals(List.of("id", "name", "legs", "kind", "habitat"), fieldNames(animal));
    assertEquals("PetDataKind", fieldType(animal, "kind"));
    assertDoesNotThrow(() -> build(shop + "\n" + zoo, "animals: [Animal!]!"));
  }

  @Test
  void aCompositeInputIsFlatWithoutInterfacesAndItsOneofIsItsOwn() {
    FileDescriptorProto shop = GraphQlFixtures.withMessageUsage(ViewSchemas.shop(), "Pet", BOTH);
    String sdl = viewSdl(SHOP_SDL, List.of(shop), ViewSchemas.SHOP);
    TypeDefinitionRegistry registry = parse(sdl);

    InputObjectTypeDefinition pet = input(registry, "PetInput");
    assertEquals(List.of("id", "name", "legs", "kind", "addedAt", "version"), inputFieldNames(pet));
    assertEquals("String", inputFieldType(pet, "id"));
    assertEquals("PetKindInput", inputFieldType(pet, "kind"));
    assertTrue(sdl.contains("input PetKindInput @oneOf {"), sdl);
    assertNull(registry.getTypeOrNull("PetDataInput"), "the view is inlined, not referenced");
    assertNull(registry.getTypeOrNull("PetIdInput"), "the view is inlined, not referenced");
    assertDoesNotThrow(() -> build(sdl, "x(pet: PetInput): Pet"));
  }

  @Test
  void aViewUsedAsAnInputGetsItsOwnFlatInput() {
    FileDescriptorProto shop =
        GraphQlFixtures.withMessageUsage(
            GraphQlFixtures.withMessageUsage(ViewSchemas.shop(), "PetData", BOTH),
            "OrderLineId",
            BOTH);
    TypeDefinitionRegistry registry = parse(viewSdl(SHOP_SDL, List.of(shop), ViewSchemas.SHOP));

    assertEquals(List.of("name", "legs", "kind"), inputFieldNames(input(registry, "PetDataInput")));
    assertEquals("PetDataKindInput", inputFieldType(input(registry, "PetDataInput"), "kind"));
    assertEquals(List.of("order", "line"), inputFieldNames(input(registry, "OrderLineIdInput")));
    assertNull(registry.getTypeOrNull("OrderIdInput"), "the nested view is inlined");
  }

  @Test
  void anOutputCompositeOfAnInputOnlyViewDeclaresTheViewsTypesItself() {
    FileDescriptorProto shop =
        GraphQlFixtures.withMessageUsage(ViewSchemas.shop(), "PetData", INPUT);
    String sdl = viewSdl(SHOP_SDL, List.of(shop), ViewSchemas.SHOP);
    TypeDefinitionRegistry registry = parse(sdl);

    ObjectTypeDefinition pet = object(registry, "Pet");
    assertEquals(List.of("PetIdView"), implemented(pet));
    assertEquals("PetKind", fieldType(pet, "kind"));
    assertNull(registry.getTypeOrNull("PetDataView"), "an input-only view has no interface");
    assertNull(registry.getTypeOrNull("PetData"), "nor an object type");
    assertDoesNotThrow(() -> build(sdl, "pets: [Pet!]!"));
  }

  /** The view shop with {@code option (recordbuf.graphql) = false}. */
  private static FileDescriptorProto shopWithGraphQlOff() {
    FileDescriptorProto shop = ViewSchemas.shop();
    return shop.toBuilder()
        .setOptions(
            FileOptions.newBuilder(shop.getOptions()).setExtension(RecordbufOptions.graphql, false))
        .build();
  }

  /**
   * Asserts {@code zoo} declares the derived types of the shop's views on {@code Animal} itself,
   * implements none of their interfaces, and builds into an executable schema on its own.
   */
  private static void assertSelfContainedAnimal(String zoo) {
    TypeDefinitionRegistry registry = parse(zoo);
    ObjectTypeDefinition animal = object(registry, "Animal");

    assertEquals(List.of(), implemented(animal));
    assertEquals(List.of("id", "name", "legs", "kind", "habitat"), fieldNames(animal));
    assertEquals("AnimalKind", fieldType(animal, "kind"));
    assertTrue(zoo.contains("union AnimalKind"), zoo);
    assertDoesNotThrow(() -> build(zoo, "animals: [Animal!]!"));
  }

  @Test
  void aCompositeOfAViewWhoseFileHasGraphQlOffDeclaresTheViewsTypesItself() throws Exception {
    List<FileDescriptorProto> files = List.of(shopWithGraphQlOff(), GraphQlFixtures.viewZoo());
    Map<String, String> sources =
        GraphQlFixtures.generateViews(files, ViewSchemas.SHOP, GraphQlFixtures.ZOO_FILE);

    assertFalse(sources.containsKey(SHOP_SDL), "the shop has GraphQL off");
    assertSelfContainedAnimal(Objects.requireNonNull(sources.get(ZOO_SDL), ZOO_SDL));
    // The composite's wiring resolves the union it now declares.
    ViewSchemas.compileAndRun(
        sources,
        "package e2e; public final class Driver { private Driver() {}"
            + " public static java.util.Map<String, Object> run() { return java.util.Map.of(); } }");
  }

  @Test
  void aCompositeOfAnImportedViewWhoseFileHasGraphQlOffDeclaresTheViewsTypesItself() {
    List<FileDescriptorProto> files = List.of(shopWithGraphQlOff(), GraphQlFixtures.viewZoo());

    assertSelfContainedAnimal(viewSdl(ZOO_SDL, files, GraphQlFixtures.ZOO_FILE));
  }

  @Test
  void aCompositeOfAnImportedViewWithoutAGraphQlOptionImplementsItsInterfaces() {
    List<FileDescriptorProto> files = List.of(ViewSchemas.shop(), GraphQlFixtures.viewZoo());
    String zoo = viewSdl(ZOO_SDL, files, GraphQlFixtures.ZOO_FILE);

    assertTrue(zoo.contains("type Animal implements PetIdView & PetDataView {"), zoo);
  }

  @Test
  void aViewInterfaceNameThatAnotherTypeHoldsFailsGeneration() {
    FileDescriptorProto shop =
        ViewSchemas.shop().toBuilder()
            .addMessageType(
                ViewSchemas.message("OuterInnerView", ViewSchemas.field("x", 1, Type.TYPE_STRING)))
            .build();

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> GraphQlFixtures.generateViews(List.of(shop), ViewSchemas.SHOP));

    String failure = Objects.requireNonNull(e.getMessage());
    assertTrue(failure.contains("both map to the GraphQL type name \"OuterInnerView\""), failure);
  }

  @Test
  void aFileWithoutViewsIsUnchangedByViewsInTheSameRequest() {
    String alone =
        viewSdl("graphql/plain/plain.graphqls", List.of(ViewSchemas.plain()), ViewSchemas.PLAIN);
    String beside =
        viewSdl(
            "graphql/plain/plain.graphqls",
            List.of(ViewSchemas.plain(), ViewSchemas.shop()),
            ViewSchemas.PLAIN,
            ViewSchemas.SHOP);

    assertEquals(alone, beside);
    assertFalse(alone.contains("interface "), alone);
    assertFalse(alone.contains("implements "), alone);
  }
}
