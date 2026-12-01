package bijnagte.recordbuf.plugin.model;

import static bijnagte.recordbuf.plugin.model.RelationDescriptors.field;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.file;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withJsonIgnored;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.withRef;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import org.junit.jupiter.api.Test;

/**
 * U2 of the GraphQL input types plan: the request-wide input index. Files are hand-built; a file is
 * generated with the bridge on when {@link #on} builds it, and with the bridge off via {@link
 * #off}.
 */
@SuppressWarnings("BadImport")
class GraphQlInputsTest {

  private static final int GRAPHQL_USAGE_TAG = 50019;
  private static final long OUTPUT = 1;
  private static final long INPUT = 2;
  private static final long BOTH = 3;

  // --- fixture ---

  private static DescriptorProto.Builder declared(DescriptorProto.Builder m, long usage) {
    UnknownFieldSet option =
        UnknownFieldSet.newBuilder()
            .addField(
                GRAPHQL_USAGE_TAG, UnknownFieldSet.Field.newBuilder().addVarint(usage).build())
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
  private static GraphQlInputs index(
      List<FileDescriptorProto> generated, FileDescriptorProto... dependencies) {
    FileTable table = new FileTable("");
    table.addAll(generated);
    table.addAll(List.of(dependencies));
    Map<String, ProtoFile> models = new LinkedHashMap<>();
    for (FileDescriptorProto fdp : generated) {
      models.put(fdp.getName(), new ModelLoader(table, table.javaPackage(fdp)).load(fdp));
    }
    return GraphQlInputs.of(
        table, models, pf -> Boolean.TRUE.equals(pf.featureOption(Feature.GRAPHQL)));
  }

  private static GraphQlInputs index(FileDescriptorProto... generated) {
    return index(List.of(generated));
  }

  private static String failure(Runnable build) {
    IllegalStateException e = assertThrows(IllegalStateException.class, build::run);
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  // --- roots and closure ---

  @Test
  void noIndexMeansEveryMessageEmitsOnlyOutput() {
    GraphQlInputs none = GraphQlInputs.none();

    assertFalse(none.emitsInput("shop.Order"));
    assertTrue(none.emitsOutput("shop.Order"));
  }

  @Test
  void undeclaredMessagesOutsideAnyRootEmitOnlyOutput() {
    GraphQlInputs inputs = index(on("shop.proto", message("Order", stringField("id", 1))));

    assertFalse(inputs.emitsInput("shop.Order"));
    assertTrue(inputs.emitsOutput("shop.Order"));
  }

  @Test
  void inputRootMarksItselfAndAnUndeclaredNestedMessage() {
    GraphQlInputs inputs =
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
    GraphQlInputs inputs =
        index(on("shop.proto", declared(message("Pet", stringField("id", 1)), BOTH)));

    assertTrue(inputs.emitsInput("shop.Pet"));
    assertTrue(inputs.emitsOutput("shop.Pet"));
  }

  @Test
  void nestedMessageDeclaredInputIsARoot() {
    GraphQlInputs inputs =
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
    GraphQlInputs inputs =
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
    GraphQlInputs inputs =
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

    GraphQlInputs inputs =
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
  void closureSkipsJsonIgnoredFields() {
    GraphQlInputs inputs =
        index(
            on(
                "shop.proto",
                declared(
                    message("Order", withJsonIgnored(ref("internal", 1, ".shop.Internal"))), INPUT),
                message("Internal", stringField("secret", 1))));

    assertFalse(inputs.emitsInput("shop.Internal"));
  }

  @Test
  void bridgeOffFileContributesNoRootsEvenWhenItDeclaresInput() {
    GraphQlInputs inputs =
        index(
            off("order.proto", declared(message("Order", ref("line", 1, ".shop.Line")), INPUT)),
            on("line.proto", message("Line", stringField("sku", 1))));

    assertFalse(inputs.emitsInput("shop.Order"));
    assertFalse(inputs.emitsInput("shop.Line"));
  }

  @Test
  void messageReachedTwiceAndThroughARecursiveFieldIsVisitedOnce() {
    GraphQlInputs inputs =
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
  void aJsonIgnoredRefFieldMayNameAnInputMessage() {
    GraphQlInputs inputs =
        index(
            on(
                "shop.proto",
                message(
                    "Reply",
                    withJsonIgnored(withRef(stringField("order_id", 1), "Order", "order", null))),
                declared(message("Order", stringField("id", 1)), INPUT)));

    assertTrue(inputs.emitsInput("shop.Order"));
  }

  @Test
  void regularTypeInAFileWithTheBridgeOffMayReferenceAnInputMessage() {
    GraphQlInputs inputs =
        index(
            off("reply.proto", message("Reply", ref("order", 1, ".shop.Order"))),
            on("order.proto", declared(message("Order", stringField("id", 1)), INPUT)));

    assertTrue(inputs.emitsInput("shop.Order"));
  }

  @Test
  void inputOnlyMessageMayReferenceAnotherInputOnlyMessage() {
    GraphQlInputs inputs =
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
}
