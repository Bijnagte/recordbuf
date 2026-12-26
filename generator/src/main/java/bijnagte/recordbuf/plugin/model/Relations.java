package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.plugin.types.ProtoScalar;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
   * it cannot hold. A scalar id field matches a scalar key of the same record type; an id view
   * field (a message field, singular or repeated) matches a key that is a flattened field of the
   * same view.
   *
   * @param targetFqn the option's type name resolved to a proto FQN by the caller's scope rules
   * @param jackson whether the file has Jackson on; without it there is no GraphQL type whose
   *     fields, named by the JSON names, the edge could clash with
   */
  Ref resolveRef(
      DescriptorProto owner,
      FieldDescriptorProto field,
      RefOption option,
      String targetFqn,
      boolean jackson) {
    String where = "recordbuf.ref on field \"" + field.getName() + "\"";
    if (option.type().isEmpty()) {
      throw new IllegalStateException(where + " has an empty type; it must name a message");
    }
    if (option.edge().isEmpty()) {
      throw new IllegalStateException(where + " has an empty edge; it must name the edge field");
    }
    if (FieldFacts.isOneofMember(field)) {
      throw new IllegalStateException(
          where + " is on a oneof member; relationships on oneof members are not supported");
    }
    if (isMapField(owner, field)) {
      throw new IllegalStateException(
          where + " is on a map field; relationships on map fields are not supported");
    }
    if (ProtoOptions.flatten(field.getOptions())) {
      throw new IllegalStateException(
          where
              + " is on a flattened field; a relationship's id field must not be flattened, so"
              + " declare the id view field without recordbuf.flatten");
    }
    boolean viewId = field.getType() == FieldDescriptorProto.Type.TYPE_MESSAGE;
    if (!viewId && !ModelLoader.isScalar(field.getType())) {
      throw new IllegalStateException(
          where
              + " must be on a singular or repeated scalar id field, or an id view field (the"
              + " field is not a scalar)");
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
    boolean viewKey = isFlattenedView(keyField);
    if (!viewKey && !isSingularScalar(keyField)) {
      throw new IllegalStateException(
          where
              + " names key \""
              + keyName
              + "\" of message "
              + target.getName()
              + ", which is not a singular scalar or format field, nor a flattened view field");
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
    if (viewKey) {
      requireKeyableLeaves(
          where + " names key \"" + keyName + "\" of message " + target.getName(), keyField);
    }
    String idType = viewId ? viewType(field) : elementType(field);
    String keyType = viewKey ? viewType(keyField) : elementType(keyField);
    if (viewId || viewKey) {
      if (!viewId || !viewKey || !idType.equals(keyType)) {
        throw new IllegalStateException(
            where
                + " holds "
                + (viewId ? "id view " : "")
                + idType
                + ", but key \""
                + keyName
                + "\" of message "
                + target.getName()
                + (viewKey ? " is the id view " : " is the scalar ")
                + keyType
                + "; an id view field and a view key must hold the same id view");
      }
    } else if (!idType.equals(keyType)) {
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
    for (FieldDescriptorProto sibling : owner.getFieldList()) {
      if (jackson && jsonName(sibling).equals(option.edge())) {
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
   * bool field (or format field) of {@code message}, nor a {@code not_null} flattened id view whose
   * leaves all are, or when a non-resolvable entity holds more than its key field.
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
    boolean viewKey = isFlattenedView(keyField);
    if (!viewKey && !isSingularScalar(keyField)) {
      throw new IllegalStateException(
          where
              + " names key \""
              + entity.field()
              + "\", which is not a singular scalar or format field, nor a flattened view field");
    }
    if (isOneofMember(keyField)) {
      throw new IllegalStateException(
          where
              + " names key \""
              + entity.field()
              + "\", which is a oneof member; a key must be a field that is always present");
    }
    if (viewKey) {
      if (!isNotNull(keyField)) {
        throw new IllegalStateException(
            where
                + " names key \""
                + entity.field()
                + "\", a nullable flattened id view; drop (recordbuf.flatten).nullable, as an entity"
                + " always has its key");
      }
      requireKeyableLeaves(where + " names key \"" + entity.field() + "\"", keyField);
    } else if (UNKEYABLE_TYPES.contains(keyField.getType())) {
      throw new IllegalStateException(
          where
              + " names key \""
              + entity.field()
              + "\", which is of type "
              + ModelLoader.scalarTypeName(keyField.getType())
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
      if (ref == null) {
        continue;
      }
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

  // --- id views ---

  /**
   * Fails generation unless every leaf of the id view {@code keyField} holds is a keyable singular
   * scalar: its own fields and, transitively, those of each view it flattens. A leaf may not be a
   * oneof member, a repeated or message field (other than a flattened view), bytes or a float.
   *
   * @param where the start of the failure message, naming the option and the key
   */
  private void requireKeyableLeaves(String where, FieldDescriptorProto keyField) {
    requireKeyableLeaves(where, keyField, new HashSet<>());
  }

  private void requireKeyableLeaves(
      String where, FieldDescriptorProto viewField, Set<String> visiting) {
    String viewFqn = viewType(viewField);
    DescriptorProto view = findMessage(viewFqn);
    if (view == null) {
      throw new IllegalStateException(
          where + ", whose type " + viewFqn + " is not a message in this request");
    }
    if (!visiting.add(viewFqn)) {
      // A cycle in the flatten graph; the view index reports it.
      return;
    }
    for (FieldDescriptorProto leaf : view.getFieldList()) {
      String leafName = viewFqn + "." + leaf.getName();
      if (isOneofMember(leaf)) {
        throw new IllegalStateException(
            where
                + ", whose id view leaf "
                + leafName
                + " is a oneof member; a key must be a field that is always present");
      }
      if (isFlattenedView(leaf)) {
        requireKeyableLeaves(where, leaf, visiting);
        continue;
      }
      if (!isSingularScalar(leaf)) {
        throw new IllegalStateException(
            where
                + ", whose id view leaf "
                + leafName
                + " is not a singular scalar or format field");
      }
      if (UNKEYABLE_TYPES.contains(leaf.getType())) {
        throw new IllegalStateException(
            where
                + ", whose id view leaf "
                + leafName
                + " is of type "
                + ModelLoader.scalarTypeName(leaf.getType())
                + "; a key leaf must be a string, integer or bool field");
      }
    }
    visiting.remove(viewFqn);
  }

  /** A singular message field marked {@code recordbuf.flatten}: it holds a view. */
  private static boolean isFlattenedView(FieldDescriptorProto f) {
    return f.getType() == FieldDescriptorProto.Type.TYPE_MESSAGE
        && f.getLabel() != FieldDescriptorProto.Label.LABEL_REPEATED
        && ProtoOptions.flatten(f.getOptions());
  }

  /**
   * Whether {@code f} is {@code not_null}: it carries {@code (recordbuf.constraints).not_null}, or
   * it is a flattened view without {@code flatten = {nullable: true}}.
   */
  private static boolean isNotNull(FieldDescriptorProto f) {
    Constraints constraints = ProtoOptions.fieldConstraints(f);
    return constraints != null && constraints.notNull();
  }

  /** The proto FQN of a message field's type, without the leading dot. */
  private static String viewType(FieldDescriptorProto f) {
    String typeName = f.getTypeName();
    return typeName.startsWith(".") ? typeName.substring(1) : typeName;
  }

  // --- descriptor helpers ---

  // A proto FQN has no empty segments, so split's drop-trailing-empties behavior is moot here.
  @SuppressWarnings("StringSplitter")
  private @Nullable DescriptorProto findMessage(String protoFqn) {
    String fileName = table.fileNameOf(protoFqn);
    FileDescriptorProto file = fileName == null ? null : table.byName(fileName);
    if (file == null) {
      return null;
    }
    String relative = protoFqn;
    if (!file.getPackage().isEmpty()) {
      if (!protoFqn.startsWith(file.getPackage() + ".")) {
        return null;
      }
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
      if (found == null) {
        return null;
      }
      level = found.getNestedTypeList();
    }
    return found;
  }

  private static @Nullable FieldDescriptorProto findField(DescriptorProto message, String name) {
    for (FieldDescriptorProto f : message.getFieldList()) {
      if (f.getName().equals(name)) {
        return f;
      }
    }
    return null;
  }

  /** A member of a real oneof; a proto3 {@code optional} field only has a synthetic one. */
  private static boolean isOneofMember(FieldDescriptorProto f) {
    return FieldFacts.isOneofMember(f);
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
    if (javaType != null && !javaType.isEmpty()) {
      return javaType;
    }
    return ModelLoader.scalarReference(ProtoScalar.of(ModelLoader.scalarTypeName(f.getType())))
        .fqn();
  }

  private static String jsonName(FieldDescriptorProto f) {
    String option = ProtoOptions.jsonName(f.getOptions());
    return option.isEmpty() ? JavaNames.camel(f.getName()) : option;
  }
}
