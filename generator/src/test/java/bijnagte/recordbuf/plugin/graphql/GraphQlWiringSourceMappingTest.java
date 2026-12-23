package bijnagte.recordbuf.plugin.graphql;

import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.messageField;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.scalar;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.shopFile;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withMap;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withMapKeyJavaType;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withOneof;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withOptional;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withUsage;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.repeatedStringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withEntity;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withRef;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.GoogleJavaFormatter;
import bijnagte.recordbuf.plugin.core.ViewSchemas;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * U4 of the GraphQL bridge plan: the wiring class emitted for a file carries an explicit fetcher
 * for every field, the union type resolvers, enum values, edge lookups and entity handlers, and is
 * clean, formatted source. Compiling and running it is {@link GraphQlWiringExecutionTest}.
 */
@SuppressWarnings("BadImport")
class GraphQlWiringSourceMappingTest {

  private static final FileDescriptorProto SHOP = GraphQlFixtures.shop();
  private static final FileDescriptorProto OTHER = GraphQlFixtures.otherFile();

  private static String wiring(FileDescriptorProto target, FileDescriptorProto... files) {
    var all = new FileDescriptorProto[files.length + 1];
    all[0] = target;
    System.arraycopy(files, 0, all, 1, files.length);
    return GraphQlWiringSourceMapping.generate(
        GraphQlFixtures.load(target, all),
        GraphQlFixtures.table(all),
        GoogleJavaFormatter.getInstance());
  }

  /** The wiring of {@code target} in a request whose input index is built from {@code files}. */
  private static String wiringWithInputs(FileDescriptorProto target, FileDescriptorProto... files) {
    return GraphQlWiringSourceMapping.generate(
        GraphQlFixtures.load(target, files),
        GraphQlFixtures.table(files),
        Set.of(),
        GraphQlFixtures.inputs(files),
        GoogleJavaFormatter.getInstance());
  }

  private static String shopWiring() {
    return wiring(SHOP, OTHER);
  }

  /** The source without whitespace runs, so assertions do not depend on line wrapping. */
  private static String squashed(String source) {
    return source.replaceAll("\\s+", " ").replace("( ", "(").replace(" )", ")").replace(" .", ".");
  }

  // --- structure ---

  @Test
  void theClassIsAFinalDocumentedImplementationOfTheRuntimeInterface() {
    String source = shopWiring();

    assertTrue(source.contains("package shop;"), source);
    assertTrue(source.contains("import bijnagte.recordbuf.graphql.GraphQlFileWiring;"), source);
    assertTrue(source.contains("/**\n * GraphQL wiring for {@code shop/shop.proto}"), source);
    assertTrue(
        source.contains("public final class ShopGraphQlWiring implements GraphQlFileWiring {"),
        source);
  }

  @Test
  void everyTypeOfThePetstoreShapedFileGetsAWiring() {
    String source = squashed(shopWiring());

    for (String type :
        List.of(
            "Pet",
            "Order",
            "Customer",
            "Dog",
            "Cat",
            "Bird",
            "OrderAttributesEntry",
            "OrderCatsEntry",
            "PetKindSku",
            "PetKindCondition")) {
      assertTrue(source.contains("wiring.type(\"" + type + "\""), type + "\n" + source);
    }
    assertTrue(source.contains("wiring.type(\"PetKind\", type -> type.typeResolver("), source);
    assertTrue(source.contains("wiring.type(\"PetStatus\", type -> type.enumValues("), source);
    assertTrue(source.contains("PetStatus.valueOf(name)"), source);
  }

  @Test
  void everyFieldGetsAnExplicitFetcherThatReadsTheRecordAccessor() {
    String source = squashed(shopWiring());

    for (String field :
        List.of(
            "id",
            "displayName",
            "status",
            "addedAt",
            "tags",
            "priceCents",
            "legs",
            "extra",
            "mask",
            "avatar",
            "rating",
            "scores",
            "nickname",
            "kind")) {
      assertTrue(source.contains(".dataFetcher(\"" + field + "\""), field + "\n" + source);
    }
    assertTrue(source.contains("env -> Sources.source(env, Pet.class).priceCents()"), source);
    assertTrue(source.contains("env -> Sources.source(env, Pet.class).tags()"), source);
  }

  // --- leaves ---

  @Test
  void aFormatFieldIsFormattedToAStringThroughTheRegistry() {
    String source = squashed(shopWiring());

    assertTrue(
        source.contains(
            "UUID value = Sources.source(env, Pet.class).id(); return value == null ? null :"
                + " FormatRegistry.format(UUID.class).format(value);"),
        source);
  }

  @Test
  void aRepeatedFormatFieldFormatsEachElement() {
    String source = squashed(shopWiring());

    assertTrue(
        source.contains(
            "Sources.source(env, Order.class).petIds().stream().map(value ->"
                + " FormatRegistry.format(UUID.class).format(value)).toList()"),
        source);
  }

  @Test
  void aFieldMaskIsRenderedAsCamelCasePaths() {
    String source = squashed(shopWiring());

    assertTrue(source.contains("JsonFieldMask.jsonPaths(value)"), source);
  }

  @Test
  void anEnumIsReadAsTheRecordHoldsIt() {
    String source = squashed(shopWiring());

    assertTrue(
        source.contains("dataFetcher(\"status\", env -> Sources.source(env, Pet.class).status())"),
        source);
  }

  // --- maps ---

  @Test
  void aMapFieldIsAdaptedToEntryObjects() {
    String source = squashed(shopWiring());

    assertTrue(
        source.contains(
            "env -> List.copyOf(Sources.source(env, Order.class).attributes().entrySet())"),
        source);
    assertTrue(
        source.contains(
            "wiring.type(\"OrderAttributesEntry\", type -> type.dataFetcher(\"key\", env ->"
                + " Sources.source(env, Map.Entry.class).getKey())"
                + ".dataFetcher(\"value\", env -> Sources.source(env, Map.Entry.class).getValue()))"),
        source);
  }

  @Test
  void aMapWithAFormatKeyFormatsTheKeys() {
    DescriptorProto.Builder holder = message("Holder");
    withMap(holder, "by_uuid", 1, Type.TYPE_STRING, Type.TYPE_STRING, null);
    withMapKeyJavaType(holder, "by_uuid", GraphQlFixtures.UUID);

    String source = squashed(wiring(shopFile(List.of(), holder)));

    assertTrue(
        source.contains(
            "FormatRegistry.format(UUID.class).format(UUID.class.cast(Sources.source(env,"
                + " Map.Entry.class).getKey()))"),
        source);
  }

  // --- oneofs ---

  @Test
  void aUnionTypeResolverMatchesEachPermittedJavaType() {
    String source = squashed(shopWiring());

    assertTrue(
        source.contains(
            "if (object instanceof Dog) { return env.getSchema().getObjectType(\"Dog\"); }"),
        source);
    assertTrue(
        source.contains(
            "if (object instanceof Pet.Kind.SkuValue) { return"
                + " env.getSchema().getObjectType(\"PetKindSku\"); }"),
        source);
    assertTrue(
        source.contains(
            "if (object instanceof PetStatus) { return"
                + " env.getSchema().getObjectType(\"PetKindCondition\"); }"),
        source);
    assertTrue(
        source.contains("throw new IllegalStateException(\"Unexpected PetKind value: \""), source);
  }

  @Test
  void aMessageCaseHeldInAWrapperIsUnwrappedBeforeItIsResolved() {
    String source = squashed(shopWiring());

    assertTrue(
        source.contains(
            "if (chosen instanceof Pet.Kind.BadgeValue wrapper) { return wrapper.value(); }"),
        source);
    assertTrue(
        source.contains(
            "if (object instanceof Badge) { return env.getSchema().getObjectType(\"Badge\"); }"),
        source);
    assertFalse(source.contains("chosen instanceof Pet.Kind.DogValue"), source);
  }

  @Test
  void aWrapperTypeReadsItsValueFromTheUnwrapableRecord() {
    String source = squashed(shopWiring());

    assertTrue(
        source.contains(
            "wiring.type(\"PetKindSku\", type -> type.dataFetcher(\"value\", env ->"
                + " Sources.source(env, Pet.Kind.SkuValue.class).value()))"),
        source);
    // An identity enum case is the constant itself.
    assertTrue(
        source.contains(
            "wiring.type(\"PetKindCondition\", type -> type.dataFetcher(\"value\", env ->"
                + " Sources.source(env, PetStatus.class)))"),
        source);
  }

  @Test
  void aSharedMessageCaseWrapsBothCasesAndReadsTheWrappedMessage() {
    DescriptorProto.Builder holder = message("Holder");
    withOneof(
        holder,
        "contact",
        messageField("home", 1, ".other.Badge"),
        messageField("work", 2, ".other.Badge"));
    String source = squashed(wiring(shopFile(List.of(), holder), OTHER));

    assertTrue(
        source.contains(
            "wiring.type(\"HolderContactHome\", type -> type.dataFetcher(\"value\", env ->"
                + " Sources.source(env, Holder.Contact.HomeValue.class).value()))"),
        source);
    assertTrue(
        source.contains(
            "if (object instanceof Holder.Contact.WorkValue) { return"
                + " env.getSchema().getObjectType(\"HolderContactWork\"); }"),
        source);
  }

  // --- edges ---

  @Test
  void aRelationshipLooksTheTargetUpThroughItsBatchLoader() {
    String source = squashed(shopWiring());

    assertTrue(
        source.contains(
            ".dataFetcher(\"pets\", env -> Edges.loadMany(env, Pet.class,"
                + " Sources.source(env, Order.class).petIds()))"),
        source);
  }

  @Test
  void aStubTargetIsBuiltFromTheIdWithoutALoader() {
    String source = squashed(shopWiring());

    assertTrue(
        source.contains(
            ".dataFetcher(\"customer\", env -> { String id = Sources.source(env,"
                + " Order.class).customerId(); return id.isEmpty() ? null :"
                + " Customer.builder().id(id).build(); })"),
        source);
    assertFalse(source.contains("Edges.loadOne(env, Customer.class"), source);
  }

  /**
   * Targets keyed by {@code id} (the default), by {@code sku} (a string key) and by {@code code}
   * (an int key), and the {@code Line} message whose refs exercise each.
   */
  private static FileDescriptorProto refsFile() {
    DescriptorProto.Builder line =
        message(
            "Line",
            withRef(stringField("product_id", 1), "Product", "product", null),
            withRef(stringField("product_sku", 2), "Product", "bySku", "sku"),
            withRef(repeatedStringField("product_skus", 3), "Product", "manyBySku", "sku"),
            withRef(scalar("product_code", 4, Type.TYPE_INT32), "Product", "byCode", "code"),
            withRef(stringField("entity_sku", 6), "Crate", "crateBySku", "sku"),
            withRef(stringField("crate_id", 7), "Crate", "crate", "id"),
            withRef(stringField("stub_id", 8), "Stub", "stub", null));
    withOptional(
        line, withRef(scalar("maybe_sku", 5, Type.TYPE_STRING), "Product", "maybe", "sku"));
    return shopFile(
        List.of(),
        message(
            "Product",
            stringField("id", 1),
            stringField("sku", 2),
            scalar("code", 3, Type.TYPE_INT32)),
        withEntity(message("Crate", stringField("id", 1), stringField("sku", 2)), "id", null),
        withEntity(message("Stub", stringField("id", 1)), "id", false),
        line);
  }

  @Test
  void aRefToTheTargetsDefaultKeyReadsTheDefaultLoader() {
    String source = squashed(wiring(refsFile()));

    assertTrue(
        source.contains(
            ".dataFetcher(\"product\", env -> { String id = Sources.source(env,"
                + " Line.class).productId(); return id.isEmpty() ? null : Edges.loadOne(env,"
                + " Product.class, id); })"),
        source);
    // An explicit key equal to the entity key is still the default.
    assertTrue(source.contains("Edges.loadOne(env, Crate.class, id); })"), source);
  }

  @Test
  void aRefToAnotherKeyReadsTheLoaderNamedForThatKey() {
    String source = squashed(wiring(refsFile()));

    assertTrue(
        source.contains(
            "Edges.loadOne(env, Product.class, id, DataLoaders.name(Product.class," + " \"sku\"))"),
        source);
    assertTrue(
        source.contains(
            ".dataFetcher(\"manyBySku\", env -> Edges.loadMany(env, Product.class, Sources.source(env,"
                + " Line.class).productSkus(), DataLoaders.name(Product.class, \"sku\")))"),
        source);
    assertTrue(
        source.contains(
            "Edges.loadOne(env, Crate.class, id, DataLoaders.name(Crate.class, \"sku\"))"),
        source);
    assertTrue(source.contains("import bijnagte.recordbuf.graphql.DataLoaders;"), source);
  }

  @Test
  void anIdAtItsProtoDefaultSkipsTheLookupForEachScalarKind() {
    String source = squashed(wiring(refsFile()));

    assertTrue(
        source.contains(
            ".dataFetcher(\"byCode\", env -> { int id = Sources.source(env,"
                + " Line.class).productCode(); return id == 0 ? null : Edges.loadOne(env,"
                + " Product.class, id, DataLoaders.name(Product.class, \"code\")); })"),
        source);
    assertTrue(
        source.contains(
            ".dataFetcher(\"stub\", env -> { String id = Sources.source(env,"
                + " Line.class).stubId(); return id.isEmpty() ? null : Stub.builder().id(id).build(); })"),
        source);
  }

  @Test
  void anOptionalIdKeepsTheNullCheckAndNeverTreatsTheEmptyStringAsUnset() {
    String source = squashed(wiring(refsFile()));

    assertTrue(
        source.contains(
            ".dataFetcher(\"maybe\", env -> Edges.loadOne(env, Product.class,"
                + " Sources.source(env, Line.class).maybeSku(), DataLoaders.name(Product.class,"
                + " \"sku\")))"),
        source);
  }

  // --- entities ---

  @Test
  void oneEntityHandlerIsEmittedPerEntityMessage() {
    String source = squashed(shopWiring());

    assertTrue(source.contains("public Map<String, EntityHandler<?>> entities()"), source);
    assertTrue(
        source.contains("Map.entry(\"Pet\", EntityHandler.loaded(Pet.class, \"id\", UUID.class))"),
        source);
    assertTrue(
        source.contains(
            "Map.entry(\"Order\", EntityHandler.loaded(Order.class, \"id\", UUID.class))"),
        source);
    assertTrue(
        source.contains(
            "Map.entry(\"Customer\", EntityHandler.stub(Customer.class, \"id\", String.class,"
                + " key -> Customer.builder().id(key).build()))"),
        source);
  }

  @Test
  void aFileWithoutEntitiesHasNoEntitiesMethod() {
    String source = wiring(OTHER);

    assertFalse(source.contains("entities()"), source);
    assertFalse(source.contains("EntityHandler"), source);
  }

  // --- rendering ---

  @Test
  void theOutputIsFormatterIdempotent() {
    String source = shopWiring();

    assertEquals(source, GoogleJavaFormatter.getInstance().format(source));
  }

  @Test
  void theOutputUsesNoReflectionOrDefaultPropertyFetching() {
    String source = shopWiring();

    assertFalse(source.contains("PropertyDataFetcher"), source);
    assertFalse(source.contains("System.out"), source);
    assertFalse(source.contains("java.lang.reflect"), source);
    assertFalse(source.contains("getDeclared"), source);
  }

  @Test
  void aMessageWithoutVisibleFieldsGetsAPlaceholderFetcherThatIsNull() {
    FileDescriptorProto file = shopFile(List.of(), message("Empty"));

    String source = squashed(wiring(file));

    assertTrue(source.contains(".dataFetcher(\"_\", env -> null)"), source);
  }

  // --- input-only messages ---

  @Test
  void anInputOnlyMessageHasNoObjectWiringAndABothMessageKeepsIt() {
    FileDescriptorProto file =
        shopFile(
            List.of(),
            withUsage(message("CreateThing", stringField("name", 1)), 2),
            withUsage(message("Both", stringField("name", 1)), 3));

    String source = squashed(wiringWithInputs(file, file));

    assertFalse(source.contains("wireCreateThing("), source);
    assertFalse(source.contains("\"CreateThing\""), source);
    assertTrue(source.contains("wireBoth(wiring)"), source);
  }

  @Test
  void anInputOnlyMessageDropsItsUnionsAndEntryWiring() {
    DescriptorProto.Builder input =
        withUsage(
            withOneof(
                message("CreateThing", stringField("name", 1)),
                "kind",
                scalar("sku", 2, Type.TYPE_STRING),
                scalar("code", 3, Type.TYPE_INT32)),
            2);
    withMap(input, "labels", 4, Type.TYPE_STRING, Type.TYPE_STRING, null);
    FileDescriptorProto file = shopFile(List.of(), input);

    String source = wiringWithInputs(file, file);

    assertFalse(source.contains("CreateThing"), source);
    assertFalse(source.contains("LabelsEntry"), source);
  }

  // --- views (U7 of the view composition plan) ---

  private static String viewWiring(String path, List<FileDescriptorProto> files, String... names) {
    return squashed(
        Objects.requireNonNull(GraphQlFixtures.generateViews(files, names).get(path), path));
  }

  private static String shopViewWiring() {
    return viewWiring("shop/ShopGraphQlWiring.java", List.of(ViewSchemas.shop()), ViewSchemas.SHOP);
  }

  @Test
  void aViewFileDeclaresItsInterfacesAndEveryImplementingRecord() {
    String source = shopViewWiring();

    assertTrue(
        source.contains(
            "public Set<String> interfaces() { return Set.of(\"PetIdView\", \"PetDataView\","
                + " \"PetMetadataView\", \"PetSummaryView\", \"OrderIdView\","
                + " \"OrderLineIdView\", \"OuterInnerView\"); }"),
        source);
    assertTrue(source.contains("public Map<Class<?>, String> interfaceImplementations()"), source);
    assertTrue(source.contains("Map.entry(Pet.class, \"Pet\")"), source);
    assertTrue(source.contains("Map.entry(PetData.class, \"PetData\")"), source);
    assertTrue(source.contains("Map.entry(Outer.Sibling.class, \"OuterSibling\")"), source);
    assertFalse(source.contains("Map.entry(Holder.class"), source);
    assertFalse(source.contains("Map.entry(Outer.class"), source);
  }

  @Test
  void aCompositeReadsItsFlatAccessorsAndTheViewsUnion() {
    String source = shopViewWiring();

    assertTrue(
        source.contains(".dataFetcher(\"name\", env -> Sources.source(env, Pet.class).name())"),
        source);
    assertTrue(
        source.contains(".dataFetcher(\"kind\", env -> Sources.source(env, Pet.class).kind())"),
        source);
    assertTrue(
        source.contains(
            ".dataFetcher(\"addedAt\", env -> Sources.source(env, Pet.class).addedAt())"),
        source);
    assertFalse(source.contains("\"petId\""), source);
    assertFalse(source.contains("wirePetKind"), source);
    assertTrue(source.contains("wirePetDataKind(wiring)"), source);
  }

  @Test
  void aCompositeInAnotherFileDeclaresNoInterfaceButItsImplementingRecord() {
    List<FileDescriptorProto> files = List.of(ViewSchemas.shop(), GraphQlFixtures.viewZoo());
    String source =
        viewWiring("zoo/ZooGraphQlWiring.java", files, ViewSchemas.SHOP, GraphQlFixtures.ZOO_FILE);

    assertFalse(source.contains("interfaces()"), source);
    assertTrue(source.contains("Map.entry(Animal.class, \"Animal\")"), source);
    assertTrue(
        source.contains(".dataFetcher(\"kind\", env -> Sources.source(env, Animal.class).kind())"),
        source);
  }

  @Test
  void aLeafOfANullableViewIsNullGuarded() {
    List<FileDescriptorProto> files = List.of(GraphQlFixtures.viewTags());
    String source = viewWiring("shop/TagsGraphQlWiring.java", files, GraphQlFixtures.TAGS_FILE);

    assertTrue(
        source.contains(
            "Map<String, String> value = Sources.source(env, Box.class).attrs(); return value =="
                + " null ? null : List.copyOf(value.entrySet());"),
        source);
    assertTrue(
        source.contains(
            "String id = Sources.source(env, Box.class).ownerId(); return id == null ||"
                + " id.isEmpty() ? null :"),
        source);
    assertTrue(
        source.contains(
            "List<String> ids = Sources.source(env, Box.class).friendIds(); return ids == null ?"
                + " null :"),
        source);
    assertTrue(
        source.contains(".dataFetcher(\"tags\", env -> Sources.source(env, Crate.class).tags())"),
        source);
  }

  @Test
  void anEnumOfANullableViewIsNullOnlyWhenTheViewIsAbsent() {
    List<FileDescriptorProto> files = List.of(GraphQlFixtures.viewTags());
    String source = viewWiring("shop/TagsGraphQlWiring.java", files, GraphQlFixtures.TAGS_FILE);

    assertTrue(
        source.contains("dataFetcher(\"grade\", env -> Sources.source(env, Box.class).grade())"),
        source);
  }

  @Test
  void aFileWithoutViewsHasNoInterfaceMethods() {
    String source = shopWiring();

    assertFalse(source.contains("interfaces()"), source);
    assertFalse(source.contains("interfaceImplementations()"), source);
  }
}
