package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Constructor;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Lambda;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.core.GeneratedDocs;
import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.avro.Schema;
import org.apache.avro.compiler.specific.SpecificCompiler;

/**
 * Maps a top-level message's Avro {@code <X>AvroConverter} (record &harr; Avro-specific-record
 * conversion) through the source-AST, returning rendered Java source.
 *
 * <p>The converter handles both directions of a round-trip:
 *
 * <ul>
 *   <li>{@code toRecord(<X>Avro s)}: drives the recordbuf record's fluent builder, setting each
 *       component; Avro getters route scalars/bytes directly and message/WKT fields through their
 *       sibling converters or {@code WktAvroBridge}.
 *   <li>{@code fromRecord(<X> r)}: creates a fresh Avro specific record, populating each field via
 *       its setter; record accessors route scalars/bytes directly and message/WKT fields through
 *       their sibling converters or {@code WktAvroBridge}.
 * </ul>
 *
 * <p>Every reachable field shape is bridged: scalars (incl. the bit-exact {@code uint64} &harr;
 * {@code long}), strings, bytes, enums (string), WKTs, messages (referencing sibling converters
 * through the registry), repeated fields, maps (string-key via Avro's built-in map, non-string-key
 * via a pair-entry record), oneofs (message members direct, scalar/enum members via the shared
 * {@code RecordbufOneofValue} wrapper), and the trailing unknown-field carrier. A shape the bridge
 * cannot convert fails loud.
 */
public final class AvroConverterSourceMapping {
  /** The accessors, without {@code get}, that a field must not need in native mode. */
  private static final Set<String> TAKEN_ACCESSORS = Set.of("ClassSchema", "UnknownFields");

  /**
   * Whether the WKT's Avro value is the record's value as it is (a number, a Timestamp's Instant, a
   * boolean), so a repeated field of it needs no per-element conversion.
   */
  private static boolean isSameValue(WellKnownType wkt) {
    return switch (wkt) {
      case TIMESTAMP,
          INT32_VALUE,
          UINT32_VALUE,
          INT64_VALUE,
          UINT64_VALUE,
          FLOAT_VALUE,
          DOUBLE_VALUE,
          BOOL_VALUE ->
          true;
      case DURATION,
          FIELD_MASK,
          EMPTY,
          STRING_VALUE,
          BYTES_VALUE,
          STRUCT,
          VALUE,
          LIST_VALUE,
          ANY,
          NULL_VALUE ->
          false;
    };
  }

  private AvroConverterSourceMapping() {}

  /**
   * Generate the Avro-interop converter class for {@code message}, returning the rendered Java
   * source string.
   *
   * @param protoRoot the proto message name (the record/converter base)
   * @param protoFile the declaring {@code .proto} file name, for the source header
   * @param message the top-level message to generate a converter for
   * @param avroName the Avro specific record name for this message
   * @param specificRecordPkg the package of the generated Avro specific record
   * @param recordPkg the package of the recordbuf record (and this converter class)
   * @param registry the reachable-type registry, for cross-file references
   * @param formatter the source formatter
   * @return the generated source string
   */
  public static String generate(
      String protoRoot,
      String protoFile,
      Message message,
      String avroName,
      String specificRecordPkg,
      String recordPkg,
      AvroRegistry registry,
      Formatter formatter) {
    requireFreeAccessors(protoFile, message);
    TypeRef.Named recordClass = message.type();
    TypeRef.Named avroSpecific = TypeRef.named(specificRecordPkg, avroName);
    String className = avroName + "Converter";

    boolean samePkg = recordPkg.equals(specificRecordPkg);
    Set<TypeRef> externalRefs = samePkg ? Set.of() : Set.of(avroSpecific);

    Constructor privateCtor = J.constructor().private_().body().build();
    Method toRecord =
        buildToRecord(message, recordClass, avroSpecific, registry, specificRecordPkg);
    Method fromRecord =
        buildFromRecord(message, recordClass, avroSpecific, registry, specificRecordPkg);

    ClassSpec converterClass =
        J.classType(TypeRef.named(recordPkg, className))
            .public_()
            .final_()
            .javadoc(
                GeneratedDocs.type(null, J.doc("Avro converter for the @S0 type.", message.name())))
            .constructor(privateCtor)
            .method(toRecord, fromRecord)
            .build();

    JavaFile javaFile = J.javaFile(recordPkg, converterClass, externalRefs);
    String rendered = SourceRenderer.render(javaFile, formatter);

    String comment =
        """
        /*
         * %s
         * Converter for %s record \u2194 Avro specific record.
         *
         */
        """
            .formatted(GeneratedFiles.MARKER, protoFile);
    return comment + rendered;
  }

  /** The runtime helper that maps an unknown field to and from its Avro entry record. */
  private static final TypeRef UNKNOWN_FIELDS_AVRO =
      TypeRef.of("bijnagte.recordbuf.avro.UnknownFieldsAvro");

  // --- toRecord body builder (Avro specific record -> recordbuf record) -------------------

  private static Method buildToRecord(
      Message message,
      TypeRef.Named recordClass,
      TypeRef avroSpecific,
      AvroRegistry registry,
      String specificRecordPkg) {
    var method =
        J.method("toRecord")
            .public_()
            .static_()
            .returns(recordClass)
            .param(avroSpecific, "s")
            .body(J.local(recordClass.sub("Builder"), "b", "@T0.builder()", recordClass));
    for (Field f : message.fields()) {
      method.body(toRecordField(f, "s", "b", registry, specificRecordPkg));
    }
    for (Oneof oneof : message.oneofs()) {
      method.body(oneofToRecord(oneof, "s", "b", registry, specificRecordPkg));
    }
    // The unknown-field carrier: the schema's entry records become the captured fields.
    return method
        .body(J.expr("b.unknownFields(@T0.fromAvro(s.getUnknownFields()))", UNKNOWN_FIELDS_AVRO))
        .body(J.ret("b.build()"))
        .build();
  }

  private static Element toRecordField(
      Field f, String param, String builder, AvroRegistry registry, String specificRecordPkg) {
    RawExpr getter = call(member(param, "get" + accessorStem(f.name())));
    String var = member(builder, f.javaName());

    // A node-typed dynamic WKT on a jackson-enabled file round-trips as the shared envelope record
    // ({format, contentType, payload}); an absent value (the null branch) stays null.
    if (registry != null && registry.isEnvelopeField(f)) {
      return envelopeArm(var, getter, f, true, registry);
    }

    WellKnownType wkt = AvroSchemaGenerator.typeUrlIfWkt(f);
    if (wkt != null) {
      return wktToRecord(wkt, var, getter, f.isRepeated());
    }
    return switch (f.shape()) {
      case FieldShape.Map map -> mapToRecord(f, map, var, getter, registry, specificRecordPkg);
      // A well-known type with no static Avro mapping reaches the message arm and fails there, on
      // its unresolvable record reference.
      case FieldShape.Message _, FieldShape.Wkt _ ->
          f.isRepeated()
              ? repeatedMessageToRecord(f, var, getter, registry)
              : messageToRecord(f, var, getter, registry);
      case FieldShape.Enum _ -> enumToRecord(f, var, getter);
      case FieldShape.Scalar scalar -> scalarToRecord(f, scalar, var, getter, registry);
    };
  }

  private static Element scalarToRecord(
      Field f, FieldShape.Scalar scalar, String var, RawExpr getter, AvroRegistry registry) {
    ProtoScalar proto = scalar.proto();
    String javaType = scalar.formatJavaType();
    // Repeated length-delimited scalars convert per element: Avro's array of string is a
    // List<CharSequence>, its array of bytes a List<ByteBuffer>.
    if (f.isRepeated() && proto == ProtoScalar.STRING && javaType == null) {
      return J.expr("@N0(@E1.stream().map(CharSequence::toString).toList())", var, getter);
    }
    if (f.isRepeated() && proto == ProtoScalar.BYTES) {
      return J.expr(
          "@N0(@E1.stream().map(@E2).toList())",
          var,
          getter,
          J.lambda(
              "e",
              J.raw(
                  "@T0.of(@T1.copyOfRange(e.array(), e.arrayOffset() + e.position(),"
                      + " e.arrayOffset() + e.limit()))",
                  TypeRefs.BYTES,
                  TypeRefs.ARRAYS)));
    }
    if (proto == ProtoScalar.BYTES) {
      RawExpr absent = f.isNullable() ? J.raw("null") : J.raw("@T0.empty()", TypeRefs.BYTES);
      return J.expr(
          "@N0(@E1 != null ? @T2.of(@T3.copyOf(@E1.array(), @E1.remaining())) : @E4)",
          var,
          getter,
          TypeRefs.BYTES,
          TypeRefs.ARRAYS,
          absent);
    }
    if (registry.logicalOf(f) != null) {
      // An Avro logical type holds the named type itself (the specific record's getter returns
      // the java.time value or UUID), and a null union branch is the null component.
      return J.expr("@N0(@E1)", var, getter);
    }
    if (javaType != null) {
      if (f.isRepeated()) {
        // A repeated format field: each avsc string element is parsed into the named type.
        return J.expr(
            "@N0(@E1.stream().map(@E2).toList())",
            var,
            getter,
            J.lambda("e", formatParse(javaType, J.raw("e.toString()"))));
      }
      // A format field: the avsc string is parsed into the named type through the runtime
      // registry; a null Avro value maps to the null component (format fields are presentable).
      return J.expr(
          "@N0(@E1 == null ? null : @T2.format(@T3.class).parse(@E1.toString()))",
          var,
          getter,
          TypeRefs.FORMAT_REGISTRY,
          f.type());
    }

    if (proto == ProtoScalar.STRING) {
      if (f.isNullable()) {
        return J.expr("@N0(@E1 == null ? null : @E1.toString())", var, getter);
      }
      return J.expr("@N0(@E1.toString())", var, getter);
    }
    // A repeated scalar's Avro elements are never null, so a plain List.copyOf holds them: the
    // record gets a plain list, not Avro's GenericData.Array.
    if (f.isRepeated()) {
      return J.expr("@N0(@T1.copyOf(@E2))", var, TypeRefs.LIST, getter);
    }
    return J.expr("@N0(@E1)", var, getter);
  }

  /**
   * An enum component read back from its Avro name (a string, never null): the record constant with
   * that name, per element for a repeated field.
   */
  private static Element enumToRecord(Field f, String var, RawExpr getter) {
    TypeRef enumType = enumType(f);
    if (f.isRepeated()) {
      return J.expr(
          "@N0(@E1.stream().map(@E2).toList())",
          var,
          getter,
          J.lambda("v", enumFromName(enumType, ref("v"))));
    }
    if (f.isNullable()) {
      return J.expr("@N0(@E1 == null ? null : @E2)", var, getter, enumFromName(enumType, getter));
    }
    return J.expr("@N0(@E1)", var, enumFromName(enumType, getter));
  }

  /**
   * A WKT field's record component. Avro holds a repeated field's elements as nullable unions, so a
   * repeated field converts each element with the conversion a singular field applies to its value.
   */
  private static Element wktToRecord(
      WellKnownType wkt, String var, RawExpr getter, boolean repeated) {
    if (!repeated) {
      return J.expr("@N0(@E1)", var, wktToRecordValue(wkt, getter));
    }
    if (isSameValue(wkt)) {
      // The list is copied into a plain List: Avro's array is a GenericData.Array, whose equals
      // rejects the record's Instant elements. Stream.toList() keeps a null wrapper element.
      return J.expr("@N0(@E1.stream().toList())", var, getter);
    }
    return J.expr(
        "@N0(@E1.stream().map(@E2).toList())",
        var,
        getter,
        J.lambda("v", repeatedElementToRecord(wkt)));
  }

  /**
   * The record value of one repeated WKT element {@code v}. A null FieldMask element reads back as
   * the empty mask: a list element gets no constructor normalization, so the singular arm's
   * null-to-empty step never reaches it, and a null record element would later fail in the
   * encoders.
   */
  private static RawExpr repeatedElementToRecord(WellKnownType wkt) {
    if (wkt == WellKnownType.FIELD_MASK) {
      return J.raw(
          "v == null ? @T0.empty() : @T0.of(@T1.fieldMaskFromAvro(v.toString()))",
          TypeRefs.FIELD_MASK,
          TypeRefs.WKT_AVRO_BRIDGE);
    }
    return wktToRecordValue(wkt, ref("v"));
  }

  /**
   * The record value of one Avro WKT value {@code value} (a null Avro value stays null). A value
   * for which {@link #isSameValue} holds passes through unchanged.
   */
  private static RawExpr wktToRecordValue(WellKnownType wkt, RawExpr value) {
    return switch (wkt) {
      // StringValue: a CharSequence to a String.
      case STRING_VALUE -> J.raw("@E0 == null ? null : @E0.toString()", value);
      // Duration: avro.wkt.Duration {seconds: long, nanos: int} to java.time.Duration.
      case DURATION ->
          J.raw(
              "@E0 == null ? null : @T1.ofSeconds(@E0.getSeconds(), @E0.getNanos() %"
                  + " 1_000_000_000L)",
              value, TypeRefs.DURATION);
      // FieldMask: [null, string] (a comma-joined string, via the bridge) to FieldMask.
      case FIELD_MASK ->
          J.raw(
              "@E0 == null ? null : @T1.of(@T2.fieldMaskFromAvro(@E0.toString()))",
              value,
              TypeRefs.FIELD_MASK,
              TypeRefs.WKT_AVRO_BRIDGE);
      // BytesValue: [null, bytes] (a ByteBuffer) to Bytes, read by position and remaining.
      case BYTES_VALUE ->
          J.raw(
              "@E0 == null ? null : @T1.of(@T2.bytes(@E0))",
              value,
              TypeRefs.BYTES,
              TypeRefs.WKT_AVRO_BRIDGE);
      // Empty: the empty avro record (no data) to the runtime Empty singleton.
      case EMPTY -> J.raw("@E0 == null ? null : @T1.instance()", value, TypeRefs.EMPTY);
      // The same-value WKTs and any other (NullValue): the resolved value is used as-is.
      case TIMESTAMP,
          INT32_VALUE,
          UINT32_VALUE,
          INT64_VALUE,
          UINT64_VALUE,
          FLOAT_VALUE,
          DOUBLE_VALUE,
          BOOL_VALUE,
          STRUCT,
          VALUE,
          LIST_VALUE,
          ANY,
          NULL_VALUE ->
          value;
    };
  }

  private static Element messageToRecord(
      Field f, String var, RawExpr getter, AvroRegistry registry) {
    String fqn = AvroSchemaGenerator.referencedFqn(f);
    Message ref = registry.messageOf(fqn);
    String refName = registry.nameOf(fqn);
    String refNs = registry.namespaceOf(fqn);
    String refRecPkg = registry.recordPackageOf(fqn);
    if (ref == null || refName == null || refNs == null || refRecPkg == null) {
      throw new AvroUnsupportedException(fqn, "unresolvable message reference");
    }
    TypeRef refConverter =
        TypeRef.named(refRecPkg, AvroSchemaGenerator.specificRecordName(ref.name()) + "Converter");
    // A singular message is a null-first union in Avro: an absent value is the null branch.
    return J.expr("@N0(@E1 == null ? null : @T2.toRecord(@E1))", var, getter, refConverter);
  }

  private static Element repeatedMessageToRecord(
      Field f, String var, RawExpr getter, AvroRegistry registry) {
    String fqn = AvroSchemaGenerator.referencedFqn(f);
    Message ref = registry.messageOf(fqn);
    String refName = registry.nameOf(fqn);
    String refNs = registry.namespaceOf(fqn);
    String refRecPkg = registry.recordPackageOf(fqn);
    if (ref == null || refName == null || refNs == null || refRecPkg == null) {
      throw new AvroUnsupportedException(fqn, "unresolvable repeated message reference");
    }
    TypeRef refConverter =
        TypeRef.named(refRecPkg, AvroSchemaGenerator.specificRecordName(ref.name()) + "Converter");
    return J.expr("@N0(@E1.stream().map(@T2::toRecord).toList())", var, getter, refConverter);
  }

  private static Element mapToRecord(
      Field f,
      FieldShape.Map map,
      String var,
      RawExpr getter,
      AvroRegistry registry,
      String specificRecordPkg) {
    // A string-key proto map is an Avro map (keys are CharSequence); a non-string key is a list of
    // pair-entry records. Rebuild the record's Map so its key/value Java types line up, converting
    // each value the way a repeated element of its kind converts.
    // The Avro map is never null here: it is either set by fromRecord or read back from a decoded
    // datum (an Avro non-union field is always present).
    // The Collectors and the entry-record are TypeRefs so the collector imports them and uses their
    // short names (EP's UnnecessarilyFullyQualified forbids inline FQN literals).
    TypeRef collectors = TypeRef.named("java.util.stream", "Collectors");
    Lambda valueMapper =
        J.lambda("e", mapValueToRecord(f, map.value(), J.raw("e.getValue()"), registry));
    if (map.key().proto() == ProtoScalar.STRING) {
      String keyJavaType = map.key().formatJavaType();
      // An Avro string key is a CharSequence: toString() it, then parse it into the key's format
      // type when the field carries key_java_type. Keys that parse alike collapse, the later one
      // winning, as duplicate wire keys do.
      RawExpr keyMapper =
          keyJavaType != null
              ? formatParse(keyJavaType, J.raw("e.getKey().toString()"))
              : J.raw("e.getKey().toString()");
      RawExpr stream =
          J.raw(
              "@E0.entrySet().stream().collect(@T1.toMap(@E2, @E3))",
              getter,
              collectors,
              J.lambda("e", keyMapper),
              valueMapper);
      return J.expr("@N0(@E1)", var, stream);
    }
    TypeRef entry = TypeRef.named(specificRecordPkg, AvroRegistry.mapEntryRecordName(f));
    RawExpr stream =
        J.raw(
            "@E0.stream().collect(@T1.toMap(@T2::getKey, @E3))",
            getter,
            collectors,
            entry,
            valueMapper);
    return J.expr("@N0(@E1)", var, stream);
  }

  /**
   * The record value of one Avro map value {@code value}: a string as a String, bytes as {@code
   * Bytes}, a message through its converter, an enum by constant name with the first-constant
   * fallback, any other scalar as it is.
   */
  private static RawExpr mapValueToRecord(
      Field f, FieldShape.ElementShape valueShape, RawExpr value, AvroRegistry registry) {
    return switch (valueShape) {
      case FieldShape.Scalar scalar -> {
        String javaType = scalar.formatJavaType();
        if (javaType != null) {
          yield formatParse(javaType, J.raw("@E0.toString()", value));
        }
        yield switch (scalar.proto()) {
          case STRING -> J.raw("@E0.toString()", value);
          case BYTES ->
              J.raw("@T0.of(@T1.bytes(@E2))", TypeRefs.BYTES, TypeRefs.WKT_AVRO_BRIDGE, value);
          case INT32,
              UINT32,
              SINT32,
              FIXED32,
              SFIXED32,
              INT64,
              UINT64,
              SINT64,
              FIXED64,
              SFIXED64,
              FLOAT,
              DOUBLE,
              BOOL ->
              value;
        };
      }
      case FieldShape.Message(String protoFqn) ->
          J.raw("@T0.toRecord(@E1)", mapValueConverter(protoFqn, registry), value);
      // A well-known type value has no converter: it fails on the unresolvable message reference.
      case FieldShape.Wkt(WellKnownType wkt) ->
          J.raw("@T0.toRecord(@E1)", mapValueConverter(wkt.fqn(), registry), value);
      case FieldShape.Enum _ -> enumFromName(f.mapValueType(), value);
    };
  }

  /**
   * The Avro value of one record map value {@code value}: the inverse of {@link #mapValueToRecord}.
   */
  private static RawExpr mapValueFromRecord(
      FieldShape.ElementShape valueShape, RawExpr value, AvroRegistry registry) {
    return switch (valueShape) {
      case FieldShape.Scalar scalar -> {
        String javaType = scalar.formatJavaType();
        if (javaType != null) {
          yield formatWrite(javaType, value);
        }
        yield switch (scalar.proto()) {
          case BYTES -> J.raw("@T0.wrap(@E1.toByteArray())", TypeRefs.BYTE_BUFFER, value);
          case INT32,
              UINT32,
              SINT32,
              FIXED32,
              SFIXED32,
              INT64,
              UINT64,
              SINT64,
              FIXED64,
              SFIXED64,
              FLOAT,
              DOUBLE,
              BOOL,
              STRING ->
              value;
        };
      }
      case FieldShape.Message(String protoFqn) ->
          J.raw("@T0.fromRecord(@E1)", mapValueConverter(protoFqn, registry), value);
      // A well-known type value has no converter: it fails on the unresolvable message reference.
      case FieldShape.Wkt(WellKnownType wkt) ->
          J.raw("@T0.fromRecord(@E1)", mapValueConverter(wkt.fqn(), registry), value);
      case FieldShape.Enum _ -> J.raw("@E0.name()", value);
    };
  }

  /** The parse of an Avro string into the named format type, for a map key or value. */
  private static RawExpr formatParse(String javaType, RawExpr src) {
    return J.raw(
        "@T0.format(@T1.class).parse(@E2)", TypeRefs.FORMAT_REGISTRY, TypeRef.of(javaType), src);
  }

  /** The canonical string of a named format value, for a map key or value. */
  private static RawExpr formatWrite(String javaType, RawExpr src) {
    return J.raw(
        "@T0.format(@T1.class).format(@E2)", TypeRefs.FORMAT_REGISTRY, TypeRef.of(javaType), src);
  }

  /** The {@code <X>AvroConverter} of a message map value. */
  private static TypeRef mapValueConverter(String fqn, AvroRegistry registry) {
    Message ref = registry.messageOf(fqn);
    String refRecPkg = registry.recordPackageOf(fqn);
    if (ref == null || refRecPkg == null) {
      throw new AvroUnsupportedException(fqn, "unresolvable map value message reference");
    }
    return TypeRef.named(
        refRecPkg, AvroSchemaGenerator.specificRecordName(ref.name()) + "Converter");
  }

  private static Element mapFromRecord(
      Field f,
      FieldShape.Map map,
      String setter,
      RawExpr accessor,
      AvroRegistry registry,
      String specificRecordPkg) {
    // Collectors and the entry-record are TypeRefs so the collector imports them and uses their
    // short names (EP's UnnecessarilyFullyQualified forbids inline FQN literals).
    TypeRef collectors = TypeRef.named("java.util.stream", "Collectors");
    RawExpr valueMapper = mapValueFromRecord(map.value(), J.raw("e.getValue()"), registry);
    if (map.key().proto() == ProtoScalar.STRING) {
      String keyJavaType = map.key().formatJavaType();
      RawExpr keyMapper =
          keyJavaType != null ? formatWrite(keyJavaType, J.raw("e.getKey()")) : J.raw("e.getKey()");
      RawExpr stream =
          J.raw(
              "@E0.entrySet().stream().collect(@T1.toMap(@E2, @E3))",
              accessor,
              collectors,
              J.lambda("e", keyMapper),
              J.lambda("e", valueMapper));
      return J.expr("@N0(@E1)", setter, stream);
    }
    TypeRef entry = TypeRef.named(specificRecordPkg, AvroRegistry.mapEntryRecordName(f));
    RawExpr stream =
        J.raw(
            "@E0.entrySet().stream().map(@E1).collect(@T2.toList())",
            accessor,
            J.lambda("e", J.raw("new @T0(e.getKey(), @E1)", entry, valueMapper)),
            collectors);
    return J.expr("@N0(@E1)", setter, stream);
  }

  private static Element oneofToRecord(
      Oneof oneof, String param, String builder, AvroRegistry registry, String specificRecordPkg) {
    RawExpr getter = call(member(param, "get" + accessorStem(oneof.name())));
    String var = member(builder, oneof.componentName());
    If.Builder b = J.ifThen("@E0 == null", getter).body(J.expr("@N0(null)", var));
    // Message members each ride their own specific-record subtype in the Avro union; the
    // scalar/enum members ride one shared {tag, value} wrapper, dispatched by the member's tag.
    boolean hasScalar =
        oneof.members().stream()
            .anyMatch(m -> AvroSchemaGenerator.ridesValueWrapper(m, oneof, registry));
    for (Field member : oneof.members()) {
      if (AvroSchemaGenerator.ridesValueWrapper(member, oneof, registry)) {
        continue;
      }
      MemberRecord record = memberRecord(member, registry);
      TypeRef memberAvro = record.avro();
      TypeRef refConverter = record.converter();
      b.elseIf(
          J.raw("@E0 instanceof @T1 m", getter, memberAvro),
          oneof.isIdentity(member)
              ? J.expr("@N0(@T1.toRecord(m))", var, refConverter)
              : J.expr(
                  "@N0(new @T1(@T2.toRecord(m)))",
                  var,
                  memberValueRef(oneof, member),
                  refConverter));
    }
    if (hasScalar) {
      boolean onlyWrapper =
          oneof.members().stream()
              .allMatch(m -> AvroSchemaGenerator.ridesValueWrapper(m, oneof, registry));
      if (onlyWrapper) {
        // Every member rides the wrapper, so the Avro field IS the wrapper type: no instanceof
        // (Error Prone's BadInstanceof), just a typed local.
        b.else_(
            J.local(
                oneofValueRecord(specificRecordPkg, registry.oneofValueName(oneof)), "env", getter),
            oneofValueToRecord(oneof, var, "env", registry));
      } else {
        b.elseIf(
            J.raw(
                "@E0 instanceof @T1 env",
                getter,
                oneofValueRecord(specificRecordPkg, registry.oneofValueName(oneof))),
            oneofValueToRecord(oneof, var, "env", registry));
      }
    }
    return b.build();
  }

  private static Element oneofValueToRecord(
      Oneof oneof, String var, String local, AvroRegistry registry) {
    List<Field> scalarMembers =
        oneof.members().stream()
            .filter(m -> AvroSchemaGenerator.ridesValueWrapper(m, oneof, registry))
            .toList();
    if (scalarMembers.isEmpty()) {
      return J.blank(); // no wrapper-riding members; the envelope branch is unused
    }
    Field first = scalarMembers.get(0);
    If.Builder b =
        J.ifThen("@N0.getTag() == @L1", local, first.number())
            .body(memberValueToRecordBody(oneof, first, var, local, registry));
    for (int i = 1; i < scalarMembers.size(); i++) {
      Field member = scalarMembers.get(i);
      b.elseIf(
          J.raw("@N0.getTag() == @L1", local, member.number()),
          memberValueToRecordBody(oneof, member, var, local, registry));
    }
    return b.build();
  }

  private static Element memberValueToRecordBody(
      Oneof oneof, Field member, String var, String local, AvroRegistry registry) {
    RawExpr value = fromWrapperValue(member, J.raw("@N0.getValue()", local), registry);
    return oneof.isIdentity(member)
        ? J.expr("@N0(@E1)", var, value)
        : J.expr("@N0(new @T1(@E2))", var, memberValueRef(oneof, member), value);
  }

  /**
   * A wrapper-riding oneof member's value read back from the shared wrapper's {@code value} union
   * (an {@code Object}), converted to the record's member type: the inverse of {@link
   * #toWrapperValue}.
   */
  private static RawExpr fromWrapperValue(Field member, RawExpr value, AvroRegistry registry) {
    return switch (member.shape()) {
      // The wrapper stores the enum number (an int); recover the enum via forNumber.
      case FieldShape.Enum _ -> J.raw("@T0.forNumber((Integer) @E1)", enumType(member), value);
      case FieldShape.Scalar scalar -> {
        if (scalar.formatJavaType() != null) {
          // A format member: the wrapper value is the avsc string; parse it into the named type.
          yield J.raw(
              "@T0.format(@T1.class).parse(@E2.toString())",
              TypeRefs.FORMAT_REGISTRY,
              member.type(),
              value);
        }
        yield switch (scalar.proto()) {
          // Avro decodes a string as a CharSequence (Utf8), not a String; materialize via
          // toString.
          case STRING -> J.raw("@E0.toString()", value);
          case BYTES -> bytesFromAvro(value);
          // Numeric scalars: the wrapper value is the boxed primitive; downcast to the record's
          // type.
          case INT32,
              UINT32,
              SINT32,
              FIXED32,
              SFIXED32,
              INT64,
              UINT64,
              SINT64,
              FIXED64,
              SFIXED64,
              FLOAT,
              DOUBLE,
              BOOL ->
              J.raw("(@T0) @E1", scalarWrapperType(scalar.proto()), value);
        };
      }
      case FieldShape.Wkt(WellKnownType wkt) -> wktFromWrapperValue(member, wkt, value, registry);
      // A message that two members of the oneof share: the value is the message's Avro record.
      case FieldShape.Message _ -> {
        MemberRecord record = memberRecord(member, registry);
        yield J.raw("@T0.toRecord((@T1) @E2)", record.converter(), record.avro(), value);
      }
      case FieldShape.Map _ ->
          throw new AvroUnsupportedException(
              member.name(), "a oneof member of this shape does not ride the value wrapper");
    };
  }

  private static RawExpr wktFromWrapperValue(
      Field member, WellKnownType wkt, RawExpr value, AvroRegistry registry) {
    if (registry.isEnvelopeField(member)) {
      TypeRef envelope =
          TypeRef.named(registry.namespaceOfField(member), registry.dynamicWktEntryName(member));
      TypeRef nodeType = Objects.requireNonNull(wkt.nodeType());
      RawExpr parse =
          J.raw(
              "@T0.node(@T1.of(((@T2) @E3).getPayload().toString()))",
              TypeRefs.DYNAMIC_WKT,
              TypeRefs.JSON_PAYLOAD,
              envelope,
              value);
      return nodeType.equals(TypeRefs.JSON_NODE) ? parse : J.raw("(@T0) @E1", nodeType, parse);
    }
    return switch (wkt) {
      case TIMESTAMP -> J.raw("@T0.instantFromMicros((Long) @E1)", TypeRefs.WKT_AVRO_BRIDGE, value);
      case DURATION ->
          J.raw(
              "@T0.ofSeconds(((@T1) @E2).getSeconds(), ((@T1) @E2).getNanos())",
              TypeRefs.DURATION,
              avroWktRecord("Duration"),
              value);
      case EMPTY -> J.raw("@T0.instance()", TypeRefs.EMPTY);
      // An empty mask is stored as the union's null branch.
      case FIELD_MASK ->
          J.raw(
              "@T0.of(@T1.fieldMaskFromAvro(@E2 == null ? null : @E2.toString()))",
              TypeRefs.FIELD_MASK,
              TypeRefs.WKT_AVRO_BRIDGE,
              value);
      case STRING_VALUE -> J.raw("@E0.toString()", value);
      case BYTES_VALUE -> bytesFromAvro(value);
      case INT32_VALUE, UINT32_VALUE -> J.raw("(Integer) @E0", value);
      case INT64_VALUE, UINT64_VALUE -> J.raw("(Long) @E0", value);
      case FLOAT_VALUE -> J.raw("(Float) @E0", value);
      case DOUBLE_VALUE -> J.raw("(Double) @E0", value);
      case BOOL_VALUE -> J.raw("(Boolean) @E0", value);
      case STRUCT, VALUE, LIST_VALUE, ANY, NULL_VALUE ->
          throw new AvroUnsupportedException(member.name(), "no oneof mapping for " + wkt.fqn());
    };
  }

  /**
   * A wrapper-riding oneof member's record value as the shared wrapper's {@code value}: an enum as
   * its number, bytes as a ByteBuffer, a well-known type as its Avro form (a Timestamp as epoch
   * micros -- the resolution a regular Timestamp field has in Avro -- a Duration / Empty as their
   * records, a FieldMask as its path string), a dynamic WKT as the JSON envelope.
   */
  private static RawExpr toWrapperValue(Field member, RawExpr value, AvroRegistry registry) {
    return switch (member.shape()) {
      case FieldShape.Enum _ -> J.raw("@E0.getNumber()", value);
      case FieldShape.Scalar scalar -> {
        if (scalar.formatJavaType() != null) {
          // A format member: the record's named value formats to the avsc string.
          yield J.raw(
              "@T0.format(@T1.class).format(@E2)", TypeRefs.FORMAT_REGISTRY, member.type(), value);
        }
        yield scalar.proto() == ProtoScalar.BYTES
            ? J.raw("@T0.wrap(@E1.toByteArray())", TypeRefs.BYTE_BUFFER, value)
            : value;
      }
      case FieldShape.Wkt(WellKnownType wkt) -> wktToWrapperValue(member, wkt, value, registry);
      case FieldShape.Message _ ->
          J.raw("@T0.fromRecord(@E1)", memberRecord(member, registry).converter(), value);
      case FieldShape.Map _ ->
          throw new AvroUnsupportedException(
              member.name(), "a oneof member of this shape does not ride the value wrapper");
    };
  }

  private static RawExpr wktToWrapperValue(
      Field member, WellKnownType wkt, RawExpr value, AvroRegistry registry) {
    if (registry.isEnvelopeField(member)) {
      return J.raw(
          "new @T0(@S1, @T2.contentType(@S3, @E4), @T2.payload(@E4).jsonText())",
          TypeRef.named(registry.namespaceOfField(member), registry.dynamicWktEntryName(member)),
          "json",
          TypeRefs.DYNAMIC_WKT,
          wkt.fqn(),
          value);
    }
    return switch (wkt) {
      case TIMESTAMP -> J.raw("@T0.instantToMicros(@E1)", TypeRefs.WKT_AVRO_BRIDGE, value);
      // The floor pair (non-negative nanos), as for a regular Duration field.
      case DURATION ->
          J.raw("new @T0(@E1.toSeconds(), @E1.toNanosPart())", avroWktRecord("Duration"), value);
      case EMPTY -> J.raw("new @T0()", avroWktRecord("Empty"));
      case FIELD_MASK -> J.raw("@T0.fieldMaskToAvro(@E1.paths())", TypeRefs.WKT_AVRO_BRIDGE, value);
      case BYTES_VALUE -> J.raw("@T0.wrap(@E1.toByteArray())", TypeRefs.BYTE_BUFFER, value);
      case INT32_VALUE,
          UINT32_VALUE,
          INT64_VALUE,
          UINT64_VALUE,
          FLOAT_VALUE,
          DOUBLE_VALUE,
          BOOL_VALUE,
          STRING_VALUE,
          STRUCT,
          VALUE,
          LIST_VALUE,
          ANY,
          NULL_VALUE ->
          value;
    };
  }

  /** A {@code bytes} union value (a ByteBuffer) as the record's {@code Bytes}. */
  private static RawExpr bytesFromAvro(RawExpr value) {
    return J.raw(
        "@T0.of(@T1.bytes((@T2) @E3))",
        TypeRefs.BYTES,
        TypeRefs.WKT_AVRO_BRIDGE,
        TypeRefs.BYTE_BUFFER,
        value);
  }

  /** A WKT named record the Avro bridge generates (its {@code Duration} / {@code Empty}). */
  private static TypeRef avroWktRecord(String name) {
    return TypeRef.named(AvroSchemaGenerator.WKT_NAMED_NAMESPACE, name);
  }

  private static TypeRef memberValueRef(Oneof oneof, Field member) {
    // Matches the record generator's naming: the sealed interface plus the capitalized member
    // name and "Value" (e.g. Compat.Choice.NameValue) -- never the oneof name prefixed.
    return oneof.isIdentity(member)
        ? member.type()
        : oneof.iface().sub(Oneof.valueRecordName(member));
  }

  private static TypeRef scalarWrapperType(ProtoScalar proto) {
    return switch (proto) {
      case INT32, UINT32, SINT32, FIXED32, SFIXED32 -> TypeRef.named("java.lang", "Integer");
      case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> TypeRef.named("java.lang", "Long");
      case FLOAT -> TypeRef.named("java.lang", "Float");
      case DOUBLE -> TypeRef.named("java.lang", "Double");
      case BOOL -> TypeRef.named("java.lang", "Boolean");
      case STRING, BYTES -> TypeRef.OBJECT;
    };
  }

  // --- fromRecord body builder (recordbuf record -> Avro specific record) -----------------

  private static Method buildFromRecord(
      Message message,
      TypeRef.Named recordClass,
      TypeRef avroSpecific,
      AvroRegistry registry,
      String specificRecordPkg) {
    var method =
        J.method("fromRecord")
            .public_()
            .static_()
            .returns(avroSpecific)
            .param(recordClass, "r")
            .body(J.local(avroSpecific, "s", "new @T0()", avroSpecific))
            .body(J.blank());
    for (Field f : message.fields()) {
      method.body(fromRecordField(f, "s", "r", registry, specificRecordPkg));
    }
    for (Oneof oneof : message.oneofs()) {
      method.body(oneofFromRecord(oneof, "s", "r", registry, specificRecordPkg));
    }
    // The unknown-field carrier: each captured field becomes one entry record of the array.
    TypeRef entry =
        TypeRef.named(
            specificRecordPkg, registry.entryRecordName(registry.requireNamespaceOf(message)));
    return method
        .body(
            J.expr(
                "s.setUnknownFields(@T0.toAvro(r.unknownFields(), @T1::new))",
                UNKNOWN_FIELDS_AVRO,
                entry))
        .body(J.ret("s"))
        .build();
  }

  private static Element fromRecordField(
      Field f, String param, String record, AvroRegistry registry, String specificRecordPkg) {
    String setter = member(param, "set" + accessorStem(f.name()));
    RawExpr accessor = call(member(record, f.javaName()));

    // A node-typed dynamic WKT component round-trips as the shared envelope record. An absent
    // (null) component sets the union's null branch.
    if (registry != null && registry.isEnvelopeField(f)) {
      return envelopeArm(setter, accessor, f, false, registry);
    }

    WellKnownType wkt = AvroSchemaGenerator.typeUrlIfWkt(f);
    if (wkt != null) {
      return wktFromRecord(wkt, setter, accessor, f.isRepeated());
    }
    return switch (f.shape()) {
      case FieldShape.Map map ->
          mapFromRecord(f, map, setter, accessor, registry, specificRecordPkg);
      // A well-known type with no static Avro mapping reaches the message arm and fails there, on
      // its unresolvable record reference.
      case FieldShape.Message _, FieldShape.Wkt _ ->
          messageFromRecord(f, setter, accessor, registry);
      case FieldShape.Enum _ -> enumFromRecord(f, setter, accessor);
      case FieldShape.Scalar scalar -> scalarFromRecord(f, scalar, setter, accessor, registry);
    };
  }

  private static Element messageFromRecord(
      Field f, String setter, RawExpr accessor, AvroRegistry registry) {
    String fqn = AvroSchemaGenerator.referencedFqn(f);
    String refName = registry.nameOf(fqn);
    String refNs = registry.namespaceOf(fqn);
    String refRecPkg = registry.recordPackageOf(fqn);
    Message ref = registry.messageOf(fqn);
    if (ref == null || refName == null || refNs == null || refRecPkg == null) {
      throw new AvroUnsupportedException(fqn, "unresolvable message reference");
    }
    TypeRef refConverter =
        TypeRef.named(refRecPkg, AvroSchemaGenerator.specificRecordName(ref.name()) + "Converter");
    if (f.isRepeated()) {
      return J.expr(
          "@N0(@E1.stream().map(@T2::fromRecord).toList())", setter, accessor, refConverter);
    }
    // A singular message is always presence-tracked (@Nullable); null-check before the nested
    // converter (a @NonNull target) and pass null to the (un-annotated) Avro setter when absent.
    return J.expr("@N0(@E1 == null ? null : @T2.fromRecord(@E1))", setter, accessor, refConverter);
  }

  private static Element scalarFromRecord(
      Field f, FieldShape.Scalar scalar, String setter, RawExpr accessor, AvroRegistry registry) {
    ProtoScalar proto = scalar.proto();
    String javaType = scalar.formatJavaType();
    // Repeated length-delimited scalars convert per element (see the toRecord arms).
    if (f.isRepeated() && proto == ProtoScalar.STRING && javaType == null) {
      return J.expr("@N0(@T1.copyOf(@E2))", setter, TypeRefs.LIST, accessor);
    }
    if (f.isRepeated() && proto == ProtoScalar.BYTES) {
      return J.expr(
          "@N0(@E1.stream().map(@E2).toList())",
          setter,
          accessor,
          J.lambda("e", J.raw("@T0.wrap(e.toByteArray())", TypeRefs.BYTE_BUFFER)));
    }
    if (proto == ProtoScalar.BYTES) {
      if (f.isNullable()) {
        return J.expr(
            "@N0(@E1 == null ? null : @T2.wrap(@E1.toByteArray()))",
            setter,
            accessor,
            TypeRefs.BYTE_BUFFER);
      }
      return J.expr("@N0(@T1.wrap(@E2.toByteArray()))", setter, TypeRefs.BYTE_BUFFER, accessor);
    }
    AvroLogicalTypes.Mapping logical = registry.logicalOf(f);
    if (logical != null) {
      String guard = logical.exactMicros();
      return guard == null
          ? J.expr("@N0(@E1)", setter, accessor)
          : J.expr("@N0(@T1.@N2(@E3))", setter, TypeRefs.EXACT_MICROS, guard, accessor);
    }
    if (javaType != null) {
      if (f.isRepeated()) {
        // A repeated format field: each element formats to an avsc string.
        return J.expr(
            "@N0(@E1.stream().map(@E2).toList())",
            setter,
            accessor,
            J.lambda(
                "e",
                J.raw(
                    "(CharSequence) @T0.format(@T1.class).format(e)",
                    TypeRefs.FORMAT_REGISTRY,
                    TypeRef.of(javaType))));
      }
      // A format field: the record's named value formats to the avsc string; null stays null.
      return J.expr(
          "@N0(@E1 == null ? null : @T2.format(@T3.class).format(@E1))",
          setter,
          accessor,
          TypeRefs.FORMAT_REGISTRY,
          f.type());
    }

    // A presence-tracked scalar is a @Nullable boxed primitive and the Avro twin's field a
    // null-first union of it, so it passes straight through: absent stays null.
    return J.expr("@N0(@E1)", setter, accessor);
  }

  private static WellKnownType envelopeWkt(Field f) {
    if (f.shape() instanceof FieldShape.Wkt(WellKnownType wkt)) {
      return wkt;
    }
    throw new IllegalStateException("field " + f.name() + " is not a dynamic WKT");
  }

  /**
   * The Jackson×Avro envelope arm, in the two directions a dynamic-WKT field rides it:
   *
   * <ul>
   *   <li><b>record → specific (fromRecord):</b> a null component takes the union's null branch;
   *       otherwise {@code new RecordbufDynamicWkt("json", DynamicWkt.contentType(<wkt FQN>, node),
   *       DynamicWkt.payload(node).jsonText())} — the content type is the WKT FQN, or an {@code
   *       Any}'s own {@code typeUrl}.
   *   <li><b>specific → record (toRecord):</b> a null envelope stays an absent (null) component;
   *       otherwise {@code DynamicWkt.node(JsonPayload.of(payload))}, cast to the component's
   *       concrete node type when it is narrower than {@code JsonNode}. The {@code contentType} is
   *       informational: the payload is self-describing JSON.
   * </ul>
   *
   * <p>A repeated field maps the same arm per element.
   *
   * @param target the record-side builder setter (toRecord) or the Avro-side setter (fromRecord)
   * @param source the side holding the value, as an expression
   * @param f the field
   * @param toRecord true for specific→record, false for record→specific
   * @param registry the reachable-type registry, providing the envelope record and its namespace
   */
  private static Element envelopeArm(
      String target, RawExpr source, Field f, boolean toRecord, AvroRegistry registry) {
    TypeRef envelope = TypeRef.named(registry.namespaceOfField(f), registry.dynamicWktEntryName(f));
    WellKnownType entry = envelopeWkt(f);
    TypeRef nodeType = Objects.requireNonNull(entry.nodeType(), "dynamic WKT node type");
    // The per-value operand: the lambda parameter for a repeated field (mapped per element), or
    // the source expression itself for a singular one.
    RawExpr operand = f.isRepeated() ? ref("v") : source;
    RawExpr convert;
    if (!toRecord) {
      convert =
          J.raw(
              "@E0 == null ? null : new @T1(@S2, @T3.contentType(@S4, @E0), @T3.payload(@E0)"
                  + ".jsonText())",
              operand,
              envelope,
              "json",
              TypeRefs.DYNAMIC_WKT,
              entry.fqn());
    } else if (nodeType.equals(TypeRefs.JSON_NODE)) {
      convert =
          J.raw(
              "@E0 == null ? null : @T1.node(@T2.of(@E0.getPayload().toString()))",
              operand,
              TypeRefs.DYNAMIC_WKT,
              TypeRefs.JSON_PAYLOAD);
    } else {
      convert =
          J.raw(
              "@E0 == null ? null : (@T3) @T1.node(@T2.of(@E0.getPayload().toString()))",
              operand,
              TypeRefs.DYNAMIC_WKT,
              TypeRefs.JSON_PAYLOAD,
              nodeType);
    }
    if (f.isRepeated()) {
      return J.expr("@N0(@E1.stream().map(@E2).toList())", target, source, J.lambda("v", convert));
    }
    return J.expr("@N0(@E1)", target, convert);
  }

  /**
   * A WKT field's Avro field. A repeated field maps each element with the conversion a singular
   * field applies to its value; the Avro array's elements are a {@code List} of the element type,
   * named by a type witness where the mapped value is a {@code String}.
   */
  private static Element wktFromRecord(
      WellKnownType wkt, String setter, RawExpr accessor, boolean repeated) {
    if (!repeated) {
      return J.expr("@N0(@E1)", setter, wktFromRecordValue(wkt, accessor));
    }
    if (isSameValue(wkt)) {
      return J.expr("@N0(@E1)", setter, accessor);
    }
    return J.expr(
        "@N0(@E1.stream().<@T2>map(@E3).toList())",
        setter,
        accessor,
        avroWktElement(wkt),
        J.lambda("v", wktFromRecordValue(wkt, ref("v"))));
  }

  /**
   * The Avro value of one record WKT value {@code value} (a null record value stays null). A value
   * for which {@link #isSameValue} holds passes through unchanged.
   */
  private static RawExpr wktFromRecordValue(WellKnownType wkt, RawExpr value) {
    return switch (wkt) {
      // StringValue: the String is a CharSequence in Avro, so it passes through.
      case STRING_VALUE -> value;
      // Duration: java.time.Duration to the floor pair (non-negative nanos).
      case DURATION ->
          J.raw(
              "@E0 == null ? null : new @T1(@E0.toSeconds(), @E0.toNanosPart())",
              value,
              avroWktRecord("Duration"));
      // FieldMask: the paths as a comma-joined string, via the bridge.
      case FIELD_MASK ->
          J.raw(
              "@E0 == null ? null : @T1.fieldMaskToAvro(@E0.paths())",
              value,
              TypeRefs.WKT_AVRO_BRIDGE);
      // BytesValue: Bytes to a ByteBuffer.
      case BYTES_VALUE ->
          J.raw("@E0 == null ? null : @T1.wrap(@E0.toByteArray())", value, TypeRefs.BYTE_BUFFER);
      // Empty: the runtime Empty singleton to the empty avro record (no data).
      case EMPTY -> J.raw("@E0 == null ? null : new @T1()", value, avroWktRecord("Empty"));
      // The same-value WKTs and any other (NullValue): the resolved value is used as-is.
      case TIMESTAMP,
          INT32_VALUE,
          UINT32_VALUE,
          INT64_VALUE,
          UINT64_VALUE,
          FLOAT_VALUE,
          DOUBLE_VALUE,
          BOOL_VALUE,
          STRUCT,
          VALUE,
          LIST_VALUE,
          ANY,
          NULL_VALUE ->
          value;
    };
  }

  /**
   * The Avro Java type of one element of a repeated WKT field whose elements are mapped: the type
   * witness that keeps the mapped stream typed as the Avro array's element.
   */
  private static TypeRef avroWktElement(WellKnownType wkt) {
    return switch (wkt) {
      case STRING_VALUE, FIELD_MASK -> TypeRef.named("java.lang", "CharSequence");
      case BYTES_VALUE -> TypeRefs.BYTE_BUFFER;
      case DURATION -> avroWktRecord("Duration");
      case EMPTY -> avroWktRecord("Empty");
      case TIMESTAMP,
          INT32_VALUE,
          UINT32_VALUE,
          INT64_VALUE,
          UINT64_VALUE,
          FLOAT_VALUE,
          DOUBLE_VALUE,
          BOOL_VALUE,
          STRUCT,
          VALUE,
          LIST_VALUE,
          ANY,
          NULL_VALUE ->
          throw new AvroUnsupportedException(wkt.fqn(), "no Avro element type for a repeated WKT");
    };
  }

  /**
   * An enum component written as its constant's name. A singular enum component is
   * {@code @Nullable} (absent on the wire, which a proto3 enum cannot tell from the default), and
   * the Avro string is never null, so a null component writes the proto3 default, the first
   * constant's name. Avro therefore reads it back as that constant, not as null: the same value on
   * the wire, but not the same record.
   */
  private static Element enumFromRecord(Field f, String setter, RawExpr accessor) {
    if (f.isRepeated()) {
      // The Avro array is a List<CharSequence>: the type witness keeps map's String elements typed.
      return J.expr(
          "@N0(@E1.stream().<@T2>map(@E3).toList())",
          setter,
          accessor,
          TypeRef.named("java.lang", "CharSequence"),
          J.lambda("v", J.raw("v.name()")));
    }
    if (f.isNullable()) {
      return J.expr("@N0(@E1 == null ? null : @E1.name())", setter, accessor);
    }
    TypeRef enumType = enumType(f);
    return J.expr(
        "@N0(@E1 == null ? @E2.name() : @E1.name())", setter, accessor, firstConstant(enumType));
  }

  private static Element oneofFromRecord(
      Oneof oneof, String param, String record, AvroRegistry registry, String specificRecordPkg) {
    String setter = member(param, "set" + accessorStem(oneof.name()));
    RawExpr accessor = call(member(record, oneof.componentName()));
    If.Builder b = J.ifThen("@E0 == null", accessor).body(J.expr("@N0(null)", setter));
    for (Field member : oneof.members()) {
      TypeRef valueRec = memberValueRef(oneof, member);
      if (!AvroSchemaGenerator.ridesValueWrapper(member, oneof, registry)) {
        TypeRef refConverter = memberRecord(member, registry).converter();
        b.elseIf(
            J.raw("@E0 instanceof @T1 w", accessor, valueRec),
            oneof.isIdentity(member)
                ? J.expr("@N0(@T1.fromRecord(w))", setter, refConverter)
                : J.expr("@N0(@T1.fromRecord(w.value()))", setter, refConverter));
      } else {
        // a wrapper-riding member: the shared {tag, value} wrapper, the value in its Avro form.
        RawExpr bound = oneof.isIdentity(member) ? J.raw("w") : J.raw("w.value()");
        RawExpr wrapperValue = toWrapperValue(member, bound, registry);
        // A member whose Avro form ignores the value (Empty) binds no pattern variable.
        RawExpr test =
            usesOperand(wrapperValue, bound)
                ? J.raw("@E0 instanceof @T1 w", accessor, valueRec)
                : J.raw("@E0 instanceof @T1", accessor, valueRec);
        b.elseIf(
            test,
            J.expr(
                "@N0(new @T1(@L2, @E3))",
                setter,
                oneofValueRecord(specificRecordPkg, registry.oneofValueName(oneof)),
                member.number(),
                wrapperValue));
      }
    }
    return b.build();
  }

  /** The Avro record and the converter of a oneof member that holds a user message. */
  private record MemberRecord(TypeRef avro, TypeRef converter) {}

  private static MemberRecord memberRecord(Field member, AvroRegistry registry) {
    String fqn = AvroSchemaGenerator.referencedFqn(member);
    String refName = registry.nameOf(fqn);
    String refNs = registry.namespaceOf(fqn);
    String refRecPkg = registry.recordPackageOf(fqn);
    Message ref = registry.messageOf(fqn);
    if (ref == null || refName == null || refNs == null || refRecPkg == null) {
      throw new AvroUnsupportedException(fqn, "unresolvable oneof message member");
    }
    return new MemberRecord(
        TypeRef.named(refNs, refName),
        TypeRef.named(refRecPkg, AvroSchemaGenerator.specificRecordName(ref.name()) + "Converter"));
  }

  /** Whether {@code expr} is, or has among its nested arguments, {@code operand}. */
  private static boolean usesOperand(RawExpr expr, RawExpr operand) {
    return expr.equals(operand)
        || expr.args().stream()
            .anyMatch(arg -> arg instanceof RawExpr inner && usesOperand(inner, operand));
  }

  // --- shared helpers ---------------------------------------------------------------------

  /**
   * The dotted name {@code owner.name}, for a getter, setter or builder method passed as
   * {@code @N}.
   */
  private static String member(String owner, String name) {
    return String.join(".", owner, name);
  }

  /** A call with no arguments to the method named {@code name}, which may be dotted. */
  private static RawExpr call(String name) {
    return J.raw("@N0()", name);
  }

  /** The variable or dotted field read named {@code name}. */
  private static RawExpr ref(String name) {
    return J.raw("@N0", name);
  }

  /**
   * The wrapper record a oneof's wrapper-riding members ride: the shared one or a dedicated one.
   */
  private static TypeRef oneofValueRecord(String specificRecordPkg, String wrapperName) {
    return TypeRef.named(specificRecordPkg, wrapperName);
  }

  /**
   * The record-side enum type of an enum field, the element type of a repeated one. It is read from
   * the field's model type, which names the enum through its enclosing record for a nested enum.
   */
  private static TypeRef enumType(Field f) {
    if (f.isRepeated() && f.type() instanceof TypeRef.Named list) {
      return list.generics().get(0);
    }
    return f.type();
  }

  /**
   * The record constant whose name is the Avro string {@code name}, or the first constant when none
   * has that name: the fallback the record's {@code forNumber} gives an undefined number, so an
   * unknown Avro name converts instead of failing.
   */
  private static RawExpr enumFromName(TypeRef enumType, RawExpr name) {
    return J.raw(
        "@T0.stream(@T1.values()).filter(@E2).findFirst().orElse(@E3)",
        TypeRefs.ARRAYS,
        enumType,
        J.lambda("c", J.raw("c.name().contentEquals(@E0)", name)),
        firstConstant(enumType));
  }

  /**
   * The enum's first constant: the proto3 default (protoc requires the first value to be zero) and
   * the record's {@code forNumber} fallback.
   */
  private static RawExpr firstConstant(TypeRef enumType) {
    return J.raw("@T0.stream(@T1.values()).findFirst().orElseThrow()", TypeRefs.ARRAYS, enumType);
  }

  /**
   * The name after {@code get}/{@code set} in the accessors Avro's SpecificCompiler generates for
   * the schema field of a proto field or oneof, which keeps its proto name. Avro itself answers, so
   * a name it escapes ({@code default} → {@code getDefault$}) matches.
   */
  private static String accessorStem(String protoName) {
    Schema.Field field = new Schema.Field(protoName, Schema.create(Schema.Type.INT));
    Schema owner = Schema.createRecord("Owner", null, null, false, List.of(field));
    return SpecificCompiler.generateGetMethod(owner, field).substring("get".length());
  }

  /**
   * Fails generation when a field or oneof needs an accessor that Avro's specific class always has
   * here ({@code getUnknownFields()} and {@code getClassSchema()}): Avro does not escape those.
   */
  private static void requireFreeAccessors(String protoFile, Message message) {
    Stream.concat(
            message.fields().stream().map(Field::name), message.oneofs().stream().map(Oneof::name))
        .filter(name -> TAKEN_ACCESSORS.contains(accessorStem(name)))
        .findFirst()
        .ifPresent(name -> {
          throw new IllegalArgumentException(
              protoFile
                  + ": message "
                  + message.name()
                  + ": \""
                  + name
                  + "\" needs an accessor get"
                  + accessorStem(name)
                  + "(), which Avro's specific class already has; rename it, or use"
                  + " avro_mode=direct");
        });
  }
}
