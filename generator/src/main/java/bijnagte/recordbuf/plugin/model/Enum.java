package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import io.soabase.recordbuilder.core.RecordBuilder;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view of a protobuf enum.
 *
 * @param name short name (last path component)
 * @param constants the enum's constants
 * @param deprecated {@code option deprecated = true}
 * @param comment leading doc comment, if captured
 * @param interfaces the fully-typed Java interfaces the enum should emit in an {@code implements}
 *     clause, as {@link TypeRef.Named} references, in declaration order and de-duplicated (never
 *     {@code null}); empty when none are declared. Parsed from the {@code
 *     recordbuf.java_enum_interface} option's FQN strings.
 */
// The record is deliberately named `Enum` because it is the first-class, 1:1 model of a protobuf
// `enum` keyword; the clash with `java.lang.Enum` is accepted rather than rename-rippling it
// through
// the whole model + generators.
@SuppressWarnings("AvoidCommonTypeNames")
@RecordBuilder
public record Enum(
    String name,
    List<EnumConstant> constants,
    boolean deprecated,
    @Nullable String comment,
    List<TypeRef> interfaces) {
  /**
   * Returns a new {@code EnumBuilder} for {@code Enum}; set each component on it, then call {@code
   * build()}.
   */
  public static EnumBuilder builder() {
    return EnumBuilder.builder();
  }

  /**
   * One entry in an enum.
   *
   * @param name the Java constant name: the upper-cased proto value name
   * @param number the proto number
   * @param deprecated {@code option deprecated = true} on the value
   * @param comment leading doc comment, if captured
   * @param aliases the other proto spellings merged into this constant because they upper-case to
   *     {@code name} (for example {@code moo} for {@code MOO}), in declaration order, never {@code
   *     null}; empty when no other value upper-cases to {@code name}. In a file with the Jackson
   *     surface, Jackson reads each as an alias of the constant.
   */
  @RecordBuilder
  public record EnumConstant(
      String name, int number, boolean deprecated, @Nullable String comment, List<String> aliases) {
    /**
     * Returns a new {@code EnumEnumConstantBuilder} for {@code EnumConstant}; set each component on
     * it, then call {@code build()}.
     */
    public static EnumEnumConstantBuilder builder() {
      return EnumEnumConstantBuilder.builder();
    }

    /**
     * Enforce the never-{@code null}, empty-default invariant on {@link #aliases} even when a
     * caller (or the record-builder's default initialization) supplies {@code null}.
     */
    public EnumConstant {
      aliases = (aliases == null) ? List.of() : List.copyOf(aliases);
    }
  }

  /**
   * Take defensive copies of {@link #constants} and {@link #interfaces} so a caller's list cannot
   * change the record. A {@code null} list becomes empty.
   */
  public Enum {
    constants = (constants == null) ? List.of() : List.copyOf(constants);
    interfaces = (interfaces == null) ? List.of() : List.copyOf(interfaces);
  }
}
