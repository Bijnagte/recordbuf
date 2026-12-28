package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Arg;
import bijnagte.recordbuf.codegen.source.ArgValue;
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
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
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
   * The (de)serializer pair for a runtime value type of a field on a jackson file: {@code
   * JavaTimeTemporal} (ISO 8601 text) for a {@code Timestamp} or {@code Duration}, {@code
   * JsonBytes} (base64) for a {@code bytes}-family field (scalar {@code bytes} or {@code
   * google.protobuf.BytesValue}), {@code JsonFieldMask} (an array of lowerCamel paths) for a {@code
   * FieldMask}, {@code JsonEmpty} ({@code {}}) for an {@code Empty} — singular, repeated, or as a
   * map value. A singular field sets {@code using} + {@code contentUsing}; a repeated or map field
   * sets {@code contentUsing} only (its elements / values). Empty when {@code jackson} is off or
   * the field needs none.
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
    if (entry == WellKnownType.TIMESTAMP) {
      return new Class<?>[] {
        JavaTimeTemporal.InstantIsoSerializer.class, JavaTimeTemporal.InstantIsoDeserializer.class
      };
    }
    if (entry == WellKnownType.DURATION) {
      return new Class<?>[] {
        JavaTimeTemporal.DurationIsoSerializer.class, JavaTimeTemporal.DurationIsoDeserializer.class
      };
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

  /**
   * The property-name aliases of a JSON-surface field: when a {@code recordbuf.json_name} override
   * renames the property, the proto3 camelCase mapping of the field name stays readable as an
   * alias, mirroring proto3 JSON's original-name handling. The {@code recordbuf.json_alias} names
   * follow it, in one annotation because it is not repeatable. Empty when there are none.
   */
  static List<Annotation> jsonAliases(Field f) {
    Set<String> names = new LinkedHashSet<>();
    names.add(JavaNames.camel(f.name()));
    names.addAll(f.jsonAliases());
    names.remove(f.jsonName());
    return names.isEmpty()
        ? List.of()
        : List.of(
            J.annotation(
                TypeRef.of("com.fasterxml.jackson.annotation.JsonAlias"),
                J.arg(null, names.stream().map(J::str).toArray(ArgValue[]::new))));
  }

  /**
   * The annotation that leaves the default of a {@code recordbuf.json_omit_default} field out of
   * the JSON. Micronaut Serialization has no filter for values, so it writes the default.
   */
  static List<Annotation> omitDefault(Field f, boolean micronautSerde) {
    return f.jsonOmitDefault() && !micronautSerde
        ? List.of(J.annotation(TypeRefs.JSON_OMIT_DEFAULT))
        : List.of();
  }

  /** The arguments of a discriminator annotation: the members' names, and their aliases if any. */
  private static Arg[] discriminatorArgs(Oneof oneof) {
    List<Arg> args = new ArrayList<>();
    args.add(
        J.arg(
            "value",
            J.arrayValue(
                oneof.members().stream()
                    .map(member -> J.str(member.jsonName()))
                    .toArray(ArgValue[]::new))));
    List<ArgValue> aliases = new ArrayList<>();
    for (Field member : oneof.members()) {
      for (String alias : member.jsonAliases()) {
        aliases.add(
            J.annotationValue(
                J.annotation(
                    TypeRefs.JSON_ONEOF_ALIAS,
                    J.arg("name", alias),
                    J.arg("member", member.jsonName()))));
      }
    }
    if (!aliases.isEmpty()) {
      args.add(J.arg("aliases", J.arrayValue(aliases.toArray(ArgValue[]::new))));
    }
    return args.toArray(Arg[]::new);
  }

  /**
   * The Jackson getter for one member of an oneof with identity cases. It carries the member's JSON
   * property when that case is set and null otherwise. It replaces the unwrapped component, which
   * would flatten an identity case's own fields into the parent object.
   */
  private static Method memberGetter(
      Oneof oneof, RawExpr holder, Field member, String name, boolean micronautSerde) {
    boolean identity = oneof.isIdentity(member);
    TypeRef type = identity ? member.type() : TypeRefs.boxed(member.type());
    Element body =
        J.ret(
            "@E0 instanceof @T1 v ? @E2 : null",
            holder,
            OneofCase.type(oneof, member),
            OneofCase.value(oneof, member, J.raw("v")));
    Method.Builder getter =
        J.method(name)
            .public_()
            .javadoc(
                J.doc(
                    "The JSON value of the @S0 oneof case, or null when another case is set.",
                    member.name()));
    // The fields of an inline member are written by another method; this one is for Java.
    boolean json = !InlineJson.isInline(oneof, micronautSerde) || !oneof.isInline(member);
    if (json) {
      getter.annotation(jsonProperty(member, micronautSerde));
    } else if (member.javaName().startsWith("get")) {
      // Jackson takes it for a getter. To ignore it would also ignore a field of that name.
      getter.annotation(RecordSourceMapping.writeOnly(member.javaName()));
    }
    getter.annotation(Annotation.NULLABLE).returns(type);
    if (member.deprecated()) {
      getter.annotation(Annotation.DEPRECATED);
    }
    if (json) {
      runtimeValueAnnotations(member, !micronautSerde).forEach(getter::annotation);
    }
    return getter.body(body).build();
  }

  /**
   * One oneof written flat into a record's JSON object: the discriminator method and, when the
   * members are not unwrapped, one getter per member (the write half), the creator's discriminator
   * and member parameters in that order, the checks that one of them is there, and the expression
   * selecting the set member from them (the read half).
   */
  record FlatOneofJson(
      List<Method> methods, List<Param> params, List<RawExpr> present, SwitchExpr select) {}

  /**
   * The {@link FlatOneofJson} of {@code oneof}, and read through {@code holder} (the record's oneof
   * component, or a composite's flat accessor of a view's oneof). The discriminator method is named
   * {@code <oneof>Type}; when that is in {@code javaNames} (e.g. a field's accessor) it steps aside
   * to {@code <oneof>JsonType}, then {@code <oneof>JsonType2}, ...: only the JSON property name is
   * part of the JSON contract. The chosen name is added to {@code javaNames}.
   *
   * <p>The fields of an inline member come from one unwrapped method, which returns the member that
   * is set, and it is no parameter: {@code host}, the record that has the JSON, reads it from the
   * properties that no parameter takes.
   *
   * @param sealed whether the oneof seals {@code host}: a member's own name is then that of an
   *     accessor of its record only, and the getters here step aside from it
   */
  static FlatOneofJson flatOneofJson(
      Oneof oneof,
      TypeRef.Named host,
      RawExpr holder,
      boolean memberGetters,
      boolean sealed,
      Set<String> javaNames,
      boolean micronautSerde) {
    String property = oneof.jsonProperty();
    String base = JavaNames.camel(oneof.name());
    String method = free(base, "Type", javaNames);
    boolean inline = InlineJson.isInline(oneof, micronautSerde);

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
            .returns(TypeRef.STRING)
            .body(InlineJson.requireAvailable(oneof, micronautSerde));
    for (Field member : oneof.members()) {
      disc.body(
          J.ifThen("@E0 instanceof @T1", holder, OneofCase.type(oneof, member))
              .body(J.ret("@S0", member.jsonName()))
              .build());
    }
    methods.add(disc.body(J.ret("null")).build());
    if (inline) {
      methods.add(inlineFields(oneof, host, holder, free(base, "Fields", javaNames)));
    }
    for (Field member : oneof.members()) {
      boolean own = !inline || !oneof.isInline(member);
      if (sealed && own) {
        String name = free(member.javaName(), "Property", javaNames);
        methods.add(memberGetter(oneof, holder, member, name, micronautSerde));
      } else if (!sealed && (memberGetters || (inline && own))) {
        methods.add(memberGetter(oneof, holder, member, member.javaName(), micronautSerde));
      }
    }

    // The creator's discriminator + member parameters, and the oneof's selection.
    List<Param> params = new ArrayList<>();
    List<String> paramNames = new ArrayList<>();
    List<Formattable> names = new ArrayList<>();
    List<Formattable> values = new ArrayList<>();
    // The discriminator precedes the members, so Jackson writes it first.
    paramNames.add(method);
    for (Field member : oneof.members()) {
      if (inline && oneof.isInline(member)) {
        continue;
      }
      params.add(nullableJsonParam(member, micronautSerde));
      paramNames.add(member.javaName());
      names.add(J.stringLiteral(member.jsonName()));
      values.add(J.raw("@N0", member.javaName()));
    }
    Arg[] allNames = discriminatorArgs(oneof);
    Param discriminator;
    SwitchExpr.Builder select;
    if (inline) {
      discriminator =
          J.param(
              TypeRefs.INLINE_ONEOF,
              method,
              jsonProperty(property),
              J.annotation(TypeRefs.INLINE_ONEOF_DISCRIMINATOR, allNames));
      select =
          J.switchExpr(
              "@N0.select(@E1)",
              method,
              J.commaList(
                  Stream.concat(
                          Stream.of(InlineJson.members(host, oneof), J.raw("jsonExtras")),
                          values.stream())
                      .toList()));
    } else {
      discriminator =
          micronautSerde
              ? J.param(TypeRef.STRING, method, jsonProperty(property), Annotation.NULLABLE)
              : J.param(
                  TypeRef.STRING,
                  method,
                  jsonProperty(property),
                  J.annotation(TypeRefs.JSON_ONEOF_DISCRIMINATOR, allNames),
                  Annotation.NULLABLE);
      select =
          J.switchExpr(
              "@T0.select(@S1, @N2, @T3.of(@E4), @E5)",
              TypeRefs.JSON_ONEOF,
              oneof.name(),
              method,
              TypeRefs.LIST,
              J.commaList(names),
              J.commaList(values));
    }
    params.addFirst(discriminator);
    int i = 0;
    for (Field member : oneof.members()) {
      RawExpr value =
          inline && oneof.isInline(member)
              ? J.raw(
                  "@N0.read(@E1, jsonExtras, @T2.class)",
                  method,
                  InlineJson.members(host, oneof),
                  member.type())
              : J.raw("@T0.requireNonNull(@N1)", TypeRefs.OBJECTS, member.javaName());
      select.caseArm(String.valueOf(i++), OneofCase.of(oneof, member, value));
    }
    select.defaultArm(J.raw("null"));
    List<RawExpr> present = new ArrayList<>();
    if (inline) {
      present.add(J.raw("@N0.isPresent(@E1, jsonExtras)", method, InlineJson.members(host, oneof)));
      paramNames.removeFirst();
    }
    paramNames.forEach(name -> present.add(J.raw("@N0 != null", name)));
    return new FlatOneofJson(methods, params, present, select.build());
  }

  /** {@code base + suffix}, or a variant of it when that name is taken; it is then taken. */
  private static String free(String base, String suffix, Set<String> javaNames) {
    String name = base + suffix;
    for (int attempt = 1; javaNames.contains(name); attempt++) {
      name = base + "Json" + suffix + (attempt == 1 ? "" : attempt);
    }
    javaNames.add(name);
    return name;
  }

  /** The method that gives the fields of the inline member that is set to the JSON object. */
  private static Method inlineFields(Oneof oneof, TypeRef.Named host, RawExpr holder, String name) {
    Method.Builder method =
        J.method(name)
            .public_()
            .javadoc(
                J.doc(
                    "The member of the @S0 oneof whose fields are beside the discriminator in JSON,"
                        + " or null when none is set.",
                    oneof.name()))
            .annotation(jsonProperty(name + "$"))
            .annotation(J.annotation(TypeRefs.INLINE_ONEOF_FIELDS))
            .annotation(Annotation.NULLABLE)
            .returns(TypeRef.of("java.lang.Object"));
    for (Field member : oneof.members()) {
      if (oneof.isInline(member)) {
        RawExpr value = OneofCase.value(oneof, member, J.raw("v"));
        RawExpr with = J.raw("@E0.toBuilder().jsonExtras(x$).build()", value);
        method.body(
            J.ifThen("@E0 instanceof @T1 v", holder, OneofCase.type(oneof, member))
                .body(
                    J.ret(
                        "@E0.beside(@S1, @E2, @E2.jsonExtras(), @E3)",
                        InlineJson.members(host, oneof),
                        member.jsonName(),
                        value,
                        J.lambda("x$", with)))
                .build());
      }
    }
    return method.body(J.ret("null")).build();
  }
}
