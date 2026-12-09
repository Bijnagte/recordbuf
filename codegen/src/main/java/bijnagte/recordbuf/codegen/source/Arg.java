package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One argument of an {@link Annotation}: an optional name plus one or more {@link ArgValue}s. It
 * renders positionally when the name is {@code null} or {@code "value"}, and as {@code name =
 * values} otherwise. A single value renders bare, several as a {@code {...}} array initializer.
 *
 * <pre>{@code
 * J.arg("using", J.classLit(serializerType));
 * J.arg(null, "unchecked", "rawtypes");
 * }</pre>
 *
 * @param name the argument name, or {@code null} for a positional argument
 * @param values the values, in order
 */
public record Arg(@Nullable String name, List<ArgValue> values) {
  /** Treats a {@code null} value list as empty. */
  public Arg(@Nullable String name, List<ArgValue> values) {
    this.name = name;
    this.values = values == null ? List.of() : values;
  }

  /**
   * Build a string-literal argument from a varargs call site: {@code Arg.of(null, "a", "b")}.
   *
   * @param name the argument name, or {@code null} (and the {@code "value"} alias) to render
   *     positionally
   * @param values the ordered value expressions
   * @return the argument
   */
  static Arg of(@Nullable String name, String... values) {
    List<ArgValue> wrapped = new ArrayList<>(values.length);
    for (String v : values) {
      wrapped.add(new ArgValue.Str(v));
    }
    return new Arg(name, List.copyOf(wrapped));
  }

  /**
   * Build an argument from explicit values (string literals or type references).
   *
   * @param name the argument name, or {@code null} to render positionally
   * @param values the ordered values
   * @return the argument
   */
  static Arg of(@Nullable String name, ArgValue... values) {
    return new Arg(name, values == null ? List.of() : List.of(values));
  }

  /**
   * The type references this argument's values carry (each {@link ArgValue.Ref} contributes its
   * {@link ArgValue.Ref#ref()}, each {@link ArgValue.Expr} the references of its expression); empty
   * for a string-literal argument. The renderer's collect phase accumulates these into the file's
   * referral set so the type collector imports them.
   */
  public List<TypeRef> referencedTypes() {
    List<TypeRef> refs = new ArrayList<>();
    for (ArgValue v : values) {
      if (v instanceof ArgValue.Ref ref) {
        refs.add(ref.ref());
      } else if (v instanceof ArgValue.Expr expr) {
        refs.addAll(expr.expr().referencedTypes());
      }
    }
    return refs;
  }
}
