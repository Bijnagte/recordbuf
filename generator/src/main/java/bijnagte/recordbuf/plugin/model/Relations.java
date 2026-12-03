package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.plugin.types.ProtoScalar;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Validates {@code recordbuf.ref} relationships and {@code recordbuf.entity} keys against the
 * request's {@link FileTable}, and resolves a relationship's target and key.
 *
 * <p>Relationships are model metadata, so a bad one fails generation whether or not any bridge
 * reads it. The referenced message may live in another file of the request, so everything here
 * works on the descriptors the table holds rather than on loaded models.
 */
final class Relations {

  /**
   * A {@code recordbuf.ref} option as written: the type name unresolved, the key {@code null} when
   * absent.
   */
  record RefOption(String type, String edge, @Nullable String key) {}

  private static final String DEFAULT_KEY_FIELD = "id";

  /** Scalars that cannot key an entity: bytes has no useful identity, floats no exact equality. */
  private static final Set<FieldDescriptorProto.Type> UNKEYABLE_TYPES =
      Set.of(
          FieldDescriptorProto.Type.TYPE_BYTES,
          FieldDescriptorProto.Type.TYPE_FLOAT,
          FieldDescriptorProto.Type.TYPE_DOUBLE);

  private final FileTable table;

  Relations(FileTable table) {
    this.table = table;
  }

  /**
   * Resolves the relationship declared on {@code field} of {@code owner}, failing generation when
   * it cannot hold.
   *
   * @param targetFqn the option's type name resolved to a proto FQN by the caller's scope rules
   */
  Ref resolveRef(
      DescriptorProto owner, FieldDescriptorProto field, RefOption option, String targetFqn) {
    String where = "recordbuf.ref on field \"" + field.getName() + "\"";
    if (option.type().isEmpty()) {
      throw new IllegalStateException(where + " has an empty type; it must name a message");
    }
    if (option.edge().isEmpty()) {
      throw new IllegalStateException(where + " has an empty edge; it must name the edge field");
    }
    if (field.hasOneofIndex() && !field.getProto3Optional()) {
      throw new IllegalStateException(
          where + " is on a oneof member; relationships on oneof members are not supported");
    }
    if (isMapField(owner, field)) {
      throw new IllegalStateException(
          where + " is on a map field; relationships on map fields are not supported");
    }
    if (!ModelLoader.isScalar(field.getType())) {
      throw new IllegalStateException(
          where + " must be on a singular or repeated scalar id field (the field is not a scalar)");
    }
    DescriptorProto target = findMessage(targetFqn);
    if (target == null) {
      throw new IllegalStateException(
          where + " names type \"" + option.type() + "\", which is not a message in this request");
    }
    String keyName = option.key();
    if (keyName != null && keyName.isEmpty()) {
      throw new IllegalStateException(where + " has an empty key; omit it or name a field");
    }
    if (keyName == null) {
      EntityKey targetEntity = ProtoOptions.entity(target.getOptions());
      keyName = targetEntity != null ? targetEntity.field() : DEFAULT_KEY_FIELD;
    }
    FieldDescriptorProto keyField = findField(target, keyName);
    if (keyField == null) {
      throw new IllegalStateException(
          where
              + " names key \""
              + keyName
              + "\", but message "
              + target.getName()
              + " has no such field");
    }
    if (!isSingularScalar(keyField)) {
      throw new IllegalStateException(
          where
              + " names key \""
              + keyName
              + "\" of message "
              + target.getName()
              + ", which is not a singular scalar or format field");
    }
    if (isOneofMember(keyField)) {
      throw new IllegalStateException(
          where
              + " names key \""
              + keyName
              + "\" of message "
              + target.getName()
              + ", which is a oneof member; a key must be a field that is always present");
    }
    if (ProtoOptions.jsonIgnored(keyField.getOptions())) {
      throw new IllegalStateException(
          where
              + " names key \""
              + keyName
              + "\" of message "
              + target.getName()
              + ", which is json_ignored; the key must be on the JSON surfaces");
    }
    String idType = elementType(field);
    String keyType = elementType(keyField);
    if (!idType.equals(keyType)) {
      throw new IllegalStateException(
          where
              + " holds "
              + idType
              + ", but key \""
              + keyName
              + "\" of message "
              + target.getName()
              + " is "
              + keyType
              + "; the id field and the key must have the same record type");
    }
    // A json_ignored field is off every JSON surface, so its name is free for an edge.
    for (FieldDescriptorProto sibling : owner.getFieldList()) {
      if (!ProtoOptions.jsonIgnored(sibling.getOptions())
          && jsonName(sibling).equals(option.edge())) {
        throw new IllegalStateException(
            where
                + " names edge \""
                + option.edge()
                + "\", which is already the JSON name of field \""
                + sibling.getName()
                + "\"");
      }
    }
    return Ref.builder().target(targetFqn).edge(option.edge()).key(keyName).build();
  }

  /**
   * Fails generation when {@code entity}'s key is not a singular, always-present string, integer or
   * bool field (or format field) of {@code message}, or when a non-resolvable entity holds more
   * than its key field.
   */
  void requireValidEntity(DescriptorProto message, EntityKey entity) {
    String where = "recordbuf.entity on message \"" + message.getName() + "\"";
    if (entity.field().isEmpty()) {
      throw new IllegalStateException(where + " has an empty key; it must name a field");
    }
    FieldDescriptorProto keyField = findField(message, entity.field());
    if (keyField == null) {
      throw new IllegalStateException(
          where + " names key \"" + entity.field() + "\", but the message has no such field");
    }
    if (!isSingularScalar(keyField)) {
      throw new IllegalStateException(
          where
              + " names key \""
              + entity.field()
              + "\", which is not a singular scalar or format field");
    }
    if (isOneofMember(keyField)) {
      throw new IllegalStateException(
          where
              + " names key \""
              + entity.field()
              + "\", which is a oneof member; a key must be a field that is always present");
    }
    if (UNKEYABLE_TYPES.contains(keyField.getType())) {
      throw new IllegalStateException(
          where
              + " names key \""
              + entity.field()
              + "\", which is of type "
              + keyField.getType().name().substring("TYPE_".length()).toLowerCase(Locale.ROOT)
              + "; a key must be a string, integer or bool field");
    }
    if (!entity.resolvable() && message.getFieldCount() != 1) {
      throw new IllegalStateException(
          where
              + " is not resolvable, so it is a stub that must hold only its key field \""
              + entity.field()
              + "\" (it has "
              + message.getFieldCount()
              + " fields)");
    }
  }

  /** Fails generation when two fields of one message declare the same edge name. */
  static void requireUniqueEdges(String messageName, List<Field> fields) {
    Map<String, Field> byEdge = new HashMap<>();
    for (Field f : fields) {
      Ref ref = f.ref();
      if (ref == null) continue;
      Field earlier = byEdge.putIfAbsent(ref.edge(), f);
      if (earlier != null) {
        throw new IllegalStateException(
            "message "
                + messageName
                + ": fields \""
                + earlier.name()
                + "\" and \""
                + f.name()
                + "\" both declare the edge \""
                + ref.edge()
                + "\"");
      }
    }
  }

  // --- descriptor helpers ---

  // A proto FQN has no empty segments, so split's drop-trailing-empties behavior is moot here.
  @SuppressWarnings("StringSplitter")
  private @Nullable DescriptorProto findMessage(String protoFqn) {
    String fileName = table.fileNameOf(protoFqn);
    FileDescriptorProto file = fileName == null ? null : table.byName(fileName);
    if (file == null) return null;
    String relative = protoFqn;
    if (!file.getPackage().isEmpty()) {
      if (!protoFqn.startsWith(file.getPackage() + ".")) return null;
      relative = protoFqn.substring(file.getPackage().length() + 1);
    }
    List<DescriptorProto> level = file.getMessageTypeList();
    DescriptorProto found = null;
    for (String segment : relative.split("\\.")) {
      found = null;
      for (DescriptorProto candidate : level) {
        if (candidate.getName().equals(segment)) {
          found = candidate;
          break;
        }
      }
      if (found == null) return null;
      level = found.getNestedTypeList();
    }
    return found;
  }

  private static @Nullable FieldDescriptorProto findField(DescriptorProto message, String name) {
    for (FieldDescriptorProto f : message.getFieldList()) {
      if (f.getName().equals(name)) return f;
    }
    return null;
  }

  /** A member of a real oneof; a proto3 {@code optional} field only has a synthetic one. */
  private static boolean isOneofMember(FieldDescriptorProto f) {
    return f.hasOneofIndex() && !f.getProto3Optional();
  }

  private static boolean isSingularScalar(FieldDescriptorProto f) {
    return ModelLoader.isScalar(f.getType())
        && f.getLabel() != FieldDescriptorProto.Label.LABEL_REPEATED;
  }

  private static boolean isMapField(DescriptorProto owner, FieldDescriptorProto f) {
    if (f.getLabel() != FieldDescriptorProto.Label.LABEL_REPEATED
        || f.getType() != FieldDescriptorProto.Type.TYPE_MESSAGE) {
      return false;
    }
    String typeName = f.getTypeName();
    String shortName = typeName.substring(typeName.lastIndexOf('.') + 1);
    return owner.getNestedTypeList().stream()
        .anyMatch(n -> n.getOptions().getMapEntry() && n.getName().equals(shortName));
  }

  /**
   * The record element type of an id or key field, as a fully-qualified name: its {@code java_type}
   * when set, else the boxed type of its proto scalar.
   */
  private static String elementType(FieldDescriptorProto f) {
    String javaType = ProtoOptions.javaType(f.getOptions());
    if (javaType != null && !javaType.isEmpty()) return javaType;
    return ModelLoader.scalarReference(ProtoScalar.of(ModelLoader.scalarTypeName(f.getType())))
        .fqn();
  }

  private static String jsonName(FieldDescriptorProto f) {
    String option = ProtoOptions.jsonName(f.getOptions());
    return option.isEmpty() ? JavaNames.camel(f.getName()) : option;
  }
}
