package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A for-each loop: {@code for (Type name : iterable) { body }}. A {@code null} {@link #type()}
 * declares the loop variable with {@code var}; a type is imported through the file's type
 * collector. The body is always braced, even when it holds one statement.
 *
 * <pre>{@code
 * J.forEachVar("_x", "@N0", "values").body(J.expr("out.writeInt32(1, _x)")).build();
 * J.forEach(TypeRef.Primitive.INT, "_x", "@N0", "values").body(J.expr("sum += _x")).build();
 * }</pre>
 *
 * @param type the loop variable's type, or {@code null} for {@code var}
 * @param name the loop variable's name
 * @param iterable the collection expression
 * @param body the loop body
 */
public record For(TypeRef type, String name, RawExpr iterable, List<Element> body)
    implements Element {

  /** Requires the name and iterable and copies the body. */
  public For {
    Objects.requireNonNull(name);
    Objects.requireNonNull(iterable);
    body = body == null ? List.of() : List.copyOf(body);
  }

  /** Entry point: seed a builder with a declaration pattern and a static iterable string. */
  public static Builder enhanced(String pattern, String iterable) {
    return builder(pattern, RawExpr.of(iterable));
  }

  /** Entry point: seed a builder with a declaration pattern and a {@code @N}-templated iterable. */
  public static Builder enhanced(String pattern, String iterableTemplate, Object... iterArgs) {
    return builder(pattern, RawExpr.of(iterableTemplate, iterArgs));
  }

  /** Splits a {@code "Type name"} or {@code "var name"} pattern at its last space. */
  private static Builder builder(String pattern, RawExpr iterable) {
    int space = pattern.lastIndexOf(' ');
    if (space < 0) {
      throw new IllegalArgumentException("for-each pattern '" + pattern + "' has no type");
    }
    String declared = pattern.substring(0, space).strip();
    TypeRef type = declared.equals("var") ? null : TypeRef.of(declared);
    return new Builder(type, pattern.substring(space + 1), iterable);
  }

  /**
   * An accumulating, ergonomic {@link For} builder; the loop variable and the iterable are supplied
   * at construction.
   */
  public static final class Builder {
    private final TypeRef type;
    private final String name;
    private final RawExpr iterable;
    private List<Element> body = List.of();

    Builder(TypeRef type, String name, RawExpr iterable) {
      this.type = type;
      this.name = name;
      this.iterable = iterable;
    }

    /** Append one or more body elements; calls accumulate. */
    public Builder body(Element... s) {
      List<Element> next = new ArrayList<>(this.body);
      for (Element st : s) {
        next.add(st);
      }
      this.body = next;
      return this;
    }

    /** Append an existing sequence of body elements; calls accumulate. */
    public Builder body(List<Element> s) {
      List<Element> next = new ArrayList<>(this.body);
      if (s != null) {
        next.addAll(s);
      }
      this.body = next;
      return this;
    }

    /** Construct the {@link For}. */
    public For build() {
      return new For(type, name, iterable, body);
    }
  }
}
