package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * An arrow-form {@code switch} expression, usable as an initializer or as an {@code @E} argument.
 * Each arm renders as {@code case LABEL -> expr;} on its own line, followed by an optional {@code
 * default -> expr;} arm.
 *
 * <pre>{@code
 * J.local(memberType, "member",
 *     J.switchExpr("@N0", "tag").caseArm("1", J.raw("ONE")).defaultArm(J.raw("null")).build());
 * }</pre>
 */
public final class SwitchExpr implements Formattable {

  private final RawExpr subject;
  private final List<Arm> arms;
  private final Formattable defaultArm;

  private SwitchExpr(RawExpr subject, List<Arm> arms, Formattable defaultArm) {
    this.subject = subject;
    this.arms = List.copyOf(arms);
    this.defaultArm = defaultArm;
  }

  /** Entry point: seed a builder with a static subject expression string. */
  public static Builder on(String subject) {
    return new Builder(RawExpr.of(subject));
  }

  /** Entry point: seed a builder with a {@code @N}-templated subject expression string. */
  public static Builder on(String subjectTemplate, Object... subjectArgs) {
    return new Builder(RawExpr.of(subjectTemplate, subjectArgs));
  }

  /** A single case arm: a switch pattern label + a {@code Formattable} body expression. */
  public record Arm(String pattern, Formattable body) {}

  /** Accumulating builder. */
  public static final class Builder {
    private final RawExpr subject;
    private final List<Arm> arms = new ArrayList<>();
    private Formattable defaultArm;

    Builder(RawExpr subject) {
      this.subject = subject;
    }

    /**
     * Append one {@code case LABEL -> bodyExpr;} arm.
     *
     * @param label the switch case label (e.g. {@code "NAME"} for a {@code case NAME -> …} arm)
     * @param bodyExpr the body expression — rendered without a trailing {@code ;}
     */
    public Builder caseArm(String label, Formattable bodyExpr) {
      arms.add(new Arm(label, bodyExpr));
      return this;
    }

    /** Set the terminal {@code default -> bodyExpr;} arm. */
    public Builder defaultArm(Formattable bodyExpr) {
      this.defaultArm = bodyExpr;
      return this;
    }

    /** Build the {@code SwitchExpr}. */
    public SwitchExpr build() {
      return new SwitchExpr(subject, arms, defaultArm);
    }
  }

  @Override
  public Set<TypeRef> referencedTypes() {
    Set<TypeRef> refs = new LinkedHashSet<>();
    refs.addAll(subject.referencedTypes());
    for (Arm arm : arms) {
      if (arm.body() instanceof RawExpr r) {
        refs.addAll(r.referencedTypes());
      }
    }
    if (defaultArm instanceof RawExpr r) {
      refs.addAll(r.referencedTypes());
    }
    return refs;
  }

  @Override
  public String render(ResolutionContext ctx) {
    StringBuilder sb = new StringBuilder("switch (").append(subject.render(ctx)).append(") {\n");
    for (Arm arm : arms) {
      sb.append("case ")
          .append(arm.pattern())
          .append(" -> ")
          .append(arm.body().render(ctx))
          .append(";\n");
    }
    if (defaultArm != null) {
      sb.append("default -> ").append(defaultArm.render(ctx)).append(";\n");
    }
    sb.append("}");
    return sb.toString();
  }
}
