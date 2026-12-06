package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * A Javadoc block comment for a declaration: an immutable sequence of typed {@link Segment}s, built
 * from typed templates through {@link J#doc} and {@link J#protoComment} and extended with {@link
 * #sentence} and the other instance methods. An empty or blank doc renders nothing; otherwise it
 * renders as a {@code /**}-delimited block comment.
 *
 * <p>A doc template uses the {@link RawExpr} placeholders with doc meanings:
 *
 * <ul>
 *   <li>{@code @T0}: a {@link TypeRef.Named}, rendered as a link to its erasure and joined to the
 *       file's import and collision resolution; a primitive or array type is rejected
 *   <li>{@code @N0}: a Java identifier or dotted chain, rendered as a code span
 *   <li>{@code @S0}: a {@link String}, rendered as a code span without HTML escaping; a string a
 *       code span cannot hold (unbalanced braces, a comment end, a unicode-escape prefix or a line
 *       break) is rendered as escaped plain text instead, because an arbitrary string, such as a
 *       proto name or a file path, must never abort generation
 *   <li>{@code @L0}: an {@code Integer} or {@code Boolean}, rendered as plain text
 *   <li>{@code @E0}: rejected, because a doc has no expressions
 * </ul>
 *
 * <p>Template text and proto comments are escaped when rendered, each character below becoming an
 * HTML entity: an ampersand and angle brackets, the slash of a comment end, a backslash before
 * {@code u} (javac reads unicode escapes inside comments) and the brace of an inline tag opener.
 * Adjacent text segments are escaped as one run, so a comment end or tag opener split across two of
 * them is still caught. A line whose first character after whitespace and {@code *} is {@code @}
 * gets the entity for it, so it never starts a block tag; a block tag is only written through
 * {@link #blockTag}. A literal link or code inline tag in template text is rejected: pass the type
 * through {@code @T} or the name through {@code @N}.
 *
 * <pre>{@code
 * J.doc("Decodes a @T0.", messageType).paragraph().sentence("Unknown fields are kept.");
 * }</pre>
 *
 * @param segments the typed segments, in order
 */
public record Javadoc(List<Segment> segments) {

  /** Copies the segments. */
  public Javadoc {
    segments = List.copyOf(segments);
  }

  /** One typed piece of a doc. */
  public sealed interface Segment
      permits Text, Link, Code, Literal, ProtoComment, LineBreak, Paragraph, BlockTag {}

  /**
   * Template text, escaped when rendered.
   *
   * @param text the text as written in the template
   */
  public record Text(String text) implements Segment {

    /** Rejects a literal link or code inline tag. */
    public Text {
      if (text.contains("{@link") || text.contains("{@code")) {
        throw new IllegalArgumentException(
            "Javadoc text '"
                + text
                + "' contains a literal {@link or {@code: pass a type through @T or a name"
                + " through @N");
      }
    }
  }

  /**
   * A link inline tag to a type, rendered as the type's erasure.
   *
   * @param type the linked type, without generic arguments
   */
  public record Link(TypeRef.Named type) implements Segment {

    /** Drops the generic arguments: a Javadoc link names the erasure. */
    public Link {
      type = type.withGenerics(List.of());
    }
  }

  /**
   * A code inline tag, rendered without HTML escaping.
   *
   * @param code the span content
   */
  public record Code(String code) implements Segment {

    /** Rejects content that a code inline tag cannot hold. */
    public Code {
      String problem = problem(code);
      if (problem != null) {
        throw new IllegalArgumentException(
            "Javadoc {@code} content '" + code + "' " + problem + ", which cannot be escaped");
      }
    }

    /** Whether a code inline tag can hold {@code code}. */
    static boolean holds(String code) {
      return problem(code) == null;
    }

    private static @Nullable String problem(String code) {
      if (code.contains("*/") || code.contains("\\u")) {
        return "contains '*/' or a backslash-u";
      }
      if (code.indexOf('\n') >= 0 || code.indexOf('\r') >= 0) {
        return "contains a line break";
      }
      int depth = 0;
      for (int i = 0; i < code.length() && depth >= 0; i++) {
        char c = code.charAt(i);
        if (c == '{') {
          depth++;
        } else if (c == '}') {
          depth--;
        }
      }
      return depth == 0 ? null : "has unbalanced braces";
    }
  }

  /**
   * A literal value rendered as plain text.
   *
   * @param value the rendered value
   */
  public record Literal(String value) implements Segment {}

  /**
   * A comment from the {@code .proto} source, always escaped when rendered.
   *
   * @param text the comment as protoc reports it
   */
  public record ProtoComment(String text) implements Segment {}

  /** A line break: the next text starts a new line. */
  public record LineBreak() implements Segment {}

  /** A paragraph break: a blank line, and the next text starts with {@code <p>}. */
  public record Paragraph() implements Segment {}

  /**
   * A block tag on its own line after a blank line; the text that follows it is the tag's body.
   *
   * @param name the tag name without {@code @}, e.g. {@code throws}
   */
  public record BlockTag(String name) implements Segment {

    /** Rejects a name that is not a tag name. */
    public BlockTag {
      if (name.isEmpty() || !name.chars().allMatch(Character::isLetter)) {
        throw new IllegalArgumentException("Javadoc block tag name '" + name + "' is not a tag");
      }
    }
  }

  /** An empty javadoc that renders nothing -- the builder default when a declaration has no doc. */
  static Javadoc empty() {
    return new Javadoc(List.of());
  }

  /**
   * A doc from a typed template.
   *
   * @param template the doc text with {@code @T}, {@code @N}, {@code @S} and {@code @L}
   *     placeholders
   * @param args the positional arguments, each referenced by at least one placeholder
   * @return a new doc
   * @throws IllegalArgumentException if an argument does not fit its slot or the text holds a
   *     literal link or code inline tag
   */
  static Javadoc of(String template, Object... args) {
    return new Javadoc(parse(template, args));
  }

  /**
   * A doc holding a {@code .proto} comment, escaped when rendered.
   *
   * @param text the comment as protoc reports it
   * @return a new doc
   */
  static Javadoc protoComment(String text) {
    return new Javadoc(List.of(new ProtoComment(text)));
  }

  /**
   * This doc followed by a sentence, joined to the text before it with one space.
   *
   * @param template the sentence template, as for {@link #of}
   * @param args the positional arguments
   * @return a new doc
   */
  public Javadoc sentence(String template, Object... args) {
    List<Segment> next = new ArrayList<>(segments);
    if (!next.isEmpty()
        && !(next.getLast() instanceof LineBreak || next.getLast() instanceof Paragraph)) {
      next.add(new Text(" "));
    }
    next.addAll(parse(template, args));
    return new Javadoc(next);
  }

  /**
   * {@link #sentence} when {@code condition} holds, else this doc unchanged. The template is
   * checked either way.
   *
   * @param condition whether to add the sentence
   * @param template the sentence template, as for {@link #of}
   * @param args the positional arguments
   * @return a new doc, or this one
   */
  public Javadoc sentenceIf(boolean condition, String template, Object... args) {
    if (!condition) {
      parse(template, args);
      return this;
    }
    return sentence(template, args);
  }

  /**
   * This doc followed directly by the segments of {@code more}.
   *
   * @param more the doc to join on
   * @return a new doc
   */
  public Javadoc append(Javadoc more) {
    return append(more.segments);
  }

  /** This doc followed by a line break. */
  public Javadoc lineBreak() {
    return append(List.of(new LineBreak()));
  }

  /** This doc followed by a paragraph break: a blank line, then {@code <p>}. */
  public Javadoc paragraph() {
    return append(List.of(new Paragraph()));
  }

  /**
   * This doc followed by a block tag on its own line, after a blank line.
   *
   * @param name the tag name without {@code @}, e.g. {@code throws}
   * @param template the tag body template, as for {@link #of}
   * @param args the positional arguments
   * @return a new doc
   */
  public Javadoc blockTag(String name, String template, Object... args) {
    List<Segment> tag = new ArrayList<>();
    tag.add(new BlockTag(name));
    List<Segment> body = parse(template, args);
    if (!body.isEmpty()) {
      tag.add(new Text(" "));
      tag.addAll(body);
    }
    return append(tag);
  }

  /** Whether this javadoc renders anything (i.e. is non-blank). */
  public boolean present() {
    for (Segment segment : segments) {
      boolean content =
          switch (segment) {
            case Text t -> !t.text().isBlank();
            case ProtoComment p -> !p.text().isBlank();
            case Link _ -> true;
            case Code _ -> true;
            case Literal _ -> true;
            case BlockTag _ -> true;
            case LineBreak _ -> false;
            case Paragraph _ -> false;
          };
      if (content) {
        return true;
      }
    }
    return false;
  }

  /** The types this doc links to, for the file's import and collision resolution. */
  public Set<TypeRef> referencedTypes() {
    Set<TypeRef> refs = new LinkedHashSet<>();
    for (Segment segment : segments) {
      if (segment instanceof Link link) {
        refs.addAll(link.type().referencedTypes());
      }
    }
    return refs;
  }

  /**
   * The escaped text between the comment delimiters, before the {@code *} line prefixes: a {@code
   * \n} separates lines.
   *
   * @param ctx the render-time resolution context for linked types
   * @return the doc body
   */
  public String body(ResolutionContext ctx) {
    StringBuilder out = new StringBuilder();
    StringBuilder run = new StringBuilder();
    for (Segment segment : segments) {
      switch (segment) {
        case Text t -> run.append(t.text());
        case ProtoComment p -> run.append(p.text());
        default -> {
          appendEscaped(run, out);
          appendNonText(segment, ctx, out);
        }
      }
    }
    appendEscaped(run, out);
    return out.toString();
  }

  private static void appendNonText(Segment segment, ResolutionContext ctx, StringBuilder out) {
    switch (segment) {
      case Link l -> out.append("{@link ").append(l.type().render(ctx)).append('}');
      case Code c -> out.append("{@code ").append(c.code()).append('}');
      case Literal l -> out.append(l.value());
      case LineBreak _ -> out.append('\n');
      case Paragraph _ -> out.append("\n\n<p>");
      case BlockTag b -> out.append("\n\n@").append(b.name());
      case Text _, ProtoComment _ -> throw new IllegalStateException("text is escaped as a run");
    }
  }

  private Javadoc append(List<Segment> more) {
    List<Segment> next = new ArrayList<>(segments);
    next.addAll(more);
    return new Javadoc(next);
  }

  /** Parses a doc template with the {@link RawExpr} placeholder parser and maps it to segments. */
  private static List<Segment> parse(String template, Object... args) {
    RawExpr parsed = RawExpr.docTemplate(template, args);
    List<Segment> out = new ArrayList<>();
    for (RawExpr.Segment segment : parsed.segments()) {
      switch (segment) {
        case RawExpr.Text t -> out.add(new Text(t.text()));
        case RawExpr.Slot s -> out.add(slot(template, s, parsed.args().get(s.index())));
      }
    }
    return out;
  }

  private static Segment slot(String template, RawExpr.Slot slot, Object arg) {
    return switch (slot.kind()) {
      case TYPE -> {
        if (arg instanceof TypeRef.Named named) {
          yield new Link(named);
        }
        throw new IllegalArgumentException(
            "Javadoc template '"
                + template
                + "': slot "
                + slot.placeholder()
                + " links a type, so it takes a declared type, not "
                + arg);
      }
      case NAME -> new Code((String) arg);
      case STRING ->
          Code.holds((String) arg) ? new Code((String) arg) : new ProtoComment((String) arg);
      case LITERAL -> new Literal(String.valueOf(arg));
      case EXPR ->
          throw new IllegalArgumentException(
              "Javadoc template '"
                  + template
                  + "': slot "
                  + slot.placeholder()
                  + " is not a doc placeholder; a doc takes @T, @N, @S and @L");
    };
  }

  /**
   * Appends the pending text run escaped for a Javadoc body, then clears it. A line whose first
   * character after whitespace and {@code *} is {@code @} gets the entity for it, whether the line
   * starts in this run or in the output before it.
   */
  private static void appendEscaped(StringBuilder run, StringBuilder out) {
    String text = run.toString();
    run.setLength(0);
    boolean lineStart = atLineStart(out);
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      char next = i + 1 < text.length() ? text.charAt(i + 1) : '\0';
      if (c == '\n' || c == '\r') {
        out.append(c);
        lineStart = true;
        continue;
      }
      if (lineStart && c == '@') {
        out.append("&#64;");
      } else if (c == '&') {
        out.append("&amp;");
      } else if (c == '<') {
        out.append("&lt;");
      } else if (c == '>') {
        out.append("&gt;");
      } else if (c == '*' && next == '/') {
        out.append("*&#47;");
        i++;
      } else if (c == '\\' && next == 'u') {
        out.append("&#92;");
      } else if (c == '{' && next == '@') {
        out.append("&#123;");
      } else {
        out.append(c);
      }
      lineStart = lineStart && (Character.isWhitespace(c) || c == '*');
    }
  }

  /** Whether {@code out} ends on a line holding only whitespace and {@code *} so far. */
  private static boolean atLineStart(StringBuilder out) {
    for (int i = out.length() - 1; i >= 0; i--) {
      char c = out.charAt(i);
      if (c == '\n' || c == '\r') {
        return true;
      }
      if (!Character.isWhitespace(c) && c != '*') {
        return false;
      }
    }
    return true;
  }
}
