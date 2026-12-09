package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.DescriptorProtos.SourceCodeInfo;
import com.google.protobuf.UnknownFieldSet;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The {@code micronaut_serde=on} shape of the Jackson surface (Micronaut Serialization instead of
 * Jackson databind): no annotation attribute Serde's processor rejects, a
 * {@code @JsonClassDescription} on every message record, a {@code jsonExtras} component Serde can
 * write, and a {@code @Nullable} repeated or map parameter on the JSON creator. Each case compares
 * {@code micronaut_serde=on} against the default output of the same message.
 */
class MicronautSerdeSurfaceTest {

  private static final String FILE = "event.proto";

  /**
   * {@code message Event { int32 id = 1; repeated string tags = 2; map<string, string> attrs = 3;
   * Timestamp seen = 4; oneof when { Timestamp at = 5; bytes blob = 6; } message Inner {} }}, where
   * {@code Event} has a two-sentence comment and {@code Inner} none.
   */
  private static FileDescriptorProto event(boolean jackson) {
    DescriptorProto.Builder attrsEntry =
        DescriptorProto.newBuilder()
            .setName("AttrsEntry")
            .setOptions(MessageOptions.newBuilder().setMapEntry(true))
            .addField(field("key", 1, FieldDescriptorProto.Type.TYPE_STRING))
            .addField(field("value", 2, FieldDescriptorProto.Type.TYPE_STRING));
    DescriptorProto.Builder msg =
        DescriptorProto.newBuilder()
            .setName("Event")
            .addField(field("id", 1, FieldDescriptorProto.Type.TYPE_INT32))
            .addField(
                field("tags", 2, FieldDescriptorProto.Type.TYPE_STRING)
                    .setLabel(Label.LABEL_REPEATED))
            .addField(
                field("attrs", 3, FieldDescriptorProto.Type.TYPE_MESSAGE)
                    .setLabel(Label.LABEL_REPEATED)
                    .setTypeName(".com.example.Event.AttrsEntry"))
            .addField(
                field("seen", 4, FieldDescriptorProto.Type.TYPE_MESSAGE)
                    .setTypeName(".google.protobuf.Timestamp"))
            .addField(
                field("at", 5, FieldDescriptorProto.Type.TYPE_MESSAGE)
                    .setTypeName(".google.protobuf.Timestamp")
                    .setOneofIndex(0))
            .addField(field("blob", 6, FieldDescriptorProto.Type.TYPE_BYTES).setOneofIndex(0))
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("when"))
            .addNestedType(attrsEntry)
            .addNestedType(DescriptorProto.newBuilder().setName("Inner"));
    FileDescriptorProto.Builder file =
        FileDescriptorProto.newBuilder()
            .setName(FILE)
            .setPackage("com.example")
            .setSyntax("proto3")
            .addDependency("google/protobuf/timestamp.proto")
            .addMessageType(msg)
            .addMessageType(DescriptorProto.newBuilder().setName("Bare"))
            .setSourceCodeInfo(
                SourceCodeInfo.newBuilder()
                    .addLocation(
                        SourceCodeInfo.Location.newBuilder()
                            .addAllPath(List.of(4, 0))
                            .addAllSpan(List.of(1, 0, 1))
                            .setLeadingComments(
                                " An event that\n happened. It carries\n more text.\n")));
    if (!jackson) {
      file.setOptions(
          FileOptions.newBuilder()
              .setUnknownFields(
                  UnknownFieldSet.newBuilder()
                      .addField(50004, UnknownFieldSet.Field.newBuilder().addVarint(0).build())
                      .build()));
    }
    return file.build();
  }

  private static FieldDescriptorProto.Builder field(
      String name, int number, FieldDescriptorProto.Type type) {
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setNumber(number)
        .setLabel(Label.LABEL_OPTIONAL)
        .setType(type);
  }

  /** The generated file named {@code name}, whitespace collapsed so annotations read as lines. */
  private static String render(FileDescriptorProto file, String parameter, String name) {
    CodeGeneratorResponse resp =
        new CodeGenerator()
            .generate(
                CodeGeneratorRequest.newBuilder()
                    .addProtoFile(
                        FileDescriptorProto.newBuilder()
                            .setName("google/protobuf/timestamp.proto")
                            .setPackage("google.protobuf")
                            .addMessageType(DescriptorProto.newBuilder().setName("Timestamp")))
                    .addProtoFile(file)
                    .addFileToGenerate(FILE)
                    .setParameter(parameter)
                    .build());
    if (resp.hasError()) {
      throw new IllegalStateException(resp.getError());
    }
    for (CodeGeneratorResponse.File f : resp.getFileList()) {
      if (f.getName().endsWith("/" + name)) {
        return f.getContent().replaceAll("\\s+", " ").replace("( ", "(").replace(" )", ")");
      }
    }
    throw new AssertionError("no " + name + " in " + resp.getFileList());
  }

  private static String event(String parameter) {
    return render(event(true), parameter, "Event.java");
  }

  private static int count(String haystack, String needle) {
    return haystack.split(Pattern.quote(needle), -1).length - 1;
  }

  @Test
  void theDefaultCarriesTheSerializersAndTheNullHandlingSerdeRejects() {
    String src = event("avro=off");

    assertTrue(src.contains("@JsonSerialize(using = "), src);
    assertTrue(src.contains("@JsonDeserialize(using = "), src);
    assertTrue(src.contains("@JsonSetter(nulls = Nulls.AS_EMPTY)"), src);
    assertFalse(src.contains("@JsonClassDescription"), src);
  }

  @Test
  void micronautSerdeOmitsEverySerializerAndNullHandlingAttribute() {
    String src = event("avro=off,micronaut_serde=on");

    assertFalse(src.contains("JsonSerialize"), src);
    assertFalse(src.contains("JsonDeserialize"), src);
    assertFalse(src.contains("JsonSetter"), src);
    assertFalse(src.contains("using"), src);
    assertFalse(src.contains("Nulls"), src);
    // The property surface the Serde processor does accept stays.
    assertTrue(src.contains("@JsonProperty(\"id\")"), src);
    assertTrue(src.contains("@JsonCreator"), src);
    assertTrue(src.contains("@JsonInclude(JsonInclude.Include.NON_NULL)"), src);
  }

  @Test
  void micronautSerdeDropsTheOneofWrapperSerializersToo() {
    String off = event("avro=off");
    String on = event("avro=off,micronaut_serde=on");

    // the wrapper value components, the creator's member parameters and nothing else
    assertTrue(off.contains("@JsonProperty(\"at\") @JsonSerialize("), off);
    assertTrue(off.contains("@JsonProperty(\"blob\") @JsonSerialize("), off);
    assertFalse(on.contains("@JsonSerialize"), on);
    assertTrue(on.contains("@JsonProperty(\"at\") Instant value"), on);
    assertTrue(on.contains("@JsonProperty(\"blob\") Bytes value"), on);
  }

  @Test
  void micronautSerdeWritesAnUnwrappedOneofThroughMemberGettersLikeAnIdentityOneof() {
    String off = event("avro=off");
    String on = event("avro=off,micronaut_serde=on");

    assertTrue(off.contains("@JsonUnwrapped @JsonProperty(\"when$\") @Nullable When when"), off);
    assertFalse(off.contains("@JsonProperty(\"at\") @Nullable Instant at()"), off);
    assertFalse(on.contains("@JsonUnwrapped"), on);
    assertTrue(on.contains("@JsonIgnore @JsonProperty(\"when$\") @Nullable When when"), on);
    assertTrue(on.contains("@JsonProperty(\"at\") @Nullable public Instant at()"), on);
    assertTrue(on.contains("@JsonProperty(\"blob\") @Nullable public Bytes blob()"), on);
  }

  @Test
  void micronautSerdeAnnotatesEveryMessageRecordWithTheFirstSentenceOfItsComment() {
    String src = event("avro=off,micronaut_serde=on");

    assertEquals(1, count(src, "@JsonClassDescription(\"An event that happened.\")"), src);
    // a message without a comment gets the default, nested messages included
    assertEquals(1, count(src, "@JsonClassDescription(\"The Inner message.\")"), src);
    assertEquals(2, count(src, "@JsonClassDescription"), src);
    assertTrue(
        render(event(true), "avro=off,micronaut_serde=on", "Bare.java")
            .contains("@JsonClassDescription(\"The Bare message.\")"));
  }

  @Test
  void micronautSerdeKeepsTheAnyGetterVisibleByNotIgnoringJsonExtras() {
    String off = event("avro=off");
    String on = event("avro=off,micronaut_serde=on");

    assertTrue(
        off.contains("@JsonIgnore @JsonAnyGetter @JsonAnySetter @Nullable Map<String, JsonNode>"),
        off);
    assertTrue(
        on.contains("@JsonAnyGetter @JsonAnySetter @Nullable Map<String, JsonNode> jsonExtras"),
        on);
    assertFalse(on.contains("@JsonIgnore @JsonAnyGetter"), on);
    // the binary carrier stays out of the JSON either way
    assertTrue(on.contains("@JsonIgnore UnknownFields unknownFields"), on);
  }

  @Test
  void micronautSerdeMarksTheCreatorsRepeatedAndMapParametersNullable() {
    String off = event("avro=off");
    String on = event("avro=off,micronaut_serde=on");

    assertTrue(off.contains("@JsonProperty(\"tags\") List<String> tags,"), off);
    assertTrue(off.contains("@JsonProperty(\"attrs\") Map<String, String> attrs,"), off);
    assertTrue(on.contains("@JsonProperty(\"tags\") @Nullable List<String> tags,"), on);
    assertTrue(on.contains("@JsonProperty(\"attrs\") @Nullable Map<String, String> attrs,"), on);
    // the record components themselves stay non-null: the compact constructor normalizes null
    assertTrue(on.contains("@JsonProperty(\"tags\") List<String> tags,"), on);
    // the nullable parameter reaches a non-null component, as the builder's build() does
    assertTrue(on.contains("@SuppressWarnings(\"NullAway\") public static Event fromJson("), on);
    assertFalse(off.contains("@SuppressWarnings(\"NullAway\") public static Event fromJson("), off);
  }

  @Test
  void micronautSerdeKeepsTheExtrasAsACreatorParameterBecauseSerdeReadsAnySettersThere() {
    String off = event("avro=off");
    String on = event("avro=off,micronaut_serde=on");
    String extrasParameter = "@JsonAnySetter @Nullable Map<String, JsonNode> jsonExtras) {";

    assertFalse(off.contains(extrasParameter), off);
    assertTrue(on.contains(extrasParameter), on);
    assertTrue(on.contains("public static Event fromJson("), on);
    assertFalse(on.contains("It takes no carrier"), on);
    assertTrue(off.contains("It takes no carrier"), off);
  }

  @Test
  void micronautSerdeOffIsTheDefaultOutput() {
    assertEquals(event("avro=off"), event("avro=off,micronaut_serde=off"));
  }

  @Test
  void micronautSerdeDoesNothingForAFileWithoutTheJacksonSurface() {
    String plain = render(event(false), "avro=off", "Event.java");

    assertEquals(plain, render(event(false), "avro=off,micronaut_serde=on", "Event.java"));
    assertFalse(plain.contains("@JsonClassDescription"), plain);
  }
}
