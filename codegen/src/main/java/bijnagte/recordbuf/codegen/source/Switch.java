package bijnagte.recordbuf.codegen.source;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * An arrow-form {@code switch (subject) { case p -> ... default -> ... }} statement. Each {@link
 * Case} arm and the {@code default} arm brace by content: an empty arm renders {@code -> {}}, a
 * single simple statement renders unbraced as {@code -> stmt;}, and several statements, a local
 * declaration or a control-flow statement render a braced block. An empty default body renders no
 * {@code default} arm.
 *
 * <pre>{@code
 * J.switchOn("@N0", "tag")
 *     .caseArm(J.caseArm("10", J.expr("@N0 = in.readInt32()", "id")))
 *     .defaultBody(J.expr("in.skipField(@N0)", "tag"))
 *     .build();
 * }</pre>
 */
public record Switch(RawExpr subject, List<Case> cases, List<Element> defaultBody)
    implements Element {

  public Switch {
    cases = cases == null ? List.of() : List.copyOf(cases);
    defaultBody = defaultBody == null ? List.of() : List.copyOf(defaultBody);
  }

  /** Entry point: seed a builder with a static subject expression string. */
  public static Builder on(String subject) {
    return new Builder(RawExpr.of(subject));
  }

  /** Entry point: seed a builder with a {@code @N}-templated subject expression string. */
  public static Builder on(String subjectTemplate, Object... subjectArgs) {
    return new Builder(RawExpr.of(subjectTemplate, subjectArgs));
  }

  /** An accumulating, ergonomic {@link Switch} builder; the subject is supplied at construction. */
  public static final class Builder {
    private final RawExpr subject;
    private List<Case> cases = new ArrayList<>();
    private List<Element> defaultBody = new ArrayList<>();

    public Builder(RawExpr subject) {
      Objects.requireNonNull(subject);
      this.subject = subject;
    }

    /** Append a case arm with one pattern and one or more body elements; calls accumulate. */
    public Builder caseArm(String pattern, Element... body) {
      cases.add(new Case(List.of(pattern), body == null ? List.of() : List.of(body)));
      return this;
    }

    /** Append a case arm with several patterns and one or more body elements; calls accumulate. */
    public Builder caseArm(List<String> patterns, Element... body) {
      cases.add(new Case(patterns, body == null ? List.of() : List.of(body)));
      return this;
    }

    /** Append a pre-built case arm; calls accumulate. */
    public Builder caseArm(Case c) {
      cases.add(c);
      return this;
    }

    /** Append an existing sequence of case arms; calls accumulate. */
    public Builder caseArm(List<Case> arms) {
      List<Case> next = new ArrayList<>(this.cases);
      if (arms != null) {
        next.addAll(arms);
      }
      this.cases = next;
      return this;
    }

    /** Append a vararg of pre-built case arms; calls accumulate. */
    public Builder caseArms(Case... arms) {
      List<Case> next = new ArrayList<>(this.cases);
      if (arms != null) {
        for (Case c : arms) {
          next.add(c);
        }
      }
      this.cases = next;
      return this;
    }

    /** Append one or more default-arm body elements; calls accumulate. */
    public Builder defaultBody(Element... s) {
      List<Element> next = new ArrayList<>(this.defaultBody);
      for (Element st : s) {
        next.add(st);
      }
      this.defaultBody = next;
      return this;
    }

    /** Append an existing sequence of default-arm body elements; calls accumulate. */
    public Builder defaultBody(List<Element> s) {
      List<Element> next = new ArrayList<>(this.defaultBody);
      if (s != null) {
        next.addAll(s);
      }
      this.defaultBody = next;
      return this;
    }

    /** Construct the {@link Switch}. */
    public Switch build() {
      return new Switch(subject, cases, defaultBody);
    }
  }
}
