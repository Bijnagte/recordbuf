package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import io.soabase.recordbuilder.core.RecordBuilder;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view of a protobuf message.
 *
 * @param name short name (last path component)
 * @param type the record's own Java type as a {@link TypeRef.Named} — the declaring java package
 *     plus this message's short name, with any enclosing messages carried in its nesting chain (a
 *     nested message {@code Outer.Inner} is built as {@code ...Outer.sub("Inner")}). The writer
 *     layer reads it in place of reconstructing {@code named(pkg, cap(name))} per site; its {@link
 *     TypeRef.Named#fqn() fqn} is the fully-qualified name within this file.
 * @param fields direct fields, exclusive of oneof members: real {@code oneof{...}} members are
 *     routed into {@link #oneofs} (one nested sealed interface per oneof), while a proto3 {@code
 *     optional} scalar/enum's synthetic oneof stays a top-level field here. Map fields are expanded
 *     per {@link Field#isMap()}.
 * @param nestedMessages messages declared inside this one
 * @param nestedEnums enums declared inside this one
 * @param oneofs the real {@code oneof{...}} groups declared inside this one, in declaration order,
 *     each carrying its own members (never {@code null}; empty when the message has none). A
 *     proto3-optional scalar/enum is NOT an entry here (its synthetic oneof is skipped by the
 *     loader).
 * @param deprecated {@code option deprecated = true}
 * @param comment leading doc comment, if captured
 * @param interfaces the fully-typed Java interfaces the record should emit in an {@code implements}
 *     clause, as {@link TypeRef.Named} references, in declaration order and de-duplicated (never
 *     {@code null}); empty when none are declared. Parsed from the {@code recordbuf.java_interface}
 *     option's FQN strings.
 * @param protobufJava the java_package that hosts the equivalent protobuf-java reference {@code X}
 *     for a Layer B structural converter ({@code Interop.from}/{@code Interop.to}), or {@code null}
 *     when no converter is opt-ed in. {@code null} for every message except those that declare
 *     {@code recordbuf.protobuf_java}.
 * @param entity the resolved {@code recordbuf.entity} option — this message is an Apollo Federation
 *     entity with a single-field key — or {@code null} when absent
 * @param graphqlUsage the declared {@code recordbuf.graphql_usage} option (never {@code null});
 *     {@link GraphQlUsage#DEFAULT} when the message does not declare one
 */
@RecordBuilder
public record Message(
    String name,
    TypeRef.Named type,
    List<Field> fields,
    List<Message> nestedMessages,
    List<Enum> nestedEnums,
    List<Oneof> oneofs,
    boolean deprecated,
    @Nullable String comment,
    List<TypeRef> interfaces,
    @Nullable String protobufJava,
    @Nullable EntityKey entity,
    GraphQlUsage graphqlUsage) {
  /**
   * Returns a new {@code MessageBuilder} for {@code Message}; set each component on it, then call
   * {@code build()}.
   */
  public static MessageBuilder builder() {
    return MessageBuilder.builder();
  }

  public boolean hasNested() {
    return !nestedMessages.isEmpty() || !nestedEnums.isEmpty();
  }

  /**
   * Take defensive copies of the list components so a caller's list cannot change the record. A
   * {@code null} list (a caller or the record-builder's default initialization omitting it) becomes
   * empty, and a {@code null} {@link #graphqlUsage} becomes {@link GraphQlUsage#DEFAULT}.
   */
  public Message {
    fields = (fields == null) ? List.of() : List.copyOf(fields);
    nestedMessages = (nestedMessages == null) ? List.of() : List.copyOf(nestedMessages);
    nestedEnums = (nestedEnums == null) ? List.of() : List.copyOf(nestedEnums);
    interfaces = (interfaces == null) ? List.of() : List.copyOf(interfaces);
    oneofs = (oneofs == null) ? List.of() : List.copyOf(oneofs);
    if (protobufJava != null && protobufJava.isEmpty()) protobufJava = null;
    graphqlUsage = (graphqlUsage == null) ? GraphQlUsage.DEFAULT : graphqlUsage;
  }
}
