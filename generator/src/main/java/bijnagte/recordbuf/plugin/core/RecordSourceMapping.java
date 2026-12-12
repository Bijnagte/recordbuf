package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Arg;
import bijnagte.recordbuf.codegen.source.ArgValue;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Constructor;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.InterfaceSpec;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Param;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.StringLiteral;
import bijnagte.recordbuf.codegen.source.SwitchExpr;
import bijnagte.recordbuf.codegen.source.Type;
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
import bijnagte.recordbuf.plugin.model.Constraints;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.JacksonTemporalFormat;
import bijnagte.recordbuf.plugin.model.JavaAnnotation;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ViewNames;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Maps the proto {@link Message} model into a {@link RecordSpec} of the proto-agnostic {@code
 * source} AST ({@code bijnagte.recordbuf.codegen.source}).
 *
 * <p>{@code toSource} maps the record <em>shell</em>: header (Javadoc, {@code @Deprecated}, {@code
 * implements} clause), components (one {@link Component} per proto {@link Field}), and nested ENUMS
 * as a nested {@link Type} (reusing {@link EnumSourceMapping} for full enum core + {@code
 * BY_NUMBER} cluster).
 *
 * <p>{@code toSourceWithCodec} extends the shell with a nested {@link ClassSpec} codec that
 * dispatches through {@link CodecSourceMapping} (encode/decode for all field families: scalars,
 * repeated, map, optional, nested-message, singular/repeated-enum, oneof, and WKT via {@link
 * WktCodec}).
 */
public final class RecordSourceMapping {

  /** {@code @JsonIgnore}. */
  private static final Annotation JSON_IGNORE =
      J.annotation(TypeRef.of("com.fasterxml.jackson.annotation.JsonIgnore"));

  private RecordSourceMapping() {}

  /**
   * Map a proto {@link Message} model into a source-AST {@link RecordSpec} for the record shell,
   * with no Jackson JSON surface (the default: a file without {@code recordbuf.jackson}).
   */
  public static RecordSpec toSource(Message m, String pkg) {
    return toSource(m, pkg, false);
  }

  /**
   * Map a proto {@link Message} model into a source-AST {@link RecordSpec} for the record shell.
   *
   * @param jackson when {@code true} (a file with {@code recordbuf.jackson = true}) every component
   *     carries an explicit {@code @JsonProperty} (its resolved JSON name — the proto3 camelCase
   *     mapping, or the {@code recordbuf.json_name} override); when {@code false} no Jackson
   *     annotation is emitted.
   */
  public static RecordSpec toSource(Message m, String pkg, boolean jackson) {
    TypeRef.Named recordRef = m.type();
    RecordSpec.Builder result =
        J.record(m.type())
            .public_()
            .javadoc(
                GeneratedDocs.type(
                    m.comment(),
                    J.doc("Auto-generated record for the @S0 proto message.", m.name())));
    if (m.deprecated()) {
      result.deprecated();
    }
    // Re-parsed from the FQN, as before: a nested interface then resolves by its qualified name.
    m.interfaces().forEach(i -> result.implement(TypeRef.of(i.fqn())));
    result.annotations(javaAnnotations(m.javaAnnotations()));

    // 1. The components, one per proto field in declaration order. Each is built from its type
    // and name; the other settings keep their defaults.
    for (Field f : m.fields()) {
      var comp = J.component(scalarComponentType(f), f.javaName());
      jacksonAnnotation(comp, f, jackson, false);
      temporalAnnotation(comp, f, jackson);
      runtimeValueAnnotation(comp, f, jackson);
      constraintAnnotations(f).forEach(comp::annotation);
      if (isNullableComponent(f)) {
        comp.annotation(Annotation.NULLABLE);
      }
      comp.annotations(javaAnnotations(f.javaAnnotations()));
      result.component(comp.build());
    }
    // Nested enums, each with its full core and BY_NUMBER reverse-lookup cluster.
    for (Enum e : m.nestedEnums()) {
      result.nested(EnumSourceMapping.toSource(e, pkg, jackson));
    }
    // Oneof groups: each contributes one @Nullable record component and one nested sealed
    // interface (the per-member value records live inside it).
    for (Oneof oneof : m.oneofs()) {
      OneofEmission oe = emitOneof(oneof, recordRef, false, false, m.carrierAnnotations());
      result.component(oe.component());
      result.nested(oe.iface());
    }

    return result.build();
  }

  /**
   * Map a message to its source-AST form (record shell + nested {@code Codec}), with the Jackson
   * surface switch: see {@link #toSource(Message, String, boolean)} for the annotation surface.
   * When {@code jackson} the record additionally carries the {@code jsonExtras} component (the
   * any-getter/any-setter retention pair) and a compact constructor normalizing it and the carrier.
   * The extras are JSON-only: the codec neither writes them to the wire nor reads them from it. The
   * codec (static encode and decode methods) is appended as a nested {@link Type} to the record's
   * nested list, so the rendered source contains both the record shell and its codec.
   *
   * @param sourceName the {@code .proto} file name the message comes from (named by the Javadoc of
   *     the nested {@code Interop})
   */
  public static RecordSpec toSourceWithCodec(Message m, String sourceName, boolean jackson) {
    return toSourceWithCodec(m, sourceName, jackson, false);
  }

  /**
   * {@link #toSourceWithCodec(Message, String, boolean)} with the Micronaut Serialization
   * (micronaut-serde) switch. With {@code micronautSerde} (and {@code jackson}) the Jackson surface
   * is shaped for Micronaut Serialization: no annotation attribute Serde's annotation processor
   * rejects (no {@code using} / {@code contentUsing} / {@code keyUsing} serializer and no {@code
   * JsonSetter} null handling), a {@code JsonClassDescription} on every message record so Serde
   * introspects it, a {@code jsonExtras} component without {@code JsonIgnore} so Serde writes the
   * any-getter, and {@code @Nullable} on the JSON creator's repeated and map parameters. A oneof is
   * ignored as a component and written through one getter per member (as an identity oneof is),
   * because Serde cannot introspect the sealed interface an unwrapped component has. {@code
   * micronautSerde} without {@code jackson} changes nothing.
   */
  public static RecordSpec toSourceWithCodec(
      Message m, String sourceName, boolean jackson, boolean micronautSerde) {
    // The Serde shape replaces the (de)serializer pairs: under it they are omitted.
    boolean serializers = jackson && !micronautSerde;
    TypeRef.Named recordRef = m.type();
    // The same components as toSource, plus the nested types and the constructor.
    RecordSpec.Builder result =
        J.record(m.type())
            .public_()
            .javadoc(GeneratedDocs.type(m.comment(), recordDescription(m, jackson)));
    if (m.deprecated()) {
      result.deprecated();
    }
    m.interfaces().forEach(i -> result.implement(TypeRef.of(i.fqn())));
    ViewSourceMapping.implementedInterfaces(m).forEach(result::implement);
    result.implement(TypeRefs.PROTOBUF_MESSAGE);
    if (jackson) {
      // Absent values (an unset message / optional / wrapper / oneof) are omitted from the JSON
      // object rather than written as null; a missing property still reads back as null.
      result.annotation(jsonIncludeNonNull());
      if (micronautSerde) {
        result.annotation(jsonClassDescription(m));
      }
    }
    result.annotations(javaAnnotations(m.javaAnnotations()));
    for (Field f : m.fields()) {
      var comp = J.component(scalarComponentType(f), f.javaName());
      if (jackson && f.flattened() != null) {
        // A flattened view is no JSON property: its leaves are, through the flat accessors.
        comp.annotation(JSON_IGNORE);
      } else {
        jacksonAnnotation(comp, f, jackson, micronautSerde);
      }
      temporalAnnotation(comp, f, serializers);
      runtimeValueAnnotation(comp, f, serializers);
      constraintAnnotations(f).forEach(comp::annotation);
      if (isNullableComponent(f)) {
        comp.annotation(Annotation.NULLABLE);
      }
      comp.annotations(javaAnnotations(f.javaAnnotations()));
      Component c = comp.build();
      result.component(c);
    }
    for (Enum e : m.nestedEnums()) {
      result.nested(EnumSourceMapping.toSource(e, recordRef.pkg(), jackson));
    }
    // Nested messages: each is emitted as an inner record, by recursion.
    for (Message nested : m.nestedMessages()) {
      var nestedRec = toSourceWithCodec(nested, sourceName, jackson, micronautSerde);
      // The nested record's own type (its FQN, <Parent>.<Nested>) is carried on nested.type() —
      // built via the parent's type.sub(...) in the loader — so no package is threaded here.
      result.nested(nestedRec);
      // A nested view's interface is its record's sibling.
      if (nested.viewInterface() != null) {
        result.nested(ViewSourceMapping.viewInterface(nested));
      }
    }

    for (Oneof oneof : m.oneofs()) {
      OneofEmission oe =
          emitOneof(oneof, recordRef, jackson, micronautSerde, m.carrierAnnotations());
      Component c = oe.component();
      result.component(c);
      result.nested(oe.iface());
    }
    // nested map entry records + their codecs, before the main Codec.
    for (Field f : m.fields()) {
      if (f.isMap()) {
        RecordSpec entry = mapEntryRecord(recordRef, f);
        result.nested(entry);
      }
    }

    // The unknown-JSON-property retention pair (a file with recordbuf.jackson): the extras map IS
    // a record component, annotated @JsonIgnore @JsonAnyGetter @JsonAnySetter on the record
    // parameter (no accessor pair): Jackson honors the annotations on the record parameter
    // (canonical constructor = the implicit creator) and on the implicit accessor — the map
    // projects flat onto the JSON object and absorbs unknown JSON properties into itself during
    // deserialization. Emitted before the carrier so the carrier stays the record's last
    // component.
    // Under the Serde shape the component carries no @JsonIgnore: Micronaut Serialization reads
    // @JsonIgnore as "ignore this property" and drops the any-getter with it, so the extras would
    // never be written. The any-getter and any-setter annotations alone keep Jackson from treating
    // the component as a regular property.
    if (jackson) {
      var extras = J.component(TypeRefs.JSON_NODE_MAP, "jsonExtras");
      if (!micronautSerde) {
        extras.annotation(JSON_IGNORE);
      }
      extras
          .annotation(J.annotation(TypeRef.of("com.fasterxml.jackson.annotation.JsonAnyGetter")))
          .annotation(J.annotation(TypeRef.of("com.fasterxml.jackson.annotation.JsonAnySetter")))
          .annotation(Annotation.NULLABLE)
          .annotations(javaAnnotations(m.carrierAnnotations()));
      Component extrasComp = extras.build();
      result.component(extrasComp);
      // The record header's Javadoc (set above) carries the jsonExtras documentation as a @param
      // tag: record components cannot carry their own Javadoc block (Error Prone's NotJavadoc).
    }
    // always-on unknown-field carrier: the record's last component.
    // The import is registered by the collect() phase via component.type().
    // Jackson-hidden when the file opts in: the binary carrier never appears in the record's JSON
    // (the "known fields + retained JSON extras" shape) — re-emitting its captured bytes is the
    // codec's wire job, not Jackson's.
    var carrier = J.component(TypeRefs.UNKNOWN_FIELDS, "unknownFields");
    if (jackson) {
      carrier.annotation(JSON_IGNORE);
    }
    carrier.annotations(javaAnnotations(m.carrierAnnotations()));
    Component carrierComp = carrier.build();
    result.component(carrierComp);

    boolean hasCollections = m.fields().stream().anyMatch(CodecTraits::isLazyCollection);
    boolean hasStrict =
        m.fields().stream().anyMatch(f -> isStrictComponent(f) || CodecTraits.isRequired(f));
    // Every record gets the compact constructor: it rejects a null non-@Nullable component and
    // defaults a null carrier, whatever the file's options.
    // The record-compact constructor (no parameter list, no parens) is the normalization point:
    // the components are its implicit parameters, bound to the backing fields, so the body can
    // re-assign them in place. It runs after the (synthesized, all-args) canonical constructor
    // on every construction path — the Jackson creator, a direct {@code new}, and the builder —
    // so each path lands on non-null, mutable state. Jackson passes its own map for the extras
    // component (or null when no unknown properties were present) and never for the carrier (it
    // is @JsonIgnore'd — absent from the JSON entirely), so both are normalized here.
    //
    // A *parameterless* form is deliberate: an explicitly declared canonical constructor would
    // re-stamp the component's annotations onto its own parameters, and {@code @JsonIgnore} /
    // {@code @JsonAnyGetter} carry no {@code @Target(PARAMETER)} — a javac "annotation
    // interface not applicable" error. The header carries the any-surface annotations (they bind
    // to the field and accessor, which is what Jackson reads); the synthesized canonical
    // constructor needs none. `public_()` is required: JLS 8.10.2 mandates a compact
    // constructor's access match the canonical constructor's — a public record needs a
    // public compact constructor (a bare one is a javac "invalid canonical constructor"
    // error).
    Constructor.Builder cc =
        J.constructor()
            .public_()
            .compact()
            .javadoc(compactConstructorDoc(hasStrict, hasCollections, jackson));
    if (hasStrict) {
      // Created on the first violation only, so a valid construction allocates nothing.
      cc.body(
          J.local(TypeRefs.VIOLATION_COLLECTOR, CodecTraits.VIOLATIONS, "null")
              .annotation(Annotation.NULLABLE));
    }
    for (Field f : m.fields()) {
      String n = f.javaName();
      if (CodecTraits.isLazyCollection(f)) {
        // Null means "no elements": an immutable empty collection, with no allocation.
        TypeRef empty = f.isMap() ? TypeRefs.MAP : TypeRefs.LIST;
        cc.body(J.expr("@N0 = @N0 == null ? @T1.of() : @N0", n, empty));
      } else if (isStrictComponent(f) || CodecTraits.isRequired(f)) {
        // A non-@Nullable component has no "absent" state, and a not_null one must be present:
        // null is bad data (the JSON creator turns a JSON null on an unconstrained field into
        // the default before it gets here).
        cc.body(checkNotNull(n, recordRef));
      } else if (jackson && !hasNullDefault(f) && !(f.type() instanceof TypeRef.Primitive)) {
        // A @Nullable well-known-type component with a zero value (Instant.EPOCH, ...): a JSON
        // null is that zero, as on the wire.
        cc.body(J.expr("@N0 = @N0 == null ? @E1 : @N0", n, defaultFor(f)));
      }
    }
    if (hasStrict) {
      cc.body(J.expr("@T0.throwIfAny(@N1)", TypeRefs.VIOLATION_COLLECTOR, CodecTraits.VIOLATIONS));
    }
    cc.body(
        J.ifThen("unknownFields == null")
            .body(J.expr("unknownFields = @T0.empty()", TypeRefs.UNKNOWN_FIELDS))
            .build());
    if (jackson) {
      cc.body(
          J.expr(
              "jsonExtras = new @T0<>(jsonExtras == null ? new @T0<>() : jsonExtras)",
              TypeRefs.LINKED_HASH_MAP));
    }
    result.constructor(cc.build());

    // The fluent builder. Emitted after the carrier; javac resolves the forward reference to the
    // codec's inner class.
    BuilderEmission be = emitBuilder(m, jackson);

    String codecName = m.name() + "Codec";
    TypeRef.Named codecRef = recordRef.sub(codecName);

    result
        .method(be.factory())
        .nested(be.nested())
        .method(
            J.method("toBuilder")
                .public_()
                .returns(recordRef.sub("Builder"))
                .body(J.ret("new @N0.Builder(this)", m.name()))
                .build())
        .method(
            J.method("fromBytes")
                .javadoc(
                    J.doc(
                        "This decode path is unfunded. For new code, prefer native protobuf decode"
                            + " + Interop.from()."))
                .public_()
                .static_()
                .returns(recordRef)
                .param(TypeRef.BYTES, "in")
                .thrown(TypeRef.IO_EXCEPTION)
                .body(J.ret("@T0.decode(in)", codecRef))
                .build())

        // Implements ProtobufMessage by delegating to the nested Codec.encode.
        .method(
            J.method("toByteArray")
                .public_()
                .returns(TypeRef.BYTES)
                .thrown(TypeRef.IO_EXCEPTION)
                .body(J.ret("@T0.encode(this)", codecRef))
                .override()
                .build())

        // Append the nested Codec, built from the same message model.
        .nested(CodecSourceMapping.toCodec(m, jackson));
    // The view surface: flat accessors and to<View>() methods (none without views).
    ViewSourceMapping.viewMethods(m, jackson, micronautSerde).forEach(result::method);
    // Nested Interop class, when recordbuf.protobuf_java is set.
    if (m.protobufJava() != null && !m.protobufJava().isEmpty()) {
      // The record's own name occupies the declaring package, so the TypeCollector emits the
      // protobuf-java reference type fully qualified.
      result.nested(InteropSourceMapping.toInterop(m, sourceName, jackson));
    }
    // A jackson record reads JSON through a @JsonCreator factory: it turns a JSON null into the
    // proto3 default (the constructor rejects null), reports a null on a not_null field, and reads
    // flat oneofs back (the discriminator methods render them). A record with no field and
    // no oneof has nothing to bind and keeps the canonical constructor.
    if (jackson && (!m.fields().isEmpty() || !m.oneofs().isEmpty())) {
      jsonCreatorSurface(m, micronautSerde).forEach(result::method);
    }
    return result.build();
  }

  /**
   * The generated description of a record with a codec. On a jackson file it ends with the {@code
   * jsonExtras} parameter tag: record components cannot carry their own Javadoc block (Error
   * Prone's NotJavadoc).
   */
  private static Javadoc recordDescription(Message m, boolean jackson) {
    Javadoc description = J.doc("Auto-generated record for the @S0 proto message.", m.name());
    if (!jackson) {
      return description;
    }
    return description.blockTag(
        "param",
        "jsonExtras retained unknown JSON properties, keyed by property name; projected flat onto"
            + " the JSON object and absorbed from it on deserialization (JSON only: never written"
            + " to the wire)");
  }

  /**
   * The Javadoc of the compact constructor: what it normalizes, one clause per feature the record
   * has, and the {@code @throws} tag when a null component is a constraint violation.
   */
  private static Javadoc compactConstructorDoc(
      boolean hasStrict, boolean hasCollections, boolean jackson) {
    Javadoc doc =
        GeneratedDocs.generated(
                "Checks and normalizes the components on every construction path (a direct @N0,"
                    + " the builder, the JSON creator and decode):",
                "new")
            .sentenceIf(
                hasStrict, "a null non-nullable or not_null component is a constraint violation,")
            .sentenceIf(
                hasCollections,
                "null repeated and map components become immutable empty collections,")
            .sentenceIf(
                jackson,
                "null well-known-type components with a zero value become that zero, the"
                    + " retained-JSON-properties map becomes a fresh mutable map,")
            .sentence("and a null carrier becomes empty().");
    return hasStrict
        ? doc.blockTag(
            "throws",
            "jakarta.validation.ConstraintViolationException naming each null non-nullable or"
                + " not_null component")
        : doc;
  }

  /**
   * Attach the temporal (de)serializer pair to a temporal well-known type field (a {@code
   * google.protobuf.Timestamp} / {@code google.protobuf.Duration} — the record holds the java.time
   * types): an explicit {@code @JsonSerialize} + {@code @JsonDeserialize} naming the
   * :recordbuf-json {@code JavaTimeTemporal} arm matching the field's {@code
   * recordbuf.jackson_format} (default: the ISO string). A singular field sets both {@code using} +
   * {@code contentUsing} (the content is inert on a scalar); a repeated field sets {@code
   * contentUsing} only — the element type, so the list keeps its own container serialization.
   */
  private static void temporalAnnotation(
      Component.RecordComponentBuilder comp, Field f, boolean jackson) {
    temporalAnnotations(f, jackson).forEach(comp::annotation);
  }

  /** The {@link #temporalAnnotation} pair as annotations (empty when the field needs none). */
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
   * Attach the proto3 JSON (de)serializer pair for a runtime value type to a field on a jackson
   * file: {@code JsonBytes} (base64) for a {@code bytes}-family field (scalar {@code bytes} or
   * {@code google.protobuf.BytesValue}), {@code JsonFieldMask} (an array of lowerCamel paths) for a
   * {@code FieldMask}, {@code JsonEmpty} ({@code {}}) for an {@code Empty} — singular, repeated, or
   * as a map value. A singular field sets {@code using} + {@code contentUsing}; a repeated or map
   * field sets {@code contentUsing} only (its elements / values), as for temporals.
   */
  private static void runtimeValueAnnotation(
      Component.RecordComponentBuilder comp, Field f, boolean jackson) {
    runtimeValueAnnotations(f, jackson).forEach(comp::annotation);
  }

  /** The {@link #runtimeValueAnnotation} pair as annotations (empty when the field needs none). */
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

  /**
   * Attach the Jackson JSON-surface annotation to a component when the file opts in: an explicit
   * {@code @JsonProperty("<jsonName>")} (the resolved name — the proto3 camelCase mapping or the
   * {@code recordbuf.json_name} override}. When the field's name is overridden, the camelCase
   * default additionally stays readable as a {@code @JsonAlias} (mirroring proto3 JSON, which keeps
   * the original field name alongside {@code json_name}). The annotation is ordered before the
   * component's {@code @Nullable}, ahead of the type.
   */
  private static void jacksonAnnotation(
      Component.RecordComponentBuilder comp, Field f, boolean jackson, boolean micronautSerde) {
    if (!jackson) {
      return;
    }
    comp.annotation(
        J.annotation(
            TypeRef.of("com.fasterxml.jackson.annotation.JsonProperty"),
            J.arg(null, f.jsonName())));
    comp.annotations(jsonAliases(f));
    if (f.type() instanceof TypeRef.Primitive && !micronautSerde) {
      // A missing or null primitive is its proto3 default (0 / false): Jackson 3 otherwise fails
      // it (FAIL_ON_NULL_FOR_PRIMITIVES is on by default), so partial JSON could not be read. The
      // Serde shape omits it: Micronaut Serialization's processor rejects the nulls attribute.
      comp.annotation(
          J.annotation(
              TypeRef.of("com.fasterxml.jackson.annotation.JsonSetter"),
              J.arg(
                  "nulls",
                  J.constRef(
                      TypeRef.named("com.fasterxml.jackson.annotation", "Nulls"), "AS_EMPTY"))));
    }
  }

  /**
   * The record component's Java type for a field: read from the model (see {@link Field#type()})
   * rather than re-deriving it here — the loader already decided the primitive/boxed scalar form
   * (presence tracked), the {@code List<T>} element, the map's boxed {@code Map<K, V>}, the
   * referenced record/enum's fully-typed name, and each well-known type's native Java type.
   */
  private static TypeRef scalarComponentType(Field f) {
    // The model's fully-typed reference. The renderer drops a redundant enclosing qualifier for a
    // nested member, which renders bare inside its enclosing record (the form the @Nullable
    // TYPE_USE annotation requires); a cross-package reference keeps its qualifier and import.
    return f.type();
  }

  /**
   * Whether a field's record component is {@code @Nullable}: it is presence-tracked (see {@link
   * #isComponentNullable}) and not {@code not_null}, since a not_null component is never null once
   * constructed ({@code @NotNull} alone).
   */
  static boolean isNullableComponent(Field f) {
    return isComponentNullable(f) && !CodecTraits.isRequired(f);
  }

  /**
   * Whether a record component for a proto field should carry the {@code @Nullable} annotation:
   * singular {@code MESSAGE}, {@code ENUM}, {@code WKT}, and {@code optional} scalars (the field's
   * own {@link Field#isNullable()}) are presence-tracked, so their Java component is
   * {@code @Nullable} in the record.
   */
  private static boolean isComponentNullable(Field f) {
    // REPEATED fields render as List<> / Map<> which are non-null; only singular fields can be
    // null.
    if (f.label() == FieldLabel.REPEATED) {
      return false;
    }
    return switch (f.shape()) {
      case FieldShape.Message _, FieldShape.Enum _, FieldShape.Wkt _ -> true;
      case FieldShape.Map _ -> false;
      case FieldShape.Scalar _ -> f.isNullable();
    };
  }

  /**
   * One statement recording a violation when component (or creator parameter) {@code name} is null:
   * an always-executed call, so a valid construction runs no extra branch of its own.
   */
  private static Element checkNotNull(String name, TypeRef recordRef) {
    return J.expr(
        "@N0 = @T1.checkNotNull(@N0, @N2, @T3.class, @S4)",
        CodecTraits.VIOLATIONS,
        TypeRefs.VIOLATION_COLLECTOR,
        name,
        recordRef,
        name);
  }

  /**
   * Whether a field's record component is a non-{@code @Nullable} reference (a plain {@code string}
   * or {@code bytes}): it has no absent state, so a null reaching it is rejected. Collections
   * (normalized to empty) and primitives (never null) are not strict.
   */
  static boolean isStrictComponent(Field f) {
    return !CodecTraits.isLazyCollection(f)
        && !isComponentNullable(f)
        && !(f.type() instanceof TypeRef.Primitive);
  }

  /**
   * Builds the {@code public sealed interface} (a bare marker: no supertypes, no methods), the
   * {@code permits} clause (one per-member record per non-message/enum member, plus identity
   * subtypes for message members), and the nested per-member records. Wrapper records implement
   * {@code Unwrapable} with the member's concrete value type as the type argument; identity
   * subtypes implement the bare marker only, so a type that is a case of several oneofs never
   * inherits colliding members.
   *
   * <p>The {@code permits} entries are {@link TypeRef}s, resolved by the renderer like any other
   * type reference.
   */
  private static OneofEmission emitOneof(
      Oneof oneof,
      TypeRef.Named recordRef,
      boolean jackson,
      boolean micronautSerde,
      List<JavaAnnotation> carrierAnnotations) {
    String ifaceName = oneof.ifaceName();
    String componentName = oneof.componentName();
    // The oneof interface — the loader-derived, fully-typed reference (nested in the record).
    TypeRef.Named ifaceRef = oneof.iface();

    // 1. The @Nullable record component in the enclosing record.
    //    Import is registered by the collect() phase via Annotation.NULLABLE.type().
    var componentBuilder = J.component(ifaceRef, componentName);
    if (jackson) {
      // Flat JSON: the set member's wrapper is inlined into the record's object -- its single
      // renamed property appears at the top level. An unset oneof contributes nothing through the
      // record-level @JsonInclude(NON_NULL). The component additionally carries a distinct
      // @JsonProperty name (the bare oneof name is reserved for the discriminator getter); because
      // @JsonUnwrapped never emits the component's own name, this is purely a model-level
      // disambiguation so the bare name can be the discriminator without a getter-name collision.
      componentBuilder
          // An identity oneof has no wrapper to unwrap: a subtype would flatten its own fields, so
          // its component is ignored and each member gets its own getter instead. The Serde shape
          // does the same for every oneof: Micronaut Serialization cannot introspect the sealed
          // interface an unwrapped component has, so the members are written through getters.
          .annotation(
              oneof.identityMembers().isEmpty() && !micronautSerde
                  ? J.annotation(TypeRef.of("com.fasterxml.jackson.annotation.JsonUnwrapped"))
                  : JSON_IGNORE)
          .annotation(jsonProperty(componentName + "$"));
    }
    // Jakarta constraints sit on the wrapper records' value components; @Valid here lets the
    // validator cascade from the record into whichever wrapper is set.
    if (oneof.members().stream().anyMatch(m -> !oneof.isIdentity(m) && hasConstraints(m))) {
      componentBuilder.annotation(J.annotation(TypeRefs.VALID));
    }
    var component =
        componentBuilder
            .annotation(Annotation.NULLABLE)
            .annotations(javaAnnotations(carrierAnnotations))
            .build();

    // 2. Build the sealed interface: a bare sealed marker — no supertypes, no methods. Any
    // method declared here (or inherited through a supertype) would be a distinct, unrelated
    // member on each of the oneofs a type is a case of, and a type that is a case of several
    // oneofs implements several of these interfaces at once — so the marker stays empty. Value
    // extraction lives on the wrapper records instead, each implementing Unwrapable with the
    // member's concrete value type as the type argument (consumers discriminate with
    // instanceof Unwrapable<?>).
    InterfaceSpec.Builder iface =
        J.interfaceType(ifaceRef)
            .javadoc(
                GeneratedDocs.generated(
                    "Auto-generated sealed interface for the @S0 oneof.", ifaceName))
            .public_()
            .sealed_()
            .annotations(javaAnnotations(oneof.javaAnnotations()));

    // Build permits and nested per-member records simultaneously. For each oneof member
    // (scalar, enum, or message), emit a nested public record <Cap>Value(<Type> value)
    // implementing the interface, and add "<Iface>.<Cap>Value" to the permits.
    for (Field member : oneof.members()) {
      if (oneof.isIdentity(member)) {
        // An identity case is the member's own type, permitted directly: no nested record.
        iface.permit(member.type());
        continue;
      }
      // Every oneof member (scalar, enum, or message) gets a dedicated nested record
      // <Cap>Value(<valType> value) implementing the interface. Message members cannot be
      // identity subtypes because each message is its own file.
      String valName = Oneof.valueRecordName(member);
      var valRef = recordRef.sub(ifaceName).sub(valName);
      iface.permit(valRef);
      // The value component type, read from the model (see {@link Field#type()}) — the member's
      // referenced record/enum's fully-typed name, or its boxed/reference scalar form (oneof
      // members always carry presence, so a present-able boxed form).
      TypeRef valType = TypeRefs.boxed(member.type());
      RecordSpec wr =
          J.record(valRef)
              .javadoc(
                  GeneratedDocs.generated(
                      "Auto-generated record for the @S0 oneof value.", valName))
              .public_()
              .implement(TypeRef.of(ifaceName)) // in-package member: renders short
              .implement(TypeRefs.unwrapableOf(valType))
              .component(oneofValueComponent(member, valType, jackson, micronautSerde))
              .build();
      iface.nested(wr);
    }

    return new OneofEmission(component, iface.build());
  }

  /**
   * The product of {@link #emitOneof}: the @Nullable component in the enclosing record and the
   * nested sealed interface (with its per-member value records inside) that becomes part of the
   * record's {@code nested} list. The caller adds both to the enclosing record; the helper is pure
   * and returns both rather than mutating the caller's record builder.
   */
  private record OneofEmission(Component component, InterfaceSpec iface) {}

  /** The annotations a {@code .proto} adds through a {@code *java_annotation} option. */
  static List<Annotation> javaAnnotations(List<JavaAnnotation> declared) {
    return declared.stream().map(RecordSourceMapping::javaAnnotation).toList();
  }

  private static Annotation javaAnnotation(JavaAnnotation declared) {
    return J.annotation(
        declared.type(),
        declared.elements().stream()
            .map(e -> J.arg(e.name(), javaAnnotationValue(e.value())))
            .toArray(Arg[]::new));
  }

  /** The Java literal of one {@code *java_annotation} value; the generator writes its text. */
  private static ArgValue javaAnnotationValue(JavaAnnotation.Value value) {
    return switch (value) {
      case JavaAnnotation.StringValue s -> J.str(s.value());
      case JavaAnnotation.BoolValue b -> J.lit(Boolean.toString(b.value()));
      case JavaAnnotation.IntValue i -> J.lit(Integer.toString(i.value()));
      case JavaAnnotation.LongValue l -> J.lit(Long.toString(l.value()) + "L");
      case JavaAnnotation.FloatValue f -> J.lit(Float.toString(f.value()) + "f");
      case JavaAnnotation.DoubleValue d -> J.lit(Double.toString(d.value()));
      case JavaAnnotation.CharValue c -> J.lit("'" + StringLiteral.escapeChar(c.value()) + "'");
      case JavaAnnotation.ClassLiteralValue c -> J.classLit(c.type());
      case JavaAnnotation.EnumValue e -> J.constRef(e.type(), e.constant());
      case JavaAnnotation.NestedValue n -> J.annotationValue(javaAnnotation(n.annotation()));
      case JavaAnnotation.ArrayValue a ->
          J.arrayValue(
              a.values().stream()
                  .map(RecordSourceMapping::javaAnnotationValue)
                  .toArray(ArgValue[]::new));
    };
  }

  /** {@code @JsonInclude(JsonInclude.Include.NON_NULL)}. */
  private static Annotation jsonIncludeNonNull() {
    TypeRef include =
        new TypeRef.Named(
            "com.fasterxml.jackson.annotation", List.of("JsonInclude"), "Include", List.of());
    return J.annotation(
        TypeRef.of("com.fasterxml.jackson.annotation.JsonInclude"),
        J.arg(null, J.constRef(include, "NON_NULL")));
  }

  private static final Pattern PARAGRAPH_BREAK = Pattern.compile("\\R\\s*\\R");
  private static final Pattern WHITESPACE = Pattern.compile("\\s+");

  /**
   * {@code @JsonClassDescription("<first sentence of the proto comment>")}, or a short default
   * naming the message when it has no comment. Micronaut Serialization treats a type carrying it as
   * serializable without a Serde-specific annotation; Jackson only reads it to describe the type.
   */
  private static Annotation jsonClassDescription(Message m) {
    String description = "";
    if (m.comment() != null) {
      String paragraph = PARAGRAPH_BREAK.split(m.comment().strip(), 2)[0];
      description = WHITESPACE.matcher(paragraph).replaceAll(" ").strip();
      int sentenceEnd = description.indexOf(". ");
      if (sentenceEnd >= 0) {
        description = description.substring(0, sentenceEnd + 1);
      }
    }
    if (description.isEmpty()) {
      description = "The " + m.name() + " message.";
    }
    return J.annotation(
        TypeRef.of("com.fasterxml.jackson.annotation.JsonClassDescription"),
        J.arg(null, description));
  }

  /**
   * A oneof wrapper record's single {@code value} component. On a jackson file it carries the
   * member's JSON name (so the unwrapped wrapper renders the member as a top-level property) and,
   * when the member's type needs one, the same temporal / runtime-value (de)serializer pair a
   * regular field of that type carries.
   */
  private static Component oneofValueComponent(
      Field member, TypeRef valType, boolean jackson, boolean micronautSerde) {
    var comp = J.component(valType, "value");
    if (jackson) {
      comp.annotation(jsonProperty(member.jsonName()));
      comp.annotations(jsonAliases(member));
      temporalAnnotation(comp, member, !micronautSerde);
      runtimeValueAnnotation(comp, member, !micronautSerde);
    }
    constraintAnnotations(member).forEach(comp::annotation);
    return comp.build();
  }

  private static boolean hasConstraints(Field f) {
    return f.constraints() != null && f.constraints().any();
  }

  /**
   * The Jakarta Bean Validation annotations of a field's {@code (recordbuf.constraints)}, in the
   * fixed order not-null, not-blank, not-empty, size, min, max, pattern, email, positive, past,
   * future, valid; empty when the field carries none. They go before {@code @Nullable} so that
   * annotation stays adjacent to the type.
   */
  private static List<Annotation> constraintAnnotations(Field f) {
    Constraints c = f.constraints();
    if (c == null) {
      return List.of();
    }
    List<Annotation> out = new ArrayList<>();
    if (c.notNull()) {
      out.add(J.annotation(TypeRefs.NOT_NULL));
    }
    if (c.notBlank()) {
      out.add(J.annotation(TypeRefs.NOT_BLANK));
    }
    if (c.notEmpty()) {
      out.add(J.annotation(TypeRefs.NOT_EMPTY));
    }
    if (c.hasSize()) {
      List<Arg> bounds = new ArrayList<>();
      if (c.sizeMin() != null) {
        bounds.add(J.arg("min", J.lit(c.sizeMin().toString())));
      }
      if (c.sizeMax() != null) {
        bounds.add(J.arg("max", J.lit(c.sizeMax().toString())));
      }
      out.add(J.annotation(TypeRefs.SIZE, bounds.toArray(Arg[]::new)));
    }
    if (c.min() != null) {
      out.add(J.annotation(TypeRefs.MIN, longArg(c.min())));
    }
    if (c.max() != null) {
      out.add(J.annotation(TypeRefs.MAX, longArg(c.max())));
    }
    if (c.pattern() != null) {
      List<Arg> args = new ArrayList<>();
      args.add(J.arg("regexp", J.str(c.pattern())));
      if (!c.patternFlags().isEmpty()) {
        args.add(
            J.arg(
                "flags",
                c.patternFlags().stream()
                    .<ArgValue>map(fl -> J.constRef(TypeRefs.PATTERN_FLAG, fl.name()))
                    .toArray(ArgValue[]::new)));
      }
      out.add(J.annotation(TypeRefs.PATTERN, args.toArray(Arg[]::new)));
    }
    if (c.email()) {
      out.add(J.annotation(TypeRefs.EMAIL));
    }
    if (c.positive()) {
      out.add(J.annotation(TypeRefs.POSITIVE));
    }
    if (c.past()) {
      out.add(J.annotation(TypeRefs.PAST));
    }
    if (c.future()) {
      out.add(J.annotation(TypeRefs.FUTURE));
    }
    if (c.valid()) {
      out.add(J.annotation(TypeRefs.VALID));
    }
    return out;
  }

  /**
   * The positional {@code long} value of {@code @Min}/{@code @Max}; the {@code L} suffix keeps a
   * literal beyond int range legal.
   */
  private static Arg longArg(long value) {
    return J.arg(null, J.lit(value + "L"));
  }

  /** {@code @JsonProperty("<name>")}. */
  static Annotation jsonProperty(String name) {
    return J.annotation(
        TypeRef.of("com.fasterxml.jackson.annotation.JsonProperty"), J.arg(null, name));
  }

  /**
   * The Jackson annotations a JSON creator parameter of {@code f} carries when no record component
   * of the creator's record has them, as a flattened view's leaf or a oneof member: its JSON name,
   * its aliases and its (de)serializer pair. The {@code JsonSetter} null handling of a primitive is
   * left out: the parameter is boxed (see {@link #nullableJsonParam}).
   */
  static List<Annotation> leafAnnotations(Field f, boolean micronautSerde) {
    List<Annotation> out = new ArrayList<>();
    out.add(jsonProperty(f.jsonName()));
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
  private static TypeRef caseRef(TypeRef.Named recordRef, Oneof oneof, Field member) {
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
                GeneratedDocs.generated(
                    "The JSON value of the @S0 oneof case, or null when another case is set.",
                    member.name()))
            .annotation(jsonProperty(member.jsonName()))
            .annotation(Annotation.NULLABLE)
            .returns(type);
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
    String method = oneof.componentName() + "Type";
    for (int attempt = 1; javaNames.contains(method); attempt++) {
      method = oneof.componentName() + "JsonType" + (attempt == 1 ? "" : attempt);
    }
    javaNames.add(method);

    // The discriminator method: the set member's JSON name, or null (omitted) when unset.
    List<Method> methods = new ArrayList<>();
    Method.Builder disc =
        J.method(method)
            .public_()
            .javadoc(
                GeneratedDocs.generated(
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

  /**
   * The JSON read surface of a jackson record with at least one field or oneof: the {@code
   * JsonCreator} factory, plus the record-level half of the flat oneof rendering:
   *
   * <ul>
   *   <li>per oneof, a discriminator method ({@code choiceType()}) rendered as the JSON property
   *       {@code "choice"} (or the {@code recordbuf.json_oneof} override): the set member's JSON
   *       name, omitted when the oneof is unset;
   *   <li>a public {@code @JsonCreator} factory taking every field, every oneof member and every
   *       discriminator, and no carrier: the retained unknown properties reach {@code jsonExtras}
   *       through the component's any-setter (under the Serde shape the factory also takes them as
   *       a parameter, which Serde needs). A JSON null (or a missing property) on a field with a
   *       {@code not_null} constraint is a violation; on a non-nullable {@code string} / {@code
   *       bytes} field it becomes the proto3 default, so the canonical constructor, which rejects
   *       null, never sees it. It selects each oneof's member with {@code JsonOneof.select}
   *       (malformed combinations fail) and delegates to the canonical constructor. Regular fields
   *       keep their component annotations (Jackson merges a property's annotations across the
   *       component and the factory parameter); member parameters repeat their wrapper's
   *       (de)serializer pair, since no component carries it.
   * </ul>
   *
   * <p>A flattened view field is no parameter: the leaves, oneof members and discriminators of its
   * view tree are, and the factory builds the view from them ({@link CompositeJsonSourceMapping}).
   *
   * <p>A discriminator whose method or JSON name would collide with a field or a member fails
   * generation.
   */
  private static List<Method> jsonCreatorSurface(Message m, boolean micronautSerde) {
    TypeRef.Named recordRef = m.type();
    boolean composite = m.fields().stream().anyMatch(f -> f.flattened() != null);
    Set<String> javaNames = new HashSet<>();
    Set<String> jsonNames = new HashSet<>();
    for (Field f : m.fields()) {
      javaNames.add(f.javaName());
      if (f.flattened() == null) {
        jsonNames.add(f.jsonName());
      }
    }
    for (Oneof oneof : m.oneofs()) {
      for (Field member : oneof.members()) {
        javaNames.add(member.javaName());
        jsonNames.add(member.jsonName());
      }
    }
    CompositeJsonSourceMapping.addFlatNames(m, javaNames, jsonNames);

    List<Method> methods = new ArrayList<>();
    String carrierNote =
        micronautSerde
            ? ""
            : " It takes no carrier: unknown properties reach jsonExtras through its any-setter.";
    Method.Builder factory =
        J.method("fromJson")
            .public_()
            .static_()
            .javadoc(jsonCreatorDoc(composite, !m.oneofs().isEmpty(), carrierNote))
            .annotation(J.annotation(TypeRef.of("com.fasterxml.jackson.annotation.JsonCreator")))
            .returns(recordRef);
    List<Formattable> ctorArgs = new ArrayList<>();
    List<Element> body = new ArrayList<>();
    boolean collects = false;
    boolean nullableCollections = false;
    boolean nullLeaves = false;
    for (Field f : m.fields()) {
      String n = f.javaName();
      boolean notNull = f.constraints() != null && f.constraints().notNull();
      if (f.flattened() != null) {
        // The view's leaves are the parameters; the view is built from them into a local.
        CompositeJsonSourceMapping.ViewRead read =
            CompositeJsonSourceMapping.readView(f, javaNames, micronautSerde);
        read.params().forEach(factory::param);
        methods.addAll(read.methods());
        body.addAll(read.statements());
        nullLeaves |= read.passesNull();
        if (notNull) {
          collects = true;
          body.add(checkNotNull(n, recordRef));
        }
        ctorArgs.add(J.raw("@N0", n));
        continue;
      }
      boolean strict = isStrictComponent(f);
      // Micronaut Serialization treats an unmarked creator parameter as non-null, so under the
      // Serde shape a JSON null for a repeated or map field must reach the constructor, which
      // turns it into an empty collection.
      boolean micronautSerdeNullableCollection = micronautSerde && CodecTraits.isLazyCollection(f);
      nullableCollections |= micronautSerdeNullableCollection;
      Param p =
          isComponentNullable(f) || strict || micronautSerdeNullableCollection
              ? J.param(f.type(), n, jsonProperty(f.jsonName()), Annotation.NULLABLE)
              : J.param(f.type(), n, jsonProperty(f.jsonName()));
      factory.param(p);
      if (notNull) {
        collects = true;
        body.add(checkNotNull(n, recordRef));
      } else if (strict) {
        body.add(J.expr("@N0 = @N0 == null ? @E1 : @N0", n, defaultFor(f)));
      }
      ctorArgs.add(J.raw("@N0", n));
    }
    if (nullableCollections
        || nullLeaves
        || m.fields().stream().anyMatch(CodecTraits::isRequired)) {
      // A not_null component is @NonNull, but JSON hands the creator null for a missing one; the
      // constructor reports it at runtime, as the builder's build() does. A @Nullable collection
      // parameter reaches a @NonNull component the same way: the compact constructor normalizes it.
      // So does a null not_null leaf of a flattened view, through the view's builder.
      factory.annotation(J.suppressWarnings("NullAway"));
    }
    if (collects) {
      body.add(
          0,
          J.local(TypeRefs.VIOLATION_COLLECTOR, CodecTraits.VIOLATIONS, "null")
              .annotation(Annotation.NULLABLE));
      body.add(J.expr("@T0.throwIfAny(@N1)", TypeRefs.VIOLATION_COLLECTOR, CodecTraits.VIOLATIONS));
    }

    for (Oneof oneof : m.oneofs()) {
      String property = oneof.jsonProperty();
      // Only the JSON property name is part of the JSON contract, so only a collision there fails
      // (and recordbuf.json_oneof renames it).
      if (jsonNames.contains(property)) {
        throw new IllegalStateException(
            "oneof \""
                + oneof.name()
                + "\" in "
                + m.name()
                + ": its JSON discriminator property \""
                + property
                + "\" collides with a field's JSON name; rename the field, or set"
                + " recordbuf.json_oneof on the oneof");
      }
      jsonNames.add(property);
      // An identity oneof's members each get their own getter, after the discriminator; its
      // component is not unwrapped. So does every oneof under the Serde shape.
      FlatOneofJson json =
          flatOneofJson(
              oneof,
              recordRef,
              J.raw("@N0", oneof.componentName()),
              micronautSerde || !oneof.identityMembers().isEmpty(),
              javaNames,
              micronautSerde);
      methods.addAll(json.methods());
      json.params().forEach(factory::param);
      body.add(J.local(oneof.iface(), oneof.componentName(), json.select()));
      ctorArgs.add(J.raw("@N0", oneof.componentName()));
    }
    // The retained unknown properties are not a creator parameter: Jackson absorbs them into the
    // jsonExtras component through its any-setter, after the creator has run. That keeps the
    // creator free of carriers, which is what a framework that reads a public creator's
    // parameters as its input fields (SmallRye GraphQL) needs. Micronaut Serialization reads an
    // any-setter only from a creator parameter, so under the Serde shape the creator keeps taking
    // the extras.
    if (micronautSerde) {
      factory.param(
          J.param(
              TypeRefs.JSON_NODE_MAP,
              "jsonExtras",
              J.annotation(TypeRef.of("com.fasterxml.jackson.annotation.JsonAnySetter")),
              Annotation.NULLABLE));
      ctorArgs.add(J.raw("jsonExtras"));
    } else {
      ctorArgs.add(J.raw("null"));
    }
    ctorArgs.add(J.raw("@T0.empty()", TypeRefs.UNKNOWN_FIELDS));
    body.add(J.ret("new @T0(@E1)", recordRef, J.commaList(ctorArgs)));
    methods.add(factory.body(body).build());
    return methods;
  }

  /** The JSON creator's Javadoc, ending with {@code carrierNote}. */
  private static Javadoc jsonCreatorDoc(boolean composite, boolean hasOneofs, String carrierNote) {
    if (composite) {
      return GeneratedDocs.generated(
          "The JSON creator: reads the flat properties of each flattened view, builds every"
              + " not_null view and each nullable view with any of them present (a nullable view"
              + " with none is null), turns a JSON null into the proto3 default, reports a null"
              + " on a not_null field, binds"
              + " each oneof from its flat member property and discriminator, then delegates to"
              + " the canonical constructor."
              + carrierNote);
    }
    if (hasOneofs) {
      return GeneratedDocs.generated(
          "The JSON creator: turns a JSON null into the proto3 default, reports a null on a"
              + " not_null field, binds each oneof from its flat member property and"
              + " discriminator, then delegates to the canonical constructor."
              + carrierNote);
    }
    return GeneratedDocs.generated(
        "The JSON creator: turns a JSON null into the proto3 default, reports a null on a not_null"
            + " field, then delegates to the canonical constructor."
            + carrierNote);
  }

  /**
   * Builds the static {@code builder()} factory and the nested {@code Builder} class: a value-only
   * builder with one private storage field per component, one fluent setter per component, a
   * private {@code unknownFields} field defaulting to empty(), and a public {@code build()}
   * terminal. A flattened view also gets a lazy sub-builder and a flat setter per leaf (KTD5), and
   * {@code build()} takes the sub-builder's result when a leaf was set.
   */
  private static BuilderEmission emitBuilder(Message m, boolean jackson) {
    String recName = m.name();
    TypeRef.Named recordRef = m.type();
    // The nested static Builder class — header first, members accumulated below.
    ClassSpec.Builder builderClz =
        J.classType(recordRef.sub("Builder"))
            .javadoc(
                GeneratedDocs.generated("Fluent, value-only builder for the @S0 record.", m.name()))
            .public_()
            .static_()
            .final_();
    TypeRef builderType = recordRef.sub("Builder");

    // Storage fields with codec defaults for each component field.
    // Repeated and map components start null and stay null until set (or until a wide message's
    // decode adds the first element): the record's compact constructor turns null into an
    // immutable empty collection, so the builder neither allocates nor copies them.
    for (Field f : m.fields()) {
      boolean lazy = CodecTraits.isLazyCollection(f);
      var comp = J.field(scalarComponentType(f), f.javaName()).private_();
      if (!lazy) {
        comp.initializer(defaultFor(f));
      }
      if (lazy || isComponentNullable(f)) {
        comp.annotation(Annotation.NULLABLE);
      }
      builderClz.field(comp.build());
    }
    // A flattened view's lazy sub-builder, created by its first leaf setter (KTD5).
    for (Field f : m.fields()) {
      if (f.flattened() != null) {
        builderClz.field(ViewSourceMapping.subBuilderField(f));
      }
    }
    // Oneof component storage fields, each defaulting to null.
    for (var oneof : m.oneofs()) {
      builderClz.field(
          J.field(recordRef.sub(oneof.ifaceName()), oneof.componentName())
              .annotation(Annotation.NULLABLE)
              .initializer(J.raw("null"))
              .private_()
              .build());
    }
    // Carrier storage field with default empty().
    builderClz.field(
        J.field(TypeRefs.UNKNOWN_FIELDS, "unknownFields")
            .initializer(J.raw("@T0.empty()", TypeRefs.UNKNOWN_FIELDS))
            .private_()
            .build());
    if (CodecTraits.carrierCollects(m)) {
      // A wide message's decode parts report violations into the carrier; never set otherwise.
      builderClz.field(
          J.field(TypeRefs.VIOLATION_COLLECTOR, CodecTraits.CARRIER_VIOLATIONS)
              .annotation(Annotation.NULLABLE)
              .initializer(J.raw("null"))
              .private_()
              .build());
    }
    if (jackson) {
      // Storage for the jsonExtras component: a fresh mutable map.
      builderClz.field(
          J.field(TypeRefs.JSON_NODE_MAP, "jsonExtras")
              .annotation(Annotation.NULLABLE)
              .initializer(J.raw("new @T0<>()", TypeRefs.LINKED_HASH_MAP))
              .private_()
              .build());
    }
    // No-arg constructor: Java generates none once another constructor is declared.
    builderClz.constructor(J.constructor().private_().body().build());

    // The toBuilder copy constructor. It copies a flattened view whole; its sub-builder starts
    // null.
    var copyCtor = J.constructor().private_().param(recordRef, "x");
    for (Field f : m.fields()) {
      String fn = f.javaName();
      copyCtor.body(J.expr("this.@N0 = x.@N0()", fn));
    }
    // Oneof component copy.
    for (var oneof : m.oneofs()) {
      copyCtor.body(J.expr("this.@N0 = x.@N0()", oneof.componentName()));
    }
    if (jackson) {
      copyCtor.body(
          J.expr(
              "this.jsonExtras = new @T0<>(x.jsonExtras == null ? new @T0<>() : x.jsonExtras)",
              TypeRefs.LINKED_HASH_MAP));
    }
    builderClz.constructor(copyCtor.body(J.expr("this.unknownFields = x.unknownFields")).build());

    // Fluent setter for each field. Propagate the component's nullability: a @Nullable
    // component's setter accepts null (matching the record component), so callers (e.g. the
    // Avro converter, which sees a nullable Avro value) can pass a nullable value without a
    // NullAway error.
    for (Field f : m.fields()) {
      String fieldName = f.javaName();
      var setter =
          J.method(fieldName)
              .public_()
              .returns(builderType)
              .param(setterParam(f))
              .body(J.expr("this.@N0 = @N0", fieldName));
      if (f.flattened() != null) {
        // A whole view replaces any leaf edits made so far.
        setter.body(J.expr("this.@N0 = null", ViewNames.subBuilder(f)));
      }
      builderClz.method(setter.body(J.ret("this")).build());
    }
    // A flattened view's flat leaf setters and the accessor that creates its sub-builder.
    for (Field f : m.fields()) {
      if (f.flattened() != null) {
        ViewSourceMapping.leafSetters(f, builderType).forEach(builderClz::method);
        builderClz.method(ViewSourceMapping.subBuilderAccessor(f));
      }
    }
    // Oneof fluent setter per component.
    for (var oneof : m.oneofs()) {
      String compName = oneof.componentName();
      builderClz.method(
          J.method(compName)
              .public_()
              .returns(builderType)
              .param(J.param(recordRef.sub(oneof.ifaceName()), compName, Annotation.NULLABLE))
              .body(J.expr("this.@N0 = @N0", compName), J.ret("this"))
              .build());
    }
    // Carrier setter.
    builderClz.method(
        J.method("unknownFields")
            .public_()
            .returns(builderType)
            .param(TypeRefs.UNKNOWN_FIELDS, "unknownFields")
            .body(J.expr("this.unknownFields = unknownFields"), J.ret("this"))
            .build());
    if (jackson) {
      // The retained unknown JSON properties: the setter defensively copies so a caller passing
      // an unmodifiable map does not poison the record.
      builderClz.method(
          J.method("jsonExtras")
              .public_()
              .returns(builderType)
              .param(J.param(TypeRefs.JSON_NODE_MAP, "jsonExtras", Annotation.NULLABLE))
              .body(
                  J.expr(
                      "this.jsonExtras = new @T0<>(jsonExtras == null ? new @T0<>() : jsonExtras)",
                      TypeRefs.LINKED_HASH_MAP),
                  J.ret("this"))
              .build());
    }

    // build(): constructs the record.
    List<Formattable> ctorArgs = new ArrayList<>();
    for (Field f : m.fields()) {
      if (f.flattened() != null) {
        // The leaf edits when there are any, else the view as set (null when never set).
        ctorArgs.add(
            J.raw("@N0 == null ? @N1 : @N0.build()", ViewNames.subBuilder(f), f.javaName()));
      } else {
        ctorArgs.add(J.raw("@N0", f.javaName()));
      }
    }

    for (var oneof : m.oneofs()) {
      ctorArgs.add(J.raw("@N0", oneof.componentName()));
    }
    if (jackson) {
      ctorArgs.add(J.raw("jsonExtras"));
    }
    ctorArgs.add(J.raw("unknownFields"));
    builderClz.method(
        J.method("build")
            .javadoc(GeneratedDocs.generated("Builds a @S0 record.", m.name()))
            // Null repeated/map storage reaches the constructor on purpose: its compact form
            // normalizes it to an immutable empty collection.
            .annotation(J.suppressWarnings("NullAway"))
            .public_()
            .returns(recordRef)
            .body(J.ret("new @N0(@E1)", recName, J.commaList(ctorArgs)))
            .build());

    ClassSpec nestedBuilder = builderClz.build();

    // The static factory on the record, with javadoc.
    var builderFactory =
        J.method("builder")
            .javadoc(
                GeneratedDocs.generated(
                    "Static factory for a fresh @S0 @T1. Build it fluently, then call @S2.",
                    m.name(),
                    builderType,
                    "Builder.build()"))
            .public_()
            .static_()
            .returns(builderType)
            .body(J.ret("new @T0.Builder()", recordRef))
            .build();

    return new BuilderEmission(builderFactory, nestedBuilder);
  }

  /**
   * The parameter of the builder's setter of {@code f}: the component type, {@code @Nullable} when
   * the field is presence-tracked, so callers (e.g. the Avro converter, which sees a nullable Avro
   * value) can pass a nullable value.
   */
  static Param setterParam(Field f) {
    return isComponentNullable(f)
        ? J.param(scalarComponentType(f), f.javaName(), Annotation.NULLABLE)
        : J.param(scalarComponentType(f), f.javaName());
  }

  /**
   * The product of {@link #emitBuilder}: the static {@code builder()} factory that becomes a method
   * on the enclosing record plus the nested {@code Builder} class that gets nested on the record.
   * The caller adds both; the helper is pure and returns them rather than mutating the caller's
   * record builder.
   */
  private record BuilderEmission(Method factory, ClassSpec nested) {}

  /**
   * The default initializer for a builder's storage field: "" for String, 0 for numeric, null for
   * others.
   */
  private static RawExpr defaultFor(Field f) {
    boolean repeated = f.label() == FieldLabel.REPEATED;
    return switch (f.shape()) {
      case FieldShape.Wkt(WellKnownType wkt) -> {
        if (repeated) {
          yield J.raw("new @T0<>()", TypeRefs.ARRAY_LIST);
        }
        // A not_null well-known type has no default: it must be set.
        if (CodecTraits.isRequired(f)) {
          yield J.raw("null");
        }
        var z = wkt.zeroDefault();
        yield z != null ? J.raw(z) : J.raw("null");
      }
      case FieldShape.Scalar(ProtoScalar proto, var _) -> {
        if (f.isNullable()) {
          // Optional scalar: null default, not a boxed 0.
          yield J.raw("null");
        }
        if (repeated) {
          // Mutable default: callers get a fresh ArrayList, never an immutable List.of().
          yield J.raw("new @T0<>()", TypeRefs.ARRAY_LIST);
        }
        yield switch (proto) {
          case STRING -> J.raw("@S0", "");
          case BYTES -> J.raw("@T0.empty()", TypeRefs.BYTES);
          case BOOL -> J.raw("false");
          case FLOAT -> J.raw("0.0f");
          case DOUBLE -> J.raw("0.0");
          case INT32, UINT32, SINT32, FIXED32, SFIXED32, INT64, UINT64, SINT64, FIXED64, SFIXED64 ->
              J.raw("0");
        };
      }
      // Singular MESSAGE/ENUM components are @Nullable in the record (presence-tracked; see
      // scalarComponentType), so their builder-storage default is null -- not the boxed 0 a
      // scalar would get (which would not even compile against a reference type). A repeated one
      // gets a mutable list.
      case FieldShape.Message _, FieldShape.Enum _ ->
          repeated ? J.raw("new @T0<>()", TypeRefs.ARRAY_LIST) : J.raw("null");
      // Map field: empty mutable map default.
      case FieldShape.Map _ -> J.raw("new @T0<>()", TypeRefs.HASH_MAP);
    };
  }

  /**
   * The inverse of the non-null branches of {@link #defaultFor(Field)}: true when that method would
   * emit {@code null} (a presence-tracked singular message/enum, an explicit {@code optional}, or a
   * WKT whose zero is absent). The compact constructor skips null-normalizing exactly these fields
   * — there null means "absent" and must survive construction.
   */
  private static boolean hasNullDefault(Field f) {
    boolean repeated = f.label() == FieldLabel.REPEATED;
    return switch (f.shape()) {
      // A repeated WKT defaults to a fresh list; a singular WKT defaults to its zero or null.
      case FieldShape.Wkt(WellKnownType wkt) -> !repeated && wkt.zeroDefault() == null;
      case FieldShape.Scalar _ -> f.isNullable();
      case FieldShape.Message _, FieldShape.Enum _ -> !repeated;
      case FieldShape.Map _ -> false;
    };
  }

  /** The simple name of the record nested in a message for its map field {@code f}. */
  public static String mapEntryName(Field f) {
    String javaName = f.javaName();
    return (javaName.isEmpty()
            ? ""
            : Character.toUpperCase(javaName.charAt(0)) + javaName.substring(1))
        + "Entry";
  }

  /**
   * Emit a map entry record for a MAP field. The entry has two components: {@code key} and {@code
   * value} (the key and value types of the field's {@code Map<K, V>}). The entry's body contains a
   * nested {@code <Entry>Codec} class via {@link MapEntryCodecSourceMapping#emitEntryCodec}.
   */
  private static RecordSpec mapEntryRecord(TypeRef.Named recordRef, Field f) {
    String entryName = mapEntryName(f);

    TypeRef keyTypeRef = f.mapKeyType();
    TypeRef valueTypeRef = f.mapValueType();

    var entryRef = recordRef.sub(entryName);
    ClassSpec entryCodec = MapEntryCodecSourceMapping.emitEntryCodec(entryRef, f);

    return J.record(entryRef)
        .javadoc(GeneratedDocs.generated("Auto-generated record for the @S0 map entry.", entryName))
        .public_()
        .component(J.component(keyTypeRef, "key").build())
        .component(J.component(valueTypeRef, "value").build())
        .nested(entryCodec)
        .build();
  }
}
