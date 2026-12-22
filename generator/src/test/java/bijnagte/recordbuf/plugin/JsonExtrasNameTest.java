package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/** A field with the JSON name of the {@code jsonExtras} carrier fails generation. */
class JsonExtrasNameTest {

  private static CodeGeneratorResponse generate(String field) {
    FileDescriptorProto file =
        FileDescriptorProto.newBuilder()
            .setName("carrier.proto")
            .setPackage("carrier")
            .setSyntax("proto3")
            .addMessageType(
                DescriptorProto.newBuilder()
                    .setName("Holder")
                    .addField(
                        FieldDescriptorProto.newBuilder()
                            .setName(field)
                            .setNumber(1)
                            .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
                            .setType(FieldDescriptorProto.Type.TYPE_STRING)))
            .build();
    return new CodeGenerator()
        .generate(
            CodeGeneratorRequest.newBuilder()
                .addProtoFile(file)
                .addFileToGenerate("carrier.proto")
                .setParameter("avro=off")
                .build());
  }

  @Test
  void jsonNameOfTheExtrasFails() {
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> generate("json_extras"));

    String error = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(error.contains("json_name"), error);
  }

  @Test
  void theOtherCarrierNameGenerates() {
    CodeGeneratorResponse response = generate("unknown_fields");

    assertFalse(response.hasError(), response.getError());
  }
}
