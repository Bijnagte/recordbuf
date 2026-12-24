package bijnagte.recordbuf.plugin.jsonschema;

import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.TIMESTAMP;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.messageField;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.repeated;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.scalar;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withMap;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withOneof;
import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.withOptional;
import static bijnagte.recordbuf.plugin.jsonschema.JsonSchemaTests.allInputs;
import static bijnagte.recordbuf.plugin.jsonschema.JsonSchemaTests.strings;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.core.ViewSchemas;
import com.google.protobuf.AnyProto;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.DurationProto;
import com.google.protobuf.FieldMaskProto;
import com.google.protobuf.StructProto;
import com.google.protobuf.TimestampProto;
import com.google.protobuf.WrappersProto;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import recordbuf.FieldConstraints;
import recordbuf.MessageUsage;
import recordbuf.RecordbufOptions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The output definition of a message, which says what its record writes, against the input
 * definition, which says what it reads.
 */
@SuppressWarnings("BadImport")
class JsonSchemaDirectionTest {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final String BASE = "https://recordbuf.test/";
  private static final String SECONDS_NANOS = "{\"seconds\":\"1\",\"nanos\":2}";
  private static final String TEXT = "\"2026-01-01T00:00:00Z\"";
  private static final String PATH = "jsonschema/shop/shop.schema.json";

  private static final List<FileDescriptorProto> WELL_KNOWN =
      Stream.of(
              AnyProto.getDescriptor(),
              DurationProto.getDescriptor(),
              FieldMaskProto.getDescriptor(),
              StructProto.getDescriptor(),
              TimestampProto.getDescriptor(),
              WrappersProto.getDescriptor())
          .map(FileDescriptor::toProto)
          .toList();

  private static FieldDescriptorProto.Builder options(
      FieldDescriptorProto.Builder f, Consumer<FieldOptions.Builder> set) {
    FieldOptions.Builder o = f.getOptions().toBuilder();
    set.accept(o);
    return f.setOptions(o);
  }

  private static FieldDescriptorProto.Builder constrained(
      FieldDescriptorProto.Builder f, Consumer<FieldConstraints.Builder> set) {
    FieldConstraints.Builder c = FieldConstraints.newBuilder();
    set.accept(c);
    return options(f, o -> o.setExtension(RecordbufOptions.constraints, c.build()));
  }

  private static FieldDescriptorProto.Builder javaType(
      FieldDescriptorProto.Builder f, String type) {
    return options(f, o -> o.setExtension(RecordbufOptions.javaType, type));
  }

  private static FieldDescriptorProto.Builder canonical(FieldDescriptorProto.Builder f) {
    return options(f, o -> o.setExtension(RecordbufOptions.jacksonFormat, "canonical"));
  }

  private static DescriptorProto.Builder usage(DescriptorProto.Builder m, MessageUsage usage) {
    return m.setOptions(
        MessageOptions.newBuilder(m.getOptions()).setExtension(RecordbufOptions.usage, usage));
  }

  private static FileDescriptorProto shop(DescriptorProto.Builder... messages) {
    FileDescriptorProto.Builder f =
        FileDescriptorProto.newBuilder()
            .setName("shop.proto")
            .setPackage("shop")
            .setSyntax("proto3");
    WELL_KNOWN.forEach(file -> f.addDependency(file.getName()));
    for (DescriptorProto.Builder m : messages) {
      f.addMessageType(m);
    }
    return f.build();
  }

  /** Every schema that a run over {@code files} writes for the files it generates. */
  private static Map<String, String> run(List<FileDescriptorProto> files, String... generating) {
    List<FileDescriptorProto> all = Stream.concat(WELL_KNOWN.stream(), files.stream()).toList();
    Map<String, String> out =
        ViewSchemas.generate("avro=off,grpc=off,jsonschema=on", all, generating);
    out.keySet().removeIf(path -> !path.endsWith(".schema.json"));
    return out;
  }

  private static JsonNode defs(Map<String, String> schemas) {
    return MAPPER.readTree(Objects.requireNonNull(schemas.get(PATH))).path("$defs");
  }

  private static JsonNode defs(FileDescriptorProto file) {
    return defs(run(List.of(file), file.getName()));
  }

  private static void check(
      Map<String, String> schemas, String definition, boolean valid, String json) {
    Map<String, String> served = new LinkedHashMap<>();
    schemas.forEach((path, text) -> served.put(BASE + path, text));
    Schema schema =
        SchemaRegistry.withDefaultDialect(
                SpecificationVersion.DRAFT_2020_12, builder -> builder.schemas(served))
            .getSchema(SchemaLocation.of(BASE + PATH + "#/$defs/" + definition));
    var errors = schema.validate(MAPPER.readTree(json));
    assertEquals(valid, errors.isEmpty(), definition + " " + json + ": " + errors);
  }

  /** Checks {@code json} against both definitions of the message {@code T} of {@code file}. */
  private static void check(FileDescriptorProto file, String json, boolean output, boolean input) {
    Map<String, String> schemas = run(List.of(allInputs(file)), file.getName());
    check(schemas, "T", output, json);
    check(schemas, "TInput", input, json);
  }

  // --- which definitions exist ---

  @Test
  void aFileWithoutInputsHasOutputDefinitionsOnly() {
    JsonNode defs = defs(shop(message("Pet", stringField("name", 1))));

    assertEquals(List.of("Pet"), List.copyOf(defs.propertyNames()));
  }

  @Test
  void anInputMessageHasNoOutputDefinition() {
    JsonNode defs =
        defs(
            shop(
                usage(
                    message("Place", messageField("pet", 1, ".shop.Pet")),
                    MessageUsage.RECORDBUF_USAGE_INPUT),
                message("Pet", stringField("name", 1))));

    assertEquals(List.of("PlaceInput", "Pet", "PetInput"), List.copyOf(defs.propertyNames()));
    assertEquals(
        "#/$defs/PetInput", defs.path("PlaceInput").at("/properties/pet/anyOf/0/$ref").asString());
  }

  @Test
  void aNameUsedTwiceFailsAndNamesBoth() {
    DescriptorProto.Builder petInput = message("PetInput", stringField("name", 1));
    DescriptorProto.Builder outer =
        message("Outer")
            .addNestedType(
                usage(message("Inner", stringField("a", 1)), MessageUsage.RECORDBUF_USAGE_BOTH))
            .addNestedType(message("InnerInput", stringField("a", 1)));
    FileDescriptorProto clash =
        shop(
            usage(message("Pet", stringField("name", 1)), MessageUsage.RECORDBUF_USAGE_BOTH),
            petInput);

    String message = failure(clash);
    assertTrue(message.contains("the input of shop.Pet"), message);
    assertTrue(message.contains("the message shop.PetInput"), message);
    assertTrue(failure(shop(outer)).contains("Outer.InnerInput twice"));
    assertEquals(
        List.of("Pet", "PetInput"),
        List.copyOf(defs(shop(message("Pet", stringField("name", 1)), petInput)).propertyNames()));
  }

  @Test
  void twoImportedMessagesOfOneNameFailWhenBothNeedAnInputHere() {
    List<FileDescriptorProto> files = new ArrayList<>();
    FileDescriptorProto.Builder order =
        shop(
            usage(
                message(
                    "Order", messageField("a", 1, ".a.Money"), messageField("b", 2, ".b.Money")),
                MessageUsage.RECORDBUF_USAGE_INPUT))
            .toBuilder();
    for (String pkg : List.of("a", "b")) {
      files.add(
          FileDescriptorProto.newBuilder()
              .setName(pkg + ".proto")
              .setPackage(pkg)
              .setSyntax("proto3")
              .addMessageType(message("Money", stringField("amount", 1)))
              .build());
      order.addDependency(pkg + ".proto");
    }
    files.add(order.build());

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> run(files, "shop.proto"));

    String message = Objects.requireNonNull(e.getMessage());
    assertTrue(message.contains("MoneyInput twice"), message);
    assertTrue(message.contains("a.Money") && message.contains("b.Money"), message);
  }

  private static String failure(FileDescriptorProto file) {
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> defs(file));
    return Objects.requireNonNull(e.getMessage());
  }

  // --- required and null ---

  @Test
  void anOutputHasEveryPropertyARecordAlwaysWrites() {
    DescriptorProto.Builder t =
        message(
            "T",
            stringField("name", 1),
            scalar("count", 2, Type.TYPE_INT64),
            repeated("tags", 3, Type.TYPE_STRING),
            messageField("at", 4, TIMESTAMP),
            constrained(messageField("must", 5, TIMESTAMP), c -> c.setNotNull(true)),
            javaType(stringField("id", 6), "java.util.UUID"),
            constrained(
                javaType(stringField("key", 7), "java.util.UUID"), c -> c.setNotNull(true)));
    withMap(t, "labels", 8, Type.TYPE_STRING, Type.TYPE_STRING, null);
    withOptional(t, constrained(stringField("nick", 9), c -> c.setNotBlank(true)));
    JsonNode defs = defs(allInputs(shop(t)));

    assertEquals(
        List.of("name", "count", "tags", "must", "key", "labels"),
        strings(defs.path("T").path("required")));
    assertEquals(List.of("must", "key", "nick"), strings(defs.path("TInput").path("required")));
  }

  @Test
  void onlyAnInputTakesNull() {
    FileDescriptorProto file =
        shop(
            message(
                "T",
                messageField("at", 1, TIMESTAMP),
                messageField("value", 2, ".google.protobuf.Value")));

    check(file, "{}", true, true);
    check(file, "{\"at\":null}", false, true);
    check(file, "{\"value\":null}", true, true);
  }

  @Test
  void onlyAnInputHasLimitsAndDefaults() {
    FileDescriptorProto file =
        shop(
            message(
                "T",
                constrained(scalar("price", 1, Type.TYPE_INT64), c -> c.setMin(0)),
                constrained(stringField("name", 2), c -> c.setNotBlank(true))));

    check(file, "{\"price\":-1,\"name\":\"\"}", true, false);
    check(file, "{\"name\":\"Rex\"}", false, true);
  }

  // --- forms ---

  @Test
  void aTemporalHasOneFormInAnOutputAndEveryReadableOneInAnInput() {
    FileDescriptorProto file =
        shop(
            message(
                "T",
                messageField("at", 1, TIMESTAMP),
                canonical(messageField("exact", 2, TIMESTAMP)),
                messageField("took", 3, ".google.protobuf.Duration"),
                canonical(
                    messageField("laps", 4, ".google.protobuf.Duration")
                        .setLabel(Label.LABEL_REPEATED))));

    check(file, "{\"laps\":[],\"at\":" + TEXT + "}", true, true);
    check(file, "{\"laps\":[],\"at\":" + SECONDS_NANOS + "}", false, true);
    check(file, "{\"laps\":[],\"at\":1}", false, true);
    check(file, "{\"laps\":[],\"at\":1.5}", false, false);
    check(file, "{\"laps\":[],\"exact\":" + SECONDS_NANOS + "}", true, true);
    check(file, "{\"laps\":[],\"exact\":" + TEXT + "}", false, true);
    check(file, "{\"laps\":[],\"exact\":{\"seconds\":1,\"nanos\":2}}", false, true);
    check(file, "{\"laps\":[" + SECONDS_NANOS + "]}", true, true);
    check(file, "{\"laps\":[\"PT1S\",1]}", false, true);
    check(file, "{\"laps\":[],\"took\":\"PT-1.5S\"}", true, true);
  }

  /** The codec takes no such map, so only {@code proto_mode=native} gets here: no full run. */
  @Test
  void aTemporalMapValueHasTheFormsOfJacksonItself() {
    DescriptorProto.Builder t = message("T");
    withMap(t, "times", 1, Type.TYPE_STRING, Type.TYPE_MESSAGE, TIMESTAMP);
    FileDescriptorProto timestamp = TimestampProto.getDescriptor().toProto();
    FileDescriptorProto file =
        shop(t).toBuilder().clearDependency().addDependency(timestamp.getName()).build();
    Map<String, String> schemas =
        Map.of(PATH, JsonSchemaTests.document(allInputs(file), timestamp).toString());

    for (String definition : List.of("T", "TInput")) {
      check(schemas, definition, true, "{\"times\":{\"a\":" + TEXT + "}}");
      check(schemas, definition, false, "{\"times\":{\"a\":" + SECONDS_NANOS + "}}");
    }
    check(schemas, "T", false, "{\"times\":{\"a\":1.5}}");
    check(schemas, "TInput", true, "{\"times\":{\"a\":1.5}}");
  }

  @Test
  void otherWellKnownTypesHaveTheFormThatIsWritten() {
    FileDescriptorProto file =
        shop(
            message(
                "T",
                messageField("i", 1, ".google.protobuf.Int64Value"),
                messageField("u", 2, ".google.protobuf.UInt64Value"),
                messageField("mask", 3, ".google.protobuf.FieldMask"),
                messageField("any", 4, ".google.protobuf.Any"),
                messageField("d", 5, ".google.protobuf.DoubleValue")));

    check(file, "{\"i\":1,\"u\":18446744073709551615,\"mask\":[\"a\"]}", true, true);
    check(file, "{\"i\":\"1\"}", false, true);
    check(file, "{\"u\":\"1\"}", false, true);
    check(file, "{\"mask\":\"a\"}", false, false);
    check(file, "{\"any\":{\"typeUrl\":\"t\",\"value\":null}}", true, true);
    check(file, "{\"any\":{\"value\":\"\"}}", false, true);
    check(file, "{\"d\":\"NaN\"}", true, true);
  }

  // --- oneofs ---

  @Test
  void anOutputOneofIsTheDiscriminatorAndItsMemberOrNeither() {
    DescriptorProto.Builder t = message("T");
    withOneof(t, "kind", stringField("dog", 1), stringField("cat", 2));
    withOneof(t, "size", stringField("cm", 3), messageField("any", 4, ".google.protobuf.Value"));
    FileDescriptorProto file = shop(t);

    check(file, "{}", true, true);
    check(file, "{\"kind\":\"dog\",\"dog\":\"\"}", true, true);
    check(file, "{\"kind\":\"dog\",\"dog\":\"\",\"size\":\"cm\",\"cm\":\"1\"}", true, true);
    check(file, "{\"size\":\"any\",\"any\":null}", true, true);
    check(file, "{\"dog\":\"\"}", false, true);
    check(file, "{\"kind\":\"dog\"}", false, false);
    check(file, "{\"kind\":\"dog\",\"cat\":\"\"}", false, false);
    check(file, "{\"kind\":\"cow\"}", false, false);
  }

  // --- views and other runs ---

  @Test
  void aRequiredViewWithoutADefinitionInADirectionIsInlined() {
    DescriptorProto.Builder change = ViewSchemas.view("Change", stringField("note", 1));
    DescriptorProto.Builder t = message("T", ViewSchemas.flat("change", 1, "Change", true));

    JsonNode inputView = defs(shop(usage(change, MessageUsage.RECORDBUF_USAGE_INPUT), t));
    JsonNode outputView =
        defs(
            shop(
                usage(change, MessageUsage.RECORDBUF_USAGE_OUTPUT),
                usage(t, MessageUsage.RECORDBUF_USAGE_BOTH)));

    assertEquals(List.of("note"), strings(inputView.path("T").path("required")));
    assertTrue(inputView.path("T").path("allOf").isMissingNode());
    assertEquals("#/$defs/Change", outputView.at("/T/allOf/0/$ref").asString());
    assertTrue(outputView.path("TInput").path("properties").has("note"));
    assertTrue(outputView.path("ChangeInput").isMissingNode());
  }

  @Test
  void anInputOfAMessageFromAnotherRunIsDefinedWhereItIsUsed() {
    FileDescriptorProto shared =
        FileDescriptorProto.newBuilder()
            .setName("shared.proto")
            .setPackage("shared")
            .setSyntax("proto3")
            .addMessageType(
                message(
                    "Money",
                    constrained(scalar("amount", 1, Type.TYPE_INT64), c -> c.setMin(0)),
                    messageField("currency", 2, ".shared.Currency")))
            .addMessageType(message("Currency", stringField("code", 1)))
            .addMessageType(
                usage(
                    message("Address", stringField("street", 1)),
                    MessageUsage.RECORDBUF_USAGE_BOTH))
            .build();
    FileDescriptorProto order =
        shop(
                usage(
                    message(
                        "T",
                        messageField("total", 1, ".shared.Money"),
                        messageField("to", 2, ".shared.Address")),
                    MessageUsage.RECORDBUF_USAGE_BOTH))
            .toBuilder()
            .addDependency("shared.proto")
            .build();

    Map<String, String> schemas = run(List.of(shared, order), "shop.proto");
    schemas.putAll(run(List.of(shared), "shared.proto"));
    JsonNode defs = defs(schemas);

    assertEquals(
        List.of("T", "TInput", "MoneyInput", "CurrencyInput"), List.copyOf(defs.propertyNames()));
    assertEquals(
        "../shared/shared.schema.json#/$defs/Money",
        defs.at("/T/properties/total/$ref").asString());
    assertEquals(
        "../shared/shared.schema.json#/$defs/AddressInput",
        defs.at("/TInput/properties/to/anyOf/0/$ref").asString());
    assertFalse(
        String.valueOf(schemas.get("jsonschema/shared/shared.schema.json")).contains("MoneyInput"));
    check(schemas, "TInput", true, "{\"total\":{\"currency\":{\"code\":\"EUR\"}},\"to\":{}}");
    check(schemas, "TInput", false, "{\"total\":{\"amount\":-1}}");
    check(schemas, "TInput", false, "{\"total\":{\"currency\":{\"code\":1}}}");
  }
}
