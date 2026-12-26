package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import io.soabase.recordbuilder.core.RecordBuilder;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view of a real protobuf {@code oneof} inside a {@link Message}.
 *
 * <p>The members live here and only here: the loader routes them out of the parent {@link
 * Message}'s flat {@link Message#fields() fields} list. One proto3 {@code oneof {...}} group
 * becomes one nested sealed interface on the generated record, with one {@code @Nullable}
 * component. A proto3-<em>optional</em> scalar or enum has a <i>synthetic</i> {@code oneofIndex},
 * which is not a real oneof: its member stays a top-level field and no entry is created for it.
 *
 * <p>The oneof's Java surface: a nested {@code sealed interface} named {@link #ifaceName()
 * ifaceName()}, with one record component of that type per oneof. It permits, per member, either
 * the member's own message or enum (an identity subtype) or a nested value record, named by {@link
 * #valueRecordName(Field)}, that carries a scalar or enum member's value.
 *
 * @param name the oneof's proto name
 * @param iface the nested sealed interface's fully-typed reference — the owner record's reference
 *     with the capitalized oneof name as the final segment (e.g. {@code Compat.Choice}); the loader
 *     owns it, so writers consume it instead of re-deriving a name string
 * @param descriptor the raw {@link OneofDescriptorProto}. The codec uses it to recover a member's
 *     raw protobuf type (for example whether the member is an {@code enum}), so the writers need no
 *     protobuf classes; never {@code null}
 * @param parentDescriptor the raw {@link DescriptorProto} of the owner message. The codec finds a
 *     member's raw field by tag through it, which is how a scalar or enum member's wire type is
 *     recovered; never {@code null}
 * @param members the declared members in declaration order, routed out of the parent's flat fields
 *     list; never {@code null} (empty is never emitted, since proto3 rejects empty oneof groups)
 * @param jsonOneof the {@code recordbuf.json_oneof} discriminator property name, or {@code null}
 *     when absent (the default is {@code <oneofName>}). The loader rejects it on a file without the
 *     Jackson surface
 * @param javaAnnotations the {@code recordbuf.oneof_java_annotation} values converted, in
 *     declaration order (never {@code null}); the sealed interface carries them
 * @param inline the members whose fields are beside the discriminator in JSON, or {@code null} when
 *     every member has a property of its own
 */
@RecordBuilder
public record Oneof(
    String name,
    TypeRef.Named iface,
    OneofDescriptorProto descriptor,
    DescriptorProto parentDescriptor,
    List<Field> members,
    @Nullable String jsonOneof,
    List<String> identityMembers,
    List<JavaAnnotation> javaAnnotations,
    @Nullable InlineMembers inline) {
  /**
   * Returns a new {@code OneofBuilder} for {@code Oneof}; set each component on it, then call
   * {@code build()}.
   */
  public static OneofBuilder builder() {
    return OneofBuilder.builder();
  }

  /**
   * Normalize a {@code null} members list to an empty one and keep the members list immutably owned
   * by this entry, mirroring {@link Message}'s invariant-on-its-owned-list style.
   */
  public Oneof {
    members = (members == null) ? List.of() : List.copyOf(members);
    identityMembers = (identityMembers == null) ? List.of() : List.copyOf(identityMembers);
    javaAnnotations = (javaAnnotations == null) ? List.of() : List.copyOf(javaAnnotations);
  }

  /**
   * Whether {@code member} is an identity subtype: its generated message or enum is itself the
   * sealed interface's permitted subtype, with no {@code <Cap>Value} wrapper. Decided by {@link
   * IdentityCases}; {@link IdentityCases#apply} records the decision here so every writer reads the
   * same answer.
   */
  public boolean isIdentity(Field member) {
    return identityMembers.contains(member.name());
  }

  /** Whether the fields of {@code member} are beside the discriminator in JSON. */
  public boolean isInline(Field member) {
    return inline != null && inline.properties().containsKey(member.name());
  }

  /**
   * The nested sealed interface's Java type name: the first-letter capitalization of the oneof's
   * camel-cased proto name. E.g. oneof {@code choice} -> {@code Choice}, oneof {@code my_member} ->
   * {@code MyMember}.
   */
  public String ifaceName() {
    return iface.shortName();
  }

  /**
   * The one record component's Java name: the camel-cased proto name of the group. E.g. oneof
   * {@code choice} -> {@code choice}; oneof {@code my_member} -> {@code myMember}. A name a
   * component cannot have gets a trailing underscore ({@link JavaNames#usable(String)}).
   */
  public String componentName() {
    return JavaNames.usable(JavaNames.camel(name));
  }

  /**
   * The oneof's JSON discriminator property, which is also its GraphQL field name: {@link
   * #jsonOneof()} when set, else the camel-cased proto name.
   */
  public String jsonProperty() {
    return jsonOneof != null ? jsonOneof : JavaNames.camel(name);
  }

  /**
   * The simple name of a oneof member's value record, nested in {@link #ifaceName()}: the
   * UpperCamelCase form of the member's camel-cased proto name plus {@code Value}. E.g. member
   * {@code oneof_uint32} -> {@code OneofUint32Value}, member {@code name} -> {@code NameValue}. The
   * record, codec and converter writers all name the record through this helper, so they agree.
   */
  public static String valueRecordName(Field member) {
    return JavaNames.cap(JavaNames.camel(member.name())) + "Value";
  }
}
