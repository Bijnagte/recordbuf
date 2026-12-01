package bijnagte.recordbuf.plugin.types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.avro.AvroConverterSourceMapping;
import bijnagte.recordbuf.plugin.avro.AvroRegistry;
import bijnagte.recordbuf.plugin.avro.AvroSchemaGenerator;
import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.core.InteropSourceMapping;
import bijnagte.recordbuf.plugin.core.RecordSourceMapping;
import bijnagte.recordbuf.plugin.graphql.GraphQlSchemaGenerator;
import bijnagte.recordbuf.plugin.graphql.GraphQlWiringSourceMapping;
import bijnagte.recordbuf.plugin.grpc.GrpcDescriptorData;
import bijnagte.recordbuf.plugin.grpc.GrpcServiceSourceMapping;
import bijnagte.recordbuf.plugin.jsonschema.JsonSchemaGenerator;
import bijnagte.recordbuf.plugin.jsonschema.JsonSchemaVersion;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.AnyProto;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.DurationProto;
import com.google.protobuf.EmptyProto;
import com.google.protobuf.FieldMaskProto;
import com.google.protobuf.StructProto;
import com.google.protobuf.TimestampProto;
import com.google.protobuf.WrappersProto;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import recordbuf.RecordbufOptions;

/**
 * One table of what each output format does with each well-known type, pinned to the behaviour the
 * generator has today. Every row is one registry WKT in one field shape, run through the record and
 * codec writer, the Interop converter and the Avro, JSON Schema and GraphQL bridges on a model
 * loaded from a real descriptor; a second table does the same for the gRPC stubs (an rpc whose
 * request and response are the WKT), and a third records which WKTs the model loader rejects on a
 * file with {@code recordbuf.jackson = false}. A cell is {@code ok} when the writer produces
 * source, or the simple name of the exception it fails with.
 *
 * <p>Readings of the table:
 *
 * <ul>
 *   <li>A WKT used as a map value fails the record codec ({@code UnsupportedOperationException})
 *       and the Avro bridge ({@code AvroUnsupportedException}); Interop, JSON Schema and GraphQL
 *       accept it.
 *   <li>{@code NullValue} fails in the model loader in every shape, so every format fails with the
 *       same {@code IllegalStateException}; the writers' {@code NullValue} arms are unreachable.
 *   <li>The dynamic family ({@code Struct}, {@code Value}, {@code ListValue}, {@code Any}) is
 *       accepted by every format on a Jackson file outside a map value (as a Jackson node, and
 *       through the Avro envelope), rejected by the loader without the Jackson surface, and has no
 *       gRPC marshaller.
 * </ul>
 *
 * <p>The WKT list is explicit: the registry has no enumeration API yet, and the six registry rows
 * that are not protobuf WKTs ({@code SInt32Value}, ...) cannot be reached from a descriptor.
 */
class WellKnownTypeFormatMatrixTest {

  private static final String PACKAGE = "probe";
  private static final String PROBE_FILE = "probe.proto";
  private static final String SERVICE_FILE = "service.proto";

  private static final List<String> WKTS =
      List.of(
          "Timestamp",
          "Duration",
          "FieldMask",
          "Empty",
          "BoolValue",
          "Int32Value",
          "UInt32Value",
          "Int64Value",
          "UInt64Value",
          "FloatValue",
          "DoubleValue",
          "StringValue",
          "BytesValue",
          "Struct",
          "Value",
          "ListValue",
          "Any",
          "NullValue");

  private enum Shape {
    SINGULAR,
    REPEATED,
    ONEOF_MEMBER,
    MAP_VALUE
  }

  private enum Format {
    CODEC,
    INTEROP,
    AVRO,
    JSON_SCHEMA,
    GRAPHQL
  }

  private static FileTable table() {
    FileTable t = new FileTable("");
    t.addAll(
        List.of(
            TimestampProto.getDescriptor().toProto(),
            DurationProto.getDescriptor().toProto(),
            FieldMaskProto.getDescriptor().toProto(),
            EmptyProto.getDescriptor().toProto(),
            WrappersProto.getDescriptor().toProto(),
            StructProto.getDescriptor().toProto(),
            AnyProto.getDescriptor().toProto()));
    return t;
  }

  private static FieldDescriptorProto.Builder field(String name, int number, String wkt) {
    boolean isEnum = wkt.equals("NullValue");
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setJsonName(name)
        .setNumber(number)
        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
        .setType(
            isEnum ? FieldDescriptorProto.Type.TYPE_ENUM : FieldDescriptorProto.Type.TYPE_MESSAGE)
        .setTypeName(".google.protobuf." + wkt);
  }

  private static FileDescriptorProto probe(String wkt, Shape shape, boolean jackson) {
    DescriptorProto.Builder holder =
        DescriptorProto.newBuilder()
            .setName("Holder")
            .setOptions(
                MessageOptions.newBuilder()
                    .setExtension(RecordbufOptions.protobufJava, "probe.ref"));
    switch (shape) {
      case SINGULAR -> holder.addField(field("w", 1, wkt));
      case REPEATED ->
          holder.addField(field("w", 1, wkt).setLabel(FieldDescriptorProto.Label.LABEL_REPEATED));
      case ONEOF_MEMBER -> {
        holder.addOneofDecl(OneofDescriptorProto.newBuilder().setName("choice"));
        holder.addField(field("w", 1, wkt).setOneofIndex(0));
      }
      case MAP_VALUE -> {
        holder.addNestedType(
            DescriptorProto.newBuilder()
                .setName("WEntry")
                .setOptions(MessageOptions.newBuilder().setMapEntry(true))
                .addField(
                    FieldDescriptorProto.newBuilder()
                        .setName("key")
                        .setJsonName("key")
                        .setNumber(1)
                        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
                        .setType(FieldDescriptorProto.Type.TYPE_STRING))
                .addField(field("value", 2, wkt)));
        holder.addField(
            FieldDescriptorProto.newBuilder()
                .setName("w")
                .setJsonName("w")
                .setNumber(1)
                .setLabel(FieldDescriptorProto.Label.LABEL_REPEATED)
                .setType(FieldDescriptorProto.Type.TYPE_MESSAGE)
                .setTypeName(".probe.Holder.WEntry"));
      }
    }
    return FileDescriptorProto.newBuilder()
        .setName("probe.proto")
        .setPackage("probe")
        .setSyntax("proto3")
        .setOptions(FileOptions.newBuilder().setExtension(RecordbufOptions.jackson, jackson))
        .addMessageType(holder)
        .build();
  }

  private static String outcome(Runnable writer) {
    try {
      writer.run();
      return "ok";
    } catch (RuntimeException e) {
      return e.getClass().getSimpleName();
    }
  }

  /** The cell of one format for the {@code Holder} message of {@code probe}. */
  private static String cell(Format format, String wkt, Shape shape) {
    return outcome(() -> {
      FileDescriptorProto descriptor = probe(wkt, shape, true);
      FileTable table = table();
      table.addAll(List.of(descriptor));
      ProtoFile file = new ModelLoader(table, PACKAGE).load(descriptor);
      Message holder = file.messages().get(0);
      switch (format) {
        case CODEC ->
            GeneratedFiles.javaSource(
                PACKAGE,
                PROBE_FILE,
                RecordSourceMapping.toSourceWithCodec(holder, true),
                Formatter.IDENTITY);
        case INTEROP -> InteropSourceMapping.toInterop(holder, PROBE_FILE, true);
        case AVRO -> {
          AvroRegistry registry = AvroRegistry.build(file, holder, table, true);
          AvroSchemaGenerator.pretty(AvroSchemaGenerator.document(file, holder, registry));
          AvroConverterSourceMapping.generate(
              "Holder",
              PROBE_FILE,
              holder,
              "HolderAvro",
              PACKAGE + ".avro",
              PACKAGE,
              registry,
              Formatter.IDENTITY);
        }
        case JSON_SCHEMA ->
            JsonSchemaGenerator.generate(file, table, JsonSchemaVersion.latest(), other -> true);
        case GRAPHQL -> {
          GraphQlSchemaGenerator.generate(file, table);
          GraphQlWiringSourceMapping.generate(file, table, Formatter.IDENTITY);
        }
      }
    });
  }

  /** The cell of the gRPC stubs for a service with one rpc taking and returning the WKT. */
  private static String grpcCell(String wkt) {
    return outcome(() -> {
      String type = ".google.protobuf." + wkt;
      FileDescriptorProto descriptor =
          FileDescriptorProto.newBuilder()
              .setName(SERVICE_FILE)
              .setPackage("probe")
              .setSyntax("proto3")
              .addService(
                  ServiceDescriptorProto.newBuilder()
                      .setName("Probe")
                      .addMethod(
                          MethodDescriptorProto.newBuilder()
                              .setName("Call")
                              .setInputType(type)
                              .setOutputType(type)))
              .build();
      FileTable table = table();
      table.addAll(List.of(descriptor));
      ProtoFile file = new ModelLoader(table, PACKAGE).load(descriptor);
      GrpcServiceSourceMapping.generate(
          file.services().get(0),
          PACKAGE,
          SERVICE_FILE,
          GrpcDescriptorData.chunks(table, SERVICE_FILE),
          Formatter.IDENTITY);
    });
  }

  /**
   * The cell of the model loader for a singular WKT field on a file without the Jackson surface.
   */
  private static String jacksonOffCell(String wkt) {
    return outcome(() -> {
      FileDescriptorProto descriptor = probe(wkt, Shape.SINGULAR, false);
      FileTable table = table();
      table.addAll(List.of(descriptor));
      new ModelLoader(table, PACKAGE).load(descriptor);
    });
  }

  private static String lines(List<String> rows) {
    return String.join("\n", rows) + "\n";
  }

  @Test
  void everyWktInEveryShapeHasTheRecordedOutcomePerFormat() {
    List<String> rows = new ArrayList<>();
    for (String wkt : WKTS) {
      for (Shape shape : Shape.values()) {
        StringBuilder row = new StringBuilder(wkt + " " + shape);
        for (Format format : Format.values()) {
          row.append(" ")
              .append(format.name().toLowerCase(Locale.ROOT).replace("_", ""))
              .append("=")
              .append(cell(format, wkt, shape));
        }
        rows.add(row.toString());
      }
    }
    assertEquals(
        """
        Timestamp SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Timestamp REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Timestamp ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Timestamp MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        Duration SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Duration REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Duration ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Duration MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        FieldMask SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        FieldMask REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        FieldMask ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        FieldMask MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        Empty SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Empty REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Empty ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Empty MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        BoolValue SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        BoolValue REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        BoolValue ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        BoolValue MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        Int32Value SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Int32Value REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Int32Value ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Int32Value MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        UInt32Value SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        UInt32Value REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        UInt32Value ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        UInt32Value MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        Int64Value SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Int64Value REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Int64Value ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Int64Value MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        UInt64Value SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        UInt64Value REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        UInt64Value ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        UInt64Value MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        FloatValue SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        FloatValue REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        FloatValue ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        FloatValue MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        DoubleValue SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        DoubleValue REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        DoubleValue ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        DoubleValue MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        StringValue SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        StringValue REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        StringValue ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        StringValue MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        BytesValue SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        BytesValue REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        BytesValue ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        BytesValue MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        Struct SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Struct REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Struct ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Struct MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        Value SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Value REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Value ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Value MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        ListValue SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        ListValue REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        ListValue ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        ListValue MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        Any SINGULAR codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Any REPEATED codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Any ONEOF_MEMBER codec=ok interop=ok avro=ok jsonschema=ok graphql=ok
        Any MAP_VALUE codec=UnsupportedOperationException interop=ok avro=AvroUnsupportedException jsonschema=ok graphql=ok
        NullValue SINGULAR codec=IllegalStateException interop=IllegalStateException avro=IllegalStateException jsonschema=IllegalStateException graphql=IllegalStateException
        NullValue REPEATED codec=IllegalStateException interop=IllegalStateException avro=IllegalStateException jsonschema=IllegalStateException graphql=IllegalStateException
        NullValue ONEOF_MEMBER codec=IllegalStateException interop=IllegalStateException avro=IllegalStateException jsonschema=IllegalStateException graphql=IllegalStateException
        NullValue MAP_VALUE codec=IllegalStateException interop=IllegalStateException avro=IllegalStateException jsonschema=IllegalStateException graphql=IllegalStateException
        """,
        lines(rows));
  }

  @Test
  void everyWktAsAnRpcMessageHasTheRecordedGrpcOutcome() {
    List<String> rows = new ArrayList<>();
    for (String wkt : WKTS) {
      // NullValue is an enum: a descriptor cannot name it as an rpc message.
      if (wkt.equals("NullValue")) continue;
      rows.add(wkt + " " + grpcCell(wkt));
    }
    assertEquals(
        """
        Timestamp ok
        Duration ok
        FieldMask ok
        Empty ok
        BoolValue ok
        Int32Value ok
        UInt32Value ok
        Int64Value ok
        UInt64Value ok
        FloatValue ok
        DoubleValue ok
        StringValue ok
        BytesValue ok
        Struct IllegalStateException
        Value IllegalStateException
        ListValue IllegalStateException
        Any IllegalStateException
        """,
        lines(rows));
  }

  @Test
  void everyWktOnAFileWithoutTheJacksonSurfaceHasTheRecordedLoaderOutcome() {
    List<String> rows = new ArrayList<>();
    for (String wkt : WKTS) {
      rows.add(wkt + " " + jacksonOffCell(wkt));
    }
    assertEquals(
        """
        Timestamp ok
        Duration ok
        FieldMask ok
        Empty ok
        BoolValue ok
        Int32Value ok
        UInt32Value ok
        Int64Value ok
        UInt64Value ok
        FloatValue ok
        DoubleValue ok
        StringValue ok
        BytesValue ok
        Struct IllegalStateException
        Value IllegalStateException
        ListValue IllegalStateException
        Any IllegalStateException
        NullValue IllegalStateException
        """,
        lines(rows));
  }

  @Test
  void theListedWktsAreTheRegistryMembersADescriptorCanReach() {
    assertEquals(18, WKTS.size());
    for (String wkt : WKTS) {
      assertNotNull(WellKnownTypes.resolve("google.protobuf." + wkt), wkt);
    }
  }
}
