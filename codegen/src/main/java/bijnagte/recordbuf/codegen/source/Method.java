package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;

/**
 * A method: {@code [annotations] [mods] ReturnType name(params) [throws ...] { body }}. The return
 * type defaults to {@code void}; each thrown type is imported through the file's type collector. An
 * {@code abstract} method renders its declaration followed by {@code ;} and no block. Legal
 * modifiers are visibility, {@code static}, {@code final}, {@code abstract} and {@code default}.
 *
 * <pre>{@code
 * J.method("size").public_().override()
 *     .returns(TypeRef.Primitive.INT)
 *     .body(J.ret("values.size()"))
 *     .build();
 * }</pre>
 */
public record Method(
    Javadoc javadoc,
    Modifiers mods,
    List<Annotation> annotations,
    TypeRef returnType,
    String name,
    List<Param> params,
    List<TypeRef> thrown,
    List<Element> body) {
  // The builder seeds the optional fields (javadoc -> empty, return type -> void, every list ->
  // empty) so a caller sets only what it needs; the compact constructor only takes immutable
  // copies of the lists.
  public Method {
    annotations = List.copyOf(annotations);
    params = List.copyOf(params);
    thrown = List.copyOf(thrown);
    body = List.copyOf(body);
  }

  /**
   * Entry point: a method identified by {@link #name}, the one always-required field, taken at
   * construction — the optional elements accumulate.
   */
  static Builder named(String name) {
    return new Builder(name);
  }

  /**
   * A builder of a method like this one, for a copy in another type: it has everything but the
   * modifiers, which depend on where the method goes, and has {@code annotations} for this one's.
   */
  public Builder copy(List<Annotation> annotations) {
    Builder out =
        named(name).javadoc(javadoc).annotations(annotations).returns(returnType).body(body);
    out.params.addAll(params);
    out.thrown.addAll(thrown);
    return out;
  }

  /** An accumulating, ergonomic {@link Method} builder. */
  public static final class Builder {
    private Javadoc javadoc = Javadoc.empty();
    private final Modifiers.Builder mods = Modifiers.builder();
    private final List<Annotation> annotations = new ArrayList<>();
    private TypeRef returnType = TypeRef.Primitive.VOID;
    private final String name;
    private final List<Param> params = new ArrayList<>();
    private final List<TypeRef> thrown = new ArrayList<>();
    private final List<Element> body = new ArrayList<>();

    /** Seed the {@link #name} (the one always-required field); the rest accumulate. */
    Builder(String name) {
      this.name = name;
    }

    /** The method's Javadoc. */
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

    /**
     * Render {@code @Override} before the modifiers (adds the {@link Annotation#OVERRIDE} marker).
     */
    public Builder override() {
      annotations.add(Annotation.OVERRIDE);
      return this;
    }

    /** Set the return type; unset renders {@code void}. */
    public Builder returns(TypeRef type) {
      this.returnType = type;
      return this;
    }

    /** Append one parameter by type + name; calls accumulate, no params renders {@code ()}. */
    public Builder param(TypeRef type, String name) {
      this.params.add(Param.of(type, name));
      return this;
    }

    /** Append a fully-built parameter (carrying its own annotations); calls accumulate. */
    public Builder param(Param p) {
      this.params.add(p);
      return this;
    }

    /** Append one {@code throws} type. */
    public Builder thrown(TypeRef t) {
      this.thrown.add(t);
      return this;
    }

    /** Append one or more body elements; calls accumulate. */
    public Builder body(Element... elements) {
      for (Element s : elements) {
        this.body.add(s);
      }
      return this;
    }

    /** Append an existing sequence of body elements; calls accumulate. */
    public Builder body(Iterable<Element> elements) {
      if (elements != null) {
        for (Element s : elements) {
          this.body.add(s);
        }
      }
      return this;
    }

    /** Set the {@code abstract} flag: the method renders as a declaration ending in {@code ;}. */
    public Builder abstract_() {
      mods.abstract_();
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

    /** Set the {@code default} flag. */
    public Builder default_() {
      mods.default_();
      return this;
    }

    /** Construct the {@link Method}. */
    public Method build() {
      return new Method(javadoc, mods.build(), annotations, returnType, name, params, thrown, body);
    }
  }
}
