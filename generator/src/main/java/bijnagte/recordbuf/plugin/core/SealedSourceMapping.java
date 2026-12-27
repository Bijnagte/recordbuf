package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.InterfaceSpec;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Param;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.Type;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.SealedMessages;
import bijnagte.recordbuf.plugin.model.Sealing;
import bijnagte.recordbuf.plugin.model.Sealing.Variant;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The Java of a message with {@code recordbuf.sealed}: the sealed interface and its records.
 *
 * <p>The interface has everything the record of the message would have. The accessors of the
 * components are abstract, and the other methods are default methods over them, so what reads the
 * message (its codec, {@code Interop}, the format bridges) is the same as for a record. What makes
 * one calls {@link #construct}, which leaves the choice of the record to one factory.
 *
 * <p>A variant holds its member as one component, as a composite holds a view, and exposes the
 * fields of the member as accessors and builder setters of its own.
 */
final class SealedSourceMapping {

  private static final String FACTORY = "newVariant";

  /** On the method that writes the fields of the member that is set. */
  private static final Annotation FIELDS = J.annotation(TypeRefs.INLINE_ONEOF_FIELDS);

  private SealedSourceMapping() {}

  // --- what the writers of the message's own code ask ---

  /** Whether the oneof seals {@code m}. */
  static boolean isSealedBy(Message m, Oneof oneof) {
    return m.sealing() != null && m.sealing().oneof().iface().equals(oneof.iface());
  }

  /**
   * A component of {@code m} as the methods of its type read it: by name in a record, through the
   * accessor in an interface.
   */
  static RawExpr read(Message m, String component) {
    return J.raw(m.sealed() == null ? "@N0" : "@N0()", component);
  }

  /** The expression that makes a value of {@code m} from the arguments of its record. */
  static RawExpr construct(Message m, List<? extends Formattable> args) {
    return m.sealed() == null
        ? J.raw("new @T0(@E1)", m.type(), J.commaList(args))
        : J.raw("@T0.@N1(@E2)", m.type(), FACTORY, J.commaList(args));
  }

  /** Adds the names that the records of a sealed message have beside those of the message. */
  static void addVariantNames(Message m, Set<String> javaNames) {
    if (m.sealing() == null) {
      return;
    }
    for (Variant variant : m.sealing().variants()) {
      if (variant.member() != null) {
        javaNames.add(variant.accessor());
      }
      if (variant.message() != null) {
        javaNames.addAll(SealedMessages.leaves(variant.message()).keySet());
      }
    }
  }

  /** The type of the value that {@code oneof} has when {@code member} is set. */
  private static TypeRef caseType(Oneof oneof, Field member) {
    return oneof.isIdentity(member)
        ? member.type()
        : oneof.iface().sub(Oneof.valueRecordName(member));
  }

  /** The value of {@code oneof} that holds {@code value} for {@code member}. */
  private static RawExpr caseOf(Oneof oneof, Field member, RawExpr value) {
    return oneof.isIdentity(member) ? value : J.raw("new @T0(@E1)", caseType(oneof, member), value);
  }

  // --- the types ---

  /**
   * The interface and the records of {@code m}.
   *
   * @param whole the record that {@code m} would have
   */
  static List<Type> types(Message m, RecordSpec whole, boolean jackson, boolean micronautSerde) {
    boolean serde = jackson && micronautSerde;
    Sealing sealing = Objects.requireNonNull(m.sealing(), m.name());
    List<Type> out = new ArrayList<>();
    out.add(sealedInterface(m, sealing, whole, serde));
    for (Variant variant : sealing.variants()) {
      out.add(record(m, sealing, variant, whole, jackson, serde));
    }
    return out;
  }

  private static InterfaceSpec sealedInterface(
      Message m, Sealing sealing, RecordSpec whole, boolean serde) {
    InterfaceSpec.Builder out =
        J.interfaceType(m.type())
            .public_()
            .sealed_()
            .javadoc(
                GeneratedDocs.type(
                    m.comment(),
                    J.doc(
                        "The @S0 proto message, sealed by its oneof @S1: one record for each"
                            + " member, and one for no known member.",
                        m.name(),
                        sealing.oneof().name())))
            .annotations(whole.annotations().stream().filter(SealedSourceMapping::isJson).toList());
    if (m.deprecated()) {
      out.deprecated();
    }
    if (serde) {
      SealedSerde.typeInfo(sealing).forEach(out::annotation);
    }
    whole.implementsFqns().forEach(out::extend);
    sealing.variants().forEach(variant -> out.permit(variant.type()));
    whole.components().forEach(c -> out.method(plainIf(serde, accessor(m, c))));
    out.method(factory(m, sealing, whole));
    out.method(builderFrom(m));
    for (Method method : whole.methods()) {
      // Serde reads the records only: their creators and getters have the JSON surface.
      if (serde && (method.name().equals("fromJson") || method.annotations().contains(FIELDS))) {
        continue;
      }
      out.method(plainIf(serde, method.mods().isStatic() ? method : asDefault(method)));
    }
    whole.nested().forEach(out::nested);
    return out.build();
  }

  /**
   * The abstract accessor of a component. It carries the JSON annotations that a getter can have,
   * because Jackson reads the interface to find how to read a value of it.
   */
  private static Method accessor(Message m, Component component) {
    TypeRef type =
        m.fields().stream()
            .filter(f -> f.javaName().equals(component.name()))
            .findFirst()
            .map(Field::type)
            .orElse(component.type());
    boolean property =
        !component.name().equals("unknownFields")
            && !component.name().equals(chooser(Objects.requireNonNull(m.sealing())))
            && m.fields().stream()
                .noneMatch(f -> f.javaName().equals(component.name()) && f.flattened() != null);
    Method.Builder out = J.method(component.name()).abstract_().returns(type);
    for (Annotation a : component.annotations()) {
      // Those that the schema adds need only be allowed on a component.
      if (a.equals(Annotation.NULLABLE)
          || a.equals(Annotation.DEPRECATED)
          || (property && isJson(a) && !isNamed(a, "JsonAnySetter"))) {
        out.annotation(a);
      }
    }
    if (!property && component.annotations().stream().anyMatch(SealedSourceMapping::isJson)) {
      out.annotations(RecordSourceMapping.notAGetter(component.name()));
    }
    return out.build();
  }

  /** {@code method} without its JSON annotations when {@code plain}. */
  private static Method plainIf(boolean plain, Method method) {
    if (!plain || method.annotations().stream().noneMatch(SealedSourceMapping::isJson)) {
      return method;
    }
    Method.Builder out =
        J.method(method.name())
            .javadoc(method.javadoc())
            .annotations(method.annotations().stream().filter(a -> !isJson(a)).toList())
            .returns(method.returnType())
            .body(method.body());
    if (method.mods().isAbstract()) {
      out.abstract_();
    } else {
      out.default_().annotations(RecordSourceMapping.notAGetter(method.name()));
    }
    return out.build();
  }

  static boolean isJson(Annotation a) {
    return a.type().fqn().startsWith("com.fasterxml.jackson.")
        || a.type().fqn().startsWith("tools.jackson.");
  }

  private static boolean isNamed(Annotation a, String simpleName) {
    return a.type() instanceof TypeRef.Named named && named.shortName().equals(simpleName);
  }

  private static Method asDefault(Method method) {
    Method.Builder out =
        J.method(method.name())
            .default_()
            .javadoc(method.javadoc())
            .annotations(method.annotations())
            .returns(method.returnType())
            .body(method.body());
    method.params().forEach(out::param);
    method.thrown().forEach(out::thrown);
    return out.build();
  }

  /** The one place that chooses the record of a value. */
  private static Method factory(Message m, Sealing sealing, RecordSpec whole) {
    Oneof oneof = sealing.oneof();
    Method.Builder out =
        J.method(FACTORY)
            .private_()
            .static_()
            .annotation(J.suppressWarnings("NullAway"))
            .returns(m.type());
    whole.components().forEach(c -> out.param(factoryParam(m, c)));
    String chooser = chooser(sealing);
    for (Variant variant : sealing.variants()) {
      Field member = variant.member();
      if (member == null) {
        out.body(
            J.ret(
                "new @T0(@E1)",
                variant.type(),
                J.commaList(arguments(m, sealing, variant, whole, null))));
        continue;
      }
      TypeRef chosen = variant.viaType() == null ? caseType(oneof, member) : variant.viaType();
      RawExpr value =
          J.raw(variant.viaType() != null || oneof.isIdentity(member) ? "v$" : "v$.value()");
      out.body(
          J.ifThen("@N0 instanceof @T1 v$", chooser, chosen)
              .body(
                  J.ret(
                      "new @T0(@E1)",
                      variant.type(),
                      J.commaList(arguments(m, sealing, variant, whole, value))))
              .build());
    }
    return out.build();
  }

  private static Param factoryParam(Message m, Component component) {
    TypeRef type =
        m.fields().stream()
            .filter(f -> f.javaName().equals(component.name()))
            .findFirst()
            .map(Field::type)
            .orElse(component.type());
    return component.annotations().contains(Annotation.NULLABLE)
        ? J.param(type, component.name(), Annotation.NULLABLE)
        : J.param(type, component.name());
  }

  /** The components of the message, with the oneof that seals it before any other oneof. */
  private static List<Component> components(Message m, Sealing sealing, RecordSpec whole) {
    if (sealing.via() != null) {
      return whole.components();
    }
    List<Component> out = new ArrayList<>(whole.components());
    Component own =
        out.stream().filter(c -> c.name().equals(chooser(sealing))).findFirst().orElseThrow();
    out.remove(own);
    out.add(m.fields().size(), own);
    return out;
  }

  /** The component whose value says which variant it is. */
  private static String chooser(Sealing sealing) {
    return sealing.via() == null ? sealing.oneof().componentName() : sealing.via().javaName();
  }

  /**
   * The arguments of a variant's record, read by the names of the components of the message.
   *
   * @param value the member's value or the view's variant, or {@code null} for no known member
   */
  private static List<RawExpr> arguments(
      Message m, Sealing sealing, Variant variant, RecordSpec whole, @Nullable RawExpr value) {
    List<RawExpr> out = new ArrayList<>();
    for (Component c : components(m, sealing, whole)) {
      if (!c.name().equals(chooser(sealing))) {
        out.add(J.raw("@N0", c.name()));
      } else if (value != null) {
        out.add(value);
      } else if (variant.viaType() != null) {
        out.add(J.raw("(@T0) @N1", variant.viaType(), c.name()));
      }
    }
    return out;
  }

  /** The static {@code builder(from)}: a builder of any kind, whatever the kind of the value. */
  private static Method builderFrom(Message m) {
    return J.method("builder")
        .public_()
        .static_()
        .javadoc(
            J.doc(
                "A builder with everything that a value has. Unlike the one of its own @N0, it can"
                    + " change the kind.",
                "toBuilder"))
        .returns(m.type().sub("Builder"))
        .param(m.type(), "from")
        .body(J.ret("new @T0(from)", m.type().sub("Builder")))
        .build();
  }

  // --- a variant ---

  private static RecordSpec record(
      Message m,
      Sealing sealing,
      Variant variant,
      RecordSpec whole,
      boolean jackson,
      boolean serde) {
    Field member = variant.member();
    RecordSpec.Builder out =
        J.record(variant.type())
            .public_()
            .javadoc(
                member == null
                    ? J.doc(
                        "A @T0 whose oneof @S1 has no member that the schema knows.",
                        m.type(),
                        sealing.oneof().name())
                    : J.doc(
                        "A @T0 whose oneof @S1 is @S2.",
                        m.type(),
                        sealing.oneof().name(),
                        member.name()))
            .annotations(whole.annotations())
            .implement(m.type());
    if (member != null && member.deprecated() && !m.deprecated()) {
      out.deprecated();
    }
    if (variant.message() != null) {
      ViewSourceMapping.implementedInterfaces(variant.message()).forEach(out::implement);
    }
    for (Component c : components(m, sealing, whole)) {
      Component component = component(sealing, variant, c, jackson, serde);
      if (component != null) {
        out.component(component);
      }
    }
    out.constructor(
        RecordSourceMapping.compactConstructor(
            m,
            variant.type(),
            sealing.via() == null && member != null ? variant.accessor() : null,
            jackson));
    ClassSpec builder = builder(m, sealing, variant, whole);
    TypeRef.Named builderType = variant.type().sub("Builder");
    List<Method> methods = new ArrayList<>();
    methods.add(
        J.method("builder")
            .public_()
            .static_()
            .javadoc(J.doc("A builder of a fresh @T0.", variant.type()))
            .returns(builderType)
            .body(J.ret("new @T0()", builderType))
            .build());
    out.nested(builder);
    methods.add(
        J.method("toBuilder")
            .override()
            .public_()
            .returns(builderType)
            .body(J.ret("new @T0(this)", builderType))
            .build());
    if (sealing.via() == null) {
      methods.add(kind(sealing.oneof(), variant, jackson));
    } else if (member != null) {
      methods.add(memberOfView(sealing, variant, member, jackson));
    }
    if (variant.message() != null) {
      ViewSourceMapping.memberMethods(
              variant.message(),
              sealing.via() == null
                  ? J.raw("@N0", variant.accessor())
                  : J.raw("@N0()", variant.accessor()),
              jackson && !serde)
          .forEach(methods::add);
    }
    if (serde) {
      SealedSerde.withJson(m, sealing, variant, whole, methods).forEach(out::method);
      return out.build();
    }
    whole.methods().stream()
        .filter(method -> method.name().equals("fromJson"))
        .forEach(method -> methods.add(creator(m, variant, method)));
    methods.forEach(out::method);
    return out.build();
  }

  /** The component of a variant for the component {@code c} of the message, if it has one. */
  private static @Nullable Component component(
      Sealing sealing, Variant variant, Component c, boolean jackson, boolean serde) {
    if (!c.name().equals(chooser(sealing))) {
      return c;
    }
    if (variant.viaType() != null) {
      return J.component(variant.viaType(), c.name()).annotations(c.annotations()).build();
    }
    Field member = variant.member();
    if (member == null) {
      return null;
    }
    var out = J.component(TypeRefs.boxed(member.type()), variant.accessor());
    if (serde && variant.message() == null) {
      out.annotations(JacksonLeafSurface.leafAnnotations(member, true));
    } else if (serde) {
      out.annotation(RecordSourceMapping.JSON_IGNORE);
    } else if (jackson) {
      // The methods of the interface write it.
      out.annotation(RecordSourceMapping.writeOnly(variant.accessor()));
    }
    if (member.deprecated()) {
      out.deprecated();
    }
    return out.annotations(RecordSourceMapping.constraintAnnotations(member)).build();
  }

  /** The oneof's accessor, which the interface declares. */
  private static Method kind(Oneof oneof, Variant variant, boolean jackson) {
    Method.Builder out = J.method(oneof.componentName()).override().public_();
    if (jackson) {
      out.annotations(RecordSourceMapping.notAGetter(oneof.componentName()));
    }
    Field member = variant.member();
    if (member == null) {
      out.annotation(Annotation.NULLABLE);
    }
    return out.returns(oneof.iface())
        .body(
            member == null
                ? J.ret("null")
                : J.ret("@E0", caseOf(oneof, member, J.raw("@N0", variant.accessor()))))
        .build();
  }

  /** The accessor of the member of a view that the record holds as a variant. */
  private static Method memberOfView(
      Sealing sealing, Variant variant, Field member, boolean jackson) {
    return J.method(variant.accessor())
        .public_()
        .annotations(jackson ? RecordSourceMapping.notAGetter(variant.accessor()) : List.of())
        .returns(TypeRefs.boxed(member.type()))
        .body(
            J.ret(
                "@N0.@N1()", Objects.requireNonNull(sealing.via()).javaName(), variant.accessor()))
        .build();
  }

  /** The JSON creator of a variant: that of the message, when it gives this variant. */
  private static Method creator(Message m, Variant variant, Method whole) {
    Method.Builder out =
        J.method(whole.name())
            .public_()
            .static_()
            .javadoc(
                J.doc("The JSON creator: that of @T0, when the JSON is of this record.", m.type()))
            .annotations(whole.annotations())
            .returns(variant.type());
    whole.params().forEach(out::param);
    List<RawExpr> args = whole.params().stream().map(p -> J.raw("@N0", p.name())).toList();
    return out.body(
            J.ret(
                "@T0.require(@T1.class, @T2.@N3(@E4))",
                TypeRefs.INLINE_ONEOF,
                variant.type(),
                m.type(),
                whole.name(),
                J.commaList(args)))
        .build();
  }

  // --- the builder of a variant ---

  /**
   * The builder of a variant. It extends the message's, whose setters it returns itself from, and
   * keeps the member apart until {@code build()}.
   */
  private static ClassSpec builder(Message m, Sealing sealing, Variant variant, RecordSpec whole) {
    TypeRef.Named type = variant.type().sub("Builder");
    TypeRef.Named parent = m.type().sub("Builder");
    Oneof oneof = sealing.oneof();
    String kind = oneof.componentName();
    Field member = variant.member();
    Message message = variant.message();
    ClassSpec.Builder out =
        J.classType(type)
            .javadoc(J.doc("Fluent, value-only builder for the @T0 record.", variant.type()))
            .public_()
            .static_()
            .final_()
            .extend(parent);
    String value = variant.accessor();
    String sub = value + "Builder";
    var fresh = J.constructor().private_();
    var copy = J.constructor().private_().param(variant.type(), "x").body(J.expr("super(x)"));
    if (message != null && !hasFields(variant)) {
      fresh.body(
          J.expr(
              "super.@N0(@E1)",
              kind,
              caseOf(
                  oneof,
                  Objects.requireNonNull(member),
                  J.raw("@T0.builder().build()", message.type()))));
    } else if (message != null) {
      TypeRef.Named memberBuilder = message.type().sub("Builder");
      out.field(J.field(message.type(), value).annotation(Annotation.NULLABLE).private_().build());
      out.field(J.field(memberBuilder, sub).annotation(Annotation.NULLABLE).private_().build());
      fresh.body(J.expr("this.@N0 = @T1.builder()", sub, message.type()));
      copy.body(J.expr("this.@N0 = x.@N0()", value));
    } else if (member != null) {
      RawExpr empty = RecordSourceMapping.zero(member);
      if (empty != null) {
        fresh.body(J.expr("super.@N0(@E1)", kind, caseOf(oneof, member, empty)));
      }
    }
    out.field(J.field(TypeRef.Primitive.BOOLEAN, changed(variant)).private_().build());
    out.constructor(fresh.build());
    out.constructor(copy.build());

    ClassSpec builder =
        whole.nested().stream()
            .filter(ClassSpec.class::isInstance)
            .map(ClassSpec.class::cast)
            .filter(c -> c.name().equals(parent))
            .findFirst()
            .orElseThrow();
    for (Method setter : builder.methods()) {
      if (setter.returnType().equals(parent)
          && !setter.name().equals(kind)
          && setter.params().size() == 1) {
        out.method(setter(setter, type, sealing, variant));
      }
    }
    if (member != null) {
      out.method(memberSetter(type, oneof, member, variant));
    }
    if (message != null && hasFields(variant)) {
      ViewSourceMapping.memberSetters(message, sub, value, type).forEach(out::method);
      out.method(
          J.method(sub)
              .private_()
              .returns(message.type().sub("Builder"))
              .body(
                  J.ifThen("@N0 == null", sub)
                      .body(
                          J.expr(
                              // The builder of a sealed member's own record could not change its
                              // kind.
                              message.sealed() == null
                                  ? "@N0 = @N1 == null ? @T2.builder() : @N1.toBuilder()"
                                  : "@N0 = @N1 == null ? @T2.builder() : @T2.builder(@N1)",
                              sub,
                              value,
                              message.type()))
                      .build(),
                  J.ret("@N0", sub))
              .build());
    }
    out.method(changeKind(parent, oneof, variant));
    out.method(build(sealing, variant));
    return out.build();
  }

  /** Whether the variant's builder keeps the member apart, to set its fields. */
  private static boolean hasFields(Variant variant) {
    Message message = variant.message();
    return message != null && (!message.fields().isEmpty() || !message.oneofs().isEmpty());
  }

  /** A setter of the message's builder, returning this one. */
  private static Method setter(Method setter, TypeRef type, Sealing sealing, Variant variant) {
    Param param = setter.params().getFirst();
    Method.Builder out =
        J.method(setter.name())
            .override()
            .public_()
            .returns(type)
            .param(param)
            .body(J.expr("super.@N0(@N1)", setter.name(), param.name()));
    if (setter.annotations().contains(Annotation.DEPRECATED)) {
      out.annotation(Annotation.DEPRECATED);
    }
    if (sealing.via() != null
        && setter.name().equals(sealing.via().javaName())
        && hasFields(variant)) {
      // The view brings its member, which replaces what was set of it before.
      Oneof oneof = sealing.oneof();
      Field member = Objects.requireNonNull(variant.member());
      out.body(
          J.expr(
              oneof.isIdentity(member)
                  ? "this.@N0 = @N1 != null && @N1.@N2() instanceof @T3 v$ ? v$ : null"
                  : "this.@N0 = @N1 != null && @N1.@N2() instanceof @T3 v$ ? v$.value() : null",
              variant.accessor(),
              param.name(),
              oneof.componentName(),
              caseType(oneof, member)),
          J.expr("this.@N0 = null", variant.accessor() + "Builder"));
    }
    return out.body(J.ret("this")).build();
  }

  private static Method memberSetter(TypeRef type, Oneof oneof, Field member, Variant variant) {
    String name = variant.accessor();
    Method.Builder out =
        J.method(name)
            .public_()
            .returns(type)
            .param(TypeRefs.boxed(member.type()), name)
            .body(
                J.expr(
                    "super.@N0(@E1)",
                    oneof.componentName(),
                    caseOf(oneof, member, J.raw("@N0", name))));
    if (hasFields(variant)) {
      out.body(J.expr("this.@N0 = @N0", name), J.expr("this.@N0 = null", name + "Builder"));
    }
    if (member.deprecated()) {
      out.annotation(Annotation.DEPRECATED);
    }
    return out.body(J.ret("this")).build();
  }

  /** The field of a variant's builder that says that another builder took over. */
  private static String changed(Variant variant) {
    return variant.member() == null ? "replaced" : variant.accessor() + "Replaced";
  }

  private static Element requireUnchanged(Variant variant) {
    return J.ifThen("@N0", changed(variant))
        .body(
            J.throwing(
                "new @T0(@S1)",
                TypeRef.of("java.lang.IllegalStateException"),
                "the kind was changed; go on with the builder that this returned"))
        .build();
  }

  private static Method changeKind(TypeRef parent, Oneof oneof, Variant variant) {
    String kind = oneof.componentName();
    Method.Builder out =
        J.method(kind)
            .override()
            .public_()
            .javadoc(
                J.doc(
                    "Changes the kind. Go on with the builder that this returns: this one can only"
                        + " build a @T0.",
                    variant.type()))
            .returns(parent)
            .param(J.param(oneof.iface(), kind, Annotation.NULLABLE))
            .body(
                requireUnchanged(variant),
                J.expr("super.@N0(@N0)", kind),
                J.expr("@N0 = true", changed(variant)));
    return out.body(J.ret("copy()")).build();
  }

  private static Method build(Sealing sealing, Variant variant) {
    Method.Builder out =
        J.method("build")
            .override()
            .public_()
            .javadoc(J.doc("Builds a @T0 record.", variant.type()))
            .returns(variant.type());
    out.body(requireUnchanged(variant));
    Oneof oneof = sealing.oneof();
    Field member = variant.member();
    if (hasFields(variant) && member != null) {
      String sub = variant.accessor() + "Builder";
      out.body(
          J.ifThen("@N0 != null", sub)
              .body(
                  J.expr(
                      "super.@N0(@E1)",
                      oneof.componentName(),
                      caseOf(oneof, member, J.raw("@N0.build()", sub))))
              .build());
    }
    return out.body(
            J.ifThen("super.build() instanceof @T0 built", variant.type())
                .body(J.ret("built"))
                .build(),
            J.throwing(
                "new @T0(@S1)",
                TypeRef.of("java.lang.IllegalStateException"),
                member == null
                    ? "a member of "
                        + oneof.name()
                        + " is set, so this is no "
                        + variant.type().shortName()
                    : "no "
                        + member.name()
                        + " is set, so this is no "
                        + variant.type().shortName()))
        .build();
  }
}
