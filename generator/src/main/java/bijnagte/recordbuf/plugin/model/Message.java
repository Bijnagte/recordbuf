package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import io.soabase.recordbuilder.core.RecordBuilder;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view of a protobuf message.
 *
 * @param name short name (last path component)
 * @param type the record's own Java type: the declaring java package plus this message's name, with
 *     enclosing messages in the nesting chain (a nested {@code Outer.Inner} is {@code
 *     Outer.sub("Inner")}). Writers read it rather than rebuilding the name
 * @param fields direct fields, excluding real oneof members, which are in {@link #oneofs}. A proto3
 *     {@code optional} scalar or enum stays a top-level field here. Map fields are expanded (see
 *     {@link Field#isMap()})
 * @param nestedMessages messages declared inside this one
 * @param nestedEnums enums declared inside this one
 * @param oneofs the real {@code oneof{...}} groups declared inside this one, in declaration order;
 *     never {@code null}, empty when the message has none. A proto3 {@code optional} scalar or enum
 *     is not an entry here
 * @param deprecated {@code option deprecated = true}
 * @param comment leading doc comment, if captured
 * @param interfaces the fully-typed Java interfaces the record should emit in an {@code implements}
 *     clause, as {@link TypeRef.Named} references, in declaration order and de-duplicated (never
 *     {@code null}); empty when none are declared. Parsed from the {@code recordbuf.java_interface}
 *     option's FQN strings.
 * @param protobufJava the java_package hosting the protobuf-java reference {@code X} that the
 *     {@code Interop} converter maps to, or {@code null}. Set only when the message declares {@code
 *     recordbuf.protobuf_java}
 * @param entity the resolved {@code recordbuf.entity} option — this message is an Apollo Federation
 *     entity with a single-field key — or {@code null} when absent
 * @param javaAnnotations the {@code recordbuf.java_annotation} values converted, in declaration
 *     order (never {@code null}); empty when none are declared. The record carries them after the
 *     annotations recordbuf emits itself
 * @param carrierAnnotations the file's {@code recordbuf.carrier_java_annotation} values converted,
 *     in declaration order (never {@code null}); the same list on every message of the file. The
 *     record's oneof holder components, {@code jsonExtras} and {@code unknownFields} carry them
 * @param graphqlUsage the declared {@code recordbuf.graphql_usage} option (never {@code null});
 *     {@link GraphQlUsage#DEFAULT} when the message does not declare one
 * @param view the resolved {@code recordbuf.view} option — this message is a view other messages
 *     can flatten — or {@code null} when absent
 * @param viewInterface the Java type of this message's view interface, set by {@link Views} when
 *     the message is a view, declared or inferred within the run, and {@code null} otherwise. It is
 *     a sibling of the record: top-level in the record's package, or nested in the same enclosing
 *     record
 * @param keyView whether this message's record gets {@code toKey()}, set by {@link Views}: true for
 *     every view, declared or inferred, so the method exists wherever a key or ref uses the view.
 *     {@code toKey()} drops the carriers so a decoded id matches a loader key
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
    GraphQlUsage graphqlUsage,
    List<JavaAnnotation> javaAnnotations,
    List<JavaAnnotation> carrierAnnotations,
    @Nullable ViewDeclaration view,
    TypeRef.@Nullable Named viewInterface,
    boolean keyView) {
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
    if (protobufJava != null && protobufJava.isEmpty()) {
      protobufJava = null;
    }
    graphqlUsage = (graphqlUsage == null) ? GraphQlUsage.DEFAULT : graphqlUsage;
    javaAnnotations = (javaAnnotations == null) ? List.of() : List.copyOf(javaAnnotations);
    carrierAnnotations = (carrierAnnotations == null) ? List.of() : List.copyOf(carrierAnnotations);
  }
}
