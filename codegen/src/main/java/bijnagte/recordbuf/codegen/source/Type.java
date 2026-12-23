package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.SourceRenderer;
import java.util.List;

/**
 * A top-level or nested type declaration: a {@link RecordSpec}, {@link ClassSpec}, {@link EnumSpec}
 * or {@link InterfaceSpec}. Each variant holds the members its kind can have; this interface
 * exposes what they share. The {@link SourceRenderer} renders a type's Javadoc first, then its
 * annotations one per line, then the header and the body.
 *
 * <pre>{@code
 * Type top = J.record(petType).public_().deprecated().build();
 * }</pre>
 */
public sealed interface Type permits RecordSpec, ClassSpec, EnumSpec, InterfaceSpec {
  /**
   * The declared type's canonical {@link TypeRef} identity: package, enclosing chain, short name.
   * The renderer emits only the short name in the declaration header (a nested type declares inside
   * its parent, so the header carries no qualifier) and pushes the short name onto the lexical
   * scope chain.
   */
  TypeRef name();

  Modifiers mods();

  Javadoc javadoc();

  /**
   * The uniform annotation list the node carries (the record/class/interface/enum and -- through
   * the same model -- their components, methods, params, and enum constants). Empty when none, so a
   * node without annotations renders none.
   */
  List<Annotation> annotations();

  /**
   * This type with {@code annotation} ahead of the annotations it has.
   *
   * <pre>{@code top.annotated(J.annotation(generatedType, J.arg("value", "my-generator")))}</pre>
   *
   * @param annotation the annotation to add
   * @return a copy of this type
   */
  Type annotated(Annotation annotation);

  /** The nested types (each a nested {@link Type}); every variant may nest. */
  List<Type> nested();
}
