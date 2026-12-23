package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Javadoc;
import org.jspecify.annotations.Nullable;

/**
 * The Javadoc of a type that comes from the proto: the proto's own comment, or a description when
 * it has none, so no generated type is without Javadoc. That the file is generated is not said here
 * but once per file, by {@link GeneratedFiles#javaSource}.
 */
public final class GeneratedDocs {

  private GeneratedDocs() {}

  /**
   * The proto comment when present, else the {@code fallback} description. The proto comment is
   * embedded escaped ({@link J#protoComment}), so a comment end or a backslash in it cannot break
   * the file.
   *
   * <pre>{@code GeneratedDocs.type(message.comment(), J.doc("Builder of @T0.", recordType))}</pre>
   *
   * @param protoComment the proto comment, or {@code null}
   * @param fallback the description used when there is no proto comment
   * @return the doc
   */
  public static Javadoc type(@Nullable String protoComment, Javadoc fallback) {
    return protoComment != null && !protoComment.isBlank()
        ? J.protoComment(protoComment)
        : fallback;
  }
}
