package bijnagte.recordbuf.plugin.model;

import static bijnagte.recordbuf.plugin.model.RelationDescriptors.field;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.file;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withRef;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.core.ViewSchemas;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.UnknownFieldSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The request-wide input index of each format. Files are hand-built; {@link #on} builds one with
 * the GraphQL bridge on, {@link #off} with it off. The JSON Schema tests give the files whose
 * bridge is off by name.
 */
@SuppressWarnings("BadImport")
class InputTypesTest {

  private static final int USAGE_TAG = 50019;
  private static final long OUTPUT = 1;
  private static final long INPUT = 2;
  private static final long BOTH = 3;

  // --- fixture ---

  private static DescriptorProto.Builder declared(DescriptorProto.Builder m, long usage) {
    UnknownFieldSet option =
        UnknownFieldSet.newBuilder()
            .addField(USAGE_TAG, UnknownFieldSet.Field.newBuilder().addVarint(usage).build())
            .build();
    return m.setOptions(MessageOptions.newBuilder().setUnknownFields(option));
  }

  private static FieldDescriptorProto.Builder ref(String name, int number, String type) {
    return field(name, number, Type.TYPE_MESSAGE, Label.LABEL_OPTIONAL).setTypeName(type);
  }

  private static FieldDescriptorProto.Builder repeatedRef(String name, int number, String type) {
    return field(name, number, Type.TYPE_MESSAGE, Label.LABEL_REPEATED).setTypeName(type);
  }

  /** A {@code map<string, valueType>} field named {@code name} on a message named {@code owner}. */
  private static DescriptorProto.Builder withMap(
      DescriptorProto.Builder owner, String name, String valueType) {
    String entry = Character.toUpperCase(name.charAt(0)) + name.substring(1) + "Entry";
    return owner
        .addNestedType(
            DescriptorProto.newBuilder()
                .setName(entry)
                .setOptions(MessageOptions.newBuilder().setMapEntry(true))
                .addField(stringField("key", 1))
                .addField(ref("value", 2, valueType)))
        .addField(
            repeatedRef(name, owner.getFieldCount() + 1, ".shop." + owner.getName() + "." + entry));
  }

  /** A oneof named {@code choice} whose only member is a message of the given type. */
  private static DescriptorProto.Builder withOneofMember(
      DescriptorProto.Builder owner, String member, String type) {
    return owner
        .addOneofDecl(OneofDescriptorProto.newBuilder().setName("choice"))
        .addField(ref(member, owner.getFieldCount() + 1, type).setOneofIndex(0));
  }

  private static FileDescriptorProto withService(FileDescriptorProto file, String... requestTypes) {
    ServiceDescriptorProto.Builder service = ServiceDescriptorProto.newBuilder().setName("Shop");
    int i = 0;
    for (String type : requestTypes) {
      service.addMethod(
          MethodDescriptorProto.newBuilder()
              .setName("Call" + i++)
              .setInputType(type)
              .setOutputType(".shop.Reply"));
    }
    return file.toBuilder().addService(service).build();
  }

  private static FileDescriptorProto on(String name, DescriptorProto.Builder... messages) {
    return file(name, true, messages);
  }

  private static FileDescriptorProto off(String name, DescriptorProto.Builder... messages) {
    return file(name, false, messages);
  }

  /**
   * The index of a request that generates {@code generated} and also knows {@code dependencies}.
   */
  private static InputTypes index(
      InputTypes.Format format,
      Predicate<ProtoFile> enabled,
      List<FileDescriptorProto> generated,
      FileDescriptorProto... dependencies) {
    List<FileDescriptorProto> request =
        Protos.complete(Stream.concat(generated.stream(), Stream.of(dependencies)).toList());
    FileTable table = new FileTable("");
    table.addAll(request);
    Map<String, ProtoFile> models = new LinkedHashMap<>();
    for (FileDescriptorProto fdp : generated) {
      // Loading declares a missing type; the index must not see that.
      FileTable loading = new FileTable("");
      loading.addAll(request);
      models.put(fdp.getName(), Protos.load(loading, table.javaPackage(fdp), fdp));
    }
    return InputTypes.of(table, models, format, enabled);
  }

  /** The GraphQL index of a request. */
  private static InputTypes index(
      List<FileDescriptorProto> generated, FileDescriptorProto... dependencies) {
    return index(
        InputTypes.Format.GRAPHQL,
        pf -> Boolean.TRUE.equals(pf.featureOption(Feature.GRAPHQL)),
        generated,
        dependencies);
  }

  private static InputTypes index(FileDescriptorProto... generated) {
    return index(List.of(generated));
  }

  private static String failure(Runnable build) {
    IllegalStateException e = assertThrows(IllegalStateException.class, build::run);
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  // --- roots and closure ---

  @Test
  void noIndexMeansEveryMessageEmitsOnlyOutput() {
    InputTypes none = InputTypes.none();

    assertFalse(none.emitsInput("shop.Order"));
    assertTrue(none.emitsOutput("shop.Order"));
  }

  @Test
  void undeclaredMessagesOutsideAnyRootEmitOnlyOutput() {
    InputTypes inputs = index(on("shop.proto", message("Order", stringField("id", 1))));

    assertFalse(inputs.emitsInput("shop.Order"));
    assertTrue(inputs.emitsOutput("shop.Order"));
  }

  @Test
  void inputRootMarksItselfAndAnUndeclaredNestedMessage() {
    InputTypes inputs =
        index(
            on(
                "shop.proto",
                declared(message("Order", ref("line", 1, ".shop.Line")), INPUT),
                message("Line", stringField("sku", 1))));

    assertTrue(inputs.emitsInput("shop.Order"));
    assertFalse(inputs.emitsOutput("shop.Order"), "the input-only root has no regular type");
    assertTrue(inputs.emitsInput("shop.Line"));
    assertTrue(inputs.emitsOutput("shop.Line"), "the reached message is used both ways");
  }

  @Test
  void bothRootEmitsBothTypes() {
    InputTypes inputs =
        index(on("shop.proto", declared(message("Pet", stringField("id", 1)), BOTH)));

    assertTrue(inputs.emitsInput("shop.Pet"));
    assertTrue(inputs.emitsOutput("shop.Pet"));
  }

  @Test
  void nestedMessageDeclaredInputIsARoot() {
    InputTypes inputs =
        index(
            on(
                "shop.proto",
                message("Order", stringField("id", 1))
                    .addNestedType(declared(message("Draft", ref("line", 1, ".shop.Line")), INPUT)),
                message("Line", stringField("sku", 1))));

    assertTrue(inputs.emitsInput("shop.Order.Draft"));
    assertTrue(inputs.emitsInput("shop.Line"));
    assertFalse(inputs.emitsInput("shop.Order"));
  }

  @Test
  void serviceRequestTypeIsARootWithoutADeclaration() {
    InputTypes inputs =
        index(
            withService(
                on(
                    "shop.proto",
                    message("Search", ref("filter", 1, ".shop.Filter")),
                    message("Filter", stringField("text", 1)),
                    message("Reply", stringField("id", 1))),
                ".shop.Search"));

    assertTrue(inputs.emitsInput("shop.Search"));
    assertTrue(inputs.emitsInput("shop.Filter"));
    assertTrue(inputs.emitsOutput("shop.Search"));
    assertFalse(inputs.emitsInput("shop.Reply"));
  }

  @Test
  void rootReachesAMessageInAnotherGeneratedFile() {
    InputTypes inputs =
        index(
            on("order.proto", declared(message("Order", ref("line", 1, ".shop.Line")), INPUT)),
            on("line.proto", message("Line", stringField("sku", 1))));

    assertTrue(inputs.emitsInput("shop.Line"));
    assertTrue(inputs.emitsOutput("shop.Line"));
  }

  @Test
  void closureFollowsRepeatedMapValueAndOneofMembersAndStopsAtWellKnownTypes() {
    DescriptorProto.Builder root =
        withOneofMember(
            withMap(
                declared(
                    message(
                        "Order",
                        repeatedRef("lines", 1, ".shop.Line"),
                        ref("placed", 2, ".google.protobuf.Timestamp")),
                    INPUT),
                "notes",
                ".shop.Note"),
            "gift",
            ".shop.Gift");

    InputTypes inputs =
        index(
            on(
                "shop.proto",
                root,
                message("Line", stringField("sku", 1)),
                message("Note", stringField("text", 1)),
                message("Gift", stringField("to", 1))));

    assertTrue(inputs.emitsInput("shop.Line"));
    assertTrue(inputs.emitsInput("shop.Note"));
    assertTrue(inputs.emitsInput("shop.Gift"));
    assertFalse(inputs.emitsInput("google.protobuf.Timestamp"));
  }

  @Test
  void bridgeOffFileContributesNoRootsEvenWhenItDeclaresInput() {
    InputTypes inputs =
        index(
            off("order.proto", declared(message("Order", ref("line", 1, ".shop.Line")), INPUT)),
            on("line.proto", message("Line", stringField("sku", 1))));

    assertFalse(inputs.emitsInput("shop.Order"));
    assertFalse(inputs.emitsInput("shop.Line"));
  }

  @Test
  void messageReachedTwiceAndThroughARecursiveFieldIsVisitedOnce() {
    InputTypes inputs =
        index(
            withService(
                on(
                    "shop.proto",
                    declared(
                        message(
                            "Order",
                            ref("billing", 1, ".shop.Address"),
                            ref("shipping", 2, ".shop.Address")),
                        INPUT),
                    message(
                        "Address",
                        ref("previous", 1, ".shop.Address"),
                        ref("owner", 2, ".shop.Person")),
                    message("Person", ref("address", 1, ".shop.Address")),
                    message("Reply", stringField("id", 1))),
                ".shop.Person"));

    assertTrue(inputs.emitsInput("shop.Order"));
    assertTrue(inputs.emitsInput("shop.Address"));
    assertTrue(inputs.emitsInput("shop.Person"));
  }

  // --- conflicts ---

  @Test
  void rootReachingAnOutputMessageFailsNamingBoth() {
    FileDescriptorProto shop =
        on(
            "shop.proto",
            declared(message("Order", ref("line", 1, ".shop.Line")), INPUT),
            declared(message("Line", stringField("sku", 1)), OUTPUT));

    String m = failure(() -> index(shop));

    assertTrue(m.contains("shop.Line") && m.contains("shop.Order") && m.contains("OUTPUT"), m);
  }

  @Test
  void serviceRequestTypeDeclaredOutputFails() {
    FileDescriptorProto shop =
        withService(
            on(
                "shop.proto",
                declared(message("Search", stringField("text", 1)), OUTPUT),
                message("Reply", stringField("id", 1))),
            ".shop.Search");

    String m = failure(() -> index(shop));

    assertTrue(m.contains("shop.proto") && m.contains("shop.Search") && m.contains("OUTPUT"), m);
  }

  @Test
  void regularTypeReferencingAnInputMessageFailsInTheSameFile() {
    FileDescriptorProto shop =
        on(
            "shop.proto",
            message("Reply", ref("order", 1, ".shop.Order")),
            declared(message("Order", stringField("id", 1)), INPUT));

    String m = failure(() -> index(shop));

    assertTrue(m.contains("shop.Reply") && m.contains("shop.Order") && m.contains("INPUT"), m);
  }

  @Test
  void regularTypeReferencingAnInputMessageFailsAcrossFiles() {
    FileDescriptorProto reply = on("reply.proto", message("Reply", ref("order", 1, ".shop.Order")));
    FileDescriptorProto order =
        on("order.proto", declared(message("Order", stringField("id", 1)), INPUT));

    String m = failure(() -> index(reply, order));

    assertTrue(
        m.contains("reply.proto") && m.contains("shop.Reply") && m.contains("shop.Order"), m);
  }

  @Test
  void regularTypeWhoseRefEdgeNamesAnInputMessageFails() {
    FileDescriptorProto shop =
        on(
            "shop.proto",
            message("Reply", withRef(stringField("order_id", 1), "Order", "order", null)),
            declared(message("Order", stringField("id", 1)), INPUT));

    String m = failure(() -> index(shop));

    assertTrue(
        m.contains("shop.Reply")
            && m.contains("shop.Order")
            && m.contains("order_id")
            && m.contains("INPUT"),
        m);
  }

  @Test
  void regularTypeInAFileWithTheBridgeOffMayReferenceAnInputMessage() {
    InputTypes inputs =
        index(
            off("reply.proto", message("Reply", ref("order", 1, ".shop.Order"))),
            on("order.proto", declared(message("Order", stringField("id", 1)), INPUT)));

    assertTrue(inputs.emitsInput("shop.Order"));
  }

  @Test
  void inputOnlyMessageMayReferenceAnotherInputOnlyMessage() {
    InputTypes inputs =
        index(
            on(
                "shop.proto",
                declared(message("Order", ref("line", 1, ".shop.Line")), INPUT),
                declared(message("Line", stringField("sku", 1)), INPUT)));

    assertTrue(inputs.emitsInput("shop.Line"));
    assertFalse(inputs.emitsOutput("shop.Line"));
  }

  @Test
  void rootReachingAMessageOfAFileNotGeneratedInThisRunFails() {
    FileDescriptorProto order =
        on("order.proto", declared(message("Order", ref("line", 1, ".shop.Line")), INPUT));
    FileDescriptorProto line = on("line.proto", message("Line", stringField("sku", 1)));

    String m = failure(() -> index(List.of(order), line));

    assertTrue(
        m.contains("shop.Order")
            && m.contains("shop.Line")
            && m.contains("line.proto")
            && m.contains("not generated"),
        m);
  }

  @Test
  void rootReachingAMessageOfAFileWithTheBridgeOffFails() {
    FileDescriptorProto order =
        on("order.proto", declared(message("Order", ref("line", 1, ".shop.Line")), INPUT));
    FileDescriptorProto line = off("line.proto", message("Line", stringField("sku", 1)));

    String m = failure(() -> index(order, line));

    assertTrue(
        m.contains("shop.Order")
            && m.contains("shop.Line")
            && m.contains("line.proto")
            && m.contains("bridge off"),
        m);
  }

  @Test
  void serviceRequestTypeOfAFileNotGeneratedInThisRunFails() {
    FileDescriptorProto shop =
        withService(on("shop.proto", message("Reply", stringField("id", 1))), ".shop.Search");
    FileDescriptorProto search = on("search.proto", message("Search", stringField("text", 1)));

    String m = failure(() -> index(List.of(shop), search));

    assertTrue(m.contains("shop.Search") && m.contains("search.proto"), m);
  }

  @Test
  void serviceRequestTypeThatIsNoMessageFails() {
    FileDescriptorProto shop =
        withService(on("shop.proto", message("Reply", stringField("id", 1))), ".shop.Missing");

    String m = failure(() -> index(shop));

    assertTrue(m.contains("shop.proto") && m.contains("shop.Missing"), m);
  }

  @Test
  void everyConflictIsReportedInOneFailure() {
    FileDescriptorProto shop =
        withService(
            on(
                "shop.proto",
                declared(message("Order", ref("line", 1, ".shop.Line")), INPUT),
                declared(message("Line", stringField("sku", 1)), OUTPUT),
                message("Reply", ref("order", 1, ".shop.Order"))),
            ".shop.Missing");

    String m = failure(() -> index(shop));

    assertTrue(m.contains("OUTPUT") && m.contains("shop.Line"), m);
    assertTrue(m.contains("shop.Reply") && m.contains("INPUT"), m);
    assertTrue(m.contains("shop.Missing"), m);
  }

  // --- JSON Schema ---

  /** The JSON Schema index, with the bridge on for every file not named in {@code off}. */
  private static InputTypes schemaIndex(
      Set<String> off, List<FileDescriptorProto> generated, FileDescriptorProto... dependencies) {
    return index(
        InputTypes.Format.JSON_SCHEMA, pf -> !off.contains(pf.fileName()), generated, dependencies);
  }

  private static InputTypes schemaIndex(
      List<FileDescriptorProto> generated, FileDescriptorProto... dependencies) {
    return schemaIndex(Set.of(), generated, dependencies);
  }

  private static FieldDescriptorProto.Builder view(
      String name, int number, String type, boolean required) {
    return ViewSchemas.flat(name, number, "View", required).setTypeName(type);
  }

  @Test
  void aRequiredViewIsAnInputForJsonSchemaOnly() {
    FileDescriptorProto shop =
        withService(
            on(
                "shop.proto",
                message("Status", ref("by", 1, ".shop.User")),
                message("User", stringField("name", 1)),
                message("Advance", view("change", 1, ".shop.Status", true)),
                message("Reply")),
            ".shop.Advance");

    InputTypes schema = schemaIndex(List.of(shop));
    InputTypes graphql = index(shop);

    assertTrue(schema.emitsInput("shop.Status"));
    assertTrue(schema.emitsInput("shop.User"));
    assertFalse(graphql.emitsInput("shop.Status"));
    assertTrue(graphql.emitsInput("shop.User"));
  }

  @Test
  void aNullableViewIsNoInputButWhatItsFieldsReachIs() {
    InputTypes schema =
        schemaIndex(
            List.of(
                on(
                    "shop.proto",
                    message("Status", ref("by", 1, ".shop.User")),
                    message("User", stringField("name", 1)),
                    declared(
                        message("Advance", view("change", 1, ".shop.Status", false)), INPUT))));

    assertFalse(schema.emitsInput("shop.Status"));
    assertTrue(schema.emitsInput("shop.User"));
  }

  @Test
  void anInputThatFlattensAnOutputViewInlinesItAndReachesItsFields() {
    InputTypes schema =
        schemaIndex(
            List.of(
                on(
                    "shop.proto",
                    declared(message("Status", ref("by", 1, ".shop.User")), OUTPUT),
                    message("User", stringField("name", 1)),
                    declared(message("Advance", view("change", 1, ".shop.Status", true)), INPUT))));

    assertFalse(schema.emitsInput("shop.Status"));
    assertTrue(schema.emitsInput("shop.User"));
  }

  @Test
  void anOutputThatFlattensAnInputViewChecksItsFieldsAsItsOwn() {
    DescriptorProto.Builder order = message("Order", view("change", 1, ".shop.Status", true));
    DescriptorProto.Builder secret = declared(message("Secret", stringField("s", 1)), INPUT);

    InputTypes schema =
        schemaIndex(
            List.of(
                on(
                    "shop.proto",
                    declared(message("Status", stringField("name", 1)), INPUT),
                    order)));
    String message =
        failure(() ->
            schemaIndex(
                List.of(
                    on(
                        "shop.proto",
                        declared(message("Status", ref("secret", 1, ".shop.Secret")), INPUT),
                        order,
                        secret))));

    assertFalse(schema.emitsOutput("shop.Status"));
    assertTrue(message.contains("JSON Schema input types have conflicts"), message);
    assertTrue(message.contains("shop.Order references shop.Secret"), message);
  }

  @Test
  void aRefToAnInputMessageIsNoJsonSchemaReference() {
    InputTypes schema =
        schemaIndex(
            List.of(
                on(
                    "shop.proto",
                    declared(message("Pet", stringField("id", 1)), INPUT),
                    message("Order", withRef(stringField("pet_id", 1), "Pet", "pet", "id")))));

    assertTrue(schema.emitsOutput("shop.Order"));
  }

  @Test
  void aMessageGeneratedElsewhereIsLocalUnlessItDeclaresThatItIsAnInput() {
    FileDescriptorProto shared =
        file(
            "shared.proto",
            true,
            message("Money", ref("currency", 1, ".shop.Currency")),
            message("Currency", stringField("code", 1)),
            declared(message("Address", ref("country", 1, ".shop.Country")), BOTH),
            message("Country", stringField("code", 1)));
    FileDescriptorProto shop =
        on(
            "shop.proto",
            declared(
                message("Order", ref("total", 1, ".shop.Money"), ref("to", 2, ".shop.Address")),
                INPUT));

    InputTypes schema = schemaIndex(List.of(shop), shared);

    assertEquals(
        List.of("shop.Money", "shop.Currency"), List.copyOf(schema.localInputs("shop.proto")));
    assertFalse(schema.emitsInput("shop.Money"));
    assertTrue(schema.emitsInput("shop.Address"));
    assertEquals(Set.of(), schema.localInputs("shared.proto"));
  }

  @Test
  void eachReferringDocumentGetsItsOwnLocalDefinition() {
    FileDescriptorProto shared =
        file("shared.proto", true, message("Money", stringField("amount", 1)));

    InputTypes schema =
        schemaIndex(
            List.of(
                on("a.proto", declared(message("A", ref("m", 1, ".shop.Money")), INPUT)),
                on("b.proto", declared(message("B", ref("m", 1, ".shop.Money")), INPUT))),
            shared);

    assertEquals(Set.of("shop.Money"), schema.localInputs("a.proto"));
    assertEquals(Set.of("shop.Money"), schema.localInputs("b.proto"));
  }

  @Test
  void aViewGeneratedElsewhereNeverFails() {
    for (long usage : new long[] {0, OUTPUT, INPUT, BOTH}) {
      FileDescriptorProto shared =
          file("shared.proto", true, declared(message("Status", stringField("name", 1)), usage));
      InputTypes schema =
          schemaIndex(
              List.of(
                  on(
                      "shop.proto",
                      declared(message("Advance", view("change", 1, ".shop.Status", true)), BOTH))),
              shared);

      assertEquals(usage == INPUT || usage == BOTH, schema.emitsInput("shop.Status"), "" + usage);
      assertEquals(usage != INPUT, schema.emitsOutput("shop.Status"), "" + usage);
      assertEquals(Set.of(), schema.localInputs("shop.proto"));
    }
  }

  @Test
  void aRequestTypeThisRunWritesNoSchemaForIsSkipped() {
    FileDescriptorProto shop =
        withService(on("shop.proto", message("Reply")), ".shop.Off", ".shop.Elsewhere");
    FileDescriptorProto off = on("off.proto", message("Off", stringField("a", 1)));
    FileDescriptorProto elsewhere =
        file("elsewhere.proto", true, message("Elsewhere", stringField("a", 1)));

    InputTypes schema = schemaIndex(Set.of("off.proto"), List.of(shop, off), elsewhere);

    assertFalse(schema.emitsInput("shop.Off"));
    assertFalse(schema.emitsInput("shop.Elsewhere"));
  }

  @Test
  void anInputThatReachesAFileWithTheSchemaOffFails() {
    FileDescriptorProto shop =
        on("shop.proto", declared(message("Order", ref("a", 1, ".shop.Off")), INPUT));
    FileDescriptorProto off = file("off.proto", true, message("Off", stringField("a", 1)));

    for (boolean generated : new boolean[] {true, false}) {
      String message =
          failure(() ->
              schemaIndex(
                  Set.of("off.proto"),
                  generated ? List.of(shop, off) : List.of(shop),
                  generated ? new FileDescriptorProto[0] : new FileDescriptorProto[] {off}));
      assertTrue(message.contains("off.proto has the JSON Schema bridge off"), message);
    }
  }
}
