package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/** A field or oneof that would take a name Java rejects fails generation. */
class NameClashTest {

  @Test
  void oneofNamedLikeARecordMethod() {
    assertTrue(failureOf(withOneof("Holder", "hash_code")).contains("\"hashCode\""));
  }

  @Test
  void fieldNamedLikeARecordMethod() {
    var message =
        DescriptorProto.newBuilder()
            .setName("Holder")
            .addField(
                FieldDescriptorProto.newBuilder()
                    .setName("to_string")
                    .setNumber(1)
                    .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
                    .setType(FieldDescriptorProto.Type.TYPE_STRING));

    assertTrue(failureOf(message).contains("rename the field"));
  }

  private static DescriptorProto.Builder withOneof(String message, String oneof) {
    return DescriptorProto.newBuilder()
        .setName(message)
        .addField(
            FieldDescriptorProto.newBuilder()
                .setName("a")
                .setNumber(1)
                .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
                .setType(FieldDescriptorProto.Type.TYPE_STRING)
                .setOneofIndex(0))
        .addOneofDecl(OneofDescriptorProto.newBuilder().setName(oneof));
  }

  private static String failureOf(DescriptorProto.Builder message) {
    FileDescriptorProto file =
        FileDescriptorProto.newBuilder()
            .setName("clash.proto")
            .setPackage("clash")
            .setSyntax("proto3")
            .addMessageType(message)
            .build();
    FileTable table = new FileTable();
    table.addAll(List.of(file));
    ModelLoader loader = new ModelLoader(table, table.javaPackage(file));
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> loader.load(file));
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  @Test
  void namedLikeItsMessage() {
    String failure = failureOf(withOneof("Choice", "choice"));

    assertTrue(failure.contains("oneof \"choice\""), failure);
    assertTrue(failure.contains("rename the oneof"), failure);
  }

  @Test
  void namedLikeAnEnclosingMessage() {
    var outer =
        DescriptorProto.newBuilder().setName("Choice").addNestedType(withOneof("In", "choice"));

    assertTrue(failureOf(outer).contains("\"Choice\""));
  }

  @Test
  void namedLikeANestedMessage() {
    var message =
        withOneof("Holder", "pick").addNestedType(DescriptorProto.newBuilder().setName("Pick"));

    assertTrue(failureOf(message).contains("\"Pick\""));
  }

  @Test
  void namedBuilder() {
    assertTrue(failureOf(withOneof("Holder", "builder")).contains("rename the oneof"));
  }
}
