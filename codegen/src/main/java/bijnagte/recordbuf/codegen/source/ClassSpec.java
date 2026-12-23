package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;

/**
 * A class declaration: {@code [mods] class Name [extends ...] [implements ...] { body }}. The body
 * renders its fields, static blocks, constructors, methods and nested types in that order. Legal
 * modifiers are visibility, {@code abstract}, {@code static}, {@code final} and {@code sealed}.
 *
 * <pre>{@code
 * J.classType(codecType).public_().static_().final_()
 *     .implement(codecInterface)
 *     .method(encode)
 *     .build();
 * }</pre>
 */
public record ClassSpec(
    Modifiers mods,
    Javadoc javadoc,
    List<Annotation> annotations,
    TypeRef name,
    List<TypeRef> extendsFqns,
    List<TypeRef> implementsFqns,
    List<Component> fields,
    List<StaticBlock> staticBlocks,
    List<Constructor> constructors,
    List<Method> methods,
    List<Type> nested)
    implements Type {
  // The builder seeds the optional fields (javadoc -> empty, every list -> empty); the compact ctor
  // only takes immutable copies of the lists.
  public ClassSpec {
    annotations = List.copyOf(annotations);
    extendsFqns = List.copyOf(extendsFqns);
    implementsFqns = List.copyOf(implementsFqns);
    fields = List.copyOf(fields);
    staticBlocks = List.copyOf(staticBlocks);
    constructors = List.copyOf(constructors);
    methods = List.copyOf(methods);
    nested = List.copyOf(nested);
  }

  @Override
  public ClassSpec annotated(Annotation annotation) {
    return new ClassSpec(
        mods,
        javadoc,
        Annotation.prepend(annotation, annotations),
        name,
        extendsFqns,
        implementsFqns,
        fields,
        staticBlocks,
        constructors,
        methods,
        nested);
  }

  /** A fresh builder from the declared type's canonical {@link TypeRef}. */
  static Builder named(TypeRef name) {
    return new Builder(name);
  }

  /** An accumulating, ergonomic {@link ClassSpec} builder. */
  public static final class Builder {
    Builder(TypeRef name) {
      this.name = name;
    }

    private final Modifiers.Builder mods = Modifiers.builder();
    private Javadoc javadoc = Javadoc.empty();
    private final List<Annotation> annotations = new ArrayList<>();
    private final TypeRef name;
    private final List<TypeRef> extendsFqns = new ArrayList<>();
    private final List<TypeRef> implementsFqns = new ArrayList<>();
    private final List<Component> fields = new ArrayList<>();
    private final List<StaticBlock> staticBlocks = new ArrayList<>();
    private final List<Constructor> constructors = new ArrayList<>();
    private final List<Method> methods = new ArrayList<>();
    private final List<Type> nested = new ArrayList<>();

    /** The class's own Javadoc. */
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

    /** Mark the class {@code @Deprecated} (adds the {@link Annotation#DEPRECATED} marker). */
    public Builder deprecated() {
      annotations.add(Annotation.DEPRECATED);
      return this;
    }

    /** Append one {@code extends} {@link TypeRef}. */
    public Builder extend(TypeRef ref) {
      this.extendsFqns.add(ref);
      return this;
    }

    /** Append one {@code implements} type; calls accumulate. */
    public Builder implement(TypeRef ref) {
      this.implementsFqns.add(ref);
      return this;
    }

    /** Append one or more fields; calls accumulate. */
    public Builder field(Component... fs) {
      for (Component f : fs) {
        this.fields.add(f);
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

    /** Set the {@code final} flag. */
    public Builder final_() {
      mods.final_();
      return this;
    }

    /** Set the {@code sealed} flag. */
    public Builder sealed_() {
      mods.sealed_();
      return this;
    }

    /** Set the {@code abstract} flag. */
    public Builder abstract_() {
      mods.abstract_();
      return this;
    }

    /** Construct the {@link ClassSpec}. */
    public ClassSpec build() {
      return new ClassSpec(
          mods.build(),
          javadoc,
          annotations,
          name,
          extendsFqns,
          implementsFqns,
          fields,
          staticBlocks,
          constructors,
          methods,
          nested);
    }
  }
}
