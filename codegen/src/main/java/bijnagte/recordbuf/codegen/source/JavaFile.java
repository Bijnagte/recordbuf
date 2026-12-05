package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import java.util.Set;

/**
 * A Java source file: a package, one top-level {@link Type} and the {@link TypeCollector} that
 * resolves every referenced type to a short name plus an import, or to its qualified name on a
 * collision. {@link #toSource()} renders the package line, the imports and the type; the header is
 * not rendered.
 *
 * <p>{@code externalRefs} are types that join import resolution without appearing in the tree: the
 * record's own type, which claims its short name, and for an Avro converter the Avro record it
 * imports.
 *
 * <pre>{@code
 * J.javaFile("com.example", J.record(petType).public_().build(), Set.of()).toSource();
 * }</pre>
 */
public record JavaFile(
    String packageName, Javadoc header, Type top, TypeCollector ci, Set<TypeRef> externalRefs) {

  /** Backwards-compatible constructor: external refs default to empty. */
  public JavaFile(String packageName, Javadoc header, Type top, TypeCollector ci) {
    this(packageName, header, top, ci, Set.of());
  }

  /** A file with its own {@link TypeCollector} for {@code packageName} and no external refs. */
  public JavaFile(String packageName, Javadoc header, Type top) {
    this(packageName, header, top, new TypeCollector(packageName), Set.of());
  }

  /** A file with its own {@link TypeCollector} for {@code packageName}. */
  public JavaFile(String packageName, Javadoc header, Type top, Set<TypeRef> externalRefs) {
    this(packageName, header, top, new TypeCollector(packageName), externalRefs);
  }

  /** A {@code null} external-ref set is treated as empty. */
  public JavaFile {
    externalRefs = externalRefs == null ? Set.of() : externalRefs;
  }

  /** The rendered source of this file. */
  public String toSource() {
    return SourceRenderer.render(this);
  }
}
