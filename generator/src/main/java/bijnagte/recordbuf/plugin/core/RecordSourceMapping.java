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
import bijnagte.recordbuf.codegen.source.Type;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.bridge.PluginParameters;
import bijnagte.recordbuf.plugin.model.Constraints;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.JavaAnnotation;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ViewNames;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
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
  static final Annotation JSON_IGNORE =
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
                    m.comment(), J.doc("Record for the @S0 proto message.", m.name())));
    if (m.deprecated()) {
      result.deprecated();
    }
    // Re-parsed from the FQN, as before: a nested interface then resolves by its qualified name.
    m.interfaces().forEach(i -> result.implement(TypeRef.of(i.fqn())));
    result.annotations(javaAnnotations(m.javaAnnotations()));

    // 1. The components, one per proto field in declaration order. Each is built from its type
    // and name; the other settings keep their defaults.
    for (Field f : m.fields()) {
      var comp = J.component(componentType(f), f.javaName());
      if (f.deprecated()) {
        comp.deprecated();
      }
      jacksonAnnotation(comp, f, jackson, false);
      JacksonLeafSurface.runtimeValueAnnotations(f, jackson).forEach(comp::annotation);
      constraintAnnotations(f).forEach(comp::annotation);
      if (isNullableComponent(f)) {
        comp.annotation(Annotation.NULLABLE);
      }
      comp.annotations(javaAnnotations(f.javaAnnotations()));
      result.component(comp.build());
    }
    // Nested enums, each with its full core and BY_NUMBER reverse-lookup cluster.
    for (Enum e : m.nestedEnums()) {
      result.nested(EnumSourceMapping.toSource(e, pkg, jackson, false));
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
    return emit(m, sourceName, jackson, micronautSerde, true, null, List.of());
  }

  /**
   * Map a message for a run-wide proto mode: {@code direct} and {@code both} emit the recordbuf
   * codec, {@code native} emits a codec-free shell (record, builder and Jackson surface only), and
   * {@code native} and {@code both} add the nested {@code Interop} adapter against the file's
   * unsuffixed {@code java_package}. Nested messages recurse through the same mode.
   *
   * @return the record, or for a sealed message its interface and then its records
   */
  public static List<Type> toSourceForMode(
      Message m,
      String sourceName,
      boolean jackson,
      boolean micronautSerde,
      PluginParameters.ProtoMode mode,
      String refPkg,
      @Nullable String refHost) {
    return types(
        m,
        sourceName,
        jackson,
        micronautSerde,
        mode != PluginParameters.ProtoMode.NATIVE,
        mode == PluginParameters.ProtoMode.DIRECT ? null : refPkg,
        refHost == null ? List.of() : List.of(refHost));
  }

  private static List<Type> types(
      Message m,
      String sourceName,
      boolean jackson,
      boolean micronautSerde,
      boolean withCodec,
      @Nullable String refPkg,
      List<String> refEnclosing) {
    RecordSpec whole =
        emit(m, sourceName, jackson, micronautSerde, withCodec, refPkg, refEnclosing);
    return m.sealing() == null
        ? List.of(whole)
        : SealedSourceMapping.types(m, whole, jackson, micronautSerde);
  }

  private static RecordSpec emit(
      Message m,
      String sourceName,
      boolean jackson,
      boolean micronautSerde,
      boolean withCodec,
      @Nullable String refPkg,
      List<String> refEnclosing) {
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
    if (withCodec) {
      result.implement(TypeRefs.PROTOBUF_MESSAGE);
    }
    result.implement(TypeRefs.UNKNOWN_CHECKS.withGenerics(recordRef));
    if (jackson) {
      requireFreeExtrasProperty(m, sourceName);
      // Absent values (an unset message / optional / wrapper / oneof) are omitted from the JSON
      // object rather than written as null; a missing property still reads back as null.
      result.annotation(jsonIncludeNonNull());
      if (micronautSerde) {
        result.annotation(jsonClassDescription(m));
      }
    }
    List<ArgValue> holders =
        m.oneofs().stream()
            .filter(o -> hasMemberGetters(o, micronautSerde))
            .filter(o -> !SealedSourceMapping.isSealedBy(m, o))
            .map(o -> (ArgValue) J.str(holderName(o)))
            .toList();
    if (jackson && !micronautSerde && !holders.isEmpty()) {
      result.annotation(
          J.annotation(
              TypeRef.of("com.fasterxml.jackson.annotation.JsonIgnoreProperties"),
              J.arg(null, J.arrayValue(holders.toArray(ArgValue[]::new)))));
    }
    result.annotations(javaAnnotations(m.javaAnnotations()));
    Set<String> jsonNames = jackson ? jsonNames(m) : Set.of();
    for (Field f : m.fields()) {
      var comp = J.component(componentType(f), f.javaName());
      if (f.deprecated()) {
        comp.deprecated();
      }
      if (jackson && f.flattened() != null) {
        // A flattened view is no JSON property: its leaves are, through the flat accessors.
        comp.annotation(hiddenFromJson(f.javaName(), jsonNames));
      } else {
        jacksonAnnotation(comp, f, jackson, micronautSerde);
      }
      JacksonLeafSurface.runtimeValueAnnotations(f, serializers).forEach(comp::annotation);
      constraintAnnotations(f).forEach(comp::annotation);
      if (isNullableComponent(f)) {
        comp.annotation(Annotation.NULLABLE);
      }
      comp.annotations(javaAnnotations(f.javaAnnotations()));
      Component c = comp.build();
      result.component(c);
    }
    for (Enum e : m.nestedEnums()) {
      result.nested(
          EnumSourceMapping.toSource(
              e, recordRef.sub(JavaNames.cap(e.name())), jackson, micronautSerde));
    }
    // Nested messages: each is emitted as an inner record, by recursion.
    List<String> nestedRefs = Stream.concat(refEnclosing.stream(), Stream.of(m.name())).toList();
    for (Message nested : m.nestedMessages()) {
      List<Type> nestedTypes =
          types(nested, sourceName, jackson, micronautSerde, withCodec, refPkg, nestedRefs);
      // The nested record's own type (its FQN, <Parent>.<Nested>) is carried on nested.type() —
      // built via the parent's type.sub(...) in the loader — so no package is threaded here.
      nestedTypes.forEach(result::nested);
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
        RecordSpec entry = mapEntryRecord(recordRef, f, withCodec);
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
      carrier.annotation(hiddenFromJson("unknownFields", jsonNames));
    }
    carrier.annotations(javaAnnotations(m.carrierAnnotations()));
    Component carrierComp = carrier.build();
    result.component(carrierComp);

    result.constructor(compactConstructor(m, recordRef, null, jackson));

    // The fluent builder. Emitted after the carrier; javac resolves the forward reference to the
    // codec's inner class.
    BuilderEmission be = emitBuilder(m, jackson, micronautSerde, withCodec);

    String codecName = m.type().shortName() + "Codec";
    TypeRef.Named codecRef = recordRef.sub(codecName);

    result
        .method(be.factory())
        .nested(be.nested())
        .method(
            J.method("toBuilder")
                .public_()
                .returns(recordRef.sub("Builder"))
                .body(J.ret("new @N0.Builder(this)", m.type().shortName()))
                .build());
    DeclaredDefaults.accessors(m, recordRef).forEach(result::method);
    Unrecognized.accessors(m, jackson).forEach(result::method);
    result.method(Unrecognized.collect(m, recordRef, jackson));
    boolean inline = !InlineJson.oneofs(m, jackson, micronautSerde).isEmpty();
    result.method(Unrecognized.rewrite(m, recordRef, jackson, inline));
    if (withCodec) {
      result
          .method(
              J.method("fromBytes")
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
    }
    // The view surface: flat accessors and to<View>() methods (none without views).
    ViewSourceMapping.viewMethods(m, jackson, micronautSerde).forEach(result::method);
    // Nested Interop class, in native and both modes against the unsuffixed package.
    if (refPkg != null) {
      // The record's own name occupies the declaring package, so the TypeCollector emits the
      // protobuf-java reference type fully qualified.
      result.nested(InteropSourceMapping.toInterop(m, sourceName, jackson, refPkg, refEnclosing));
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
   * The compact constructor of the record {@code type} of {@code m}.
   *
   * @param member the component of the member, in the record of a member of a sealed message, else
   *     {@code null}
   */
  static Constructor compactConstructor(
      Message m, TypeRef type, @Nullable String member, boolean jackson) {
    boolean hasCollections = m.fields().stream().anyMatch(CodecTraits::isLazyCollection);
    boolean hasStrict =
        member != null
            || m.fields().stream().anyMatch(f -> isStrictComponent(f) || CodecTraits.isRequired(f));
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
            .javadoc(
                compactConstructorDoc(
                    hasStrict,
                    hasCollections,
                    jackson,
                    !supersededEnumNumbers(m, member != null).isEmpty()));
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
        cc.body(checkNotNull(n, type));
      }
    }
    if (member != null) {
      cc.body(checkNotNull(member, type));
    }
    if (hasStrict) {
      cc.body(J.expr("@T0.throwIfAny(@N1)", TypeRefs.VIOLATION_COLLECTOR, CodecTraits.VIOLATIONS));
    }
    cc.body(
        J.ifThen("unknownFields == null")
            .body(J.expr("unknownFields = @T0.empty()", TypeRefs.UNKNOWN_FIELDS))
            .build());
    List<Element> supersede = supersededEnumNumbers(m, member != null);
    if (!supersede.isEmpty()) {
      cc.body(J.ifThen("!unknownFields.isEmpty()").body(supersede).build());
    }
    if (jackson) {
      cc.body(
          J.expr(
              "jsonExtras = jsonExtras == null ? new @T0<>() : new @T0<>(jsonExtras)",
              TypeRefs.LINKED_HASH_MAP));
    }
    return cc.build();
  }

  /**
   * The generated description of a record with a codec. On a jackson file it ends with the {@code
   * jsonExtras} parameter tag: record components cannot carry their own Javadoc block (Error
   * Prone's NotJavadoc).
   */
  private static Javadoc recordDescription(Message m, boolean jackson) {
    Javadoc description = J.doc("Record for the @S0 proto message.", m.name());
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
      boolean hasStrict, boolean hasCollections, boolean jackson, boolean hasEnums) {
    Javadoc doc =
        J.doc(
                "Checks and normalizes the components on every construction path (a direct @N0,"
                    + " the builder, the JSON creator and decode):",
                "new")
            .sentenceIf(
                hasStrict, "a null non-nullable or not_null component is a constraint violation,")
            .sentenceIf(
                hasCollections,
                "null repeated and map components become immutable empty collections,")
            .sentenceIf(jackson, "the retained-JSON-properties map becomes a fresh mutable map,")
            .sentenceIf(
                hasEnums, "an unknown number kept for an enum field that has a value is dropped,")
            .sentence("and a null carrier becomes empty().");
    return hasStrict
        ? doc.blockTag(
            "throws",
            "jakarta.validation.ConstraintViolationException naming each null non-nullable or"
                + " not_null component")
        : doc;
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
    comp.annotation(JacksonLeafSurface.jsonProperty(f, micronautSerde));
    comp.annotations(JacksonLeafSurface.jsonAliases(f));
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
   * The type of a field's record component: {@link #scalarComponentType}, with the constraints on a
   * collection's elements on its type arguments ({@code List<@Email String>}). Only the component
   * carries them, as it does the field's own constraints.
   */
  private static TypeRef componentType(Field f) {
    TypeRef type = scalarComponentType(f);
    Constraints c = f.constraints();
    if (c == null || !(type instanceof TypeRef.Named named)) {
      return type;
    }
    if (c.items() != null) {
      return named.withGenerics(annotated(named.generics().get(0), c.items()));
    }
    if (c.keys() != null || c.values() != null) {
      return named.withGenerics(
          annotated(named.generics().get(0), c.keys()),
          annotated(named.generics().get(1), c.values()));
    }
    return type;
  }

  private static TypeRef annotated(TypeRef type, @Nullable Constraints c) {
    return c == null ? type : new TypeRef.Annotated(constraintAnnotations(c), type);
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
   * singular {@code MESSAGE}, {@code WKT}, and {@code optional} scalars and enums (the field's own
   * {@link Field#isNullable()}) are presence-tracked, so their Java component is {@code @Nullable}
   * in the record. A plain enum has no absent state: unset, it is its zero constant.
   */
  private static boolean isComponentNullable(Field f) {
    // REPEATED fields render as List<> / Map<> which are non-null; only singular fields can be
    // null.
    if (f.label() == FieldLabel.REPEATED) {
      return false;
    }
    return switch (f.shape()) {
      case FieldShape.Message _, FieldShape.Wkt _ -> true;
      case FieldShape.Map _ -> false;
      case FieldShape.Scalar _, FieldShape.Enum _ -> f.isNullable();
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
   * Whether a field's record component is a non-{@code @Nullable} reference (a plain {@code
   * string}, {@code bytes} or enum): it has no absent state, so a null reaching it is rejected.
   * Collections (normalized to empty) and primitives (never null) are not strict.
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
      if (micronautSerde) {
        // Micronaut Serialization cannot introspect the sealed interface an unwrapped component
        // has, so the members are written through getters.
        componentBuilder.annotation(JSON_IGNORE);
      } else if (!hasMemberGetters(oneof, false)) {
        componentBuilder.annotation(
            J.annotation(TypeRef.of("com.fasterxml.jackson.annotation.JsonUnwrapped")));
      } else {
        // An identity oneof has no wrapper to unwrap: a subtype would flatten its own fields, so
        // each member gets its own getter instead, and the record ignores the component by its
        // JSON name. Since Jackson 3.2, a true @JsonIgnore here would also ignore the creator's
        // discriminator, which has the component's name, in code compiled without parameter names.
        // SmallRye GraphQL looks only for the annotation, so it stays, switched off.
        componentBuilder.annotation(J.annotation(JSON_IGNORE.type(), J.arg(null, J.lit("false"))));
      }
      componentBuilder.annotation(JacksonLeafSurface.jsonProperty(holderName(oneof)));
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
            .javadoc(J.doc("Sealed interface for the @S0 oneof.", ifaceName))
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
      var wr =
          J.record(valRef)
              .javadoc(J.doc("Record for the @S0 oneof value.", valName))
              .public_()
              .implement(TypeRef.of(ifaceName)) // in-package member: renders short
              .implement(TypeRefs.unwrapableOf(valType))
              .component(oneofValueComponent(member, valType, jackson, micronautSerde));
      if (member.deprecated()) {
        wr.deprecated();
      }
      iface.nested(wr.build());
    }

    return new OneofEmission(component, iface.build());
  }

  /**
   * Whether methods write the members of {@code oneof} in JSON: a member that is its own case, or
   * inline, has no wrapper that the component could unwrap.
   */
  private static boolean hasMemberGetters(Oneof oneof, boolean micronautSerde) {
    return !oneof.identityMembers().isEmpty() || InlineJson.isInline(oneof, micronautSerde);
  }

  /** The JSON name of a oneof's component, which is never written: no proto name has a dollar. */
  private static String holderName(Oneof oneof) {
    return oneof.componentName() + "$";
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
      comp.annotation(JacksonLeafSurface.jsonProperty(member.jsonName()));
      comp.annotations(JacksonLeafSurface.jsonAliases(member));
      JacksonLeafSurface.runtimeValueAnnotations(member, !micronautSerde).forEach(comp::annotation);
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
  static List<Annotation> constraintAnnotations(Field f) {
    return f.constraints() == null ? List.of() : constraintAnnotations(f.constraints());
  }

  private static List<Annotation> constraintAnnotations(Constraints c) {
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
  static List<Method> jsonCreatorSurface(Message m, boolean micronautSerde) {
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
    javaNames.addAll(ViewNames.CARRIERS);
    m.oneofs().forEach(oneof -> javaNames.add(oneof.componentName()));
    SealedSourceMapping.addVariantNames(m, javaNames);

    List<Method> methods = new ArrayList<>();
    String carrierNote =
        micronautSerde || !InlineJson.oneofs(m, true, false).isEmpty()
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
            CompositeJsonSourceMapping.readView(f, m, javaNames, micronautSerde);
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
              ? J.param(
                  f.type(), n, JacksonLeafSurface.jsonProperty(f.jsonName()), Annotation.NULLABLE)
              : J.param(f.type(), n, JacksonLeafSurface.jsonProperty(f.jsonName()));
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
      JacksonLeafSurface.FlatOneofJson json =
          JacksonLeafSurface.flatOneofJson(
              oneof,
              recordRef,
              recordRef,
              SealedSourceMapping.read(m, oneof.componentName()),
              micronautSerde || !oneof.identityMembers().isEmpty(),
              SealedSourceMapping.isSealedBy(m, oneof),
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
    } else if (!InlineJson.oneofs(m, true, false).isEmpty()) {
      // The fields of inline members are among the properties that no other parameter takes.
      factory.param(
          J.param(
              TypeRefs.JSON_NODE_MAP,
              "jsonExtras",
              J.annotation(TypeRef.of("com.fasterxml.jackson.annotation.JsonAnySetter"))));
      ctorArgs.add(J.raw("jsonExtras"));
    } else {
      ctorArgs.add(J.raw("null"));
    }
    ctorArgs.add(J.raw("@T0.empty()", TypeRefs.UNKNOWN_FIELDS));
    body.add(J.ret("@E0", SealedSourceMapping.construct(m, ctorArgs)));
    body.addAll(0, InlineJson.requireAvailable(m, micronautSerde));
    methods.add(factory.body(body).build());
    return methods;
  }

  /** The JSON creator's Javadoc, ending with {@code carrierNote}. */
  private static Javadoc jsonCreatorDoc(boolean composite, boolean hasOneofs, String carrierNote) {
    if (composite) {
      return J.doc(
          "The JSON creator: reads the flat properties of each flattened view, builds every"
              + " not_null view and each nullable view with any of them present (a nullable view"
              + " with none is null), turns a JSON null into the proto3 default, reports a null"
              + " on a not_null field, binds"
              + " each oneof from its flat member property and discriminator, then delegates to"
              + " the canonical constructor."
              + carrierNote);
    }
    if (hasOneofs) {
      return J.doc(
          "The JSON creator: turns a JSON null into the proto3 default, reports a null on a"
              + " not_null field, binds each oneof from its flat member property and"
              + " discriminator, then delegates to the canonical constructor."
              + carrierNote);
    }
    return J.doc(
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
  private static BuilderEmission emitBuilder(
      Message m, boolean jackson, boolean micronautSerde, boolean withCodec) {
    String recName = m.type().shortName();
    TypeRef.Named recordRef = m.type();
    // The nested static Builder class — header first, members accumulated below.
    ClassSpec.Builder builderClz =
        J.classType(recordRef.sub("Builder"))
            .javadoc(J.doc("Fluent, value-only builder for the @S0 record.", m.name()))
            .public_()
            .static_();
    if (m.sealed() == null) {
      builderClz.final_();
    }
    TypeRef builderType = recordRef.sub("Builder");
    InlineJson.constants(m, jackson, micronautSerde).forEach(builderClz::field);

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
    if (withCodec && CodecTraits.carrierCollects(m)) {
      // A wide message's decode parts report violations into the carrier; never set otherwise.
      builderClz.field(
          J.field(TypeRefs.VIOLATION_COLLECTOR, CodecTraits.CARRIER_VIOLATIONS)
              .annotation(Annotation.NULLABLE)
              .initializer(J.raw("null"))
              .private_()
              .build());
    }
    if (withCodec && CodecTraits.isWide(m) && !CodecTraits.mergedFields(m).isEmpty()) {
      // Where a wide message's decode parts collect repeated occurrences of message fields.
      builderClz.field(
          J.field(TypeRefs.PENDING_MERGES, CodecTraits.CARRIER_MERGES)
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
    // The builders of a sealed message's records extend this one, from other files of the package.
    boolean sealed = m.sealed() != null;
    builderClz.constructor((sealed ? J.constructor() : J.constructor().private_()).body().build());

    // The toBuilder copy constructor. It copies a flattened view whole; its sub-builder starts
    // null.
    var copyCtor = (sealed ? J.constructor() : J.constructor().private_()).param(recordRef, "x");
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
              "this.jsonExtras = new @T0<>(@E1 == null ? new @T0<>() : @E1)",
              TypeRefs.LINKED_HASH_MAP,
              J.raw(sealed ? "x.jsonExtras()" : "x.jsonExtras")));
    }
    copyCtor.body(
        J.expr(
            sealed
                ? "this.unknownFields = x.unknownFields()"
                : "this.unknownFields = x.unknownFields"));
    builderClz.constructor(copyCtor.build());

    // Fluent setter for each field. Propagate the component's nullability: a @Nullable
    // component's setter accepts null (matching the record component), so callers (e.g. the
    // Avro converter, which sees a nullable Avro value) can pass a nullable value without a
    // NullAway error.
    for (Field f : m.fields()) {
      String fieldName = f.javaName();
      var setter = J.method(fieldName).public_().returns(builderType).param(setterParam(f));
      setter.body(J.expr("this.@N0 = @N0", fieldName));
      if (f.deprecated()) {
        setter.annotation(Annotation.DEPRECATED);
      }
      if (f.flattened() != null) {
        // A whole view replaces any leaf edits made so far.
        setter.body(J.expr("this.@N0 = null", ViewNames.subBuilder(f)));
        InlineJson.oneofs(f.flattened().view(), jackson, micronautSerde).stream()
            .map(InlineJson::forget)
            .forEach(setter::body);
      }
      if (isSingularEnum(f)) {
        // Also for the zero constant, which the constructor cannot tell from an unset field.
        setter.body(
            J.expr("this.unknownFields = this.unknownFields.withoutVarints(@L0)", f.number()));
      }
      builderClz.method(setter.body(J.ret("this")).build());
    }
    // A flattened view's flat leaf setters and the accessor that creates its sub-builder.
    for (Field f : m.fields()) {
      if (f.flattened() != null) {
        List<Oneof> inline = InlineJson.oneofs(f.flattened().view(), jackson, micronautSerde);
        ViewSourceMapping.leafSetters(f, inline, builderType).forEach(builderClz::method);
        builderClz.method(ViewSourceMapping.subBuilderAccessor(f));
      }
    }
    // Oneof fluent setter per component.
    for (var oneof : m.oneofs()) {
      String compName = oneof.componentName();
      var setter =
          J.method(compName)
              .public_()
              .returns(builderType)
              .param(J.param(recordRef.sub(oneof.ifaceName()), compName, Annotation.NULLABLE))
              .body(J.expr("this.@N0 = @N0", compName));
      if (!enumMembers(oneof).isEmpty()) {
        setter.body(
            J.expr(
                "this.unknownFields = this.unknownFields.withoutVarints(@E0)",
                numbers(enumMembers(oneof))));
      }
      if (Unrecognized.keepsMembers(m, jackson)) {
        setter.body(
            J.expr(
                "this.unknownFields = @T0.memberSet(this.unknownFields, @S1)",
                TypeRefs.UNKNOWNS,
                compName));
      }
      if (jackson && InlineJson.isInline(oneof, micronautSerde)) {
        setter.body(InlineJson.forget(oneof));
      }
      builderClz.method(setter.body(J.ret("this")).build());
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
            .javadoc(J.doc("Builds a @S0 record.", m.name()))
            // Null repeated/map storage reaches the constructor on purpose: its compact form
            // normalizes it to an immutable empty collection.
            .annotation(J.suppressWarnings("NullAway"))
            .public_()
            .returns(recordRef)
            .body(
                sealed
                    ? J.ret("@E0", SealedSourceMapping.construct(m, ctorArgs))
                    : J.ret("new @N0(@E1)", recName, J.commaList(ctorArgs)))
            .build());

    ClassSpec nestedBuilder = builderClz.build();
    if (sealed) {
      nestedBuilder = builderClz.method(copyOf(nestedBuilder, builderType)).build();
    }

    // The static factory on the record, with javadoc.
    var builderFactory =
        J.method("builder")
            .javadoc(
                J.doc(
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

  /** The method that gives another builder with everything {@code builder} has. */
  private static Method copyOf(ClassSpec builder, TypeRef type) {
    Method.Builder out = J.method("copy").returns(type).body(J.var("copy", "new @T0()", type));
    for (Component field : builder.fields()) {
      if (!field.mods().isStatic()) {
        out.body(J.expr("copy.@N0 = this.@N0", field.name()));
      }
    }
    return out.body(J.ret("copy")).build();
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
   * The default initializer for a builder's storage field: "" for String, 0 for numeric, the zero
   * constant for a plain enum, null for others.
   */
  private static RawExpr defaultFor(Field f) {
    boolean repeated = f.label() == FieldLabel.REPEATED;
    return switch (f.shape()) {
      // A singular well-known type is a message field: presence-tracked, null when absent.
      case FieldShape.Wkt _ -> repeated ? J.raw("new @T0<>()", TypeRefs.ARRAY_LIST) : J.raw("null");
      case FieldShape.Scalar(ProtoScalar proto, var _) -> {
        if (f.isNullable()) {
          // Optional scalar: null default, not a boxed 0.
          yield J.raw("null");
        }
        if (repeated) {
          // Mutable default: callers get a fresh ArrayList, never an immutable List.of().
          yield J.raw("new @T0<>()", TypeRefs.ARRAY_LIST);
        }
        yield zero(proto);
      }
      // A singular message is presence-tracked, so its default is null. A repeated one gets a
      // mutable list.
      case FieldShape.Message _ ->
          repeated ? J.raw("new @T0<>()", TypeRefs.ARRAY_LIST) : J.raw("null");
      case FieldShape.Enum _ -> {
        if (repeated) {
          yield J.raw("new @T0<>()", TypeRefs.ARRAY_LIST);
        }
        yield f.isNullable() ? J.raw("null") : EnumCodec.zero(f);
      }
      // Map field: empty mutable map default.
      case FieldShape.Map _ -> J.raw("new @T0<>()", TypeRefs.HASH_MAP);
    };
  }

  private static RawExpr zero(ProtoScalar proto) {
    return switch (proto) {
      case STRING -> J.raw("@S0", "");
      case BYTES -> J.raw("@T0.empty()", TypeRefs.BYTES);
      case BOOL -> J.raw("false");
      case FLOAT -> J.raw("0.0f");
      case DOUBLE -> J.raw("0.0");
      case INT32, UINT32, SINT32, FIXED32, SFIXED32, INT64, UINT64, SINT64, FIXED64, SFIXED64 ->
          J.raw("0");
    };
  }

  /**
   * The proto3 default of a oneof member as its boxed type takes it, or {@code null} when its type
   * has none: a message, a well-known type or a string read as another type.
   */
  static @Nullable RawExpr zero(Field member) {
    return switch (member.shape()) {
      case FieldShape.Scalar(ProtoScalar proto, String format) when format == null ->
          TypeRefs.boxed(member.type()).fqn().equals("java.lang.Long") ? J.raw("0L") : zero(proto);
      case FieldShape.Enum _ -> EnumCodec.zero(member);
      default -> null;
    };
  }

  /**
   * Keeps a component out of the JSON. A component whose name is also the JSON name of a field is
   * not ignored but {@linkplain #writeOnly write-only}.
   */
  private static Annotation hiddenFromJson(String component, Set<String> jsonNames) {
    return jsonNames.contains(component) ? writeOnly(component) : JSON_IGNORE;
  }

  /**
   * Gives a component a JSON name no field can have, and leaves it out when writing. Since Jackson
   * 3.2, {@code @JsonIgnore} on a component also ignores a creator parameter whose JSON name is the
   * component's own name, whatever name the component is given.
   */
  static Annotation writeOnly(String component) {
    return J.annotation(
        TypeRef.of("com.fasterxml.jackson.annotation.JsonProperty"),
        J.arg("value", component + "$"),
        J.arg(
            "access",
            J.constRef(
                TypeRef.of("com.fasterxml.jackson.annotation.JsonProperty.Access"), "WRITE_ONLY")));
  }

  /**
   * What keeps Jackson from writing the method {@code name}, if it would take it for a getter. To
   * ignore it would also ignore a property of the name that Jackson makes of it.
   */
  static List<Annotation> notAGetter(String name) {
    return name.startsWith("get") || name.startsWith("is") ? List.of(writeOnly(name)) : List.of();
  }

  /** The JSON names of a record's properties, those of views and inline members included. */
  private static Set<String> jsonNames(Message m) {
    Set<String> names = new HashSet<>();
    CompositeJsonSourceMapping.addNames(m, new HashSet<>(), names);
    names.addAll(InlineJson.properties(m));
    return names;
  }

  /**
   * Fails generation when a field, a flattened one included, has the JSON name {@code jsonExtras}:
   * Jackson leaves a property named like the any-getter's component out of the JSON, so the field's
   * value would be lost without a word.
   */
  private static void requireFreeExtrasProperty(Message m, String sourceName) {
    if (jsonNames(m).contains("jsonExtras")) {
      throw new IllegalArgumentException(
          sourceName
              + ": message "
              + m.name()
              + ": a field has the JSON name \"jsonExtras\", which Jackson would leave out of the"
              + " JSON because the record's jsonExtras component holds the unknown properties; give"
              + " it another name with recordbuf.json_name (recordbuf.json_oneof for a oneof)");
    }
  }

  /**
   * The statements that drop the number the carrier keeps for an enum field, when the field has a
   * value: the number would be written after the value and win. For a oneof any member counts.
   *
   * @param isMember whether this is for the record of a member of a sealed message, which has the
   *     member set
   */
  private static List<Element> supersededEnumNumbers(Message m, boolean isMember) {
    List<Element> out = new ArrayList<>();
    for (Field f : m.fields()) {
      if (isSingularEnum(f)) {
        if (f.facts().closedEnum()) {
          continue; // The number is no value of the field, so it does not compete with one.
        }
        out.add(
            J.ifThen(f.isNullable() ? "@N0 != null" : "@N0.getNumber() != 0", f.javaName())
                .body(J.expr("unknownFields = unknownFields.withoutVarints(@L0)", f.number()))
                .build());
      } else if (Unrecognized.isEnumMap(f)) {
        out.add(Unrecognized.superseded(f));
      }
    }
    for (Oneof o : m.oneofs()) {
      List<Field> open = enumMembers(o).stream().filter(f -> !f.facts().closedEnum()).toList();
      if (open.isEmpty()) {
        continue;
      }
      if (SealedSourceMapping.isSealedBy(m, o)) {
        if (isMember) {
          out.add(J.expr("unknownFields = unknownFields.withoutVarints(@E0)", numbers(open)));
        }
      } else {
        out.add(
            J.ifThen("@N0 != null", o.componentName())
                .body(J.expr("unknownFields = unknownFields.withoutVarints(@E0)", numbers(open)))
                .build());
      }
    }
    return out;
  }

  private static boolean isSingularEnum(Field f) {
    return f.shape() instanceof FieldShape.Enum && !f.isRepeated();
  }

  private static List<Field> enumMembers(Oneof o) {
    return o.members().stream().filter(RecordSourceMapping::isSingularEnum).toList();
  }

  /** The numbers of {@code fields}, as an argument list. */
  private static RawExpr numbers(List<Field> fields) {
    RawExpr all = J.raw("@L0", fields.getFirst().number());
    for (Field f : fields.subList(1, fields.size())) {
      all = J.raw("@E0, @L1", all, f.number());
    }
    return all;
  }

  /** The simple name of the record nested in a message for its map field {@code f}. */
  public static String mapEntryName(Field f) {
    return JavaNames.cap(JavaNames.camel(f.name())) + "Entry";
  }

  /**
   * Emit a map entry record for a MAP field. The entry has two components: {@code key} and {@code
   * value} (the key and value types of the field's {@code Map<K, V>}). With a codec, the entry's
   * body contains a nested {@code <Entry>Codec} class via {@link
   * MapEntryCodecSourceMapping#emitEntryCodec}.
   */
  private static RecordSpec mapEntryRecord(TypeRef.Named recordRef, Field f, boolean withCodec) {
    String entryName = mapEntryName(f);

    TypeRef keyTypeRef = f.mapKeyType();
    TypeRef valueTypeRef = f.mapValueType();

    var entryRef = recordRef.sub(entryName);
    var entry =
        J.record(entryRef)
            .javadoc(J.doc("Record for the @S0 map entry.", entryName))
            .public_()
            .component(J.component(keyTypeRef, "key").build())
            .component(J.component(valueTypeRef, "value").build());
    if (withCodec) {
      entry.nested(MapEntryCodecSourceMapping.emitEntryCodec(entryRef, f));
    }
    return entry.build();
  }
}
