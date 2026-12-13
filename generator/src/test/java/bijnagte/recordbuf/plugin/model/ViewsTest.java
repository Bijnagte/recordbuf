package bijnagte.recordbuf.plugin.model;

import static bijnagte.recordbuf.plugin.model.RelationDescriptors.field;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.fieldNamed;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.file;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.messageNamed;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.UnknownFieldSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * U2 of the message view composition plan: the request-wide {@link Views} index decides which
 * messages are views (declared, or inferred within the run), resolves each view interface name,
 * rejects invalid flatten graphs and flat-name collisions, and records its results on the model.
 */
@SuppressWarnings("BadImport")
class ViewsTest {

  private static final String SHOP = "shop.proto";
  private static final String IDS = "ids.proto";
  private static final int VIEW_TAG = 50025;
  private static final int FLATTEN_TAG = 50026;
  private static final int CONSTRAINTS_TAG = 50013;
  private static final int VIEW_NAMING_TAG = 50027;
  private static final ViewNaming NO_PLUGIN_RULE = new ViewNaming(null, null);

  // --- option encoding ---

  private static UnknownFieldSet.Field lengthDelimited(UnknownFieldSet inner) {
    return UnknownFieldSet.Field.newBuilder().addLengthDelimited(inner.toByteString()).build();
  }

  private static UnknownFieldSet.Field string(String value) {
    return UnknownFieldSet.Field.newBuilder()
        .addLengthDelimited(ByteString.copyFromUtf8(value))
        .build();
  }

  private static UnknownFieldSet.Field varintOne() {
    return UnknownFieldSet.Field.newBuilder().addVarint(1).build();
  }

  /** The {@code (recordbuf.view)} option; a {@code null} name leaves the name unset. */
  private static DescriptorProto.Builder view(DescriptorProto.Builder m, @Nullable String name) {
    UnknownFieldSet.Builder options = UnknownFieldSet.newBuilder();
    if (name != null) {
      options.addField(1, string(name));
    }
    return m.setOptions(
        MessageOptions.newBuilder()
            .setUnknownFields(
                UnknownFieldSet.newBuilder()
                    .addField(VIEW_TAG, lengthDelimited(options.build()))
                    .build()));
  }

  private static FieldDescriptorProto.Builder withOption(
      FieldDescriptorProto.Builder f, int tag, UnknownFieldSet.Field value) {
    UnknownFieldSet merged =
        UnknownFieldSet.newBuilder(f.getOptions().getUnknownFields()).addField(tag, value).build();
    return f.setOptions(FieldOptions.newBuilder().setUnknownFields(merged));
  }

  /** A singular message field of type {@code .shop.<type>}. */
  private static FieldDescriptorProto.Builder messageField(String name, int number, String type) {
    return field(name, number, Type.TYPE_MESSAGE, Label.LABEL_OPTIONAL)
        .setTypeName(".shop." + type);
  }

  /**
   * A nullable flattened singular message field of type {@code .shop.<type>}: {@code
   * (recordbuf.flatten) = {nullable: true}}.
   */
  private static FieldDescriptorProto.Builder flat(String name, int number, String type) {
    UnknownFieldSet nullable = UnknownFieldSet.newBuilder().addField(1, varintOne()).build();
    return withOption(messageField(name, number, type), FLATTEN_TAG, lengthDelimited(nullable));
  }

  /** A required flattened field: {@code (recordbuf.flatten) = {}}. */
  private static FieldDescriptorProto.Builder requiredFlat(String name, int number, String type) {
    return withOption(
        messageField(name, number, type),
        FLATTEN_TAG,
        lengthDelimited(UnknownFieldSet.getDefaultInstance()));
  }

  private static FileDescriptorProto withNaming(
      FileDescriptorProto file, @Nullable String prefix, @Nullable String suffix) {
    UnknownFieldSet.Builder naming = UnknownFieldSet.newBuilder();
    if (prefix != null) {
      naming.addField(1, string(prefix));
    }
    if (suffix != null) {
      naming.addField(2, string(suffix));
    }
    return file.toBuilder()
        .setOptions(
            FileOptions.newBuilder()
                .setUnknownFields(
                    UnknownFieldSet.newBuilder()
                        .addField(VIEW_NAMING_TAG, lengthDelimited(naming.build()))
                        .build()))
        .build();
  }

  private static DescriptorProto.Builder withOneof(
      DescriptorProto.Builder m, String oneof, FieldDescriptorProto.Builder... members) {
    int index = m.getOneofDeclCount();
    m.addOneofDecl(OneofDescriptorProto.newBuilder().setName(oneof));
    for (FieldDescriptorProto.Builder member : members) {
      m.addField(member.setOneofIndex(index));
    }
    return m;
  }

  // --- running the index ---

  /** Loads {@code generating} of {@code all}, indexes the views and applies them to each file. */
  private static Map<String, ProtoFile> run(
      List<FileDescriptorProto> all, List<String> generating, ViewNaming pluginRule) {
    FileTable table = new FileTable("");
    table.addAll(all);
    Map<String, ProtoFile> loaded = new LinkedHashMap<>();
    for (String name : generating) {
      FileDescriptorProto fdp = Objects.requireNonNull(table.byName(name), name);
      loaded.put(name, new ModelLoader(table, table.javaPackage(fdp)).load(fdp));
    }
    Views views = Views.of(table, loaded, pluginRule);
    Map<String, ProtoFile> applied = new LinkedHashMap<>();
    loaded.forEach((name, plain) -> applied.put(name, views.apply(plain)));
    return applied;
  }

  /** Runs a single generated file with no plugin rule. */
  private static ProtoFile runOne(FileDescriptorProto file) {
    return Objects.requireNonNull(
        run(List.of(file), List.of(file.getName()), NO_PLUGIN_RULE).get(file.getName()));
  }

  private static String failureOf(List<FileDescriptorProto> all, List<String> generating) {
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> run(all, generating, NO_PLUGIN_RULE));
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  private static String failureOf(FileDescriptorProto file) {
    return failureOf(List.of(file), List.of(file.getName()));
  }

  private static String interfaceOf(ProtoFile file, String message) {
    return Objects.requireNonNull(messageNamed(file, message).viewInterface(), message).fqn();
  }

  private static FlattenedView flattenedOf(Message composite, String field) {
    return Objects.requireNonNull(fieldNamed(composite, field).flattened(), field);
  }

  /** {@code PetId { string id = 1; }}. */
  private static DescriptorProto.Builder petId() {
    return message("PetId", stringField("id", 1));
  }

  /** {@code Pet { PetId pet_id = 1 [flatten]; string nickname = 2; }}. */
  private static DescriptorProto.Builder pet() {
    return message("Pet", flat("pet_id", 1, "PetId"), stringField("nickname", 2));
  }

  // --- deciding views and recording them ---

  @Test
  void declaredViewGetsTheDefaultInterfaceName() {
    ProtoFile shop = runOne(file(SHOP, null, view(petId(), null), pet()));

    assertEquals("shop.PetIdView", interfaceOf(shop, "PetId"));
    FlattenedView flattened = flattenedOf(messageNamed(shop, "Pet"), "pet_id");
    assertEquals("PetId", flattened.view().name());
    assertEquals("shop.PetIdView", flattened.viewInterface().fqn());
    assertFalse(flattened.required());
    assertNull(messageNamed(shop, "Pet").viewInterface());
    assertNull(fieldNamed(messageNamed(shop, "Pet"), "nickname").flattened());
  }

  @Test
  void declaredViewThatNothingFlattensStillGetsItsInterface() {
    ProtoFile shop = runOne(file(SHOP, null, view(petId(), null)));

    assertEquals("shop.PetIdView", interfaceOf(shop, "PetId"));
  }

  @Test
  void undeclaredSameRunViewIsInferred() {
    ProtoFile shop = runOne(file(SHOP, null, petId(), pet()));

    assertEquals("shop.PetIdView", interfaceOf(shop, "PetId"));
    assertEquals(
        "shop.PetIdView", flattenedOf(messageNamed(shop, "Pet"), "pet_id").viewInterface().fqn());
  }

  @Test
  void flattenWithoutNullableIsRequired() {
    DescriptorProto.Builder pet = message("Pet", requiredFlat("pet_id", 1, "PetId"));

    ProtoFile shop = runOne(file(SHOP, null, petId(), pet));

    Field petIdField = fieldNamed(messageNamed(shop, "Pet"), "pet_id");
    assertTrue(flattenedOf(messageNamed(shop, "Pet"), "pet_id").required());
    Constraints implied = Objects.requireNonNull(petIdField.constraints());
    assertTrue(implied.notNull(), "the flatten implies not_null");
  }

  @Test
  void flattenWithAnExplicitNotNullIsRequired() {
    UnknownFieldSet notNull = UnknownFieldSet.newBuilder().addField(1, varintOne()).build();
    DescriptorProto.Builder pet =
        message(
            "Pet",
            withOption(
                requiredFlat("pet_id", 1, "PetId"), CONSTRAINTS_TAG, lengthDelimited(notNull)));

    ProtoFile shop = runOne(file(SHOP, null, petId(), pet));

    assertTrue(flattenedOf(messageNamed(shop, "Pet"), "pet_id").required());
  }

  @Test
  void nullableFlattenWithNotNullFails() {
    UnknownFieldSet notNull = UnknownFieldSet.newBuilder().addField(1, varintOne()).build();
    DescriptorProto.Builder pet =
        message(
            "Pet",
            withOption(flat("pet_id", 1, "PetId"), CONSTRAINTS_TAG, lengthDelimited(notNull)));

    String m = failureOf(file(SHOP, null, petId(), pet));

    assertTrue(m.contains("recordbuf.flatten sets nullable on field \"pet_id\""), m);
    assertTrue(m.contains("not_null"), m);
  }

  @Test
  void nestedViewInterfaceSitsBesideTheNestedRecord() {
    DescriptorProto.Builder outer =
        message("Outer", flat("inner", 1, "Outer.Inner"))
            .addNestedType(view(message("Inner", stringField("id", 1)), null));

    ProtoFile shop = runOne(file(SHOP, null, outer));

    Message inner = messageNamed(shop, "Outer").nestedMessages().get(0);
    assertEquals("shop.Outer.InnerView", Objects.requireNonNull(inner.viewInterface()).fqn());
    assertEquals(
        "shop.Outer.InnerView",
        flattenedOf(messageNamed(shop, "Outer"), "inner").viewInterface().fqn());
  }

  // --- imported views (AE5) ---

  @Test
  void undeclaredImportedViewFailsAskingForTheDeclaration() {
    FileDescriptorProto ids = file(IDS, null, petId());
    FileDescriptorProto shop = file(SHOP, null, pet()).toBuilder().addDependency(IDS).build();

    String m = failureOf(List.of(ids, shop), List.of(SHOP));

    assertTrue(m.contains("field \"pet_id\" of message shop.Pet"), m);
    assertTrue(m.contains("shop.PetId"), m);
    assertTrue(m.contains(IDS + " is not generated in this run"), m);
    assertTrue(m.contains("(recordbuf.view)"), m);
  }

  @Test
  void declaredImportedViewPassesWithItsModel() {
    FileDescriptorProto ids = file(IDS, null, view(petId(), null));
    FileDescriptorProto shop = file(SHOP, null, pet()).toBuilder().addDependency(IDS).build();

    Map<String, ProtoFile> out = run(List.of(ids, shop), List.of(SHOP), NO_PLUGIN_RULE);

    FlattenedView flattened =
        flattenedOf(messageNamed(Objects.requireNonNull(out.get(SHOP)), "Pet"), "pet_id");
    assertEquals("shop.PetIdView", flattened.viewInterface().fqn());
    assertEquals("id", flattened.view().fields().get(0).name());
    assertEquals("shop.PetId", flattened.view().type().fqn());
  }

  // --- interface naming (R7-R9) ---

  @Test
  void explicitNameWinsOverEveryRule() {
    FileDescriptorProto shop =
        withNaming(file(SHOP, null, view(petId(), "Identified"), pet()), "I", "Shape");

    ProtoFile out =
        Objects.requireNonNull(
            run(List.of(shop), List.of(SHOP), new ViewNaming("P", "Facet")).get(SHOP));

    assertEquals("shop.Identified", interfaceOf(out, "PetId"));
  }

  @Test
  void fileSuffixBeatsThePluginSuffix() {
    FileDescriptorProto shop = withNaming(file(SHOP, null, view(petId(), null)), null, "Shape");

    ProtoFile out =
        Objects.requireNonNull(
            run(List.of(shop), List.of(SHOP), new ViewNaming(null, "Facet")).get(SHOP));

    assertEquals("shop.PetIdShape", interfaceOf(out, "PetId"));
  }

  @Test
  void pluginPrefixAppliesWhenTheFileSetsOnlyTheSuffix() {
    FileDescriptorProto shop = withNaming(file(SHOP, null, view(petId(), null)), null, "Shape");

    ProtoFile out =
        Objects.requireNonNull(
            run(List.of(shop), List.of(SHOP), new ViewNaming("I", "Facet")).get(SHOP));

    assertEquals("shop.IPetIdShape", interfaceOf(out, "PetId"));
  }

  @Test
  void emptyFilePrefixOverridesThePluginPrefix() {
    FileDescriptorProto shop = withNaming(file(SHOP, null, view(petId(), null)), "", null);

    ProtoFile out =
        Objects.requireNonNull(
            run(List.of(shop), List.of(SHOP), new ViewNaming("I", "Facet")).get(SHOP));

    assertEquals("shop.PetIdFacet", interfaceOf(out, "PetId"));
  }

  @Test
  void emptyExplicitNameFails() {
    String m = failureOf(file(SHOP, null, view(petId(), ""), pet()));

    assertTrue(m.contains("recordbuf.view on message shop.PetId has an empty name"), m);
  }

  @Test
  void interfaceNameThatIsNoJavaIdentifierFails() {
    String m = failureOf(file(SHOP, null, view(petId(), "1Bad")));

    assertTrue(m.contains("\"1Bad\"") && m.contains("not a valid Java identifier"), m);
  }

  @Test
  void interfaceNameOfATypeTheFileDeclaresFails() {
    String m = failureOf(file(SHOP, null, view(petId(), "Pet"), pet()));

    assertTrue(m.contains("shop.Pet") && m.contains("already a type"), m);
  }

  @Test
  void interfaceNameOfTheViewsOwnOneofFails() {
    DescriptorProto.Builder petId =
        withOneof(view(petId(), null), "pet_id_view", stringField("uuid", 2));

    String m = failureOf(file(SHOP, null, petId));

    assertTrue(m.contains("PetIdView") && m.contains("oneof"), m);
  }

  @Test
  void twoViewsWithTheSameInterfaceFail() {
    DescriptorProto.Builder owner = view(message("Owner", stringField("name", 1)), "Shared");

    String m = failureOf(file(SHOP, null, view(petId(), "Shared"), owner));

    assertTrue(m.contains("shop.Shared") && m.contains("also the view interface"), m);
  }

  @Test
  void nestedInterfaceNamedLikeAnEnclosingRecordFails() {
    DescriptorProto.Builder outer =
        message("Outer").addNestedType(view(message("Inner", stringField("id", 1)), "Outer"));

    String m = failureOf(file(SHOP, null, outer));

    assertTrue(m.contains("enclosing record"), m);
  }

  @Test
  void nestedInterfaceNamedLikeAOneofBesideItFails() {
    DescriptorProto.Builder outer =
        withOneof(message("Outer"), "inner_view", stringField("code", 1))
            .addNestedType(view(message("Inner", stringField("id", 1)), null));

    String m = failureOf(file(SHOP, null, outer));

    assertTrue(m.contains("already the oneof interface shop.Outer.InnerView"), m);
  }

  @Test
  void interfaceNamedLikeATypeNestedInTheViewFails() {
    DescriptorProto.Builder withMessage =
        view(petId(), "Part").addNestedType(message("Part", stringField("code", 1)));
    DescriptorProto.Builder withEnum =
        view(message("Owner", stringField("name", 1)), "Kind")
            .addEnumType(
                EnumDescriptorProto.newBuilder()
                    .setName("Kind")
                    .addValue(EnumValueDescriptorProto.newBuilder().setName("KIND_UNSPECIFIED")));

    String m = failureOf(file(SHOP, null, withMessage, withEnum));

    assertTrue(m.contains("own nested type shop.PetId.Part"), m);
    assertTrue(m.contains("own nested type shop.Owner.Kind"), m);
  }

  // --- flat name collisions (R6, R35, AE4) ---

  @Test
  void twoViewsWithTheSameLeafFailNamingBothAndTheField() {
    DescriptorProto.Builder data = message("PetData", stringField("name", 1));
    DescriptorProto.Builder owner = message("Owner", stringField("name", 1));
    DescriptorProto.Builder pet =
        message("Pet", flat("data", 1, "PetData"), flat("owner", 2, "Owner"));

    String m = failureOf(file(SHOP, null, data, owner, pet));

    assertTrue(m.contains("message shop.Pet"), m);
    assertTrue(m.contains("\"name\""), m);
    assertTrue(m.contains("shop.PetData.name") && m.contains("shop.Owner.name"), m);
  }

  @Test
  void leafNamedLikeAFlattenedFieldFails() {
    DescriptorProto.Builder metadata = message("PetMetadata", stringField("metadata", 1));
    DescriptorProto.Builder pet = message("Pet", flat("metadata", 1, "PetMetadata"));

    String m = failureOf(file(SHOP, null, metadata, pet));

    assertTrue(m.contains("\"metadata\""), m);
    assertTrue(m.contains("shop.PetMetadata.metadata") && m.contains("shop.Pet.metadata"), m);
  }

  @Test
  void leafNamedLikeACarrierFails() {
    DescriptorProto.Builder data = message("PetData", stringField("unknown_fields", 1));
    DescriptorProto.Builder pet = message("Pet", flat("data", 1, "PetData"));

    String m = failureOf(file(SHOP, null, data, pet));

    assertTrue(m.contains("\"unknownFields\"") && m.contains("carrier"), m);
  }

  @Test
  void fieldNamedLikeAViewSubBuilderFails() {
    DescriptorProto.Builder data = message("PetData", stringField("name", 1));
    DescriptorProto.Builder pet =
        message("Pet", flat("data", 1, "PetData"), stringField("data_builder", 2));

    String m = failureOf(file(SHOP, null, data, pet));

    assertTrue(m.contains("\"dataBuilder\"") && m.contains("sub-builder"), m);
  }

  @Test
  void leafNamedLikeAToViewMethodFails() {
    DescriptorProto.Builder data = message("PetData", stringField("to_pet_id", 1));
    DescriptorProto.Builder pet =
        message("Pet", flat("pet_id", 1, "PetId"), flat("data", 2, "PetData"));

    String m = failureOf(file(SHOP, null, petId(), data, pet));

    assertTrue(m.contains("\"toPetId\""), m);
  }

  @Test
  void oneofInAViewClashingWithACompositeFieldFails() {
    DescriptorProto.Builder data =
        withOneof(message("PetData"), "kind", stringField("dog", 1), stringField("cat", 2));
    DescriptorProto.Builder pet =
        message("Pet", flat("data", 1, "PetData"), stringField("kind", 2));

    String m = failureOf(file(SHOP, null, data, pet));

    assertTrue(m.contains("\"kind\""), m);
    assertTrue(m.contains("oneof shop.PetData.kind") && m.contains("field shop.Pet.kind"), m);
  }

  @Test
  void compositeWithoutClashesPasses() {
    DescriptorProto.Builder data =
        withOneof(
            message("PetData", stringField("name", 1)),
            "kind",
            stringField("dog", 2),
            stringField("cat", 3));
    DescriptorProto.Builder pet =
        message(
            "Pet",
            flat("pet_id", 1, "PetId"),
            flat("data", 2, "PetData"),
            stringField("nickname", 3));

    ProtoFile shop = runOne(file(SHOP, null, petId(), data, pet));

    assertEquals("shop.PetDataView", interfaceOf(shop, "PetData"));
  }

  // --- view trees (R31, R32, AE7) ---

  @Test
  void nestedFlatteningExposesTheTreeTransitively() {
    DescriptorProto.Builder orderId = message("OrderId", stringField("id", 1));
    DescriptorProto.Builder orderLineId =
        message(
            "OrderLineId",
            requiredFlat("order_id", 1, "OrderId"),
            field("line", 2, Type.TYPE_INT32, Label.LABEL_OPTIONAL));
    DescriptorProto.Builder orderLine =
        message("OrderLine", flat("order_line_id", 1, "OrderLineId"), stringField("note", 2));

    ProtoFile shop = runOne(file(SHOP, null, orderId, orderLineId, orderLine));

    assertEquals("shop.OrderIdView", interfaceOf(shop, "OrderId"));
    assertEquals("shop.OrderLineIdView", interfaceOf(shop, "OrderLineId"));
    FlattenedView lineId = flattenedOf(messageNamed(shop, "OrderLine"), "order_line_id");
    assertEquals("shop.OrderLineIdView", lineId.viewInterface().fqn());
    FlattenedView inner = flattenedOf(lineId.view(), "order_id");
    assertEquals("shop.OrderIdView", inner.viewInterface().fqn());
    assertTrue(inner.required());
    assertEquals("id", inner.view().fields().get(0).name());
  }

  @Test
  void leafCollisionAcrossTheTreeFails() {
    DescriptorProto.Builder orderId = message("OrderId", stringField("id", 1));
    DescriptorProto.Builder orderLineId =
        message("OrderLineId", flat("order_id", 1, "OrderId"), stringField("note", 2));
    DescriptorProto.Builder orderLine =
        message("OrderLine", flat("order_line_id", 1, "OrderLineId"), stringField("id", 2));

    String m = failureOf(file(SHOP, null, orderId, orderLineId, orderLine));

    assertTrue(m.contains("message shop.OrderLine") && m.contains("shop.OrderId.id"), m);
  }

  @Test
  void diamondFails() {
    DescriptorProto.Builder orderId = message("OrderId", stringField("id", 1));
    DescriptorProto.Builder left = message("Left", flat("left_id", 1, "OrderId"));
    DescriptorProto.Builder right = message("Right", flat("right_id", 1, "OrderId"));
    DescriptorProto.Builder both =
        message("Both", flat("left", 1, "Left"), flat("right", 2, "Right"));

    String m = failureOf(file(SHOP, null, orderId, left, right, both));

    assertTrue(m.contains("message shop.Both") && m.contains("reaches view shop.OrderId"), m);
    assertTrue(m.contains("shop.Left.left_id") && m.contains("shop.Right.right_id"), m);
  }

  @Test
  void requiringAViewNestedInTheCompositeFails() {
    DescriptorProto.Builder outer =
        message("Outer", requiredFlat("inner", 1, "Outer.Inner"))
            .addNestedType(view(message("Inner", stringField("id", 1)), null));

    String m = failureOf(file(SHOP, null, outer));

    assertTrue(m.contains("message shop.Outer requires view shop.Outer.Inner"), m);
    assertTrue(
        m.contains(
            "move the view out of shop.Outer or mark the field (recordbuf.flatten) = {nullable: true}"),
        m);
  }

  @Test
  void viewInterfaceThatWouldExtendAnInterfaceNestedInItsOwnRecordFails() {
    DescriptorProto.Builder order =
        view(message("Order", requiredFlat("line", 1, "Order.Line")), null)
            .addNestedType(view(message("Line", stringField("no", 1)), null));

    String m = failureOf(file(SHOP, null, order));

    assertTrue(m.contains("message shop.Order requires view shop.Order.Line"), m);
  }

  @Test
  void requiringANestedViewThroughAnotherViewFailsNamingThePath() {
    DescriptorProto.Builder outer =
        message("Outer", requiredFlat("tag", 1, "Tag"))
            .addNestedType(view(message("Inner", stringField("id", 1)), null));
    DescriptorProto.Builder tag = message("Tag", requiredFlat("inner", 1, "Outer.Inner"));

    String m = failureOf(file(SHOP, null, outer, tag));

    assertTrue(m.contains("message shop.Outer requires view shop.Outer.Inner"), m);
    assertTrue(m.contains("through shop.Outer.tag > shop.Tag.inner"), m);
  }

  @Test
  void aNullableNestedViewAndARequiredSiblingNestedViewPass() {
    DescriptorProto.Builder outer =
        message("Outer", flat("b", 1, "Outer.B"))
            .addNestedType(message("A", requiredFlat("b", 1, "Outer.B")))
            .addNestedType(view(message("B", stringField("id", 1)), null));

    ProtoFile shop = runOne(file(SHOP, null, outer));

    Message a = messageNamed(shop, "Outer").nestedMessages().get(0);
    assertTrue(flattenedOf(a, "b").required());
    assertFalse(flattenedOf(messageNamed(shop, "Outer"), "b").required());
  }

  @Test
  void directCycleFails() {
    DescriptorProto.Builder node = message("Node", flat("next", 1, "Node"));

    String m = failureOf(file(SHOP, null, node));

    assertTrue(m.contains("cycle") && m.contains("shop.Node -> shop.Node"), m);
  }

  @Test
  void indirectCycleFails() {
    DescriptorProto.Builder a = message("A", flat("b", 1, "B"));
    DescriptorProto.Builder b = message("B", flat("a", 1, "A"));

    String m = failureOf(file(SHOP, null, a, b));

    assertTrue(m.contains("cycle") && m.contains("shop.A -> shop.B -> shop.A"), m);
  }

  @Test
  void everyConflictIsListedInOneFailure() {
    DescriptorProto.Builder node = message("Node", flat("next", 1, "Node"));
    DescriptorProto.Builder data = message("PetData", stringField("jsonExtras", 1));
    DescriptorProto.Builder pet = message("Pet", flat("data", 1, "PetData"));

    String m = failureOf(file(SHOP, null, node, data, pet));

    assertTrue(m.contains("cycle") && m.contains("\"jsonExtras\""), m);
  }

  // --- R30 ---

  @Test
  void runWithoutViewOptionsLeavesTheModelsUnchanged() {
    DescriptorProto.Builder pet =
        message("Pet", messageField("pet_id", 1, "PetId"), stringField("name", 2));
    FileDescriptorProto shop = file(SHOP, null, petId(), pet);
    FileTable table = new FileTable("");
    table.addAll(List.of(shop));
    ProtoFile plain = new ModelLoader(table, "shop").load(shop);

    Views views = Views.of(table, Map.of(SHOP, plain), new ViewNaming("I", "Facet"));

    assertSame(plain, views.apply(plain));
  }

  @Test
  void fileWithoutViewOptionsIsUnchangedInARunWithViews() {
    FileDescriptorProto shop = file(SHOP, null, petId(), pet());
    FileDescriptorProto other = file("other.proto", null, message("Plain", stringField("name", 1)));
    FileTable table = new FileTable("");
    table.addAll(List.of(shop, other));
    ProtoFile plainShop = new ModelLoader(table, "shop").load(shop);
    ProtoFile plainOther = new ModelLoader(table, "shop").load(other);

    Views views =
        Views.of(table, Map.of(SHOP, plainShop, "other.proto", plainOther), NO_PLUGIN_RULE);

    assertEquals(plainOther, views.apply(plainOther));
  }
}
