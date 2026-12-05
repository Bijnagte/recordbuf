package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Javadoc;
import org.jspecify.annotations.Nullable;

/**
 * Builds the uniform, type-level Javadoc recordbuf emits on its generated types.
 *
 * <p>The result is either the proto's own comment (when present) or a generated fallback: the fixed
 * {@link GeneratedFiles#MARKER} line followed by a short, type-specific description. Every
 * generated type (record, enum, enum constant, and the derived Builder / Codec / Interop / builder
 * / build) routes its type-level Javadoc through {@link #type} or {@link #generated}, so the marker
 * is uniform across the generated output, owned here, and a generated type is never Javadoc-less.
 */
public final class GeneratedDocs {

  private GeneratedDocs() {}

  /**
   * The generated Javadoc: {@link GeneratedFiles#MARKER}, a line break, then the description built
   * from a doc template ({@link J#doc}).
   *
   * <pre>{@code GeneratedDocs.generated("Wire codec for the @N0 record.", "Pet")}</pre>
   *
   * @param template the description, a doc template
   * @param args the template arguments
   * @return the doc
   */
  public static Javadoc generated(String template, Object... args) {
    return J.doc(GeneratedFiles.MARKER).lineBreak().sentence(template, args);
  }

  /**
   * The type-level Javadoc: the proto comment when present, else {@link GeneratedFiles#MARKER} plus
   * the {@code fallback} description. Pass a {@code null} (or blank) {@code protoComment} for a
   * derived type that has no proto comment of its own (Builder, Codec, Interop, builder, build) --
   * those always take the marker + description branch. The proto comment is embedded escaped
   * ({@link J#protoComment}), so a comment end or a backslash in it cannot break the file.
   *
   * <pre>{@code GeneratedDocs.type(message.comment(), J.doc("Builder of @T0.", recordType))}</pre>
   *
   * @param protoComment the proto comment, or {@code null}
   * @param fallback the description used when there is no proto comment
   * @return the doc
   */
  public static Javadoc type(@Nullable String protoComment, Javadoc fallback) {
    if (protoComment != null && !protoComment.isBlank()) {
      return J.protoComment(protoComment);
    }
    return J.doc(GeneratedFiles.MARKER).lineBreak().append(fallback);
  }

  /**
   * As {@link #type(String, Javadoc)}, with the fallback description given as plain text, rendered
   * with HTML escaping only. The avro, graphql and grpc mappings call this form until they move to
   * a doc template.
   *
   * @param protoComment the proto comment, or {@code null}
   * @param description the fallback description as text
   * @return the doc
   */
  public static Javadoc type(@Nullable String protoComment, String description) {
    if (protoComment != null && !protoComment.isBlank()) {
      return J.protoComment(protoComment);
    }
    return Javadoc.builder().text(GeneratedFiles.MARKER, "\n", description).build();
  }
}
