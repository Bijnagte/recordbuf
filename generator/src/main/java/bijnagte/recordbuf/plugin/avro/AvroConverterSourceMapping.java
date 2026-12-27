package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Constructor;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Lambda;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.core.GeneratedDocs;
import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.core.OneofCase;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.avro.Schema;
import org.apache.avro.compiler.specific.SpecificCompiler;
import org.jspecify.annotations.Nullable;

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

  private AvroConverterSourceMapping() {}

  /**
   * Generate the Avro-interop converter class for {@code message}, returning the rendered Java
   * source string.
   *
   * @param protoRoot the proto message name (the record/converter base)
   * @param file the {@code .proto} file whose document has the message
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
      ProtoFile file,
      Message message,
      String avroName,
      String specificRecordPkg,
      String recordPkg,
      AvroRegistry registry,
      Formatter formatter) {
    requireFreeAccessors(file.fileName(), message);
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

    return GeneratedFiles.javaSource(file, recordPkg, converterClass, externalRefs, formatter);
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
      method.body(toRecordField(f, "s", "b", registry));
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
      Field f, String param, String builder, AvroRegistry registry) {
    RawExpr getter = call(member(param, "get" + accessorStem(f.name())));
    String var = member(builder, f.javaName());
    if (f.shape() instanceof FieldShape.Map map) {
      return J.expr("@N0(@E1)", var, mapToRecord(f, map, getter, registry));
    }
    Value value = Value.of(f, registry);
    if (!f.isRepeated()) {
      return J.expr("@N0(@E1)", var, value.orAbsent(f, getter, value.toRecord(getter)));
    }
    if (!value.isSame()) {
      RawExpr element = value.elementToRecord(ref("v"));
      return J.expr(
          "@N0(@T1.list(@E2, @E3))",
          var,
          AvroTypes.WRAPPER_VALUES,
          getter,
          J.lambda(
              "v",
              hasNullableElements(f)
                  ? J.raw("v == null ? @E0 : @E1", value.coder().absentElement(), element)
                  : element));
    }
    // The list is copied into a plain List: Avro's array is a GenericData.Array, whose equals
    // rejects an Instant element. Stream.toList() keeps a null element.
    return hasNullableElements(f)
        ? J.expr("@N0(@E1.stream().toList())", var, getter)
        : J.expr("@N0(@T1.copyOf(@E2))", var, TypeRefs.LIST, getter);
  }

  /** Avro holds the elements of a repeated well-known type as nullable unions. */
  private static boolean hasNullableElements(Field f) {
    return f.shape() instanceof FieldShape.Wkt;
  }

  /**
   * How one value crosses between the record and Avro's specific class. The conversions are those
   * of the wrappers, from its {@code coder}, with two differences: a nested message goes through
   * its own converter, and the specific class holds some values in the record's own type.
   *
   * @param coder the wrappers' conversions of the value
   * @param message the Avro record and the converter of a nested message, else {@code null}
   * @param isSame whether the specific class holds the record's value itself
   * @param guard the check a value with a logical type passes on its way to Avro, or {@code null}
   */
  private record Value(
      ValueCoder coder, @Nullable MemberRecord message, boolean isSame, @Nullable String guard) {

    /** The value of a field, or of one element of a repeated one. */
    static Value of(Field f, AvroRegistry registry) {
      AvroLogicalTypes.Mapping logical = registry.logicalOf(f);
      ValueCoder coder = ValueCoders.of(f, f.elementType(), registry, logical != null);
      // The specific class has the java.time value of a logical type, and boxed numbers.
      boolean same =
          logical != null
              || coder instanceof ValueCoders.Primitive
              || coder instanceof ValueCoders.Timestamp;
      return new Value(
          coder,
          f.shape() instanceof FieldShape.Message ? memberRecord(f, registry) : null,
          same,
          logical == null ? null : logical.exactMicros());
    }

    /** A oneof member that rides the value wrapper, whose slot takes the base form of a value. */
    static Value ofRider(Field member, AvroRegistry registry) {
      return new Value(
          ValueCoders.ofRider(member, registry),
          member.shape() instanceof FieldShape.Message ? memberRecord(member, registry) : null,
          false,
          null);
    }

    static Value ofMapElement(FieldShape.ElementShape shape, TypeRef type, AvroRegistry registry) {
      return new Value(
          ValueCoders.ofMapElement(shape, type, registry),
          shape instanceof FieldShape.Message(String fqn) ? messageRecord(fqn, registry) : null,
          false,
          null);
    }

    /** The record's value of {@code avro}, which has the type the specific class declares. */
    RawExpr toRecord(RawExpr avro) {
      if (message != null) {
        return J.raw("@T0.toRecord(@E1)", message.converter(), avro);
      }
      return isSame ? avro : coder.fromAvro(avro);
    }

    /** The record's value of {@code avro}, an {@code Object} from a container or a union. */
    RawExpr elementToRecord(RawExpr avro) {
      return message != null
          ? J.raw("@T0.toRecord((@T1) @E2)", message.converter(), message.avro(), avro)
          : coder.fromAvro(avro);
    }

    /** What the specific class holds for {@code value}. */
    RawExpr fromRecord(RawExpr value) {
      if (message != null) {
        return J.raw("@T0.fromRecord(@E1)", message.converter(), value);
      }
      if (guard != null) {
        return J.raw("@T0.@N1(@E2)", TypeRefs.EXACT_MICROS, guard, value);
      }
      return isSame ? value : coder.toAvro(value);
    }

    /**
     * {@code converted}, or null when {@code source} is null, for a singular field that can be
     * absent. A value that is not converted, and one whose guard takes null, needs no test.
     */
    RawExpr orAbsent(Field f, RawExpr source, RawExpr converted) {
      return f.isNullable() && !isSame && !converted.equals(source)
          ? J.raw("@E0 == null ? null : @E1", source, converted)
          : converted;
    }

    /** Whether Avro's list of it is a {@code List<CharSequence>}. */
    boolean isText() {
      return !isSame && message == null && coder.branch().equals("string");
    }
  }

  /**
   * A map field's record value. A string-key proto map is an Avro map, any other a list of
   * pair-entry records. Keys that parse alike collapse, the later one winning, as duplicate wire
   * keys do.
   */
  private static RawExpr mapToRecord(
      Field f, FieldShape.Map map, RawExpr getter, AvroRegistry registry) {
    return J.raw(
        "@T0.@N1(@E2, @E3, @E4)",
        AvroTypes.WRAPPER_VALUES,
        map.key().proto() == ProtoScalar.STRING ? "map" : "pairs",
        getter,
        J.lambda(
            "k", Value.ofMapElement(map.key(), f.mapKeyType(), registry).elementToRecord(ref("k"))),
        J.lambda(
            "v",
            Value.ofMapElement(map.value(), f.mapValueType(), registry).elementToRecord(ref("v"))));
  }

  /** A map field's Avro value: the inverse of {@link #mapToRecord}. */
  private static RawExpr mapFromRecord(
      Field f,
      FieldShape.Map map,
      RawExpr accessor,
      AvroRegistry registry,
      String specificRecordPkg) {
    TypeRef collectors = TypeRef.named("java.util.stream", "Collectors");
    RawExpr key =
        Value.ofMapElement(map.key(), f.mapKeyType(), registry).fromRecord(J.raw("e.getKey()"));
    RawExpr value =
        Value.ofMapElement(map.value(), f.mapValueType(), registry)
            .fromRecord(J.raw("e.getValue()"));
    if (map.key().proto() == ProtoScalar.STRING) {
      return J.raw(
          "@E0.entrySet().stream().collect(@T1.toMap(@E2, @E3))",
          accessor,
          collectors,
          J.lambda("e", key),
          J.lambda("e", value));
    }
    TypeRef entry = TypeRef.named(specificRecordPkg, AvroRegistry.mapEntryRecordName(f));
    return J.raw(
        "@E0.entrySet().stream().map(@E1).collect(@T2.toList())",
        accessor,
        J.lambda("e", J.raw("new @T0(@E1, @E2)", entry, key, value)),
        collectors);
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
          J.expr(
              "@N0(@E1)",
              var,
              OneofCase.of(oneof, member, J.raw("@T0.toRecord(m)", refConverter))));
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
    RawExpr value = Value.ofRider(member, registry).elementToRecord(J.raw("@N0.getValue()", local));
    return J.expr("@N0(@E1)", var, OneofCase.of(oneof, member, value));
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
    if (f.shape() instanceof FieldShape.Map map) {
      return J.expr(
          "@N0(@E1)", setter, mapFromRecord(f, map, accessor, registry, specificRecordPkg));
    }
    Value value = Value.of(f, registry);
    if (!f.isRepeated()) {
      return J.expr("@N0(@E1)", setter, value.orAbsent(f, accessor, value.fromRecord(accessor)));
    }
    if (value.isSame()) {
      return J.expr("@N0(@E1)", setter, accessor);
    }
    RawExpr element = value.fromRecord(ref("v"));
    Lambda convert =
        J.lambda(
            "v",
            hasNullableElements(f) && !value.coder().identityToAvro()
                ? J.raw("v == null ? null : @E0", element)
                : element);
    // Avro's list of strings is a List<CharSequence>: the witness keeps the mapped elements so.
    return value.isText()
        ? J.expr(
            "@N0(@E1.stream().<@T2>map(@E3).toList())",
            setter,
            accessor,
            TypeRef.named("java.lang", "CharSequence"),
            convert)
        : J.expr("@N0(@E1.stream().map(@E2).toList())", setter, accessor, convert);
  }

  private static Element oneofFromRecord(
      Oneof oneof, String param, String record, AvroRegistry registry, String specificRecordPkg) {
    String setter = member(param, "set" + accessorStem(oneof.name()));
    RawExpr accessor = call(member(record, oneof.componentName()));
    If.Builder b = J.ifThen("@E0 == null", accessor).body(J.expr("@N0(null)", setter));
    for (Field member : oneof.members()) {
      TypeRef valueRec = OneofCase.type(oneof, member);
      if (!AvroSchemaGenerator.ridesValueWrapper(member, oneof, registry)) {
        TypeRef refConverter = memberRecord(member, registry).converter();
        b.elseIf(
            J.raw("@E0 instanceof @T1 w", accessor, valueRec),
            J.expr(
                "@N0(@T1.fromRecord(@E2))",
                setter,
                refConverter,
                OneofCase.value(oneof, member, J.raw("w"))));
      } else {
        // a wrapper-riding member: the shared {tag, value} wrapper, the value in its Avro form.
        Value value = Value.ofRider(member, registry);
        RawExpr wrapperValue = value.fromRecord(OneofCase.value(oneof, member, J.raw("w")));
        // A member whose Avro form ignores the value (Empty) binds no pattern variable.
        RawExpr test =
            value.coder().usesValue()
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

  /** The Avro record and the converter of a user message. */
  private record MemberRecord(TypeRef avro, TypeRef converter) {}

  private static MemberRecord memberRecord(Field member, AvroRegistry registry) {
    return messageRecord(AvroSchemaGenerator.referencedFqn(member), registry);
  }

  private static MemberRecord messageRecord(String fqn, AvroRegistry registry) {
    String refName = registry.nameOf(fqn);
    String refNs = registry.namespaceOf(fqn);
    String refRecPkg = registry.recordPackageOf(fqn);
    Message ref = registry.messageOf(fqn);
    if (ref == null || refName == null || refNs == null || refRecPkg == null) {
      throw new AvroUnsupportedException(fqn, "unresolvable message reference");
    }
    return new MemberRecord(
        TypeRef.named(refNs, refName),
        TypeRef.named(refRecPkg, AvroSchemaGenerator.specificRecordName(ref.name()) + "Converter"));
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
