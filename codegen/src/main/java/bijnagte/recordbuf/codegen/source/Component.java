package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;

/**
 * A record component ({@code [annotations] Type name}) or a type-body field ({@code [annotations]
 * [mods] Type name [= initializer];}). The {@code type} and the {@code initializer}'s types are
 * imported through the file's type collector; a {@code null} initializer renders no {@code =}
 * clause.
 *
 * <p>Two builders build it, each exposing only what Java allows on its declaration: {@link
 * J#component} returns a {@link RecordComponentBuilder} (annotations and Javadoc, no modifiers) and
 * {@link J#field} returns a {@link FieldBuilder} (visibility, {@code static}, {@code final} and an
 * initializer).
 *
 * <pre>{@code
 * J.component(TypeRef.STRING, "name").annotation(Annotation.NULLABLE).build();
 * J.field(TypeRef.STRING, "SERVICE_NAME").public_().static_().final_()
 *     .initializer(J.stringLiteral("pkg.Greeter"))
 *     .build();
 * }</pre>
 */
public record Component(
    Javadoc javadoc,
    Modifiers mods,
    List<Annotation> annotations,
    TypeRef type,
    String name,
    Formattable initializer) {
  // Optional fields stay null/empty when a builder leaves them unset; the compact ctor seeds
  // them: javadoc -> empty (renders nothing), mods -> none, annotations -> empty. The
  // initializer is a Formattable (null = "no initializer"); it is NOT coerced to a blank
  // string -- the renderer treats null as the absence of an "= <init>" clause.
  // `type`/`name` are required.
  public Component {
    javadoc = javadoc == null ? Javadoc.empty() : javadoc;
    mods = mods == null ? Modifiers.none() : mods;
    annotations = annotations == null ? List.of() : List.copyOf(annotations);
  }

  /**
   * Entry point: a field identified by its {@link #type} and {@link #name} — the two required
   * elements — taken at construction; the optional ones (Javadoc, modifiers, annotations,
   * initializer) accumulate as before.
   */
  public static Builder named(String fqn, String name) {
    return new Builder(TypeRef.of(fqn), name);
  }

  /** Entry point with a pre-structured {@link TypeRef}. */
  public static Builder type(TypeRef type, String name) {
    return new Builder(type, name);
  }

  /**
   * A builder for a record component: annotations and Javadoc only, since a component takes no
   * modifiers.
   */
  public static final class RecordComponentBuilder {
    private Javadoc javadoc;
    private final List<Annotation> annotations = new ArrayList<>();
    private final TypeRef type;
    private final String name;

    RecordComponentBuilder(TypeRef type, String name) {
      this.type = type;
      this.name = name;
    }

    /** The component's Javadoc. */
    public RecordComponentBuilder javadoc(Javadoc d) {
      this.javadoc = d;
      return this;
    }

    /** Append one annotation; calls accumulate. */
    public RecordComponentBuilder annotation(Annotation a) {
      this.annotations.add(a);
      return this;
    }

    /** Append each annotation in the list; calls accumulate. */
    public RecordComponentBuilder annotations(List<Annotation> anns) {
      annotations.addAll(anns);
      return this;
    }

    /** Mark the component {@code @Deprecated} (adds the {@link Annotation#DEPRECATED} marker). */
    public RecordComponentBuilder deprecated() {
      annotations.add(Annotation.DEPRECATED);
      return this;
    }

    /** Construct the {@link Component}. */
    public Component build() {
      return new Component(javadoc, Modifiers.none(), annotations, type, name, null);
    }
  }

  /**
   * A builder for a type-body field: visibility, {@code static}, {@code final}, annotations,
   * Javadoc and an optional initializer.
   */
  public static final class FieldBuilder {
    private Javadoc javadoc;
    private final Modifiers.Builder mods = Modifiers.builder();
    private final List<Annotation> annotations = new ArrayList<>();
    private final TypeRef type;
    private final String name;
    private Formattable initializer;

    FieldBuilder(TypeRef type, String name) {
      this.type = type;
      this.name = name;
    }

    /** The field's Javadoc. */
    public FieldBuilder javadoc(Javadoc d) {
      this.javadoc = d;
      return this;
    }

    /** Append one annotation; calls accumulate. */
    public FieldBuilder annotation(Annotation a) {
      this.annotations.add(a);
      return this;
    }

    /** Append each annotation in the list; calls accumulate. */
    public FieldBuilder annotations(List<Annotation> anns) {
      annotations.addAll(anns);
      return this;
    }

    /** Mark the field {@code @Deprecated} (adds the {@link Annotation#DEPRECATED} marker). */
    public FieldBuilder deprecated() {
      annotations.add(Annotation.DEPRECATED);
      return this;
    }

    /** The initializer expression, rendered after {@code =}. */
    public FieldBuilder initializer(Formattable i) {
      this.initializer = i;
      return this;
    }

    /** Set the {@code public} visibility. */
    public FieldBuilder public_() {
      mods.public_();
      return this;
    }

    /** Set the {@code private} visibility. */
    public FieldBuilder private_() {
      mods.private_();
      return this;
    }

    /** Set the visibility dimension directly. */
    public FieldBuilder visibility(Modifiers.Visibility v) {
      mods.visibility(v);
      return this;
    }

    /** Set the {@code static} flag. */
    public FieldBuilder static_() {
      mods.static_();
      return this;
    }

    /** Set the {@code final} flag. */
    public FieldBuilder final_() {
      mods.final_();
      return this;
    }

    /** Construct the {@link Component}. */
    public Component build() {
      return new Component(javadoc, mods.build(), annotations, type, name, initializer);
    }
  }

  /** An accumulating, ergonomic {@link Component} builder for either a field or a component. */
  public static final class Builder {
    private Javadoc javadoc;
    private final Modifiers.Builder mods = Modifiers.builder();
    private final List<Annotation> annotations = new ArrayList<>();
    private final TypeRef type;
    private final String name;
    private Formattable initializer;

    /** Seed the two required fields ({@code type}, {@code name}); the rest accumulate. */
    public Builder(TypeRef type, String name) {
      this.type = type;
      this.name = name;
    }

    /**
     * Seed the two required fields from a bare FQN string (parsed to {@link TypeRef} internally).
     */
    public Builder(String fqn, String name) {
      this(TypeRef.of(fqn), name);
    }

    /** The field's Javadoc. */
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

    /** Mark the field {@code @Deprecated} (adds the {@link Annotation#DEPRECATED} marker). */
    public Builder deprecated(boolean d) {
      if (d) {
        annotations.add(Annotation.DEPRECATED);
      }
      return this;
    }

    /** Mark the field {@code @Deprecated} (adds the {@link Annotation#DEPRECATED} marker). */
    public Builder deprecated() {
      annotations.add(Annotation.DEPRECATED);
      return this;
    }

    /** Set the initializer Formattable (absent/null means none). */
    public Builder initializer(Formattable i) {
      this.initializer = i;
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

    /** Construct the {@link Component}. */
    public Component build() {
      return new Component(javadoc, mods.build(), annotations, type, name, initializer);
    }
  }
}
