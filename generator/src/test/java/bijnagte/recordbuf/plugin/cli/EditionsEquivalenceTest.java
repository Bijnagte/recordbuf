package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.Edition;
import com.google.protobuf.DescriptorProtos.FeatureSet;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * An edition 2023 file with {@code field_presence = IMPLICIT} means what the proto3 file means that
 * it was converted from. So every proto3 fixture, Google's conformance message among them, is
 * converted here, and must generate the same code. The tests of the fixtures then hold for editions
 * too.
 */
class EditionsEquivalenceTest {

  private static final Path FIXTURES = Path.of("../fixtures/src/main/proto");

  @ParameterizedTest
  @ValueSource(
      strings = {
        "package_suffix=.rec,graphql=on,jsonschema=on,native_image=on",
        "package_suffix=.rec,avro_mode=native,proto_mode=both"
      })
  void aConvertedFixtureGeneratesTheSameCode(String parameter) throws IOException {
    CodeGeneratorRequest proto3 = request(parameter);
    CodeGeneratorRequest.Builder editions = proto3.toBuilder().clearProtoFile();
    int converted = 0;
    for (FileDescriptorProto file : proto3.getProtoFileList()) {
      boolean convert =
          file.getSyntax().equals("proto3")
              && proto3.getFileToGenerateList().contains(file.getName());
      editions.addProtoFile(convert ? toEdition2023(file) : file);
      converted += convert ? 1 : 0;
    }
    assertTrue(converted > 10, "only " + converted + " files were converted");

    Map<String, String> expected = generate(proto3);
    Map<String, String> actual = generate(editions.build());

    assertFalse(expected.isEmpty());
    assertEquals(expected.keySet(), actual.keySet());
    expected.forEach((name, content) -> assertEquals(content, actual.get(name), name));
  }

  /** All proto3 and proto2 fixtures in one request, as the CLI would make it. */
  static CodeGeneratorRequest request(String parameter) throws IOException {
    Path includes =
        new ProtocCache(
                Files.createTempDirectory("recordbuf-test-cache"),
                ProtocCache.classpath(),
                Platform.current().orElseThrow())
            .includeDir();
    return new RequestBuilder(HostProtoc.path(), includes)
        .build(ProtoInputs.discover(List.of(FIXTURES), List.of()), parameter);
  }

  /** The generated files by name, without the gRPC stubs: they embed the descriptor itself. */
  static Map<String, String> generate(CodeGeneratorRequest request) {
    CodeGeneratorResponse response = new CodeGenerator(Formatter.IDENTITY).generate(request);
    assertFalse(response.hasError(), response.getError());
    Map<String, String> files = new TreeMap<>();
    for (CodeGeneratorResponse.File file : response.getFileList()) {
      if (!file.getName().endsWith("Grpc.java")) {
        files.put(file.getName(), file.getContent());
      }
    }
    return files;
  }

  private static FileDescriptorProto toEdition2023(FileDescriptorProto proto3) {
    FileDescriptorProto.Builder file =
        proto3.toBuilder().setSyntax("editions").setEdition(Edition.EDITION_2023);
    file.getOptionsBuilder()
        .getFeaturesBuilder()
        .setFieldPresence(FeatureSet.FieldPresence.IMPLICIT);
    file.getMessageTypeBuilderList().forEach(EditionsEquivalenceTest::convert);
    return file.build();
  }

  private static void convert(DescriptorProto.Builder message) {
    message.getNestedTypeBuilderList().forEach(EditionsEquivalenceTest::convert);
    int syntheticOneofs = 0;
    for (FieldDescriptorProto.Builder field : message.getFieldBuilderList()) {
      if (field.getProto3Optional()) {
        field.clearProto3Optional().clearOneofIndex();
        field
            .getOptionsBuilder()
            .getFeaturesBuilder()
            .setFieldPresence(FeatureSet.FieldPresence.EXPLICIT);
        syntheticOneofs++;
      }
      if (field.getOptions().hasPacked()) {
        boolean packed = field.getOptions().getPacked();
        field.getOptionsBuilder().clearPacked();
        if (!packed) {
          field
              .getOptionsBuilder()
              .getFeaturesBuilder()
              .setRepeatedFieldEncoding(FeatureSet.RepeatedFieldEncoding.EXPANDED);
        }
      }
    }
    // protoc puts the oneofs of optional fields last.
    List<OneofDescriptorProto> declared =
        new ArrayList<>(
            message.getOneofDeclList().subList(0, message.getOneofDeclCount() - syntheticOneofs));
    message.clearOneofDecl().addAllOneofDecl(declared);
  }
}
