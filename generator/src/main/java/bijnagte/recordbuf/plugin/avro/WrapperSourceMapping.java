package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Modifiers;
import bijnagte.recordbuf.codegen.source.Switch;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.core.CodecTraits;
import bijnagte.recordbuf.plugin.core.GeneratedDocs;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.avro.Schema;

/**
 * Maps a message to its Avro wrapper: {@code <Name>Avro}, a specific record that wraps the
 * recordbuf record, in the Avro namespace of the message. It is the class the schema's record full
 * name points at, so {@code SpecificData} and the Kafka serdes find it by name.
 *
 * <p>The wrapper writes the record straight to Avro's encoder and reads it straight into the
 * record's builder through the custom-coder hooks ({@code customEncode}, {@code customDecode}), and
 * answers the indexed {@code get} and {@code put} of an Avro path that uses a model without custom
 * coders. Both produce the bytes native mode's converter and {@code SpecificCompiler} class do. A
 * nested message is written and read inline by its own wrapper's static {@code write} and {@code
 * read}, so no wrapper or carrier is allocated. Past {@link CodecTraits#CHUNK_SLOTS} slots, the
 * coders and the indexed accessors split into parts, as the protobuf codec does, so HotSpot still
 * compiles them.
 */
final class WrapperSourceMapping {

  private static final TypeRef INDEX_OUT_OF_BOUNDS =
      TypeRef.named("java.lang", "IndexOutOfBoundsException");

  private final TypeRef.Named record;
  private final TypeRef builder;
  private final TypeRef.Named wrapper;
  private final Schema schema;
  private final List<SlotCoder> slots = new ArrayList<>();

  private WrapperSourceMapping(
      Message message,
      TypeRef.Named wrapper,
      AvroRegistry registry,
      Schema schema,
      Map<String, Schema> types) {
    this.record = message.type();
    this.builder = record.sub("Builder");
    this.wrapper = wrapper;
    this.schema = schema;
    FieldCoders.Context ctx = new FieldCoders.Context(registry, schema, types);
    for (Field f : message.fields()) {
      slots.add(FieldCoders.of(f, ctx));
    }
    for (Oneof oneof : message.oneofs()) {
      slots.add(FieldCoders.of(oneof, slots.size(), ctx));
    }
    slots.add(FieldCoders.unknownFields(ctx));
    if (slots.size() != schema.getFields().size()) {
      throw new IllegalStateException(
          message.name()
              + " has "
              + slots.size()
              + " slots but its schema has "
              + schema.getFields().size());
    }
  }

  /**
   * The source of the wrapper of {@code message}.
   *
   * @param message the message
   * @param protoFile the declaring {@code .proto} file name, for the source header
   * @param wrapper the wrapper class: the message's Avro namespace and name
   * @param registry the reachable-type registry
   * @param schema the record's schema from the parsed document
   * @param types every named type of the document by full name
   * @param formatter the source formatter
   */
  static String generate(
      Message message,
      String protoFile,
      TypeRef.Named wrapper,
      AvroRegistry registry,
      Schema schema,
      Map<String, Schema> types,
      Formatter formatter) {
    WrapperSourceMapping mapping =
        new WrapperSourceMapping(message, wrapper, registry, schema, types);
    JavaFile file =
        J.javaFile(
            wrapper.pkg(),
            mapping.classSpec(),
            Set.copyOf(AvroClassParts.conversionTypes(schema).values()));
    return AvroSources.withHeader(protoFile, SourceRenderer.render(file, formatter));
  }

  private boolean wide() {
    return slots.size() > CodecTraits.CHUNK_SLOTS;
  }

  private int parts() {
    return (slots.size() + CodecTraits.CHUNK_SLOTS - 1) / CodecTraits.CHUNK_SLOTS;
  }

  private static int firstOfPart(int part) {
    return part * CodecTraits.CHUNK_SLOTS;
  }

  private int endOfPart(int part) {
    return Math.min(slots.size(), firstOfPart(part + 1));
  }

  private ClassSpec classSpec() {
    ClassSpec.Builder out =
        J.classType(wrapper)
            .public_()
            .final_()
            .extend(AvroTypes.RECORD_WRAPPER.withGenerics(record, builder))
            .annotation(AvroClassParts.nullMarked())
            .annotation(AvroClassParts.suppressRefactorSwitch())
            .javadoc(
                GeneratedDocs.generated(
                    "Avro wrapper of the @T0 record: a specific record whose coders read and write"
                        + " the record directly. Wrap with @S1 and unwrap with @S2.",
                    record,
                    "of(record)",
                    "record()"))
            .field(AvroClassParts.schemaConstant(schema))
            .field(AvroClassParts.modelField(wrapper));
    AvroClassParts.conversions(schema).forEach(out::staticBlock);
    out.field(
            J.field(AvroTypes.BINARY_MESSAGE_ENCODER.withGenerics(wrapper), "ENCODER")
                .private_()
                .static_()
                .final_()
                .initializer(J.raw("new @T0<>(MODEL$, SCHEMA$)", AvroTypes.BINARY_MESSAGE_ENCODER))
                .build(),
            J.field(AvroTypes.BINARY_MESSAGE_DECODER.withGenerics(wrapper), "DECODER")
                .private_()
                .static_()
                .final_()
                .initializer(J.raw("new @T0<>(MODEL$, SCHEMA$)", AvroTypes.BINARY_MESSAGE_DECODER))
                .build())
        .constructor(
            J.constructor()
                .public_()
                .javadoc(
                    GeneratedDocs.generated(
                        "An empty wrapper, which Avro instantiates by name and then fills."))
                .body()
                .build());
    AvroClassParts.accessors().forEach(out::method);
    out.method(singleObjectMethods());
    out.method(factoryMethods());
    out.method(builderMethods());
    out.method(writeMethods());
    out.method(readMethods());
    out.method(getMethods());
    out.method(putMethods());
    for (SlotCoder slot : slots) {
      slot.helpers().forEach(out::method);
    }
    return out.build();
  }

  // ---- the single-object helpers ----

  private Method[] singleObjectMethods() {
    TypeRef encoder = AvroTypes.BINARY_MESSAGE_ENCODER.withGenerics(wrapper);
    TypeRef decoder = AvroTypes.BINARY_MESSAGE_DECODER.withGenerics(wrapper);
    return new Method[] {
      J.method("getEncoder")
          .public_()
          .static_()
          .returns(encoder)
          .javadoc(GeneratedDocs.generated("The encoder of single-object encoding for this class."))
          .body(J.ret("ENCODER"))
          .build(),
      J.method("getDecoder")
          .public_()
          .static_()
          .returns(decoder)
          .javadoc(GeneratedDocs.generated("The decoder of single-object encoding for this class."))
          .body(J.ret("DECODER"))
          .build(),
      J.method("createDecoder")
          .public_()
          .static_()
          .returns(decoder)
          .param(AvroTypes.SCHEMA_STORE, "resolver")
          .javadoc(
              GeneratedDocs.generated(
                  "A single-object decoder for this class that finds writer schemas in the"
                      + " resolver."))
          .body(J.ret("new @T0<>(MODEL$, SCHEMA$, resolver)", AvroTypes.BINARY_MESSAGE_DECODER))
          .build(),
      J.method("toByteBuffer")
          .public_()
          .returns(TypeRefs.BYTE_BUFFER)
          .thrown(AvroTypes.IO_EXCEPTION)
          .javadoc(GeneratedDocs.generated("This wrapper in single-object encoding."))
          .body(J.ret("ENCODER.encode(this)"))
          .build(),
      J.method("fromByteBuffer")
          .public_()
          .static_()
          .returns(wrapper)
          .param(TypeRefs.BYTE_BUFFER, "buffer")
          .thrown(AvroTypes.IO_EXCEPTION)
          .javadoc(GeneratedDocs.generated("A wrapper decoded from single-object encoding."))
          .body(J.ret("DECODER.decode(buffer)"))
          .build()
    };
  }

  // ---- of / recordOf ----

  private Method[] factoryMethods() {
    return new Method[] {
      J.method("of")
          .public_()
          .static_()
          .returns(wrapper)
          .param(record, "record")
          .javadoc(GeneratedDocs.generated("A wrapper of @S0.", "record"))
          .body(
              J.local(wrapper, "wrapper", "new @T0()", wrapper),
              J.expr("wrapper.hold(record)"),
              J.ret("wrapper"))
          .build(),
      J.method("recordOf")
          .public_()
          .static_()
          .returns(record)
          .param(TypeRef.OBJECT, "datum")
          .javadoc(
              GeneratedDocs.generated(
                  "The record a datum of this schema stands for: the record, its wrapper, or"
                      + " another indexed record."))
          .body(
              J.ret(
                  "@T0.recordOf(datum, @T1.class, @T2.class, @T2::new)",
                  AvroTypes.WRAPPER_VALUES,
                  record,
                  wrapper))
          .build()
    };
  }

  private Method[] builderMethods() {
    return new Method[] {
      J.method("createBuilder")
          .override()
          .visibility(Modifiers.Visibility.PROTECTED)
          .returns(builder)
          .body(J.ret("@T0.builder()", record))
          .build(),
      J.method("createBuilder")
          .override()
          .visibility(Modifiers.Visibility.PROTECTED)
          .returns(builder)
          .param(record, "from")
          .body(J.ret("from.toBuilder()"))
          .build(),
      J.method("build")
          .override()
          .visibility(Modifiers.Visibility.PROTECTED)
          .returns(record)
          .param(builder, "builder")
          .body(J.ret("builder.build()"))
          .build()
    };
  }

  // ---- encode ----

  private Method[] writeMethods() {
    List<Method> methods = new ArrayList<>();
    methods.add(
        J.method("customEncode")
            .override()
            .public_()
            .param(AvroTypes.ENCODER, "out")
            .thrown(AvroTypes.IO_EXCEPTION)
            .body(J.expr("write(record(), out)"))
            .build());
    List<Element> body = new ArrayList<>();
    if (wide()) {
      for (int part = 0; part < parts(); part++) {
        body.add(J.expr("@N0(r, out)", "writePart" + part));
        methods.add(
            J.method("writePart" + part)
                .private_()
                .static_()
                .param(record, "r")
                .param(AvroTypes.ENCODER, "out")
                .thrown(AvroTypes.IO_EXCEPTION)
                .body(encodeSlots(firstOfPart(part), endOfPart(part)))
                .build());
      }
    } else {
      body.addAll(encodeSlots(0, slots.size()));
    }
    methods.add(
        J.method("write")
            .public_()
            .static_()
            .param(record, "r")
            .param(AvroTypes.ENCODER, "out")
            .thrown(AvroTypes.IO_EXCEPTION)
            .javadoc(
                GeneratedDocs.generated(
                    "Writes @S0 to @S1 as this record's Avro encoding, without a wrapper. A message"
                        + " that holds this one writes it with this method.",
                    "r",
                    "out"))
            .body(body)
            .build());
    return methods.toArray(Method[]::new);
  }

  private List<Element> encodeSlots(int from, int to) {
    List<Element> body = new ArrayList<>();
    for (int i = from; i < to; i++) {
      body.addAll(slots.get(i).encode());
    }
    return body;
  }

  // ---- decode ----

  private Method[] readMethods() {
    List<Method> methods = new ArrayList<>();
    methods.add(
        J.method("customDecode")
            .override()
            .public_()
            .param(AvroTypes.RESOLVING_DECODER, "in")
            .thrown(AvroTypes.IO_EXCEPTION)
            .body(J.expr("readInto(decodeBuilder(), in)"))
            .build());
    methods.add(
        J.method("read")
            .public_()
            .static_()
            .returns(record)
            .param(AvroTypes.RESOLVING_DECODER, "in")
            .thrown(AvroTypes.IO_EXCEPTION)
            .javadoc(
                GeneratedDocs.generated(
                    "Reads this record's Avro encoding from @S0, without a wrapper. A message that"
                        + " holds this one reads it with this method.",
                    "in"))
            .body(
                J.local(builder, "b", "@T0.builder()", record),
                J.expr("readInto(b, in)"),
                J.ret("b.build()"))
            .build());
    methods.add(
        J.method("readInto")
            .private_()
            .static_()
            .param(builder, "b")
            .param(AvroTypes.RESOLVING_DECODER, "in")
            .thrown(AvroTypes.IO_EXCEPTION)
            .body(
                J.local(
                    TypeRef.array(AvroTypes.SCHEMA_FIELD), "order", "in.readFieldOrderIfDiff()"),
                J.ifThen("order == null")
                    .body(J.expr("readInOrder(b, in)"))
                    .else_(
                        J.forEach(AvroTypes.SCHEMA_FIELD, "field", "order")
                            .body(J.expr("readAt(b, in, field.pos())"))
                            .build())
                    .build())
            .build());
    // One private method per slot; the in-order path calls them in sequence and the by-position
    // path dispatches to them, so each slot's decode statements exist once.
    for (int i = 0; i < slots.size(); i++) {
      methods.add(
          J.method("read" + i)
              .private_()
              .static_()
              .param(builder, "b")
              .param(AvroTypes.RESOLVING_DECODER, "in")
              .thrown(AvroTypes.IO_EXCEPTION)
              .body(slots.get(i).decode())
              .build());
    }
    methods.addAll(readOrderMethods());
    return methods.toArray(Method[]::new);
  }

  private List<Method> readOrderMethods() {
    List<Method> methods = new ArrayList<>();
    List<Element> inOrder = new ArrayList<>();
    if (wide()) {
      for (int part = 0; part < parts(); part++) {
        inOrder.add(J.expr("@N0(b, in)", "readInOrderPart" + part));
        List<Element> calls = new ArrayList<>();
        for (int i = firstOfPart(part); i < endOfPart(part); i++) {
          calls.add(J.expr("@N0(b, in)", "read" + i));
        }
        methods.add(
            J.method("readInOrderPart" + part)
                .private_()
                .static_()
                .param(builder, "b")
                .param(AvroTypes.RESOLVING_DECODER, "in")
                .thrown(AvroTypes.IO_EXCEPTION)
                .body(calls)
                .build());
      }
    } else {
      for (int i = 0; i < slots.size(); i++) {
        inOrder.add(J.expr("@N0(b, in)", "read" + i));
      }
    }
    methods.add(
        J.method("readInOrder")
            .private_()
            .static_()
            .param(builder, "b")
            .param(AvroTypes.RESOLVING_DECODER, "in")
            .thrown(AvroTypes.IO_EXCEPTION)
            .body(inOrder)
            .build());
    if (wide()) {
      Switch.Builder byPart = J.switchOn("pos / @L0", CodecTraits.CHUNK_SLOTS);
      for (int part = 0; part < parts(); part++) {
        byPart.caseArm(Integer.toString(part), J.expr("@N0(b, in, pos)", "readAtPart" + part));
        Switch.Builder arms = J.switchOn("pos");
        for (int i = firstOfPart(part); i < endOfPart(part); i++) {
          arms.caseArm(Integer.toString(i), J.expr("@N0(b, in)", "read" + i));
        }
        arms.defaultBody(positionOutOfRange());
        methods.add(
            J.method("readAtPart" + part)
                .private_()
                .static_()
                .param(builder, "b")
                .param(AvroTypes.RESOLVING_DECODER, "in")
                .param(TypeRef.Primitive.INT, "pos")
                .thrown(AvroTypes.IO_EXCEPTION)
                .body(arms.build())
                .build());
      }
      byPart.defaultBody(positionOutOfRange());
      methods.add(readAt(byPart.build()));
    } else {
      Switch.Builder arms = J.switchOn("pos");
      for (int i = 0; i < slots.size(); i++) {
        arms.caseArm(Integer.toString(i), J.expr("@N0(b, in)", "read" + i));
      }
      arms.defaultBody(positionOutOfRange());
      methods.add(readAt(arms.build()));
    }
    return methods;
  }

  private Method readAt(Element dispatch) {
    return J.method("readAt")
        .private_()
        .static_()
        .param(builder, "b")
        .param(AvroTypes.RESOLVING_DECODER, "in")
        .param(TypeRef.Primitive.INT, "pos")
        .thrown(AvroTypes.IO_EXCEPTION)
        .body(dispatch)
        .build();
  }

  private static Element positionOutOfRange() {
    return J.throwing(
        "new @T0(@S1 + pos)", AvroTypes.AVRO_TYPE_EXCEPTION, "unexpected field position ");
  }

  // ---- get and put ----

  private Method[] getMethods() {
    List<Method> methods = new ArrayList<>();
    Switch.Builder main =
        J.switchOn(
            wide() ? "index / @L0" : "index",
            wide() ? new Object[] {CodecTraits.CHUNK_SLOTS} : new Object[0]);
    if (wide()) {
      for (int part = 0; part < parts(); part++) {
        main.caseArm(Integer.toString(part), J.expr("result = @N0(r, index)", "getPart" + part));
        Switch.Builder arms = J.switchOn("index");
        for (int i = firstOfPart(part); i < endOfPart(part); i++) {
          arms.caseArm(Integer.toString(i), slots.get(i).get().toArray(Element[]::new));
        }
        arms.defaultBody(indexOutOfRange());
        methods.add(
            J.method("getPart" + part)
                .private_()
                .static_()
                .returns(TypeRef.OBJECT)
                .annotation(Annotation.NULLABLE)
                .param(record, "r")
                .param(TypeRef.Primitive.INT, "index")
                .body(J.local(TypeRef.OBJECT, "result", "null"), arms.build(), J.ret("result"))
                .build());
      }
    } else {
      for (int i = 0; i < slots.size(); i++) {
        main.caseArm(Integer.toString(i), slots.get(i).get().toArray(Element[]::new));
      }
    }
    main.defaultBody(indexOutOfRange());
    methods.add(
        J.method("get")
            .override()
            .public_()
            .returns(TypeRef.OBJECT)
            .annotation(Annotation.NULLABLE)
            .param(TypeRef.Primitive.INT, "index")
            .body(
                J.local(record, "r", "recordOrNull()"),
                J.ifThen("r == null").body(J.ret("null")).build(),
                J.local(TypeRef.OBJECT, "result", "null"),
                main.build(),
                J.ret("result"))
            .build());
    return methods.toArray(Method[]::new);
  }

  private Method[] putMethods() {
    List<Method> methods = new ArrayList<>();
    Switch.Builder main =
        J.switchOn(
            wide() ? "index / @L0" : "index",
            wide() ? new Object[] {CodecTraits.CHUNK_SLOTS} : new Object[0]);
    if (wide()) {
      for (int part = 0; part < parts(); part++) {
        main.caseArm(Integer.toString(part), J.expr("@N0(b, index, value)", "putPart" + part));
        Switch.Builder arms = J.switchOn("index");
        for (int i = firstOfPart(part); i < endOfPart(part); i++) {
          arms.caseArm(Integer.toString(i), slots.get(i).put().toArray(Element[]::new));
        }
        arms.defaultBody(indexOutOfRange());
        methods.add(
            J.method("putPart" + part)
                .private_()
                .static_()
                .param(builder, "b")
                .param(TypeRef.Primitive.INT, "index")
                .param(TypeRef.OBJECT, "value")
                .body(arms.build())
                .build());
      }
    } else {
      for (int i = 0; i < slots.size(); i++) {
        main.caseArm(Integer.toString(i), slots.get(i).put().toArray(Element[]::new));
      }
    }
    main.defaultBody(indexOutOfRange());
    methods.add(
        J.method("put")
            .override()
            .public_()
            .param(TypeRef.Primitive.INT, "index")
            .param(TypeRef.OBJECT, "value")
            .body(J.local(builder, "b", "builder()"), main.build())
            .build());
    return methods.toArray(Method[]::new);
  }

  private static Element indexOutOfRange() {
    return J.throwing("new @T0(@S1 + index)", INDEX_OUT_OF_BOUNDS, "Invalid index: ");
  }
}
