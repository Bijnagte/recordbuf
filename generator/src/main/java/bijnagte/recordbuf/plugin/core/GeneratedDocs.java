package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Javadoc;
import org.jspecify.annotations.Nullable;

/**
 * Builds the uniform, type-level Javadoc recordbuf emits on its generated types.
 *
 * <p>The result is either the proto's own comment (when present) or a generated fallback: the fixed
 * {@link GeneratedFiles#MARKER} line followed by a short, type-specific {@code description}. Every
 * generated type (record, enum, enum constant, and the derived Builder / Codec / Interop / builder
 * / build) routes its type-level Javadoc through {@link #type}, so the marker is uniform across the
 * generated output and a generated type is never Javadoc-less.
 */
public final class GeneratedDocs {

  private GeneratedDocs() {}

  /**
   * The type-level Javadoc: the proto comment when present, else {@link GeneratedFiles#MARKER} plus
   * a type-specific {@code description}. Pass a {@code null} (or blank) {@code protoComment} for a
   * derived type that has no proto comment of its own (Builder, Codec, Interop, builder, build) --
   * those always take the marker + description branch. The proto comment is embedded escaped
   * ({@link Javadoc#protoComment}), so a comment end or a backslash in it cannot break the file.
   */
  public static Javadoc type(@Nullable String protoComment, String description) {
    if (protoComment != null && !protoComment.isBlank()) {
      return Javadoc.protoComment(protoComment);
    }
    return Javadoc.builder().text(GeneratedFiles.MARKER, "\n", description).build();
  }
}
