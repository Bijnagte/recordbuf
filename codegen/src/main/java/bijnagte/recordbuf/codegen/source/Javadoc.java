package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.ResolutionContext;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * A Javadoc block comment for a declaration. It is either an immutable sequence of typed {@link
 * Segment}s, built from typed templates ({@link #of}, {@link #sentence}, {@link #protoComment} and
 * the other factories), or a legacy {@link #raw()} string. An empty or blank doc renders nothing;
 * otherwise it renders as a {@code /**}-delimited block comment.
 *
 * <p>A doc template uses the {@link RawExpr} placeholders with doc meanings:
 *
 * <ul>
 *   <li>{@code @T0}: a {@link TypeRef.Named}, rendered as a link to its erasure and joined to the
 *       file's import and collision resolution; a primitive or array type is rejected
 *   <li>{@code @N0}: a Java identifier or dotted chain, rendered as a code span
 *   <li>{@code @S0}: a {@link String}, rendered as a code span without HTML escaping; unbalanced
 *       braces, a comment end and a unicode-escape prefix are rejected, because a code span cannot
 *       escape them
 *   <li>{@code @L0}: an {@code Integer} or {@code Boolean}, rendered as plain text
 *   <li>{@code @E0}: rejected, because a doc has no expressions
 * </ul>
 *
 * <p>Template text and proto comments are escaped when rendered, each character below becoming an
 * HTML entity: an ampersand and angle brackets, the slash of a comment end, a backslash before
 * {@code u} (javac reads unicode escapes inside comments) and the brace of an inline tag opener. A
 * proto-comment line whose first non-whitespace character is {@code @} gets the entity for it, so
 * it never starts a block tag. A literal link or code inline tag in template text is rejected: pass
 * the type through {@code @T} or the name through {@code @N}.
 *
 * <pre>{@code
 * J.doc("Decodes a @T0.", messageType).paragraph().sentence("Unknown fields are kept.");
 * }</pre>
 *
 * @param raw the legacy text, rendered with HTML escaping only; {@code null} for a segment doc
 * @param segments the typed segments, in order; empty for a legacy doc
 */
public record Javadoc(@Nullable String raw, List<Segment> segments) {

  /** Copies the segments and rejects a doc that is both legacy text and segments. */
  public Javadoc {
    segments = List.copyOf(segments);
    if (raw != null && !segments.isEmpty()) {
      throw new IllegalArgumentException("A Javadoc is either raw text or segments, not both");
    }
  }

  /** A legacy doc from raw text, rendered with HTML escaping only. */
  public Javadoc(@Nullable String raw) {
    this(raw, List.of());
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
      if (code.contains("*/") || code.contains("\\u")) {
        throw new IllegalArgumentException(
            "Javadoc {@code} content '"
                + code
                + "' contains '*/' or a backslash-u, which cannot be escaped inside {@code}");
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
      if (depth != 0) {
        throw new IllegalArgumentException(
            "Javadoc {@code} content '" + code + "' has unbalanced braces");
      }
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
  public static Javadoc empty() {
    return new Javadoc(null);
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
  public static Javadoc of(String template, Object... args) {
    return new Javadoc(null, parse(template, args));
  }

  /**
   * A doc holding a {@code .proto} comment, escaped when rendered. A comment without a comment end,
   * a unicode-escape prefix, a line starting with {@code @} or an inline tag opener renders as a
   * legacy {@code new Javadoc(comment)} does.
   *
   * @param text the comment as protoc reports it
   * @return a new doc
   */
  public static Javadoc protoComment(String text) {
    return new Javadoc(null, List.of(new ProtoComment(text)));
  }

  /**
   * This doc followed by a sentence, joined to the text before it with one space.
   *
   * @param template the sentence template, as for {@link #of}
   * @param args the positional arguments
   * @return a new doc
   */
  public Javadoc sentence(String template, Object... args) {
    List<Segment> next = new ArrayList<>(segmentsToExtend());
    if (!next.isEmpty()
        && !(next.getLast() instanceof LineBreak || next.getLast() instanceof Paragraph)) {
      next.add(new Text(" "));
    }
    next.addAll(parse(template, args));
    return new Javadoc(null, next);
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
   * This doc followed directly by the segments of {@code more}, which must be a segment doc.
   *
   * @param more the doc to join on
   * @return a new doc
   */
  public Javadoc append(Javadoc more) {
    return append(more.segmentsToExtend());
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
    if (raw != null) {
      return !raw.isBlank();
    }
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
   * \n} separates lines. A legacy doc returns its raw text unescaped.
   *
   * @param ctx the render-time resolution context for linked types
   * @return the doc body
   */
  public String body(ResolutionContext ctx) {
    if (raw != null) {
      return raw;
    }
    StringBuilder out = new StringBuilder();
    for (Segment segment : segments) {
      switch (segment) {
        case Text t -> appendEscaped(t.text(), false, out);
        case ProtoComment p -> appendEscaped(p.text(), true, out);
        case Link l -> out.append("{@link ").append(l.type().render(ctx)).append('}');
        case Code c -> out.append("{@code ").append(c.code()).append('}');
        case Literal l -> out.append(l.value());
        case LineBreak _ -> out.append('\n');
        case Paragraph _ -> out.append("\n\n<p>");
        case BlockTag b -> out.append("\n\n@").append(b.name());
      }
    }
    return out.toString();
  }

  public static Builder builder() {
    return new Builder();
  }

  private Javadoc append(List<Segment> more) {
    List<Segment> next = new ArrayList<>(segmentsToExtend());
    next.addAll(more);
    return new Javadoc(null, next);
  }

  private List<Segment> segmentsToExtend() {
    if (raw != null) {
      throw new IllegalStateException("A raw-text Javadoc cannot be extended with segments");
    }
    return segments;
  }

  /** Parses a doc template with the {@link RawExpr} placeholder parser and maps it to segments. */
  private static List<Segment> parse(String template, Object... args) {
    RawExpr parsed = RawExpr.unchecked(template, args);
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
      case NAME, STRING -> new Code((String) arg);
      case LITERAL -> new Literal(String.valueOf(arg));
      case EXPR, LEGACY ->
          throw new IllegalArgumentException(
              "Javadoc template '"
                  + template
                  + "': slot "
                  + slot.placeholder()
                  + " is not a doc placeholder; a doc takes @T, @N, @S and @L");
    };
  }

  /**
   * Appends {@code text} escaped for a Javadoc body. With {@code protoLines}, a line whose first
   * non-whitespace character is {@code @} gets its entity instead.
   */
  private static void appendEscaped(String text, boolean protoLines, StringBuilder out) {
    boolean lineStart = true;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      char next = i + 1 < text.length() ? text.charAt(i + 1) : '\0';
      if (c == '\n' || c == '\r') {
        out.append(c);
        lineStart = true;
        continue;
      }
      if (protoLines && lineStart && c == '@') {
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
      lineStart = lineStart && Character.isWhitespace(c);
    }
  }

  /**
   * A fluent builder that accumulates one or more text segments, concatenated (joined together)
   * into the javadoc rendered text.
   */
  public static final class Builder {
    private final StringBuilder text = new StringBuilder();

    private Builder() {}

    /**
     * Appends one or more text segments. All segments -- across this call and any others -- are
     * concatenated in order into the rendered javadoc; a single call may take several varargs
     * segments, so repeated calls are not required. Null is a no-op: a {@code null} vararg array or
     * any {@code null} element renders nothing, so a nullable source segment can pass straight
     * through (a {@code null} segment yields no text, exactly like a blank comment).
     */
    public Builder text(String... segments) {
      if (segments != null) {
        for (String segment : segments) {
          if (segment != null) {
            text.append(segment);
          }
        }
      }
      return this;
    }

    /** Joins the accumulated segments into a {@link Javadoc}; no segments renders nothing. */
    public Javadoc build() {
      return text.length() == 0 ? Javadoc.empty() : new Javadoc(text.toString());
    }
  }
}
