package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Arg;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Param;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.SwitchExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.json.FormatDeserializer;
import bijnagte.recordbuf.json.FormatKeyDeserializer;
import bijnagte.recordbuf.json.FormatKeySerializer;
import bijnagte.recordbuf.json.FormatSerializer;
import bijnagte.recordbuf.json.JavaTimeTemporal;
import bijnagte.recordbuf.json.JsonBytes;
import bijnagte.recordbuf.json.JsonEmpty;
import bijnagte.recordbuf.json.JsonFieldMask;
import bijnagte.recordbuf.json.JsonUInt32;
import bijnagte.recordbuf.json.JsonUInt64;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.JacksonTemporalFormat;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The Jackson surface of one JSON leaf and of a oneof written flat, shared by the record ({@link
 * RecordSourceMapping}), a composite's flat accessors ({@link ViewSourceMapping}) and its JSON
 * creator ({@link CompositeJsonSourceMapping}): a field's {@code JsonProperty} and aliases, its
 * (de)serializer pairs, the creator parameter of a leaf, and the discriminator, member getters and
 * creator parameters of a flat oneof.
 */
final class JacksonLeafSurface {

  private JacksonLeafSurface() {}

  /**
   * The temporal (de)serializer pair of a temporal well-known type field (a {@code
   * google.protobuf.Timestamp} / {@code google.protobuf.Duration} — the record holds the java.time
   * types): an explicit {@code @JsonSerialize} + {@code @JsonDeserialize} naming the
   * :recordbuf-json {@code JavaTimeTemporal} arm matching the field's {@code
   * recordbuf.jackson_format} (default: the ISO string). A singular field sets both {@code using} +
   * {@code contentUsing} (the content is inert on a scalar); a repeated field sets {@code
   * contentUsing} only — the element type, so the list keeps its own container serialization. Empty
   * when {@code jackson} is off or the field needs none.
   */
  static List<Annotation> temporalAnnotations(Field f, boolean jackson) {
    if (!jackson) {
      return List.of();
    }
    if (!(f.shape() instanceof FieldShape.Wkt(WellKnownType entry))) {
      return List.of();
    }
    bijnagte.recordbuf.json.JacksonTemporalFormat format =
        f.jacksonFormat() == null
            ? bijnagte.recordbuf.json.JacksonTemporalFormat.JSON
            : switch (f.jacksonFormat()) {
              case JacksonTemporalFormat.JSON -> bijnagte.recordbuf.json.JacksonTemporalFormat.JSON;
              case JacksonTemporalFormat.CANONICAL ->
                  bijnagte.recordbuf.json.JacksonTemporalFormat.CANONICAL;
            };
    var c = JavaTimeTemporal.forType(entry.fqn(), format);
    if (c == null) {
      return List.of();
    }
    return serializerPair(
        f.label() == FieldLabel.REPEATED,
        TypeRef.of(c.serializer.getName()),
        TypeRef.of(c.deserializer.getName()));
  }

  /**
   * The {@code @JsonSerialize} + {@code @JsonDeserialize} pair naming {@code ser} / {@code de}: a
   * single value sets {@code using} + {@code contentUsing} (the content is inert on a scalar); a
   * container (a repeated field, a map) sets {@code contentUsing} only -- its elements / values, so
   * the container keeps its own serialization.
   */
  private static List<Annotation> serializerPair(boolean container, TypeRef ser, TypeRef de) {
    List<Arg> serArgs = new ArrayList<>();
    List<Arg> deArgs = new ArrayList<>();
    if (!container) {
      serArgs.add(J.arg("using", J.classLit(ser)));
      deArgs.add(J.arg("using", J.classLit(de)));
    }
    serArgs.add(J.arg("contentUsing", J.classLit(ser)));
    deArgs.add(J.arg("contentUsing", J.classLit(de)));
    return List.of(
        J.annotation(
            TypeRef.of("tools.jackson.databind.annotation.JsonSerialize"),
            serArgs.toArray(new Arg[0])),
        J.annotation(
            TypeRef.of("tools.jackson.databind.annotation.JsonDeserialize"),
            deArgs.toArray(new Arg[0])));
  }

  /**
   * The proto3 JSON (de)serializer pair for a runtime value type of a field on a jackson file:
   * {@code JsonBytes} (base64) for a {@code bytes}-family field (scalar {@code bytes} or {@code
   * google.protobuf.BytesValue}), {@code JsonFieldMask} (an array of lowerCamel paths) for a {@code
   * FieldMask}, {@code JsonEmpty} ({@code {}}) for an {@code Empty} — singular, repeated, or as a
   * map value. A singular field sets {@code using} + {@code contentUsing}; a repeated or map field
   * sets {@code contentUsing} only (its elements / values), as for temporals. Empty when {@code
   * jackson} is off or the field needs none.
   */
  static List<Annotation> runtimeValueAnnotations(Field f, boolean jackson) {
    if (!jackson) {
      return List.of();
    }
    FieldShape shape = f.shape();
    if (shape instanceof FieldShape.Map map) {
      return mapAnnotations(map);
    }
    if (shape instanceof FieldShape.Scalar(var _, var formatJavaType) && formatJavaType != null) {
      // A format field: the constant FormatSerializer/FormatDeserializer pair. The contextual
      // pair resolves the field's declared type at runtime, so the same two classes cover every
      // format field.
      return serializerPair(
          false,
          TypeRef.of(FormatSerializer.class.getName()),
          TypeRef.of(FormatDeserializer.class.getName()));
    }
    Class<?>[] pair = runtimeValuePair(shape);
    if (pair == null) {
      return List.of();
    }
    return serializerPair(
        f.label() == FieldLabel.REPEATED,
        TypeRef.of(pair[0].getName()),
        TypeRef.of(pair[1].getName()));
  }

  /**
   * The {@code @JsonSerialize} + {@code @JsonDeserialize} pair of a map field: {@code keyUsing} the
   * shared {@code FormatKeySerializer}/{@code FormatKeyDeserializer} when the keys carry {@code
   * key_java_type}, and {@code contentUsing} the format pair for a {@code value_java_type} value —
   * else the runtime pair of a {@code bytes} / {@code FieldMask} / {@code Empty} value. The map
   * keeps its own serialization; a message value is untouched. Empty when neither side needs one.
   */
  private static List<Annotation> mapAnnotations(FieldShape.Map map) {
    TypeRef keySer = null;
    TypeRef keyDe = null;
    if (map.key().formatJavaType() != null) {
      keySer = TypeRef.of(FormatKeySerializer.class.getName());
      keyDe = TypeRef.of(FormatKeyDeserializer.class.getName());
    }
    TypeRef valSer = null;
    TypeRef valDe = null;
    if (map.value() instanceof FieldShape.Scalar(var _, var valueFormatJavaType)
        && valueFormatJavaType != null) {
      valSer = TypeRef.of(FormatSerializer.class.getName());
      valDe = TypeRef.of(FormatDeserializer.class.getName());
    } else {
      Class<?>[] pair = runtimeValuePair(map.value());
      if (pair != null) {
        valSer = TypeRef.of(pair[0].getName());
        valDe = TypeRef.of(pair[1].getName());
      }
    }
    if (keySer == null && valSer == null) {
      return List.of();
    }
    List<Arg> serArgs = new ArrayList<>();
    List<Arg> deArgs = new ArrayList<>();
    if (keySer != null && keyDe != null) {
      serArgs.add(J.arg("keyUsing", J.classLit(keySer)));
      deArgs.add(J.arg("keyUsing", J.classLit(keyDe)));
    }
    if (valSer != null && valDe != null) {
      serArgs.add(J.arg("contentUsing", J.classLit(valSer)));
      deArgs.add(J.arg("contentUsing", J.classLit(valDe)));
    }
    return List.of(
        J.annotation(
            TypeRef.of("tools.jackson.databind.annotation.JsonSerialize"),
            serArgs.toArray(new Arg[0])),
        J.annotation(
            TypeRef.of("tools.jackson.databind.annotation.JsonDeserialize"),
            deArgs.toArray(new Arg[0])));
  }

  /**
   * The {serializer, deserializer} pair for a field or map value of this shape that is a runtime
   * value type, or {@code null} when the shape needs none.
   */
  private static Class<?> @Nullable [] runtimeValuePair(FieldShape shape) {
    return switch (shape) {
      case FieldShape.Scalar scalar when scalar.proto() == ProtoScalar.BYTES ->
          new Class<?>[] {JsonBytes.B64Serializer.class, JsonBytes.B64Deserializer.class};
      case FieldShape.Wkt wkt -> runtimeValuePair(wkt.wkt());
      case FieldShape.Scalar _, FieldShape.Message _, FieldShape.Enum _, FieldShape.Map _ -> null;
    };
  }

  private static Class<?> @Nullable [] runtimeValuePair(WellKnownType entry) {
    if (entry.kind() == WellKnownTypes.Kind.BYTES_WRAPPER) {
      return new Class<?>[] {JsonBytes.B64Serializer.class, JsonBytes.B64Deserializer.class};
    }
    if (entry == WellKnownType.UINT32_VALUE) {
      // The one 32-bit form the JSON surface renders unsigned: the record holds an Integer
      // (signed bits), the JSON number is the re-interpreted 0..4294967295 value.
      return new Class<?>[] {JsonUInt32.Serializer.class, JsonUInt32.Deserializer.class};
    }
    if (entry == WellKnownType.UINT64_VALUE) {
      // The 64-bit twin of the arm above: the record holds a Long (signed bits), the JSON number
      // is the re-interpreted 0..18446744073709551615 value.
      return new Class<?>[] {JsonUInt64.Serializer.class, JsonUInt64.Deserializer.class};
    }
    if (TypeRefs.FIELD_MASK.equals(entry.javaType())) {
      return new Class<?>[] {JsonFieldMask.Serializer.class, JsonFieldMask.Deserializer.class};
    }
    if (TypeRefs.EMPTY.equals(entry.javaType())) {
      return new Class<?>[] {JsonEmpty.Serializer.class, JsonEmpty.Deserializer.class};
    }
    return null;
  }

  /** {@code @JsonProperty("<name>")}. */
  static Annotation jsonProperty(String name) {
    return J.annotation(
        TypeRef.of("com.fasterxml.jackson.annotation.JsonProperty"), J.arg(null, name));
  }

  /**
   * {@code @JsonProperty} of a field, with the default its schema declares. Jackson only records
   * that default for other tools. Micronaut Serialization would apply it, so it is left out there.
   */
  static Annotation jsonProperty(Field f, boolean micronautSerde) {
    Object value = micronautSerde ? null : DeclaredDefaults.json(f);
    return value == null
        ? jsonProperty(f.jsonName())
        : J.annotation(
            TypeRef.of("com.fasterxml.jackson.annotation.JsonProperty"),
            J.arg("value", f.jsonName()),
            J.arg("defaultValue", value.toString()));
  }

  /**
   * The Jackson annotations a JSON creator parameter of {@code f} carries when no record component
   * of the creator's record has them, as a flattened view's leaf or a oneof member: its JSON name,
   * its aliases and its (de)serializer pair. The {@code JsonSetter} null handling of a primitive is
   * left out: the parameter is boxed (see {@link #nullableJsonParam}).
   */
  static List<Annotation> leafAnnotations(Field f, boolean micronautSerde) {
    List<Annotation> out = new ArrayList<>();
    out.add(jsonProperty(f, micronautSerde));
    out.addAll(jsonAliases(f));
    out.addAll(temporalAnnotations(f, !micronautSerde));
    out.addAll(runtimeValueAnnotations(f, !micronautSerde));
    return out;
  }

  /**
   * The JSON creator parameter of {@code f} as a flattened view's leaf or a oneof member: boxed and
   * {@code @Nullable}, so a missing property reads as null rather than a primitive default, with
   * its {@link #leafAnnotations}.
   */
  static Param nullableJsonParam(Field f, boolean micronautSerde) {
    List<Annotation> annotations = leafAnnotations(f, micronautSerde);
    annotations.add(Annotation.NULLABLE);
    return J.param(TypeRefs.boxed(f.type()), f.javaName(), annotations.toArray(new Annotation[0]));
  }

  /** {@code @JsonAlias("<name>")}. */
  private static Annotation jsonAlias(String name) {
    return J.annotation(
        TypeRef.of("com.fasterxml.jackson.annotation.JsonAlias"), J.arg(null, name));
  }

  /**
   * The property-name aliases of a JSON-surface field: when a {@code recordbuf.json_name} override
   * renames the property, the proto3 camelCase mapping of the field name stays readable as an
   * alias, mirroring proto3 JSON's original-name handling. Empty when the field carries no override
   * (the resolved name IS the camelCase default).
   */
  static List<Annotation> jsonAliases(Field f) {
    String alias = JavaNames.camel(f.name());
    return f.jsonName().equals(alias) ? List.of() : List.of(jsonAlias(alias));
  }

  /** A oneof member's wrapper record, nested in the oneof's sealed interface. */
  private static TypeRef.Named oneofValueRef(TypeRef.Named recordRef, Oneof oneof, Field member) {
    return recordRef.sub(oneof.ifaceName()).sub(Oneof.valueRecordName(member));
  }

  /**
   * The type a member's case is tested and built as: the member's own type for an identity case,
   * else its wrapper record.
   */
  static TypeRef caseRef(TypeRef.Named recordRef, Oneof oneof, Field member) {
    return oneof.isIdentity(member) ? member.type() : oneofValueRef(recordRef, oneof, member);
  }

  /**
   * The Jackson getter for one member of an oneof with identity cases. It carries the member's JSON
   * property when that case is set and null otherwise. It replaces the unwrapped component, which
   * would flatten an identity case's own fields into the parent object.
   */
  private static Method memberGetter(
      TypeRef.Named recordRef, Oneof oneof, RawExpr holder, Field member, boolean micronautSerde) {
    boolean identity = oneof.isIdentity(member);
    TypeRef type = identity ? member.type() : TypeRefs.boxed(member.type());
    Element body =
        J.ret(
            identity
                ? J.raw(
                    "@E0 instanceof @T1 v ? v : null", holder, caseRef(recordRef, oneof, member))
                : J.raw(
                    "@E0 instanceof @T1 v ? v.value() : null",
                    holder,
                    caseRef(recordRef, oneof, member)));
    Method.Builder getter =
        J.method(member.javaName())
            .public_()
            .javadoc(
                J.doc(
                    "The JSON value of the @S0 oneof case, or null when another case is set.",
                    member.name()))
            .annotation(jsonProperty(member, micronautSerde))
            .annotation(Annotation.NULLABLE)
            .returns(type);
    if (member.deprecated()) {
      getter.annotation(Annotation.DEPRECATED);
    }
    for (Annotation a : temporalAnnotations(member, !micronautSerde)) {
      getter.annotation(a);
    }
    for (Annotation a : runtimeValueAnnotations(member, !micronautSerde)) {
      getter.annotation(a);
    }
    return getter.body(body).build();
  }

  /**
   * One oneof written flat into a record's JSON object: the discriminator method and, when the
   * members are not unwrapped, one getter per member (the write half), the creator's discriminator
   * and member parameters in that order, their names, and the expression selecting the set member
   * from them (the read half).
   */
  record FlatOneofJson(
      List<Method> methods, List<Param> params, List<String> paramNames, SwitchExpr select) {}

  /**
   * The {@link FlatOneofJson} of {@code oneof}, declared by the record {@code declaringRef} and
   * read through {@code holder} (the record's oneof component, or a composite's flat accessor of a
   * view's oneof). The discriminator method is named {@code <oneof>Type}; when that is in {@code
   * javaNames} (e.g. a field's accessor) it steps aside to {@code <oneof>JsonType}, then {@code
   * <oneof>JsonType2}, ...: only the JSON property name is part of the JSON contract. The chosen
   * name is added to {@code javaNames}.
   */
  static FlatOneofJson flatOneofJson(
      Oneof oneof,
      TypeRef.Named declaringRef,
      RawExpr holder,
      boolean memberGetters,
      Set<String> javaNames,
      boolean micronautSerde) {
    String property = oneof.jsonProperty();
    String base = JavaNames.camel(oneof.name());
    String method = base + "Type";
    for (int attempt = 1; javaNames.contains(method); attempt++) {
      method = base + "JsonType" + (attempt == 1 ? "" : attempt);
    }
    javaNames.add(method);

    // The discriminator method: the set member's JSON name, or null (omitted) when unset.
    List<Method> methods = new ArrayList<>();
    Method.Builder disc =
        J.method(method)
            .public_()
            .javadoc(
                J.doc(
                    "The JSON discriminator of the @S0 oneof: the set member's JSON name, or"
                        + " null when unset.",
                    oneof.name()))
            .annotation(jsonProperty(property))
            .annotation(Annotation.NULLABLE)
            .returns(TypeRef.STRING);
    for (Field member : oneof.members()) {
      disc.body(
          J.ifThen("@E0 instanceof @T1", holder, caseRef(declaringRef, oneof, member))
              .body(J.ret("@S0", member.jsonName()))
              .build());
    }
    methods.add(disc.body(J.ret("null")).build());
    if (memberGetters) {
      for (Field member : oneof.members()) {
        methods.add(memberGetter(declaringRef, oneof, holder, member, micronautSerde));
      }
    }

    // The creator's discriminator + member parameters, and the oneof's selection.
    List<Param> params = new ArrayList<>();
    List<String> paramNames = new ArrayList<>();
    List<Formattable> names = new ArrayList<>();
    List<Formattable> values = new ArrayList<>();
    // The discriminator precedes the members, so Jackson writes it first.
    params.add(J.param(TypeRef.STRING, method, jsonProperty(property), Annotation.NULLABLE));
    paramNames.add(method);
    for (Field member : oneof.members()) {
      params.add(nullableJsonParam(member, micronautSerde));
      paramNames.add(member.javaName());
      names.add(J.stringLiteral(member.jsonName()));
      values.add(J.raw("@N0", member.javaName()));
    }

    SwitchExpr.Builder select =
        J.switchExpr(
            "@T0.select(@S1, @N2, @T3.of(@E4), @E5)",
            TypeRefs.JSON_ONEOF,
            oneof.name(),
            method,
            TypeRefs.LIST,
            J.commaList(names),
            J.commaList(values));
    int i = 0;
    for (Field member : oneof.members()) {
      if (oneof.isIdentity(member)) {
        select.caseArm(
            String.valueOf(i++),
            J.raw("@T0.requireNonNull(@N1)", TypeRefs.OBJECTS, member.javaName()));
        continue;
      }
      select.caseArm(
          String.valueOf(i++),
          J.raw(
              "new @T0(@T1.requireNonNull(@N2))",
              oneofValueRef(declaringRef, oneof, member),
              TypeRefs.OBJECTS,
              member.javaName()));
    }
    select.defaultArm(J.raw("null"));
    return new FlatOneofJson(methods, params, paramNames, select.build());
  }
}
