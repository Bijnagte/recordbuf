package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * How a message with {@code recordbuf.sealed} becomes a sealed interface, resolved by {@link
 * SealedMessages}.
 *
 * @param oneof the oneof that seals it: its own, or that of a view it requires
 * @param via the field of the message that flattens the sealed view, or {@code null} when the oneof
 *     is the message's own
 * @param variants the record of each member, in the order of the oneof, and last the one for no
 *     known member
 */
public record Sealing(Oneof oneof, @Nullable Field via, List<Variant> variants) {

  public Sealing {
    variants = List.copyOf(variants);
  }

  /**
   * One record of a sealed message.
   *
   * @param type the record's type, a sibling of the interface
   * @param member the member it is for, or {@code null} for no known member
   * @param message the member's message with its view facts, or {@code null} when the member is no
   *     generated message
   * @param accessor the name of the accessor of the member's value
   * @param viaType the variant of the sealed view that this one holds, or {@code null} when the
   *     oneof is the message's own
   */
  public record Variant(
      TypeRef.Named type,
      @Nullable Field member,
      @Nullable Message message,
      String accessor,
      TypeRef.@Nullable Named viaType) {}
}
