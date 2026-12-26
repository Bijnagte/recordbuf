package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenCaseRegistry;
import bijnagte.recordbuf.fixture.golden.GoldenCaseSource;
import bijnagte.recordbuf.fixture.golden.format.MessageTypes;
import bijnagte.recordbuf.fixture.golden.format.ReferenceMessages;
import bijnagte.recordbuf.fixture.golden.format.ReferenceTypes;
import bijnagte.recordbuf.runtime.ProtobufMessage;
import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.DynamicMessage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * Every golden case's bytes written twice over, so every field occurs again: protobuf merges the
 * second occurrence of a message field into the first, and {@code protobuf-java} is the oracle.
 */
class RepeatedOccurrenceTest {

  /**
   * Well-known types whose repeats a record replaces where protobuf merges them, which appends
   * their lists. See the {@code message-field-not-merged} marker.
   */
  private static final List<String> REPLACED =
      List.of(
          "google.protobuf.Struct",
          "google.protobuf.ListValue",
          "google.protobuf.Value",
          "google.protobuf.FieldMask",
          "google.protobuf.Any");

  @TestFactory
  Stream<DynamicTest> doubledWireDecodesAsProtobufJavaDoes() {
    List<DynamicTest> tests = new ArrayList<>();
    for (GoldenCaseSource source : GoldenCaseRegistry.sources()) {
      for (GoldenCase golden : source.cases()) {
        if (golden.record() instanceof ProtobufMessage record) {
          String sameName =
              MessageTypes.of(record).getPackageName().replaceFirst("\\.rec$", "")
                  + "."
                  + MessageTypes.of(record).getSimpleName();
          String name =
              ReferenceTypes.referenceFor(MessageTypes.of(record))
                  .map(RepeatedOccurrenceTest::protoName)
                  .orElse(sameName);
          tests.add(
              DynamicTest.dynamicTest(
                  golden.family() + "/" + golden.name(), () -> check(record, name)));
        }
      }
    }
    assertTrue(tests.size() > 50, "cases found: " + tests.size());
    return tests.stream();
  }

  private static String protoName(Class<?> reference) {
    try {
      return ((Descriptor) reference.getMethod("getDescriptor").invoke(null)).getFullName();
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void check(ProtobufMessage record, String name) throws Exception {
    var reference = ReferenceMessages.descriptor(name);
    if (reference.getFields().stream()
        .anyMatch(f ->
            f.getJavaType() == FieldDescriptor.JavaType.MESSAGE
                && !f.isRepeated()
                && REPLACED.contains(f.getMessageType().getFullName()))) {
      return;
    }
    var out = new ByteArrayOutputStream();
    out.writeBytes(record.toByteArray());
    out.writeBytes(record.toByteArray());
    byte[] doubled = out.toByteArray();

    Object decoded =
        MessageTypes.of(record).getMethod("fromBytes", byte[].class).invoke(null, (Object) doubled);

    assertEquals(
        normalize(ReferenceMessages.parse(name, doubled)),
        normalize(ReferenceMessages.parse(name, ((ProtobufMessage) decoded).toByteArray())));
  }

  /** Map entries by key, the last occurrence winning, as a map reads them. */
  private static DynamicMessage normalize(DynamicMessage message) {
    var builder = message.toBuilder();
    for (Map.Entry<FieldDescriptor, Object> set : message.getAllFields().entrySet()) {
      FieldDescriptor field = set.getKey();
      if (field.getJavaType() != FieldDescriptor.JavaType.MESSAGE) {
        continue;
      }
      if (!field.isRepeated()) {
        builder.setField(field, normalize((DynamicMessage) set.getValue()));
        continue;
      }
      List<DynamicMessage> values = new ArrayList<>();
      for (Object value : (List<?>) set.getValue()) {
        values.add(normalize((DynamicMessage) value));
      }
      if (field.isMapField()) {
        var key = field.getMessageType().findFieldByName("key");
        Map<Object, DynamicMessage> byKey = new LinkedHashMap<>();
        values.forEach(v -> byKey.put(v.getField(key), v));
        values = new ArrayList<>(byKey.values());
        values.sort(Comparator.comparing(v -> String.valueOf(v.getField(key))));
      }
      builder.clearField(field);
      for (DynamicMessage value : values) {
        builder.addRepeatedField(field, value);
      }
    }
    return builder.build();
  }
}
