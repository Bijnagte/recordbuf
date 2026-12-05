package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;

/**
 * An enum constant: {@code [annotations] NAME[(args)]}. The constructor arguments are value
 * expressions that the renderer wraps in parentheses; with none, the bare name renders.
 *
 * <pre>{@code
 * J.enumConstant("RED").ctorArgs("0").deprecated().build();
 * }</pre>
 */
public record EnumConstant(
    String name, List<String> ctorArgs, Javadoc javadoc, List<Annotation> annotations) {
  // ctorArgs -> empty (renders the bare NAME when the list is empty); javadoc -> empty;
  // annotations -> empty. `name` is required.
  public EnumConstant {
    ctorArgs = ctorArgs == null ? List.of() : List.copyOf(ctorArgs);
    javadoc = javadoc == null ? Javadoc.empty() : javadoc;
    annotations = annotations == null ? List.of() : List.copyOf(annotations);
  }

  /**
   * Entry point: a constant identified by {@link #name}, the one always-required field; the ctor
   * args, Javadoc, and annotations accumulate as before.
   */
  public static Builder named(String name) {
    return new Builder(name);
  }

  /** An accumulating, ergonomic {@link EnumConstant} builder. */
  public static final class Builder {
    private final String name;
    private final List<String> ctorArgs = new ArrayList<>();
    private Javadoc javadoc;
    private final List<Annotation> annotations = new ArrayList<>();

    /** Seed the {@link #name} (the one always-required field); the rest accumulate. */
    public Builder(String name) {
      this.name = name;
    }

    /**
     * Append one or more ctor arg value expressions (e.g. the proto number). Calls accumulate, and
     * a single call may take several; no args renders the bare name. The renderer supplies the
     * surrounding parens.
     */
    public Builder ctorArgs(String... args) {
      for (String arg : args) {
        this.ctorArgs.add(arg);
      }
      return this;
    }

    /** The constant's Javadoc. */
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

    /** Mark the constant {@code @Deprecated} (adds the {@link Annotation#DEPRECATED} marker). */
    public Builder deprecated(boolean d) {
      if (d) {
        annotations.add(Annotation.DEPRECATED);
      }
      return this;
    }

    /** Mark the constant {@code @Deprecated} (adds the {@link Annotation#DEPRECATED} marker). */
    public Builder deprecated() {
      annotations.add(Annotation.DEPRECATED);
      return this;
    }

    /** Construct the {@link EnumConstant}. */
    public EnumConstant build() {
      return new EnumConstant(name, ctorArgs, javadoc, annotations);
    }
  }
}
