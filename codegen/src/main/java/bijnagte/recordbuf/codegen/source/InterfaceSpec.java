package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;

/**
 * An interface declaration: {@code [mods] interface Name [extends ...] [permits ...] { body }}. The
 * body holds methods and nested types only. Legal modifiers are visibility, {@code static} and
 * {@code sealed}.
 *
 * <pre>{@code
 * J.interfaceType(oneofType).public_().sealed_()
 *     .permit(memberType)
 *     .build();
 * }</pre>
 */
public record InterfaceSpec(
    Modifiers mods,
    Javadoc javadoc,
    List<Annotation> annotations,
    TypeRef name,
    List<TypeRef> extendsFqns,
    List<TypeRef> permitsFqns,
    List<Method> methods,
    List<Type> nested)
    implements Type {
  public InterfaceSpec {
    annotations = List.copyOf(annotations);
    extendsFqns = List.copyOf(extendsFqns);
    permitsFqns = List.copyOf(permitsFqns);
    methods = List.copyOf(methods);
    nested = List.copyOf(nested);
  }

  @Override
  public InterfaceSpec annotated(Annotation annotation) {
    return new InterfaceSpec(
        mods,
        javadoc,
        Annotation.prepend(annotation, annotations),
        name,
        extendsFqns,
        permitsFqns,
        methods,
        nested);
  }

  /** A fresh builder from the declared type's canonical {@link TypeRef}. */
  static Builder named(TypeRef name) {
    return new Builder(name);
  }

  /** An accumulating, ergonomic {@link InterfaceSpec} builder. */
  public static final class Builder {
    Builder(TypeRef name) {
      this.name = name;
    }

    private final Modifiers.Builder mods = Modifiers.builder();
    private Javadoc javadoc = Javadoc.empty();
    private final List<Annotation> annotations = new ArrayList<>();
    private final TypeRef name;
    private final List<TypeRef> extendsFqns = new ArrayList<>();
    private final List<TypeRef> permitsFqns = new ArrayList<>();
    private final List<Method> methods = new ArrayList<>();
    private final List<Type> nested = new ArrayList<>();

    /** The interface's own Javadoc. */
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

    /** Mark the interface {@code @Deprecated} (adds the {@link Annotation#DEPRECATED} marker). */
    public Builder deprecated() {
      annotations.add(Annotation.DEPRECATED);
      return this;
    }

    /** Append one {@code extends} {@link TypeRef}. */
    public Builder extend(TypeRef ref) {
      this.extendsFqns.add(ref);
      return this;
    }

    /** Append one {@code permits} type; calls accumulate. */
    public Builder permit(TypeRef ref) {
      this.permitsFqns.add(ref);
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

    /** Set the {@code sealed} flag. */
    public Builder sealed_() {
      mods.sealed_();
      return this;
    }

    /** Construct the {@link InterfaceSpec}. */
    public InterfaceSpec build() {
      return new InterfaceSpec(
          mods.build(), javadoc, annotations, name, extendsFqns, permitsFqns, methods, nested);
    }
  }
}
