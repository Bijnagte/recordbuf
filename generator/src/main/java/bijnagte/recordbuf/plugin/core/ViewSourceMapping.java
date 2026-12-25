package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.InterfaceSpec;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Param;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FlattenedView;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ViewNames;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Maps the view facts {@link bijnagte.recordbuf.plugin.model.Views} records on the model to Java:
 * the view interface of each view, and the view surface of a record (its view {@code implements},
 * its flat accessors and its {@code to<View>()} methods), and the view surface of its builder (a
 * lazy sub-builder and flat leaf setters per flattened view). A message that is no view and
 * flattens no field gets none of it, so its output is unchanged.
 *
 * <p>A view's <em>leaves</em> are the accessors its record exposes: its own fields, the leaves of
 * every view it flattens, transitively, and its oneof holders. A leaf reached through a view field
 * without {@code not_null} returns null when that view is absent, so it is {@code @Nullable} and
 * boxed. A field leaf's {@code field_java_annotation} values are on its record component, and also
 * on its view interface method and on every composite's flat accessor of it.
 */
public final class ViewSourceMapping {

  private ViewSourceMapping() {}

  /**
   * The view interface of {@code view}: an abstract accessor for each of its own fields and oneofs
   * (the type and nullability of the record component), the leaves of each view it flattens as a
   * nullable field, {@code to<View>()}, and an {@code extends} of the interface of each view it
   * requires.
   *
   * @param view a message with a {@link Message#viewInterface()}
   */
  public static InterfaceSpec viewInterface(Message view) {
    TypeRef.Named ifaceRef = Objects.requireNonNull(view.viewInterface(), view.name());
    InterfaceSpec.Builder iface =
        J.interfaceType(ifaceRef)
            .public_()
            .javadoc(
                J.doc(
                    "The view interface of the @S0 proto message, implemented by its record and by"
                        + " every message that flattens it as a not_null field.",
                    view.name()));
    for (Field f : view.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened != null && flattened.required()) {
        iface.extend(flattened.viewInterface());
      }
    }
    for (Field f : view.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened == null) {
        iface.method(abstractAccessor(ownLeaf(f)));
      } else if (!flattened.required()) {
        leaves(flattened.view()).forEach(leaf -> iface.method(abstractAccessor(leaf.nullable())));
      }
    }
    for (Oneof oneof : view.oneofs()) {
      iface.method(abstractAccessor(oneofLeaf(oneof)));
    }
    return iface
        .method(
            J.method(ViewNames.toView(view))
                .javadoc(
                    J.doc(
                        "This value as a @T0 record: the record itself, or the component of a"
                            + " message that flattens it.",
                        view.type()))
                .abstract_()
                .returns(view.type())
                .build())
        .build();
  }

  /**
   * The view interfaces {@code m}'s record implements: its own view interface when it is a view
   * (which extends those of the views it requires), else the interface of each view it flattens as
   * a {@code not_null} field. Empty when it is neither.
   */
  static List<TypeRef> implementedInterfaces(Message m) {
    if (m.viewInterface() != null) {
      return List.of(m.viewInterface());
    }
    List<TypeRef> out = new ArrayList<>();
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened != null && flattened.required()) {
        out.add(flattened.viewInterface());
      }
    }
    return List.copyOf(out);
  }

  /**
   * The view methods of {@code m}'s record: a delegating flat accessor for each leaf of each view
   * it flattens (KTD3), its own {@code to<View>()} returning itself when it is a view, and the
   * {@code to<View>()} of each view it reaches through {@code not_null} fields only, returning the
   * component. Empty for a message that is no view and flattens no field. With {@code jackson}, a
   * field leaf's accessor is its JSON property and carries the leaf's Jackson annotations (R16).
   */
  static List<Method> viewMethods(Message m, boolean jackson, boolean micronautSerde) {
    boolean isView = m.viewInterface() != null;
    List<Method> out = new ArrayList<>();
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened == null) {
        continue;
      }
      // A view's own interface declares every leaf below it; otherwise only a required view's
      // interface is implemented.
      boolean overrides = isView || flattened.required();
      for (Leaf leaf : leaves(flattened.view())) {
        Field leafField = leaf.field();
        List<Annotation> json =
            jackson && leafField != null
                ? JacksonLeafSurface.leafAnnotations(leafField, micronautSerde)
                : List.of();
        out.add(flatAccessor(f.javaName(), flattened.required(), leaf, overrides, json));
      }
    }
    if (isView) {
      out.add(toView(m, J.ret("this")));
      out.add(toKey(m, jackson));
    }
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened != null && flattened.required()) {
        out.add(toView(flattened.view(), J.ret("@N0", f.javaName())));
        addRequiredToViews(flattened.view(), f.javaName(), out);
      }
    }
    return out;
  }

  /**
   * The {@code toKey()} of the view {@code view}, which every view gets: the same value with empty
   * carriers, in it and in each view it flattens, so a decoded id equals the key a batch loader
   * maps (KTD9). It returns {@code this} when there is nothing to drop. Each flattened view's key
   * is bound to a local once; since {@code toKey()} returns {@code this} exactly when its view is
   * clean, an identity test tells whether the view changed.
   */
  private static Method toKey(Message view, boolean jackson) {
    List<Element> keys = new ArrayList<>();
    List<RawExpr> clean = new ArrayList<>();
    clean.add(J.raw("unknownFields.isEmpty()"));
    if (jackson) {
      clean.add(J.raw("(jsonExtras == null || jsonExtras.isEmpty())"));
    }
    List<RawExpr> args = new ArrayList<>();
    for (Field f : view.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened == null) {
        args.add(J.raw("@N0", f.javaName()));
        continue;
      }
      // Proto names cannot contain '$', so the local collides with no component.
      String key = f.javaName() + "$key";
      TypeRef.Named type = flattened.view().type();
      keys.add(
          flattened.required()
              ? J.local(type, key, "@N0.@N1()", f.javaName(), ViewNames.TO_KEY)
              : J.local(
                  type, key, "@N0 == null ? null : @N0.@N1()", f.javaName(), ViewNames.TO_KEY));
      clean.add(J.raw("@N0 == @N1", key, f.javaName()));
      args.add(J.raw("@N0", key));
    }
    for (Oneof oneof : view.oneofs()) {
      args.add(J.raw("@N0", oneof.componentName()));
    }
    if (jackson) {
      args.add(J.raw("null"));
    }
    args.add(J.raw("@T0.empty()", TypeRefs.UNKNOWN_FIELDS));
    RawExpr condition = clean.getFirst();
    for (RawExpr next : clean.subList(1, clean.size())) {
      condition = J.raw("@E0 && @E1", condition, next);
    }
    List<Element> body = new ArrayList<>(keys);
    body.add(J.ifThen(condition).body(J.ret("this")).build());
    body.add(J.ret("new @T0(@E1)", view.type(), J.commaList(args)));
    Method.Builder method =
        J.method(ViewNames.TO_KEY)
            .javadoc(
                J.doc(
                    "Returns the same value without unknown fields or JSON extras, for use as a map"
                        + " or loader key (an entity id, for example); returns this when both are"
                        + " empty."));
    if (!keys.isEmpty()) {
      // The identity test is deliberate: a view's toKey() returns this exactly when it is clean.
      method.annotation(J.suppressWarnings("ReferenceEquality"));
    }
    return method.public_().returns(view.type()).body(body).build();
  }

  /**
   * Adds the {@code to<View>()} of each view {@code view} requires, transitively, delegating to
   * {@code component}'s own {@code to<View>()}.
   */
  private static void addRequiredToViews(Message view, String component, List<Method> out) {
    for (Field f : view.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened != null && flattened.required()) {
        String method = ViewNames.toView(flattened.view());
        out.add(toView(flattened.view(), J.ret("@N0.@N1()", component, method)));
        addRequiredToViews(flattened.view(), component, out);
      }
    }
  }

  /**
   * The storage of the lazy sub-builder of the view {@code f} flattens (KTD5): null until a leaf
   * setter edits the view.
   */
  static Component subBuilderField(Field f) {
    return J.field(subBuilderType(f), ViewNames.subBuilder(f))
        .annotation(Annotation.NULLABLE)
        .private_()
        .build();
  }

  /**
   * The private accessor of the sub-builder of the view {@code f} flattens, which creates it on
   * first use from the view set so far, else from the view's empty builder.
   */
  static Method subBuilderAccessor(Field f) {
    String sub = ViewNames.subBuilder(f);
    TypeRef.Named view = Objects.requireNonNull(f.flattened(), f.name()).view().type();
    return J.method(sub)
        .private_()
        .returns(subBuilderType(f))
        .body(
            J.ifThen("@N0 == null", sub)
                .body(
                    J.expr(
                        "@N0 = @N1 == null ? @T2.builder() : @N1.toBuilder()",
                        sub,
                        f.javaName(),
                        view))
                .build(),
            J.ret("@N0", sub))
        .build();
  }

  /**
   * A flat setter on the composite's builder for each leaf of the view {@code f} flattens (R13): it
   * sets the leaf on that view's sub-builder through the view builder's own setter of the same
   * name, which for a leaf of a nested view is itself a flat setter (R31).
   */
  static List<Method> leafSetters(Field f, TypeRef builderType, boolean jackson) {
    FlattenedView flattened = Objects.requireNonNull(f.flattened(), f.name());
    List<Method> out = new ArrayList<>();
    for (BuilderLeaf builderLeaf : builderLeaves(flattened.view())) {
      Param leaf = builderLeaf.param();
      Method.Builder setter =
          J.method(leaf.name())
              .javadoc(
                  J.doc(
                      "Sets @N0 on the @N1 view: on a copy of the view set so far, else on a new"
                          + " one.",
                      leaf.name(),
                      f.javaName()))
              .public_()
              .returns(builderType)
              .param(leaf);
      if (jackson && builderLeaf.discriminator() != null) {
        // The JSON of a member the schema does not have is with the composite's extras.
        setter.body(
            J.expr(
                "@T0.viewMemberSet(this.jsonExtras, this.@N1, @S2)",
                TypeRefs.UNKNOWNS,
                f.javaName(),
                builderLeaf.discriminator()));
      }
      setter.body(J.expr("@N0().@N1(@N1)", ViewNames.subBuilder(f), leaf.name()), J.ret("this"));
      if (builderLeaf.deprecated()) {
        setter.annotation(Annotation.DEPRECATED);
      }
      out.add(setter.build());
    }
    return out;
  }

  /** Whether {@code f} flattens a view that has a oneof, itself or in a view it flattens. */
  static boolean hasOneof(Field f) {
    FlattenedView flattened = f.flattened();
    return flattened != null
        && builderLeaves(flattened.view()).stream().anyMatch(leaf -> leaf.discriminator() != null);
  }

  /**
   * A leaf of a view as its builder's setter takes it, with the JSON discriminator when it is a
   * oneof.
   */
  private record BuilderLeaf(Param param, boolean deprecated, @Nullable String discriminator) {}

  /**
   * The leaves of {@code view} as its builder's setter parameters, in {@link #leaves} order: each
   * own field's and oneof's setter parameter, and the leaves of each view it flattens as that
   * view's builder takes them.
   */
  private static List<BuilderLeaf> builderLeaves(Message view) {
    List<BuilderLeaf> out = new ArrayList<>();
    for (Field f : view.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened == null) {
        out.add(new BuilderLeaf(RecordSourceMapping.setterParam(f), f.deprecated(), null));
      } else {
        out.addAll(builderLeaves(flattened.view()));
      }
    }
    for (Oneof oneof : view.oneofs()) {
      Param param = J.param(oneof.iface(), oneof.componentName(), Annotation.NULLABLE);
      out.add(new BuilderLeaf(param, false, oneof.jsonProperty()));
    }
    return out;
  }

  private static TypeRef subBuilderType(Field f) {
    return Objects.requireNonNull(f.flattened(), f.name()).view().type().sub("Builder");
  }

  /**
   * One accessor of a view's record: its name, its return type, whether it may be null, and the
   * view's field it reads ({@code null} for a oneof holder).
   */
  private record Leaf(String name, TypeRef type, boolean isNullable, @Nullable Field field) {

    /** The leaf reached through a nullable view: {@code @Nullable}, boxed when primitive. */
    Leaf nullable() {
      return new Leaf(name, TypeRefs.boxed(type), true, field);
    }

    boolean isDeprecated() {
      return field != null && field.deprecated();
    }

    /**
     * The field's {@code field_java_annotation} values, which its view interface method and every
     * composite's flat accessor carry too, after the generated annotations; none for a oneof.
     */
    List<Annotation> fieldAnnotations() {
      return field == null
          ? List.of()
          : RecordSourceMapping.javaAnnotations(field.javaAnnotations());
    }
  }

  /** The leaves of {@code view}, in field order, then its oneofs. */
  private static List<Leaf> leaves(Message view) {
    List<Leaf> out = new ArrayList<>();
    for (Field f : view.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened == null) {
        out.add(ownLeaf(f));
      } else {
        for (Leaf leaf : leaves(flattened.view())) {
          out.add(flattened.required() ? leaf : leaf.nullable());
        }
      }
    }
    for (Oneof oneof : view.oneofs()) {
      out.add(oneofLeaf(oneof));
    }
    return out;
  }

  private static Leaf ownLeaf(Field f) {
    return new Leaf(f.javaName(), f.type(), RecordSourceMapping.isNullableComponent(f), f);
  }

  private static Leaf oneofLeaf(Oneof oneof) {
    return new Leaf(oneof.componentName(), oneof.iface(), true, null);
  }

  private static Method abstractAccessor(Leaf leaf) {
    Method.Builder accessor = J.method(leaf.name()).abstract_().returns(leaf.type());
    if (leaf.isNullable()) {
      accessor.annotation(Annotation.NULLABLE);
    }
    if (leaf.isDeprecated()) {
      accessor.annotation(Annotation.DEPRECATED);
    }
    leaf.fieldAnnotations().forEach(accessor::annotation);
    return accessor.build();
  }

  /**
   * The composite's accessor of {@code leaf}, read through the view component {@code component}: a
   * nullable component is null-guarded and makes the leaf nullable. It carries {@code json}, the
   * leaf's Jackson annotations, then the leaf field's {@code field_java_annotation} values.
   */
  private static Method flatAccessor(
      String component, boolean required, Leaf leaf, boolean overrides, List<Annotation> json) {
    Leaf exposed = required ? leaf : leaf.nullable();
    Method.Builder accessor = J.method(exposed.name());
    if (overrides) {
      accessor.override();
    }
    json.forEach(accessor::annotation);
    if (exposed.isNullable()) {
      accessor.annotation(Annotation.NULLABLE);
    }
    if (leaf.isDeprecated()) {
      accessor.annotation(Annotation.DEPRECATED);
    }
    leaf.fieldAnnotations().forEach(accessor::annotation);
    Element body =
        required
            ? J.ret("@N0.@N1()", component, leaf.name())
            : J.ret("@N0 == null ? null : @N0.@N1()", component, leaf.name());
    return accessor.public_().returns(exposed.type()).body(body).build();
  }

  /** The record's {@code to<View>()} of {@code view}, which implements the view interface's. */
  private static Method toView(Message view, Element body) {
    return J.method(ViewNames.toView(view))
        .override()
        .public_()
        .returns(view.type())
        .body(body)
        .build();
  }
}
