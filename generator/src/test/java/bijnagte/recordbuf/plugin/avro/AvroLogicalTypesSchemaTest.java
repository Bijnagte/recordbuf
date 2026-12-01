package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.graphql.GraphQlFixtures;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.model.RelationDescriptors;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The Avro schema of a format field with {@code avro_logical_types} on and off. */
@SuppressWarnings("BadImport")
class AvroLogicalTypesSchemaTest {

  private static FieldDescriptorProto.Builder format(String name, int number, String type) {
    return RelationDescriptors.withJavaType(RelationDescriptors.stringField(name, number), type);
  }

  private static ProtoFile model() {
    DescriptorProto.Builder m = DescriptorProto.newBuilder().setName("Sample");
    m.addField(format("day", 1, "java.time.LocalDate"));
    m.addField(format("time", 2, "java.time.LocalTime"));
    m.addField(format("local", 3, "java.time.LocalDateTime"));
    m.addField(format("at", 4, "java.time.Instant"));
    m.addField(format("uid", 5, "java.util.UUID"));
    m.addField(format("offset", 6, "java.time.OffsetDateTime"));
    m.addField(format("ulid", 7, "com.acme.Ulid"));
    FileDescriptorProto file = GraphQlFixtures.shopFile(new ArrayList<>(), m);
    return GraphQlFixtures.load(file, file);
  }

  private static String avro(AvroRegistry registry, Field f) {
    return AvroSchemaGenerator.avroType(f, registry);
  }

  private static Field field(Message m, String name) {
    return m.fields().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
  }

  @Test
  void onMapsTheTypesWithALogicalTypeAndLeavesTheRestStrings() {
    ProtoFile file = model();
    Message m = file.messages().get(0);
    AvroRegistry on = AvroRegistry.build(file, m, null, true);

    assertEquals(
        "[\"null\",{\"type\":\"int\",\"logicalType\":\"date\"}]", avro(on, field(m, "day")));
    assertTrue(avro(on, field(m, "time")).contains("\"time-micros\""));
    assertTrue(avro(on, field(m, "local")).contains("\"local-timestamp-micros\""));
    assertTrue(avro(on, field(m, "at")).contains("\"timestamp-micros\""));
    assertEquals(
        "[\"null\",{\"type\":\"string\",\"logicalType\":\"uuid\"}]", avro(on, field(m, "uid")));
    for (String plain : List.of("offset", "ulid")) {
      assertEquals("[\"null\",\"string\"]", avro(on, field(m, plain)), plain);
    }
  }

  @Test
  void offKeepsEveryFormatFieldAPlainNullableString() {
    ProtoFile file = model();
    Message m = file.messages().get(0);
    AvroRegistry off = AvroRegistry.build(file, m, null);

    for (Field f : m.fields()) {
      assertEquals("[\"null\",\"string\"]", avro(off, f), f.name());
      assertNull(off.logicalOf(f));
    }
  }

  @Test
  void onlySingularFieldsGetALogicalType() {
    DescriptorProto.Builder m = DescriptorProto.newBuilder().setName("Sample");
    m.addField(
        RelationDescriptors.withJavaType(
            RelationDescriptors.repeatedStringField("days", 1), "java.time.LocalDate"));
    FileDescriptorProto fd = GraphQlFixtures.shopFile(new ArrayList<>(), m);
    ProtoFile file = GraphQlFixtures.load(fd, fd);
    Message msg = file.messages().get(0);
    AvroRegistry on = AvroRegistry.build(file, msg, null, true);

    assertNull(on.logicalOf(msg.fields().get(0)));
    assertEquals("{\"type\":\"array\",\"items\":\"string\"}", avro(on, msg.fields().get(0)));
  }
}
