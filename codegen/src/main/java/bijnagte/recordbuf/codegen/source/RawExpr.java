package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * A raw expression: a source-code template string whose placeholders are filled by positional args,
 * each resolved at render time. The template is parsed into {@link #segments()} once, at
 * construction, and rendered from them.
 *
 * <p>Generator code builds one through {@link J#raw} (checked text) or {@link J#unchecked} (the
 * single escape from the text check). A template uses a placeholder of {@code @} + kind + index;
 * the index digits are greedy ({@code @T10} is index 10):
 *
 * <ul>
 *   <li>{@code @T0}: a {@link TypeRef}, rendered resolved (short name or FQN) and imported
 *   <li>{@code @N0}: a {@link String} Java identifier, or a dotted chain of them ({@code dec.in});
 *       a reserved word is rejected except {@code this}, {@code super} and {@code new}
 *   <li>{@code @S0}: a {@link String}, rendered as an escaped string literal
 *   <li>{@code @L0}: an {@link Integer} or {@link Boolean}, rendered through {@link
 *       String#valueOf(Object)}; a {@code Long} or {@code Character} is rejected because its Java
 *       literal needs a suffix or quotes
 *   <li>{@code @E0}: any {@link Formattable} except a {@link TypeRef} (use {@code @T} for a type)
 *   <li>{@code @@}: a literal {@code @}
 * </ul>
 *
 * <p>An {@code @} not followed by a kind letter and a digit is text, so {@code @Nullable} stays
 * text. Construction fails with {@link IllegalArgumentException} when an argument does not match
 * its slot's kind, when one index is used under two kinds, when a slot has no argument (or an index
 * too large for an {@code int}), when an argument is {@code null} or not referenced, or when an
 * unkinded digit placeholder such as {@code @0} appears. A checked template also rejects statement
 * syntax in its text (a {@code ;}, a brace, a double quote, a leading {@code return} or {@code
 * throw}), pointing to the statement node to build instead; the unchecked form skips only that text
 * check.
 *
 * <p>At collect time ({@link #referencedTypes()}), {@link Formattable} args contribute their own
 * {@code referencedTypes()} (unioned into the result); other args are skipped (no import needed).
 *
 * <pre>{@code
 * J.raw("@T0.decode(@N1, @L2)", codecType, "bytes", 0);
 * }</pre>
 *
 * @param template the source template as written
 * @param args the positional arguments
 * @param segments the parsed template: literal text and placeholder slots, in order
 */
public record RawExpr(String template, List<Object> args, List<Segment> segments)
    implements Formattable {

  private static final String TEMPLATE_LABEL = "RawExpr template";

  /** Copies the lists. */
  public RawExpr {
    args = List.copyOf(args);
    segments = List.copyOf(segments);
  }

  /** One parsed piece of a template: literal {@link Text} or a placeholder {@link Slot}. */
  public sealed interface Segment permits Text, Slot {}

  /**
   * Literal template text, already unescaped ({@code @@} is stored as {@code @}).
   *
   * @param text the text to render as is
   */
  public record Text(String text) implements Segment {}

  /**
   * A placeholder that renders the argument at {@code index} as {@code kind}.
   *
   * @param kind the placeholder kind
   * @param index the zero-based argument index
   */
  public record Slot(Kind kind, int index) implements Segment {

    /** The placeholder as written in a template, e.g. {@code @T0}. */
    public String placeholder() {
      return "@" + kind.letter() + index;
    }
  }

  /** The kind of a placeholder slot, which decides the argument it accepts and how it renders. */
  public enum Kind {
    /** {@code @T}: a {@link TypeRef}. */
    TYPE("T"),
    /** {@code @N}: a Java identifier or dotted identifier chain. */
    NAME("N"),
    /** {@code @S}: a {@link String} rendered as an escaped string literal. */
    STRING("S"),
    /** {@code @L}: an {@code Integer} or {@code Boolean}. */
    LITERAL("L"),
    /** {@code @E}: a {@link Formattable} sub-expression other than a {@link TypeRef}. */
    EXPR("E");

    private final String letter;

    Kind(String letter) {
      this.letter = letter;
    }

    /** The letter after {@code @} in a placeholder. */
    public String letter() {
      return letter;
    }

    private static @Nullable Kind forLetter(char letter) {
      return switch (letter) {
        case 'T' -> TYPE;
        case 'N' -> NAME;
        case 'S' -> STRING;
        case 'L' -> LITERAL;
        case 'E' -> EXPR;
        default -> null;
      };
    }
  }

  /**
   * Create a checked typed-template {@code RawExpr}: argument kinds and the template text are both
   * checked at construction.
   *
   * @param template the template with {@code @T0}/{@code @N0}/{@code @S0}/{@code @L0}/{@code @E0}
   *     placeholders
   * @param args the positional arguments, each referenced by at least one placeholder
   * @return a new {@link RawExpr}
   * @throws IllegalArgumentException if an argument does not fit its slot, or the template text
   *     contains statement syntax or a double quote
   */
  static RawExpr typed(String template, Object... args) {
    return kinded(TEMPLATE_LABEL, template, Arrays.asList(args), true);
  }

  /**
   * Create a typed-template {@code RawExpr} whose argument kinds are checked but whose text is not:
   * the single escape for text that the statement nodes cannot express. Each caller states why.
   *
   * @param template the template with kinded placeholders
   * @param args the positional arguments, each referenced by at least one placeholder
   * @return a new {@link RawExpr}
   * @throws IllegalArgumentException if an argument does not fit its slot
   */
  static RawExpr unchecked(String template, Object... args) {
    return kinded(TEMPLATE_LABEL, template, Arrays.asList(args), false);
  }

  /**
   * Parse a doc template: placeholders and arguments are checked like {@link #unchecked}, and an
   * error names a {@code Javadoc template}.
   */
  static RawExpr docTemplate(String template, Object... args) {
    return kinded("Javadoc template", template, Arrays.asList(args), false);
  }

  /**
   * Render the template, substituting each placeholder with its arg resolved against {@code ctx}.
   *
   * @param ctx the render-time resolution context
   * @return the substituted text
   */
  @Override
  public String render(ResolutionContext ctx) {
    StringBuilder sb = new StringBuilder(template.length() + 32);
    for (Segment segment : segments) {
      switch (segment) {
        case Text t -> sb.append(t.text());
        case Slot s -> sb.append(renderSlot(s, args.get(s.index()), ctx));
      }
    }
    return sb.toString();
  }

  /**
   * The type references this expression's args contribute, unioned from each {@link Formattable}
   * arg. Other args are skipped (no import needed).
   */
  @Override
  public Set<TypeRef> referencedTypes() {
    Set<TypeRef> refs = new LinkedHashSet<>();
    for (Object arg : args()) {
      if (arg instanceof Formattable f) {
        refs.addAll(f.referencedTypes());
      }
    }
    return refs;
  }

  private static String renderSlot(Slot slot, Object arg, ResolutionContext ctx) {
    return switch (slot.kind()) {
      case STRING -> new StringLiteral((String) arg).render(ctx);
      case NAME, LITERAL -> String.valueOf(arg);
      case TYPE, EXPR -> ((Formattable) arg).render(ctx);
    };
  }

  /** Parses and checks a kinded template. */
  private static RawExpr kinded(
      String label, String template, List<Object> args, boolean checkText) {
    List<Segment> segments = new ArrayList<>();
    StringBuilder text = new StringBuilder();
    int i = 0;
    while (i < template.length()) {
      char c = template.charAt(i);
      Kind kind = null;
      if (c == '@' && i + 1 < template.length()) {
        char next = template.charAt(i + 1);
        if (next == '@') {
          text.append('@');
          i += 2;
          continue;
        }
        if (Character.isDigit(next)) {
          throw new IllegalArgumentException(
              label
                  + " '"
                  + template
                  + "' uses an unkinded @"
                  + next
                  + " placeholder; a template takes only kinded placeholders"
                  + " (@T, @N, @S, @L, @E + index)");
        }
        if (i + 2 < template.length() && isAsciiDigit(template.charAt(i + 2))) {
          kind = Kind.forLetter(next);
        }
      }
      if (kind == null) {
        text.append(c);
        i++;
        continue;
      }
      int end = i + 2;
      while (end < template.length() && isAsciiDigit(template.charAt(end))) {
        end++;
      }
      flush(text, segments);
      segments.add(new Slot(kind, slotIndex(label, template, template.substring(i + 2, end))));
      i = end;
    }
    flush(text, segments);
    checkArgs(label, template, args, segments);
    if (checkText) {
      checkText(label, template, segments);
    }
    return new RawExpr(template, args, segments);
  }

  private static int slotIndex(String label, String template, String digits) {
    try {
      return Integer.parseInt(digits);
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException(
          label + " '" + template + "': placeholder index " + digits + " is too large", e);
    }
  }

  private static void flush(StringBuilder text, List<Segment> segments) {
    if (!text.isEmpty()) {
      segments.add(new Text(text.toString()));
      text.setLength(0);
    }
  }

  private static boolean isAsciiDigit(char c) {
    return c >= '0' && c <= '9';
  }

  /** Checks every slot's argument kind, one kind per index, bounds and unreferenced arguments. */
  private static void checkArgs(
      String label, String template, List<Object> args, List<Segment> segments) {
    Slot[] firstUse = new Slot[args.size()];
    for (Segment segment : segments) {
      if (!(segment instanceof Slot slot)) {
        continue;
      }
      if (slot.index() >= args.size()) {
        throw new IllegalArgumentException(
            label
                + " '"
                + template
                + "': slot "
                + slot.placeholder()
                + " has no argument (got "
                + args.size()
                + " arg(s))");
      }
      Slot previous = firstUse[slot.index()];
      if (previous != null && previous.kind() != slot.kind()) {
        throw new IllegalArgumentException(
            label
                + " '"
                + template
                + "': argument "
                + slot.index()
                + " is used as both "
                + previous.placeholder()
                + " and "
                + slot.placeholder());
      }
      if (args.get(slot.index()) == null) {
        throw new IllegalArgumentException(
            label + " '" + template + "': slot " + slot.placeholder() + " got a null argument");
      }
      if (previous == null) {
        checkKind(label, template, slot, args.get(slot.index()));
        firstUse[slot.index()] = slot;
      }
    }
    for (int idx = 0; idx < firstUse.length; idx++) {
      if (firstUse[idx] == null) {
        Object unused = args.get(idx);
        throw new IllegalArgumentException(
            label
                + " '"
                + template
                + "': argument "
                + idx
                + " ("
                + (unused == null ? "null" : unused.getClass().getName())
                + ") is not referenced by any placeholder");
      }
    }
  }

  private static void checkKind(String label, String template, Slot slot, Object arg) {
    boolean fits =
        switch (slot.kind()) {
          case TYPE -> arg instanceof TypeRef;
          case NAME -> arg instanceof String s && isName(s);
          case STRING -> arg instanceof String;
          case LITERAL -> arg instanceof Integer || arg instanceof Boolean;
          case EXPR -> arg instanceof Formattable && !(arg instanceof TypeRef);
        };
    if (fits) {
      return;
    }
    String expected =
        switch (slot.kind()) {
          case TYPE -> "a TypeRef";
          case NAME ->
              "a Java identifier or dotted identifier chain (no reserved word except this, super,"
                  + " new)";
          case STRING -> "a String";
          case LITERAL -> "an Integer or Boolean";
          case EXPR ->
              arg instanceof TypeRef
                  ? "a Formattable expression; pass a TypeRef through @T" + slot.index()
                  : "a Formattable expression";
        };
    String got = arg.getClass().getName() + (arg instanceof String s ? " '" + s + "'" : "");
    throw new IllegalArgumentException(
        label
            + " '"
            + template
            + "': slot "
            + slot.placeholder()
            + " expects "
            + expected
            + " but got "
            + got);
  }

  /** Whether {@code name} is a dotted chain of identifiers, none reserved but this/super/new. */
  private static boolean isName(String name) {
    for (String part : name.split("\\.", -1)) {
      if (part.isEmpty() || !Character.isJavaIdentifierStart(part.charAt(0))) {
        return false;
      }
      for (int i = 1; i < part.length(); i++) {
        char ch = part.charAt(i);
        if (!Character.isJavaIdentifierPart(ch) || Character.isIdentifierIgnorable(ch)) {
          return false;
        }
      }
      boolean allowedKeyword = part.equals("this") || part.equals("super") || part.equals("new");
      if (JavaKeywords.isReserved(part) && !allowedKeyword) {
        return false;
      }
    }
    return true;
  }

  /** Rejects statement syntax and quotes in the template text (outside placeholders and @@). */
  private static void checkText(String label, String template, List<Segment> segments) {
    if (!segments.isEmpty() && segments.get(0) instanceof Text first) {
      String lead = first.text().stripLeading();
      if (startsWithWord(lead, "return")) {
        throw textError(
            label, template, "a leading 'return'", "build a Return statement node instead");
      }
      if (startsWithWord(lead, "throw")) {
        throw textError(
            label, template, "a leading 'throw'", "build a Throw statement node instead");
      }
    }
    for (Segment segment : segments) {
      if (!(segment instanceof Text t)) {
        continue;
      }
      if (t.text().indexOf(';') >= 0) {
        throw textError(
            label,
            template,
            "a ';'",
            "build the statement as a node (ExprStatement, LocalVar, Return, Throw) instead");
      }
      if (t.text().indexOf('{') >= 0 || t.text().indexOf('}') >= 0) {
        throw textError(
            label,
            template,
            "a brace",
            "build the block as a node (If, For, While, Switch, Try, Lambda.block) instead");
      }
      if (t.text().indexOf('"') >= 0) {
        throw textError(
            label, template, "a double quote", "pass the string through an @S placeholder");
      }
    }
  }

  private static boolean startsWithWord(String text, String word) {
    return text.startsWith(word)
        && (text.length() == word.length()
            || !Character.isJavaIdentifierPart(text.charAt(word.length())));
  }

  private static IllegalArgumentException textError(
      String label, String template, String found, String fix) {
    return new IllegalArgumentException(
        label + " '" + template + "' contains " + found + " in its text: " + fix);
  }
}
