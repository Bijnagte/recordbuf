package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;

/**
 * A record declaration: {@code [mods] record Name(components) [implements ...] { body }}. The
 * components (built with {@link J#component}) render in the header; the body renders its static
 * blocks, constructors, methods and nested types in that order. Legal modifiers are visibility and
 * {@code static}.
 *
 * <pre>{@code
 * J.record(petType).public_()
 *     .component(J.component(TypeRef.STRING, "name").build())
 *     .build();
 * }</pre>
 */
public record RecordSpec(
    Modifiers mods,
    Javadoc javadoc,
    List<Annotation> annotations,
    TypeRef name,
    List<TypeRef> implementsFqns,
    List<Component> components,
    List<StaticBlock> staticBlocks,
    List<Constructor> constructors,
    List<Method> methods,
    List<Type> nested)
    implements Type {
  // The builder seeds the optional fields (javadoc -> empty, every list -> empty); the compact ctor
  // only takes immutable copies of the lists.
  public RecordSpec {
    annotations = List.copyOf(annotations);
    implementsFqns = List.copyOf(implementsFqns);
    components = List.copyOf(components);
    staticBlocks = List.copyOf(staticBlocks);
    constructors = List.copyOf(constructors);
    methods = List.copyOf(methods);
    nested = List.copyOf(nested);
  }

  @Override
  public RecordSpec annotated(Annotation annotation) {
    return new RecordSpec(
        mods,
        javadoc,
        Annotation.prepend(annotation, annotations),
        name,
        implementsFqns,
        components,
        staticBlocks,
        constructors,
        methods,
        nested);
  }

  /** A fresh builder from the declared type's canonical {@link TypeRef}. */
  static Builder named(TypeRef name) {
    return new Builder(name);
  }

  /** An accumulating, ergonomic {@link RecordSpec} builder. */
  public static final class Builder {
    Builder(TypeRef name) {
      this.name = name;
    }

    private final Modifiers.Builder mods = Modifiers.builder();
    private Javadoc javadoc = Javadoc.empty();
    private final List<Annotation> annotations = new ArrayList<>();
    private final TypeRef name;
    private final List<TypeRef> implementsFqns = new ArrayList<>();
    private final List<Component> components = new ArrayList<>();
    private final List<StaticBlock> staticBlocks = new ArrayList<>();
    private final List<Constructor> constructors = new ArrayList<>();
    private final List<Method> methods = new ArrayList<>();
    private final List<Type> nested = new ArrayList<>();

    /** The record's own Javadoc. */
    public Builder javadoc(Javadoc d) {
      this.javadoc = d;
      return this;
    }

    /** Append each annotation in the list; calls accumulate. */
    public Builder annotations(List<Annotation> anns) {
      if (anns != null) {
        annotations.addAll(anns);
      }
      return this;
    }

    /** Append one annotation. */
    public Builder annotation(Annotation a) {
      this.annotations.add(a);
      return this;
    }

    /** Mark the record {@code @Deprecated} (adds the {@link Annotation#DEPRECATED} marker). */
    public Builder deprecated() {
      annotations.add(Annotation.DEPRECATED);
      return this;
    }

    /** Append one {@code implements} type; calls accumulate. */
    public Builder implement(TypeRef ref) {
      this.implementsFqns.add(ref);
      return this;
    }

    /** Append one or more components; calls accumulate. */
    public Builder component(Component... cs) {
      for (Component c : cs) {
        this.components.add(c);
      }
      return this;
    }

    /** Append one or more static blocks; calls accumulate. */
    public Builder staticBlock(StaticBlock... blocks) {
      for (StaticBlock b : blocks) {
        this.staticBlocks.add(b);
      }
      return this;
    }

    /** Append one or more constructors; calls accumulate. */
    public Builder constructor(Constructor... cs) {
      for (Constructor c : cs) {
        this.constructors.add(c);
      }
      return this;
    }

    /** Append one or more methods; calls accumulate. */
    public Builder method(Method... ms) {
      for (Method m : ms) {
        this.methods.add(m);
      }
      return this;
    }

    /** Append one or more nested types; calls accumulate. */
    public Builder nested(Type... ns) {
      for (Type n : ns) {
        this.nested.add(n);
      }
      return this;
    }

    /** Set the {@code public} visibility. */
    public Builder public_() {
      mods.public_();
      return this;
    }

    /** Set the {@code private} visibility. */
    public Builder private_() {
      mods.private_();
      return this;
    }

    /** Set the {@code protected} visibility. */
    public Builder protected_() {
      mods.protected_();
      return this;
    }

    /** Set the visibility dimension directly. */
    public Builder visibility(Modifiers.Visibility v) {
      mods.visibility(v);
      return this;
    }

    /** Set the {@code static} flag. */
    public Builder static_() {
      mods.static_();
      return this;
    }

    /** Construct the {@link RecordSpec}. */
    public RecordSpec build() {
      return new RecordSpec(
          mods.build(),
          javadoc,
          annotations,
          name,
          implementsFqns,
          components,
          staticBlocks,
          constructors,
          methods,
          nested);
    }
  }
}
