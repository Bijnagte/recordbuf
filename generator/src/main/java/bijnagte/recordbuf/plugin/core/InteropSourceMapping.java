package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.TypeCollector;
import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.Switch;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Maps a {@link Message} into a nested {@link ClassSpec} {@code Interop} node for the source AST,
 * emitted when the run's proto mode is {@code native} or {@code both}.
 *
 * <p>Protobuf-java reference types are emitted in fully-qualified form by the {@link TypeCollector}
 * collision policy, so the ref's short name never collides with the record's own name.
 */
public final class InteropSourceMapping {

  private InteropSourceMapping() {}

  /**
   * Returns the nested {@code Interop} {@link ClassSpec} node that converts {@code m} to and from
   * its protobuf-java reference type.
   *
   * @param m the message model
   * @param sourceName the source {@code .proto} file name (used in the Javadoc)
   * @param jackson when {@code true} (the file opts into recordbuf.jackson) the record carries the
   *     {@code jsonExtras} component, so {@code from} passes a {@code null} extras argument (the
   *     record's compact constructor normalizes it) before the empty carrier; a protobuf-java ref
   *     never carries JSON extras
   * @param refPkg the file's unsuffixed {@code java_package}, hosting the protobuf-java reference
   *     type
   * @param refEnclosing the protobuf-java types around the reference type, outermost first: the
   *     file's outer class, if any, and the enclosing messages by their proto names, which
   *     protobuf-java keeps
   * @return the nested {@code Interop} {@link ClassSpec} node
   */
  public static ClassSpec toInterop(
      Message m, String sourceName, boolean jackson, String refPkg, List<String> refEnclosing) {
    if (refPkg == null || refPkg.isEmpty()) {
      throw new IllegalArgumentException("toInterop: refPkg must be non-null/non-empty");
    }
    // The ref type shares the record's short name, so the TypeCollector emits it fully qualified.

    TypeRef.Named recType = m.type();
    TypeRef.Named refType = new TypeRef.Named(refPkg, refEnclosing, m.name(), List.of());

    Javadoc javadoc =
        J.doc(
            "Structural X <-> R converter between @S0 (record) and @S1 (protobuf-java), generated"
                + " from @S2. Field-by-field conversion only.",
            recType.shortName(),
            refType.fqn(),
            sourceName);

    var fromMethod = emitFrom(m, refType, recType, jackson);
    var toMethod = emitTo(m, refType, recType);

    // Interop converts through the protobuf-java reference, whose accessors for a
    // deprecated field are themselves deprecated; the conversion is not a deprecated-API use.
    return J.classType(refType.sub("Interop"))
        .public_()
        .static_()
        .final_()
        .annotation(J.suppressWarnings("deprecation"))
        .javadoc(javadoc)
        .constructor(J.constructor().private_().build())
        .method(fromMethod, toMethod)
        .build();
  }

  // -- from(reference) -> record ------------------------------------------------

  private static Method emitFrom(Message m, TypeRef ref, TypeRef rec, boolean jackson) {
    var method = J.method("from").public_().static_().returns(rec).param(ref, "x");
    List<Field> required = m.fields().stream().filter(InteropSourceMapping::isRequired).toList();
    if (!required.isEmpty()) {
      // A reference without a not_null value is reported here, with the violations the record's
      // constructor would report, before any local is built. The locals of those fields then never
      // hold null, so the method needs no NullAway suppression.
      method.body(
          J.local(TypeRefs.VIOLATION_COLLECTOR, CodecTraits.VIOLATIONS, "null")
              .annotation(Annotation.NULLABLE));
      for (Field f : required) {
        String cap = accessorStem(f);
        // An open enum can hold a number no constant has, which is no value of a not_null field.
        RawExpr missing =
            isEnum(f) && !isClosed(f)
                ? J.raw(
                    "!x.has@N0() || @T1.forNumberOrNull(x.get@N0Value()) == null",
                    cap,
                    f.elementType())
                : J.raw("!x.has@N0()", cap);
        method.body(
            J.ifThen("@E0", missing)
                .body(
                    J.expr(
                        "@N0 = @T1.notNull(@N0, @T2.class, @S3)",
                        CodecTraits.VIOLATIONS,
                        TypeRefs.VIOLATION_COLLECTOR,
                        rec,
                        f.javaName()))
                .build());
      }
      method.body(
          J.expr("@T0.throwIfAny(@N1)", TypeRefs.VIOLATION_COLLECTOR, CodecTraits.VIOLATIONS));
    }
    boolean tracksUnknown = hasEnumField(m) || hasEnumMap(m);
    if (tracksUnknown) {
      method.body(J.var("unknown$", "@T0.builder()", TypeRefs.UNKNOWN_FIELDS));
    }
    for (Field f : m.fields()) {
      method.body(fromLocal(f));
      if (isEnum(f) && !f.isRepeated() && !isClosed(f) && !isRequired(f)) {
        // The enum read as absent, or as its default, although the reference holds another number:
        // no constant has it.
        String cap = accessorStem(f);
        RawExpr unknown =
            f.isNullable()
                ? J.raw("_@N0 == null && x.has@N1()", f.javaName(), cap)
                : J.raw("_@N0.getNumber() != x.get@N1Value()", f.javaName(), cap);
        method.body(
            J.ifThen("@E0", unknown)
                .body(J.expr("unknown$.addVarint(@L0, x.get@N1Value())", f.number(), cap))
                .build());
      }
    }
    for (Oneof o : m.oneofs()) {
      method.body(emitOneofFrom(o));
      for (Field f : o.members()) {
        if (isEnum(f) && !isClosed(f)) {
          String cap = accessorStem(f);
          method.body(
              J.ifThen("@N0 == null && x.has@N1()", "_" + o.name(), cap)
                  .body(J.expr("unknown$.addVarint(@L0, x.get@N1Value())", f.number(), cap))
                  .build());
        }
      }
    }

    List<Formattable> ctorArgs = new ArrayList<>();
    for (Field f : m.fields()) {
      ctorArgs.add(J.raw("@N0", "_" + f.javaName()));
    }
    for (Oneof o : m.oneofs()) {
      ctorArgs.add(J.raw("@N0", "_" + o.name()));
    }
    if (jackson) {
      // The record carries the jsonExtras component between the oneofs and the carrier; a
      // protobuf-java ref never has JSON extras, so pass null (the record's compact constructor
      // normalizes null to an empty mutable map).
      ctorArgs.add(
          J.raw("null")); // bare null: the record's nullable jsonExtras component target-types it
    }
    if (tracksUnknown) {
      // An enum number no constant has rides the carrier.
      ctorArgs.add(
          J.raw(
              "@T0.fromProto(x.getUnknownFields()).plus(unknown$.build())",
              TypeRefs.UNKNOWN_FIELDS));
    } else {
      ctorArgs.add(J.raw("@T0.fromProto(x.getUnknownFields())", TypeRefs.UNKNOWN_FIELDS));
    }
    return method.body(J.ret("new @T0(@E1)", rec, J.commaList(ctorArgs))).build();
  }

  /**
   * Whether {@code f} is a singular field that can be unset in protobuf-java and carries {@code
   * not_null}: {@code from} reports its absence up front and reads it unguarded.
   */
  private static boolean isRequired(Field f) {
    return !f.isRepeated() && f.isNullable() && CodecTraits.isRequired(f);
  }

  private static List<Element> fromLocal(Field f) {
    String cap = accessorStem(f);
    String local = "_" + f.javaName();
    List<Element> out = new ArrayList<>();
    if (nativeWkt(f) != null) {
      return nativeWktFrom(f);
    }
    if (dynamicWkt(f) != null) {
      return dynamicWktFrom(f);
    }
    if (f.shape() instanceof FieldShape.Map map) {
      if (!convertsEntries(map)) {
        // Scalar map: copy the protobuf-java map directly (compatible key/value types)
        out.add(J.var(local, "new @T0<>(x.get@N1Map())", TypeRefs.HASH_MAP, cap));
      } else if (Unrecognized.isEnumMap(f) && isClosed(f)) {
        out.add(J.local(f.type(), local, "new @T0<>()", TypeRefs.HASH_MAP));
        out.add(
            J.forEachVar("e$", "x.get@N0Map().entrySet()", cap)
                .body(
                    J.expr(
                        "@N0.put(@E1, @T2.forNumber(e$.getValue().getNumber()))",
                        local,
                        mapKeyFrom(map),
                        f.mapValueType()))
                .build());
        out.add(
            J.expr(
                "@T0.putAbsent(@N1, @T2.fromProto(x.getUnknownFields()), @L3, @E4, @E5)",
                TypeRefs.UNRECOGNIZED_ENUMS,
                local,
                TypeRefs.UNKNOWN_FIELDS,
                f.number(),
                Unrecognized.mapKey(f),
                Unrecognized.absent(f)));
      } else {
        // A message or enum value, or a bytes key or value, converts entry by entry. The local is
        // typed from the model: `var` would infer HashMap<Object, Object> from the diamond.
        out.add(J.local(f.type(), local, "new @T0<>()", TypeRefs.HASH_MAP));
        out.add(
            J.forEachVar("e$", "@E0.entrySet()", mapEntriesFrom(f, map))
                .body(
                    Unrecognized.isEnumMap(f)
                        ? List.of(
                            J.var(
                                "v$",
                                "new @T0<>(@E1, e$.getValue())",
                                TypeRefs.ENUM_ENTRY,
                                mapKeyFrom(map)),
                            J.expr(
                                "@N0.put(v$.key(), @T1.value(unknown$, @L2, @E3, v$,"
                                    + " @T4::forNumberOrNull, @E5))",
                                local,
                                TypeRefs.UNRECOGNIZED_ENUMS,
                                f.number(),
                                Unrecognized.mapKey(f),
                                f.mapValueType(),
                                Unrecognized.absent(f)))
                        : List.of(
                            J.expr(
                                "@N0.put(@E1, @E2)", local, mapKeyFrom(map), mapValueFrom(f, map))))
                .build());
      }
      return List.copyOf(out);
    }
    if (f.isMessage() && f.isRepeated()) {
      return repeatedFrom(f, listGetter(f));
    }
    if (f.isMessage()) {
      RawExpr value = valueFrom(f, getter(f));
      if (isRequired(f)) {
        // Its presence was checked at the top of from(): the reference holds it.
        out.add(J.var(local, "@E0", value));
      } else {
        out.add(J.var(local, "x.has@N0() ? @E1 : null", cap, value));
      }
      return List.copyOf(out);
    }
    if (isEnum(f) && f.isRepeated() && isClosed(f)) {
      return repeatedFrom(f, listGetter(f));
    }
    if (isEnum(f) && f.isRepeated()) {
      // A number no constant has stays out of the list: it rides the carrier instead.
      return List.of(
          J.local(f.type(), local, "new @T0<>()", TypeRefs.ARRAY_LIST),
          J.forEachVar("e$", "x.get@N0ValueList()", cap)
              .body(
                  J.var("v$", "@T0.forNumberOrNull(e$)", f.elementType()),
                  J.ifThen("v$ != null")
                      .body(J.expr("@N0.add(v$)", local))
                      .else_(J.expr("unknown$.addVarint(@L0, e$)", f.number()))
                      .build())
              .build());
    }
    if (isEnum(f)) {
      out.add(J.var(local, "@E0", singularEnumFrom(f)));
      return List.copyOf(out);
    }
    if (f.isRepeated()) {
      if (isBytes(f) || formatJavaType(f) != null) {
        return repeatedFrom(f, listGetter(f));
      } else {
        // For non-bytes repeated fields, use the protobuf-java list directly: var infers the
        // element type from x.get<Name>List().
        out.add(J.var(local, "@E0", listGetter(f)));
      }
      return List.copyOf(out);
    }
    // Singular scalar / bytes
    if (f.isNullable() && !isRequired(f)) {
      if (formatJavaType(f) != null || isBytes(f)) {
        // A present value converts: a format field's string through the registry, bytes to Bytes.
        out.add(J.var(local, "x.has@N0() ? @E1 : null", cap, valueFrom(f, getter(f))));
      } else {
        out.add(J.var(local, "x.has@N0() ? @E1 : null", cap, getter(f)));
      }
    } else {
      out.add(J.local(f.type(), local, "@E0", valueFrom(f, getter(f))));
    }
    return List.copyOf(out);
  }

  /**
   * A repeated field's record list: a new list that takes {@link #valueFrom} of each element of the
   * protobuf-java list expression {@code protobufList}.
   */
  private static List<Element> repeatedFrom(Field f, RawExpr protobufList) {
    String local = "_" + f.javaName();
    return List.of(
        J.local(f.type(), local, "new @T0<>()", TypeRefs.ARRAY_LIST),
        J.forEachVar("e$", "@E0", protobufList)
            .body(J.expr("@N0.add(@E1)", local, valueFrom(f, J.raw("e$"))))
            .build());
  }

  /**
   * One value of {@code f}, read from protobuf-java and converted to its record form. The singular
   * field arms, the repeated element arms and the oneof member arms all convert through this one
   * method, so a kind converts the same way wherever it appears. {@code src} is the protobuf-java
   * value expression: the message, the {@code ByteString} or scalar, or, for an enum, its number
   * ({@code get<Name>Value()} or a {@code get<Name>ValueList()} element).
   */
  private static RawExpr valueFrom(Field f, RawExpr src) {
    NativeWkt wkt = nativeWkt(f);
    if (wkt != null) {
      return J.raw("@T0.@N1(@E2)", TypeRefs.PROTOBUF_JAVA_WKT, wkt.fromProtobuf(), src);
    }
    DynamicWktMethods dynamic = dynamicWkt(f);
    if (dynamic != null) {
      return J.raw("@T0.@N1(@E2)", TypeRefs.DYNAMIC_WKT, dynamic.fromProtobuf(), src);
    }
    String formatJavaType = formatJavaType(f);
    if (formatJavaType != null) {
      // A format field: the wire string parses into the named type through the runtime registry.
      // Presence is the caller's job (the singular arm guards on {@code has}; a set oneof case is
      // present by construction), so a present empty string fails the parse, as it does on the
      // wire.
      return formatParse(formatJavaType, src);
    }
    // protobuf-java hands out a closed enum as its own constant, and an open one by number.
    return convertFrom(
        elementShape(f), f.elementType(), isClosed(f) ? J.raw("@E0.getNumber()", src) : src);
  }

  /**
   * The record form of one protobuf-java value that has no well-known type: a message through its
   * Interop, an enum through {@code forNumber}, {@code bytes} through {@code Bytes}, and a scalar
   * unchanged. A singular, repeated, oneof or map value all convert through this method.
   */
  private static RawExpr convertFrom(FieldShape.ElementShape shape, TypeRef type, RawExpr src) {
    return switch (shape) {
      // A well-known type reaches here only as a map value (a singular or repeated one converts
      // through its native or dynamic arm first), and converts like a message, as it always has.
      case FieldShape.Message _, FieldShape.Wkt _ -> J.raw("@T0.Interop.from(@E1)", type, src);
      case FieldShape.Enum _ -> J.raw("@T0.forNumber(@E1)", type, src);
      case FieldShape.Scalar scalar when scalar.proto() == ProtoScalar.BYTES ->
          J.raw("@T0.of(@E1.toByteArray())", TypeRefs.BYTES, src);
      case FieldShape.Scalar _ -> src;
    };
  }

  /**
   * A natively mapped well-known type field, read from protobuf-java through {@link
   * bijnagte.recordbuf.runtime.wkt.ProtobufJavaWkt}. A singular field is {@code null} when absent
   * (a well-known type is a message, so it has presence); a repeated field converts every element.
   */
  private static List<Element> nativeWktFrom(Field f) {
    String cap = accessorStem(f);
    if (f.isRepeated()) {
      return repeatedFrom(f, J.raw("x.get@N0List()", cap));
    }
    if (isRequired(f)) {
      // Presence was checked at the top of from(); the wrapper conversions return @Nullable,
      // so requireNonNull makes the presence the pre-check proved visible to NullAway.
      return List.of(
          J.var(
              "_" + f.javaName(),
              "@T0.requireNonNull(@E1)",
              TypeRefs.OBJECTS,
              valueFrom(f, J.raw("x.get@N0()", cap))));
    }
    return List.of(
        J.var(
            "_" + f.javaName(),
            "x.has@N0() ? @E1 : null",
            cap,
            valueFrom(f, J.raw("x.get@N0()", cap))));
  }

  /**
   * A dynamic well-known type field (Struct, Value, ListValue, Any), read from protobuf-java as its
   * Jackson node through {@link bijnagte.recordbuf.json.DynamicWkt}. A singular field is {@code
   * null} when absent; a repeated field converts every element.
   */
  private static List<Element> dynamicWktFrom(Field f) {
    String cap = accessorStem(f);
    if (f.isRepeated()) {
      return repeatedFrom(f, J.raw("x.get@N0List()", cap));
    }
    if (isRequired(f)) {
      // Presence was checked at the top of from(); read it unguarded, as nativeWktFrom does.
      return List.of(
          J.var(
              "_" + f.javaName(),
              "@T0.requireNonNull(@E1)",
              TypeRefs.OBJECTS,
              valueFrom(f, J.raw("x.get@N0()", cap))));
    }
    return List.of(
        J.var(
            "_" + f.javaName(),
            "x.has@N0() ? @E1 : null",
            cap,
            valueFrom(f, J.raw("x.get@N0()", cap))));
  }

  /**
   * A singular enum's record value. An {@code optional} enum is null when absent, or when no
   * constant has its number; a plain one is its zero constant then. The number itself rides the
   * carrier.
   */
  private static RawExpr singularEnumFrom(Field f) {
    String cap = accessorStem(f);
    if (isRequired(f)) {
      return isClosed(f)
          ? J.raw("@T0.forNumber(x.get@N1().getNumber())", f.elementType(), cap)
          : J.raw("@T0.forNumber(x.get@N1Value())", f.elementType(), cap);
    }
    if (isClosed(f)) {
      return J.raw(
          "x.has@N0() ? @T1.forNumber(x.get@N0().getNumber()) : null", cap, f.elementType());
    }
    return f.isNullable()
        ? J.raw("x.has@N0() ? @T1.forNumberOrNull(x.get@N0Value()) : null", cap, f.elementType())
        : J.raw("@T0.forNumber(x.get@N1Value())", f.elementType(), cap);
  }

  // -- to(record) -> reference --------------------------------------------------

  private static Method emitTo(Message m, TypeRef.Named ref, TypeRef rec) {
    var method =
        J.method("to")
            .public_()
            .static_()
            .returns(ref)
            .param(rec, "r")
            .body(J.var("_b", "@T0.newBuilder()", ref));
    for (Field f : m.fields()) {
      method.body(toStmt(f));
      if (Unrecognized.isEnumMap(f) && !isClosed(f)) {
        // After the map itself, whose value for these keys only stands in for the number.
        method.body(
            J.forEachVar(
                    "_e",
                    "@T0.entries(r.unknownFields(), @L1, @E2).entrySet()",
                    TypeRefs.UNRECOGNIZED_ENUMS,
                    f.number(),
                    Unrecognized.mapKey(f))
                .body(
                    J.expr(
                        "_b.put@N0Value(@E1, _e.getValue())",
                        accessorStem(f),
                        mapKeyTo((FieldShape.Map) f.shape())))
                .build());
      }
    }
    for (Oneof o : m.oneofs()) {
      method.body(emitOneofTo(o));
    }
    RawExpr carrier = J.raw("r.unknownFields()");
    if (hasEnumField(m)) {
      // The enum numbers no constant has go back into their protobuf-java fields.
      method.body(
          J.var("_unknown", "@T0.restore(_b, r.unknownFields())", TypeRefs.PROTOBUF_JAVA_ENUMS));
      carrier = J.raw("_unknown");
    }
    for (Field f : m.fields()) {
      if (Unrecognized.isEnumMap(f) && !isClosed(f)) {
        carrier =
            J.raw("@T0.withoutEntries(@E1, @L2)", TypeRefs.UNRECOGNIZED_ENUMS, carrier, f.number());
      }
    }
    if (hasEnumMap(m)) {
      method.body(J.var("_rest", "@E0", carrier));
      carrier = J.raw("_rest");
    }
    return method
        .body(
            J.ifThen("!@E0.isEmpty()", carrier)
                .body(J.expr("_b.setUnknownFields(@E0.toProto())", carrier))
                .build())
        .body(J.ret("_b.build()"))
        .build();
  }

  /**
   * Whether the message has an enum field, a repeated one or a oneof member, whose number can be
   * unknown.
   */
  private static boolean hasEnumField(Message m) {
    for (Field f : m.fields()) {
      if (isEnum(f)) {
        return true;
      }
    }
    for (Oneof o : m.oneofs()) {
      for (Field f : o.members()) {
        if (isEnum(f)) {
          return true;
        }
      }
    }
    return false;
  }

  /** What follows {@code get} or {@code set} in protobuf-java's accessors of {@code f}. */
  private static String accessorStem(Field f) {
    String group = f.facts().groupName();
    return JavaNames.protobufJavaFieldAccessor(group == null ? f.name() : group);
  }

  /** The call that reads a singular field or oneof member from protobuf-java. */
  private static RawExpr getter(Field f) {
    return f.facts().uncheckedUtf8()
        ? J.raw(
            "@T0.valid(x.get@N1Bytes(), @S2)",
            TypeRefs.PROTOBUF_JAVA_STRINGS,
            accessorStem(f),
            f.name())
        : J.raw("x.get@N0()", accessorStem(f));
  }

  /** The call that reads a repeated field from protobuf-java. */
  private static RawExpr listGetter(Field f) {
    return f.facts().uncheckedUtf8()
        ? J.raw(
            "@T0.valid(x.get@N1List(), @S2)",
            TypeRefs.PROTOBUF_JAVA_STRINGS,
            accessorStem(f),
            f.name())
        : J.raw("x.get@N0List()", accessorStem(f));
  }

  private static boolean isClosed(Field f) {
    return f.facts().closedEnum();
  }

  /** Sets or adds a constant of a closed enum, for which protobuf-java has no setter by number. */
  private static Element putClosed(Field f, RawExpr constant) {
    return J.expr(
        "@T0.put(_b, @L1, @E2.getNumber())", TypeRefs.PROTOBUF_JAVA_ENUMS, f.number(), constant);
  }

  private static boolean hasEnumMap(Message m) {
    return m.fields().stream().anyMatch(Unrecognized::isEnumMap);
  }

  private static Element toStmt(Field f) {
    String cap = accessorStem(f);
    RawExpr src = J.raw("r.@N0()", f.javaName());
    if (nativeWkt(f) != null) {
      return nativeWktTo(f);
    }
    if (dynamicWkt(f) != null) {
      return dynamicWktTo(f);
    }
    if (Unrecognized.isEnumMap(f) && isClosed(f)) {
      // The entries with an unknown number stay in the unknown fields, where protobuf-java has
      // them.
      return J.forEachVar("_e", "@E0.entrySet()", Unrecognized.recognized(f, J.raw("r")))
          .body(
              J.expr(
                  "@T0.put(_b, @L1, @E2, _e.getValue().getNumber())",
                  TypeRefs.PROTOBUF_JAVA_ENUMS,
                  f.number(),
                  mapKeyTo((FieldShape.Map) f.shape())))
          .build();
    }
    if (f.shape() instanceof FieldShape.Map map) {
      // An enum value is put by its number, as the protobuf-java map setter takes an int.
      String put = cap + (map.value() instanceof FieldShape.Enum ? "Value" : "");
      return J.forEachVar("_e", "@E0.entrySet()", src)
          .body(J.expr("_b.put@N0(@E1, @E2)", put, mapKeyTo(map), mapValueTo(f, map)))
          .build();
    }
    if (f.isRepeated()) {
      if (f.isMessage() || isEnum(f) || isBytes(f) || formatJavaType(f) != null) {
        return J.forEachVar("_e", "@E0", src)
            .body(
                isEnum(f) && isClosed(f)
                    ? putClosed(f, J.raw("_e"))
                    : J.expr("_b.add@N0(@E1)", setterStem(f), valueTo(f, J.raw("_e"))))
            .build();
      }
      return J.expr("_b.addAll@N0(@E1)", cap, src);
    }
    if (isEnum(f) && !f.isNullable()) {
      return J.expr("_b.set@N0(@E1)", setterStem(f), valueTo(f, src));
    }
    if (f.isMessage() || isEnum(f)) {
      // Use a local variable so NullAway can track the non-null guard
      String local = "n" + cap;
      return J.ifThen("@E0 != null", src)
          .body(
              J.var(local, "@E0", src),
              isEnum(f) && isClosed(f)
                  ? putClosed(f, J.raw("@N0", local))
                  : J.expr("_b.set@N0(@E1)", setterStem(f), valueTo(f, J.raw("@N0", local))))
          .build();
    }
    return toSetStatement(f, src);
  }

  /**
   * The stem of the protobuf-java setter and adder of {@code f}: {@code <Name>}, or {@code
   * <Name>Value} for an enum, which protobuf-java sets by its number.
   */
  private static String setterStem(Field f) {
    String cap = accessorStem(f);
    return isEnum(f) ? cap + "Value" : cap;
  }

  /**
   * One value of {@code f}, converted from its record form to the argument of the protobuf-java
   * setter or adder named by {@link #setterStem}. The singular field arms, the repeated element
   * arms and the oneof member arms all convert through this one method (the inverse of {@link
   * #valueFrom}). {@code src} is the record value expression.
   */
  private static RawExpr valueTo(Field f, RawExpr src) {
    NativeWkt wkt = nativeWkt(f);
    if (wkt != null) {
      return J.raw("@T0.@N1(@E2)", TypeRefs.PROTOBUF_JAVA_WKT, wkt.toProtobuf(), src);
    }
    DynamicWktMethods dynamic = dynamicWkt(f);
    if (dynamic != null) {
      return dynamicToProtobuf(dynamic, src);
    }
    String formatJavaType = formatJavaType(f);
    if (formatJavaType != null) {
      // A format field: the named value formats to its wire string through the runtime registry.
      return formatWrite(formatJavaType, src);
    }
    return convertTo(elementShape(f), f.elementType(), src);
  }

  /**
   * The inverse of {@link #convertFrom}: the protobuf-java argument of a value that has no
   * well-known type. An enum is set by its number.
   */
  private static RawExpr convertTo(FieldShape.ElementShape shape, TypeRef type, RawExpr src) {
    return switch (shape) {
      // A well-known type reaches here only as a map value (a singular or repeated one converts
      // through its native or dynamic arm first), and converts like a message, as it always has.
      case FieldShape.Message _, FieldShape.Wkt _ -> J.raw("@T0.Interop.to(@E1)", type, src);
      case FieldShape.Enum _ -> J.raw("@E0.getNumber()", src);
      case FieldShape.Scalar scalar when scalar.proto() == ProtoScalar.BYTES ->
          J.raw("@T0.copyFrom(@E1.toByteArray())", TypeRefs.BYTE_STRING, src);
      case FieldShape.Scalar _ -> src;
    };
  }

  /**
   * A natively mapped well-known type field, written to protobuf-java through {@link
   * bijnagte.recordbuf.runtime.wkt.ProtobufJavaWkt}. A singular field is set when present, a zero
   * value included, as the binary encoder writes it. A repeated field converts every element.
   */
  private static Element nativeWktTo(Field f) {
    String cap = accessorStem(f);
    RawExpr src = J.raw("r.@N0()", f.javaName());
    if (f.isRepeated()) {
      return J.forEachVar("_e", "@E0", src)
          .body(J.expr("_b.add@N0(@E1)", cap, valueTo(f, J.raw("_e"))))
          .build();
    }
    // Use a local variable so NullAway can track the non-null guard
    String local = "n" + cap;
    return J.ifThen("@E0 != null", src)
        .body(
            J.var(local, "@E0", src),
            J.expr("_b.set@N0(@E1)", cap, valueTo(f, J.raw("@N0", local))))
        .build();
  }

  /**
   * A dynamic well-known type field, written to protobuf-java through {@link
   * bijnagte.recordbuf.json.DynamicWkt}. A singular field is set when non-null, the same presence
   * the record's binary encoder uses; a repeated field converts every element.
   */
  private static Element dynamicWktTo(Field f) {
    String cap = accessorStem(f);
    RawExpr src = J.raw("r.@N0()", f.javaName());
    if (f.isRepeated()) {
      return J.forEachVar("_e", "@E0", src)
          .body(J.expr("_b.add@N0(@E1)", cap, valueTo(f, J.raw("_e"))))
          .build();
    }
    // Use a local variable so NullAway can track the non-null guard
    String local = "n" + cap;
    return J.ifThen("@E0 != null", src)
        .body(
            J.var(local, "@E0", src),
            J.expr("_b.set@N0(@E1)", cap, valueTo(f, J.raw("@N0", local))))
        .build();
  }

  /**
   * The protobuf-java message of one dynamic WKT node, as an expression. An {@code Any} node is
   * {@code {typeUrl, value}}, so its typeUrl comes from the node ({@code contentType}) and its
   * payload from the node's {@code value} member.
   */
  private static RawExpr dynamicToProtobuf(DynamicWktMethods dynamic, RawExpr node) {
    if (dynamic.entry() == WellKnownType.ANY) {
      return J.raw(
          "@T0.anyFrom(@T0.contentType(@S1, @E2), @E2.get(@S3))",
          TypeRefs.DYNAMIC_WKT,
          dynamic.entry().fqn(),
          node,
          "value");
    }
    return J.raw("@T0.@N1(@E2)", TypeRefs.DYNAMIC_WKT, dynamic.toProtobuf(), node);
  }

  /**
   * A singular scalar or bytes field's setter call; a nullable (optional) field is set if present.
   */
  private static Element toSetStatement(Field f, RawExpr src) {
    Element set = J.expr("_b.set@N0(@E1)", setterStem(f), valueTo(f, src));
    if (f.isNullable()) {
      return J.ifThen("@E0 != null", src).body(set).build();
    }
    return set;
  }

  /**
   * The record's oneof value read from protobuf-java's case switch. protobuf-java names the case
   * accessor {@code get<Accessor>Case()} from the oneof's name and each case constant from the
   * member's upper-cased name; an unset oneof (the {@code *_NOT_SET} constant) reads as null. Each
   * set member converts through {@link #valueFrom}, as a singular field does, and is present even
   * at its default value.
   */
  private static Element emitOneofFrom(Oneof o) {
    var sw =
        J.switchExpr(
            "x.get@N0Case()", Objects.requireNonNull(JavaNames.protobufJavaAccessor(o.name())));
    for (Field f : o.members()) {
      String cap = accessorStem(f);
      RawExpr read = isEnum(f) && !isClosed(f) ? J.raw("x.get@N0Value()", cap) : getter(f);
      RawExpr converted = valueFrom(f, read);
      if (nativeWkt(f) != null || dynamicWkt(f) != null) {
        // The case arm proves the member is set; the wrapper conversions return @Nullable, so
        // requireNonNull makes that presence visible to NullAway.
        converted = J.raw("@T0.requireNonNull(@E1)", TypeRefs.OBJECTS, converted);
      }
      RawExpr member =
          o.isIdentity(f)
              ? converted
              : J.raw("new @N0.@N1(@E2)", o.ifaceName(), Oneof.valueRecordName(f), converted);
      if (isEnum(f) && !isClosed(f)) {
        // A number no constant has leaves the oneof unset and rides the carrier.
        member =
            J.raw("@T0.forNumberOrNull(@E1) == null ? null : @E2", f.elementType(), read, member);
      }
      sw.caseArm(JavaNames.snakeUpper(f.name()), member);
    }
    sw.defaultArm(J.raw("null"));
    return J.local(TypeRef.of(o.ifaceName()), "_" + o.name(), sw.build())
        .annotation(Annotation.NULLABLE);
  }

  /**
   * Sets the set oneof member on the protobuf-java builder, converting its value through {@link
   * #valueTo} as a singular field does. An unset oneof sets nothing.
   */
  private static List<Element> emitOneofTo(Oneof o) {
    String iface = o.ifaceName();
    Switch.Builder sw = J.switchOn("r.@N0()", o.componentName());
    // The null arm: an empty body auto-braces to `case null -> {}`.
    sw.caseArm("null");
    for (Field f : o.members()) {
      // The member value record is named on the record side (Oneof.valueRecordName), not by the
      // protobuf-java accessor rule.
      boolean identity = o.isIdentity(f);
      String pattern =
          identity
              ? f.type().resolved(o.iface().pkg(), Set.of(), List.of()) + " v"
              : iface + "." + Oneof.valueRecordName(f) + " v";
      sw.caseArm(
          pattern,
          isEnum(f) && isClosed(f)
              ? putClosed(f, identity ? J.raw("v") : J.raw("v.value()"))
              : J.expr(
                  "_b.set@N0(@E1)",
                  setterStem(f),
                  valueTo(f, identity ? J.raw("v") : J.raw("v.value()"))));
    }
    return List.of(sw.build());
  }

  // -- helpers ------------------------------------------------------------------

  /**
   * A natively mapped well-known type: its registry entry and the {@code ProtobufJavaWkt} methods
   * that convert it from protobuf-java ({@code fromProtobuf}) and to it ({@code toProtobuf}). Null
   * for every other field, including the dynamic WKTs (see {@link DynamicWktMethods}).
   */
  private record NativeWkt(WellKnownType entry, String fromProtobuf, String toProtobuf) {}

  /**
   * A dynamic well-known type: its registry entry and the {@code DynamicWkt} methods that convert
   * it from protobuf-java ({@code fromProtobuf}, the node read from the message) and to it ({@code
   * toProtobuf}, the message built from the node; unused for {@code Any}, see {@link
   * #dynamicToProtobuf}).
   */
  private record DynamicWktMethods(WellKnownType entry, String fromProtobuf, String toProtobuf) {}

  private static @Nullable DynamicWktMethods dynamicWkt(Field f) {
    if (!(f.shape() instanceof FieldShape.Wkt(WellKnownType entry)) || !entry.isDynamic()) {
      return null;
    }
    return switch (entry) {
      case STRUCT -> new DynamicWktMethods(entry, "struct", "structFrom");
      case VALUE -> new DynamicWktMethods(entry, "value", "valueFrom");
      case LIST_VALUE -> new DynamicWktMethods(entry, "list", "listFrom");
      case ANY -> new DynamicWktMethods(entry, "any", "anyFrom");
      case NULL_VALUE,
          TIMESTAMP,
          DURATION,
          FIELD_MASK,
          EMPTY,
          BOOL_VALUE,
          INT32_VALUE,
          UINT32_VALUE,
          INT64_VALUE,
          UINT64_VALUE,
          FLOAT_VALUE,
          DOUBLE_VALUE,
          STRING_VALUE,
          BYTES_VALUE ->
          throw new IllegalStateException("no DynamicWkt conversion for " + entry.fqn());
    };
  }

  private static @Nullable NativeWkt nativeWkt(Field f) {
    if (!(f.shape() instanceof FieldShape.Wkt(WellKnownType entry)) || entry.isDynamic()) {
      return null;
    }
    return switch (entry) {
      case TIMESTAMP -> new NativeWkt(entry, "toInstant", "fromInstant");
      case DURATION -> new NativeWkt(entry, "toDuration", "fromDuration");
      case FIELD_MASK -> new NativeWkt(entry, "toFieldMask", "fromFieldMask");
      case EMPTY -> new NativeWkt(entry, "toEmpty", "fromEmpty");
      case BOOL_VALUE -> new NativeWkt(entry, "toBoolean", "boolValue");
      case INT32_VALUE -> new NativeWkt(entry, "toInt32", "int32Value");
      case UINT32_VALUE -> new NativeWkt(entry, "toUint32", "uint32Value");
      case INT64_VALUE -> new NativeWkt(entry, "toInt64", "int64Value");
      case UINT64_VALUE -> new NativeWkt(entry, "toUint64", "uint64Value");
      case FLOAT_VALUE -> new NativeWkt(entry, "toFloat", "floatValue");
      case DOUBLE_VALUE -> new NativeWkt(entry, "toDouble", "doubleValue");
      case STRING_VALUE -> new NativeWkt(entry, "toStringValue", "stringValue");
      case BYTES_VALUE -> new NativeWkt(entry, "toBytes", "bytesValue");
      case STRUCT, VALUE, LIST_VALUE, ANY, NULL_VALUE -> null;
    };
  }

  /**
   * Whether a map's entries convert one by one rather than copying across: a message, well-known
   * type or enum value, a bytes key or value, or a format key or value. A scalar map with no bytes
   * or format copies as protobuf-java's map.
   */
  private static boolean convertsEntries(FieldShape.Map map) {
    return !(map.value() instanceof FieldShape.Scalar value)
        || value.proto() == ProtoScalar.BYTES
        || value.formatJavaType() != null
        || map.key().proto() == ProtoScalar.BYTES
        || map.key().formatJavaType() != null;
  }

  /**
   * The protobuf-java map a converted map iterates. An enum value is read by its number through the
   * {@code get<Name>ValueMap()} accessor, which avoids protobuf-java's {@code UNRECOGNIZED}
   * constant.
   */
  private static RawExpr mapEntriesFrom(Field f, FieldShape.Map map) {
    String cap = accessorStem(f);
    return map.value() instanceof FieldShape.Enum
        ? J.raw("x.get@N0ValueMap()", cap)
        : J.raw("x.get@N0Map()", cap);
  }

  private static RawExpr mapKeyFrom(FieldShape.Map map) {
    String format = map.key().formatJavaType();
    if (format != null) {
      return formatParse(format, J.raw("e$.getKey()"));
    }
    return map.key().proto() == ProtoScalar.BYTES
        ? J.raw("e$.getKey().toByteArray()")
        : J.raw("e$.getKey()");
  }

  /** The parse of a protobuf-java string into the named format type, for a map key or value. */
  private static RawExpr formatParse(String javaType, RawExpr src) {
    return J.raw(
        "@T0.format(@T1.class).parse(@E2)", TypeRefs.FORMAT_REGISTRY, TypeRef.of(javaType), src);
  }

  /** The canonical string of a named format value, for a map key or value. */
  private static RawExpr formatWrite(String javaType, RawExpr src) {
    return J.raw(
        "@T0.format(@T1.class).format(@E2)", TypeRefs.FORMAT_REGISTRY, TypeRef.of(javaType), src);
  }

  private static RawExpr mapValueFrom(Field f, FieldShape.Map map) {
    if (map.value() instanceof FieldShape.Scalar(var _, var format) && format != null) {
      return formatParse(format, J.raw("e$.getValue()"));
    }
    return convertFrom(map.value(), f.mapValueType(), J.raw("e$.getValue()"));
  }

  private static RawExpr mapKeyTo(FieldShape.Map map) {
    String format = map.key().formatJavaType();
    if (format != null) {
      return formatWrite(format, J.raw("_e.getKey()"));
    }
    if (map.key().proto() == ProtoScalar.BYTES) {
      return J.raw("@T0.copyFrom(_e.getKey())", TypeRefs.BYTE_STRING);
    }
    return J.raw("_e.getKey()");
  }

  private static RawExpr mapValueTo(Field f, FieldShape.Map map) {
    if (map.value() instanceof FieldShape.Scalar(var _, var format) && format != null) {
      return formatWrite(format, J.raw("_e.getValue()"));
    }
    return convertTo(map.value(), f.mapValueType(), J.raw("_e.getValue()"));
  }

  /** Whether {@code f} is an enum field, singular or repeated; a map of enums is not. */
  private static boolean isEnum(Field f) {
    return f.shape() instanceof FieldShape.Enum;
  }

  /** Whether {@code f} is a {@code bytes} field, singular or repeated; a map of bytes is not. */
  private static boolean isBytes(Field f) {
    return f.shape() instanceof FieldShape.Scalar scalar && scalar.proto() == ProtoScalar.BYTES;
  }

  /** The {@code recordbuf.java_type} of a format field, or {@code null} for any other field. */
  private static @Nullable String formatJavaType(Field f) {
    return f.shape() instanceof FieldShape.Scalar scalar ? scalar.formatJavaType() : null;
  }

  /** The shape of one value of a field that is not a map. */
  private static FieldShape.ElementShape elementShape(Field f) {
    if (f.shape() instanceof FieldShape.ElementShape element) {
      return element;
    }
    throw new IllegalStateException("field " + f.name() + " is a map, not a single value");
  }
}
