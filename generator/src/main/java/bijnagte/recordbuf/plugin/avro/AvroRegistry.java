package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The Avro registry for one {@code .avsc} document: the whole reachable type graph of a bridged
 * root message. It covers every reachable record (root, same-file siblings and nested records,
 * imported records followed across files, oneof message members, and map-value messages/enums), and
 * the per-message Avro <em>name</em> and <em>namespace</em>. The schema tree, the converter and the
 * specific-record list all read from this one source.
 *
 * <p><b>Namespace:</b> a bridged record's Avro namespace is the proto package of its declaring
 * file; the document's namespace is the root file's. Imported records therefore appear with their
 * own namespace, and Avro names are unique per namespace, not per document.
 *
 * <p><b>Names:</b> {@code cap(message name) + "Avro"}. When two reachable messages share a name in
 * one namespace (a nested record in two parents, two imports from different packages), the name is
 * prefixed with one enclosing segment (the parent record's name, or the package's last segment for
 * a top-level message). A collision that survives that prefix fails loud.
 *
 * <p><b>WKTs:</b> a static-schema {@code google.protobuf.*} reference that the Avro mapping covers
 * contributes no named definition (its fragment is inlined at field level). A well-known type with
 * no static schema (a dynamic WKT such as {@code Struct}/{@code Any}) rides the shared dynamic-WKT
 * envelope on a {@code recordbuf.jackson}-enabled file (see {@link #DYNAMIC_WKT_ENTRY}); on a
 * jackson-disabled file it fails loud, because the envelope is the only Avro home such a value has.
 *
 * <p><b>Unknown fields:</b> every bridged record carries a trailing {@code unknownFields} field
 * with the same shape as the recordbuf carrier; the single entry record it references has the fixed
 * name {@link #UNKNOWN_FIELDS_ENTRY} (disambiguated, and failing loud, only if a reachable name
 * would occupy it).
 *
 * <p><b>Unknown references:</b> a message reference that resolves to nothing declared in the
 * request fails loud: the bridge cannot emit a dangling schema reference.
 */
public final class AvroRegistry {

  /**
   * The suffix every reachable record's name carries, so the generated classes are recognizable as
   * Avro output and cannot collide with a record of the same proto name in the same package.
   */
  private static final String AVRO_SUFFIX = "Avro";

  /** The fixed name of the unknown-field entry record every bridged record references. */
  public static final String UNKNOWN_FIELDS_ENTRY = "RecordbufUnknownField";

  /**
   * The fixed name of the shared oneof-value wrapper record: {@code {tag: int, value: union}}. It
   * carries scalar and enum oneof members; message members ride their own specific records in the
   * oneof field's union.
   */
  public static final String ONEOF_VALUE_ENTRY = "RecordbufOneofValue";

  /**
   * The fixed name of the shared dynamic-well-known-type envelope record: {@code {format: string,
   * contentType: string, payload: string}}. A {@code Struct}/{@code Value}/{@code ListValue}/{@code
   * Any} field on a {@code recordbuf.jackson}-enabled file maps to it under the Avro bridge, with
   * the Jackson node as JSON text in {@code payload} (a dynamic WKT has no canonical wire shape).
   * Emitted once per document, in the document namespace.
   */
  public static final String DYNAMIC_WKT_ENTRY = "RecordbufDynamicWkt";

  private final String documentNamespace;
  private final Map<String, String> nameByFqn;
  private final Map<String, String> namespaceByFqn;
  private final Map<String, Message> messageByFqn;
  private final Map<Message, String> fqnByMessage;
  private final Set<String> enumFqns;
  private final @Nullable FileTable table;
  private final Map<String, String> recordPackageByFqn;

  /**
   * True when the bridged file is {@code recordbuf.jackson}-enabled (its dynamic WKTs envelope).
   */
  private final boolean jacksonOn;

  /**
   * The namespace of every field and oneof member of a reachable message. Identity-keyed: a field
   * is one declaration, and two equal fields of different messages are different fields.
   */
  private final IdentityHashMap<Field, String> namespaceByField;

  /**
   * The name of the unknown-field entry record each reachable namespace defines (possibly
   * disambiguated), in first-seen namespace order.
   */
  private final Map<String, String> entryNameByNamespace;

  /**
   * The namespaces whose records ride the shared oneof-value wrapper, so each defines a copy, with
   * the named branches of each copy's value union.
   */
  private final Map<String, Set<OneofValueUnions.Branch>> oneofValueBranches;

  /** The branches this document's own oneofs need of the shared value union. */
  private final Set<OneofValueUnions.Branch> ownOneofValueBranches;

  /** The dedicated wrapper of each oneof with two cases of one message. Identity-keyed. */
  private final IdentityHashMap<Oneof, DedicatedValue> dedicatedByOneof;

  /**
   * The (possibly disambiguated) name of the dynamic-well-known-type envelope record in each
   * namespace that defines a copy of it.
   */
  private final Map<String, String> dynamicWktNameByNamespace;

  /**
   * The singular message fields that close a cycle (see {@link #isCycleClosing}). Identity-keyed: a
   * field is one declaration, and two equal fields of different messages are different fields.
   */
  private final Set<Field> cycleClosingFields;

  /** Whether format fields of the types {@link AvroLogicalTypes} knows map to logical types. */
  private final boolean logicalTypes;

  private AvroRegistry(
      boolean logicalTypes,
      String documentNamespace,
      Map<String, String> nameByFqn,
      Map<String, String> namespaceByFqn,
      Map<String, Message> messageByFqn,
      Map<Message, String> fqnByMessage,
      Set<String> enumFqns,
      @Nullable FileTable table,
      Map<String, String> recordPackageByFqn,
      boolean jacksonOn,
      IdentityHashMap<Field, String> namespaceByField,
      Map<String, String> entryNameByNamespace,
      Map<String, Set<OneofValueUnions.Branch>> oneofValueBranches,
      Set<OneofValueUnions.Branch> ownOneofValueBranches,
      IdentityHashMap<Oneof, DedicatedValue> dedicatedByOneof,
      Map<String, String> dynamicWktNameByNamespace,
      Set<Field> cycleClosingFields) {
    this.logicalTypes = logicalTypes;
    this.documentNamespace = documentNamespace;
    this.nameByFqn = nameByFqn;
    this.namespaceByFqn = namespaceByFqn;
    this.messageByFqn = messageByFqn;
    this.fqnByMessage = fqnByMessage;
    this.enumFqns = enumFqns;
    this.table = table;
    this.recordPackageByFqn = recordPackageByFqn;
    this.jacksonOn = jacksonOn;
    this.namespaceByField = namespaceByField;
    this.entryNameByNamespace = entryNameByNamespace;
    this.oneofValueBranches = oneofValueBranches;
    this.ownOneofValueBranches = ownOneofValueBranches;
    this.dedicatedByOneof = dedicatedByOneof;
    this.dynamicWktNameByNamespace = dynamicWktNameByNamespace;
    this.cycleClosingFields = cycleClosingFields;
  }

  /**
   * Build the registry for {@code root}: walk the whole reachable graph (nested records, oneof
   * message members, map-value references, and imported records reached through the request's
   * {@code table}) and fix every reachable message's Avro name + namespace.
   *
   * @param file the root message's declaring file
   * @param root the bridged root message (a top-level message of {@code file})
   * @param table the request's type-resolution table, or null for single-file input; imported
   *     references are followed through it
   * @throws AvroUnsupportedException when a message reference resolves to nothing generatable
   */
  public static AvroRegistry build(ProtoFile file, Message root, @Nullable FileTable table) {
    return build(file, root, table, false);
  }

  /**
   * As {@link #build(ProtoFile, Message, FileTable)}, with {@code logicalTypes} switching the Avro
   * logical types for singular format fields (see {@link AvroLogicalTypes}).
   */
  public static AvroRegistry build(
      ProtoFile file, Message root, @Nullable FileTable table, boolean logicalTypes) {
    return build(file, root, table, logicalTypes, new OneofValueUnions());
  }

  /**
   * As {@link #build(ProtoFile, Message, FileTable, boolean)}, with the request-wide {@code
   * unions}: every namespace's shared oneof-value union holds at least the branches the index lists
   * for it, so documents of one namespace define it the same way.
   */
  static AvroRegistry build(
      ProtoFile file,
      Message root,
      @Nullable FileTable table,
      boolean logicalTypes,
      OneofValueUnions unions) {
    String documentNamespace = AvroSchemaGenerator.avroNamespace(file.protoPackage());
    boolean jacksonOn = file.jackson();

    // Phase 1: the reachable graph, breadth-first in first-seen order.
    Map<String, Entry> entries = new LinkedHashMap<>();
    Map<String, ProtoFile> loadedFiles = new LinkedHashMap<>();
    Map<ProtoFile, Map<String, Message>> messageIndexes = new LinkedHashMap<>();
    Map<ProtoFile, Set<String>> enumIndexes = new LinkedHashMap<>();
    Deque<Entry> queue = new ArrayDeque<>();
    queue.add(new Entry(file, root, List.of(root.name())));
    while (!queue.isEmpty()) {
      Entry entry = queue.poll();
      if (entries.containsKey(entry.fqn())) {
        continue;
      }
      entries.put(entry.fqn(), entry);
      index(entry.file(), messageIndexes);
      indexEnums(entry.file(), enumIndexes);
      for (Field f : entry.message().fields()) {
        // A dynamic WKT on a jackson-enabled file maps to the shared JSON envelope, not a
        // record, so there is no definition to walk. A jackson-off file is rejected by the loader.
        if (!isEnvelopeField(f, jacksonOn)) {
          resolveReference(
              f, entry, entries, queue, table, loadedFiles, messageIndexes, enumIndexes);
        }
        // A map's value is itself a type reference (a message/enum value resolves to an FQN).
        if (f.shape() instanceof FieldShape.Map map) {
          // A dynamic WKT as a map value has no Avro mapping (the envelope covers regular
          // singular/repeated fields only): fail loud rather than emit an unconvertible map.
          if (jacksonOn
              && map.value() instanceof FieldShape.Wkt(WellKnownType wkt)
              && wkt.nodeType() != null) {
            throw new AvroUnsupportedException(
                f.name(),
                "a map value of a dynamic well-known type ("
                    + wkt.fqn()
                    + ") has no Avro mapping (the JSON envelope covers regular fields only)");
          }
          resolveValueReference(
              map.value(), entry, entries, queue, table, loadedFiles, messageIndexes, enumIndexes);
        }
      }
      for (Oneof oneof : entry.message().oneofs()) {
        for (Field member : oneof.members()) {
          // A dynamic WKT oneof member rides the shared oneof-value wrapper with the JSON envelope
          // as its value (a shared carrier, not a record): it contributes no definition to walk.
          if (!isEnvelopeField(member, jacksonOn)) {
            resolveReference(
                member, entry, entries, queue, table, loadedFiles, messageIndexes, enumIndexes);
          }
        }
      }
      for (Message nested : entry.message().nestedMessages()) {
        queue.add(new Entry(entry.file(), nested, newChained(entry.chain(), nested.name())));
      }
    }

    // Phase 2: names — cap(short name) + "Avro", prefixing on within-namespace collisions.
    Map<String, List<String>> groups = new LinkedHashMap<>();
    for (Entry entry : entries.values()) {
      groups.computeIfAbsent(groupKey(entry, false), k -> new ArrayList<>()).add(entry.fqn());
    }
    Map<String, String> claimedNames = new LinkedHashMap<>();
    Map<String, String> nameByFqn = new LinkedHashMap<>();
    Map<String, String> namespaceByFqn = new LinkedHashMap<>();
    Map<String, Message> messageByFqn = new LinkedHashMap<>();
    Map<Message, String> fqnByMessage = new LinkedHashMap<>();
    for (Map.Entry<String, Entry> e : entries.entrySet()) {
      Entry entry = e.getValue();
      boolean collides = groups.getOrDefault(groupKey(entry, false), List.of()).size() > 1;
      String prefix = collisionPrefix(entry, collides);
      String name = prefix + AvroSchemaGenerator.specificRecordName(entry.message().name());
      String key = namespaceKey(entry, name);
      if (claimedNames.containsKey(key)) {
        throw new AvroUnsupportedException(
            name,
            "two reachable messages name-collide in Avro namespace '"
                + entry.namespace()
                + "'; the Avro bridge cannot disambiguate them");
      }
      claimedNames.put(key, e.getKey());
      nameByFqn.put(e.getKey(), name);
      namespaceByFqn.put(e.getKey(), entry.namespace());
      messageByFqn.put(e.getKey(), entry.message());
      fqnByMessage.put(entry.message(), e.getKey());
    }
    Map<String, String> recordPackageByFqn = new LinkedHashMap<>();
    for (Map.Entry<String, Entry> e : entries.entrySet()) {
      recordPackageByFqn.put(e.getKey(), AvroBridge.recordPkg(e.getValue().file()));
    }

    // The shared records (unknown-field entry, oneof-value wrapper, dynamic-WKT envelope) are
    // defined once in each namespace whose records use them, and a record refers to its own
    // namespace's copy: Avro resolves a short name against the enclosing namespace.
    IdentityHashMap<Field, String> namespaceByField = new IdentityHashMap<>();
    Map<String, String> entryNameByNamespace = new LinkedHashMap<>();
    Set<String> oneofValueNamespaces = new LinkedHashSet<>();
    Set<OneofValueUnions.Branch> ownBranches = new LinkedHashSet<>();
    Set<String> envelopeFieldNamespaces = new LinkedHashSet<>();
    IdentityHashMap<Oneof, DedicatedValue> dedicatedByOneof = new IdentityHashMap<>();
    for (Entry entry : entries.values()) {
      String namespace = entry.namespace();
      entryNameByNamespace.put(namespace, "");
      for (Field f : entry.message().fields()) {
        namespaceByField.put(f, namespace);
        if (isEnvelopeField(f, jacksonOn)) {
          envelopeFieldNamespaces.add(namespace);
        }
      }
      for (Oneof oneof : entry.message().oneofs()) {
        // A oneof with two cases of one message rides a wrapper record of its own, so the shared
        // wrapper (whose definition is per document) never depends on it.
        boolean dedicated = AvroSchemaGenerator.hasSharedMessageCase(oneof);
        if (dedicated) {
          DedicatedValue value = dedicatedValue(entry, oneof, nameByFqn, claimedNames);
          dedicatedByOneof.put(oneof, value);
        }
        for (Field member : oneof.members()) {
          namespaceByField.put(member, namespace);
          if (dedicated) {
            if (isEnvelopeField(member, jacksonOn)) {
              envelopeFieldNamespaces.add(namespace);
            }
            continue;
          }
          if (AvroSchemaGenerator.ridesValueWrapper(member, oneof, jacksonOn)) {
            oneofValueNamespaces.add(namespace);
          }
          OneofValueUnions.Branch branch = AvroSchemaGenerator.valueBranch(member, jacksonOn);
          if (branch != null) {
            ownBranches.add(branch);
          }
        }
      }
    }
    // Each copy of the wrapper holds the branches the request-wide index lists for its namespace
    // (this document's own among them), and lists the envelope when any of them is one, so the
    // namespace then defines the envelope too.
    Map<String, Set<OneofValueUnions.Branch>> oneofValueBranches = new LinkedHashMap<>();
    Set<String> envelopeNamespaces = new LinkedHashSet<>(envelopeFieldNamespaces);
    for (String namespace : oneofValueNamespaces) {
      Set<OneofValueUnions.Branch> branches = new LinkedHashSet<>(unions.in(namespace));
      branches.addAll(ownBranches);
      oneofValueBranches.put(namespace, branches);
      if (branches.contains(OneofValueUnions.Branch.ENVELOPE)) {
        envelopeNamespaces.add(namespace);
      }
    }
    Map<String, String> dynamicWktNameByNamespace = new LinkedHashMap<>();
    for (String namespace : new ArrayList<>(entryNameByNamespace.keySet())) {
      entryNameByNamespace.put(
          namespace,
          sharedRecordName(
              UNKNOWN_FIELDS_ENTRY, namespace, claimedNames, "the unknown-field entry record"));
      if (envelopeNamespaces.contains(namespace)) {
        dynamicWktNameByNamespace.put(
            namespace,
            sharedRecordName(
                DYNAMIC_WKT_ENTRY,
                namespace,
                claimedNames,
                "the dynamic-well-known-type envelope record"));
      }
    }

    return new AvroRegistry(
        logicalTypes,
        documentNamespace,
        nameByFqn,
        namespaceByFqn,
        messageByFqn,
        fqnByMessage,
        collectEnums(entries, enumIndexes),
        table,
        recordPackageByFqn,
        jacksonOn,
        namespaceByField,
        entryNameByNamespace,
        oneofValueBranches,
        ownBranches,
        dedicatedByOneof,
        dynamicWktNameByNamespace,
        cycleClosingFields(entries));
  }

  /**
   * The dedicated wrapper of a oneof with two cases of one message, named after its owner record
   * and the oneof. The name goes through the same collision check as the reachable records.
   */
  private static DedicatedValue dedicatedValue(
      Entry entry, Oneof oneof, Map<String, String> nameByFqn, Map<String, String> claimedNames) {
    String ownerName = Objects.requireNonNull(nameByFqn.get(entry.fqn()));
    String name =
        ownerName.substring(0, ownerName.length() - AVRO_SUFFIX.length())
            + oneof.ifaceName()
            + "Value"
            + AVRO_SUFFIX;
    String owner = entry.fqn() + "#" + oneof.name();
    String claimed = claimedNames.putIfAbsent(namespaceKey(entry, name), owner);
    if (claimed != null) {
      throw new AvroUnsupportedException(
          name,
          "the wrapper of oneof "
              + oneof.name()
              + " of message "
              + entry.message().name()
              + " name-collides with "
              + claimed
              + " in Avro namespace '"
              + entry.namespace()
              + "'; the Avro bridge cannot disambiguate");
    }
    return new DedicatedValue(entry.namespace(), name, oneof);
  }

  /**
   * The name of a shared record in one namespace: its fixed name, or that name prefixed with the
   * namespace's last segment when a reachable message occupies it (reachable names carry the {@code
   * Avro} suffix, so in practice neither does).
   */
  private static String sharedRecordName(
      String fixedName, String namespace, Map<String, String> claimedNames, String what) {
    if (!claimedNames.containsKey(namespaceKeyRaw(namespace, fixedName))) {
      return fixedName;
    }
    String segment = lastSegment(namespace);
    String name = segment + fixedName;
    if (segment.isEmpty() || claimedNames.containsKey(namespaceKeyRaw(namespace, name))) {
      throw new AvroUnsupportedException(
          fixedName,
          "a reachable message occupies " + what + "'s name; the Avro bridge cannot disambiguate");
    }
    return name;
  }

  /**
   * The Avro logical type of a singular format field, or {@code null} when the field stays a plain
   * string: logical types are off, the field is not a format field, it is repeated or a map, or its
   * Java type has no logical type.
   */
  AvroLogicalTypes.@Nullable Mapping logicalOf(Field f) {
    if (!logicalTypes || f.isRepeated() || !(f.shape() instanceof FieldShape.Scalar scalar)) {
      return null;
    }
    String javaType = scalar.formatJavaType();
    return javaType == null ? null : AvroLogicalTypes.of(javaType);
  }

  // ---- cycles ----

  /**
   * The singular message fields that close a cycle: a field of message A referencing message B when
   * B reaches A through message references. Every message reference is an edge (singular, repeated,
   * map-value and oneof-member), but only a singular field is collected: an empty array or map is
   * finite, and a oneof member is already in a null-first union. A self-reference closes its cycle.
   */
  private static Set<Field> cycleClosingFields(Map<String, Entry> entries) {
    Map<String, Set<String>> edges = new LinkedHashMap<>();
    for (Entry entry : entries.values()) {
      Set<String> targets = new LinkedHashSet<>();
      for (Field f : entry.message().fields()) {
        String target = referencedEntry(f, entries);
        if (target != null) {
          targets.add(target);
        }
      }
      for (Oneof oneof : entry.message().oneofs()) {
        for (Field member : oneof.members()) {
          String target = referencedEntry(member, entries);
          if (target != null) {
            targets.add(target);
          }
        }
      }
      edges.put(entry.fqn(), targets);
    }
    Set<Field> closing = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Entry entry : entries.values()) {
      for (Field f : entry.message().fields()) {
        // A singular message field only: a Wkt never references a reachable message.
        if (f.isRepeated() || !(f.shape() instanceof FieldShape.Message)) {
          continue;
        }
        String target = referencedEntry(f, entries);
        if (target != null && reaches(target, entry.fqn(), edges)) {
          closing.add(f);
        }
      }
    }
    return closing;
  }

  /** The reachable message a field references (a map's value counts), or null if none is. */
  private static @Nullable String referencedEntry(Field f, Map<String, Entry> entries) {
    FieldShape shape = f.shape();
    if (shape instanceof FieldShape.Map map) {
      shape = map.value();
    }
    // A scalar, enum or well-known type references no reachable message.
    if (!(shape instanceof FieldShape.Message(String protoFqn))) {
      return null;
    }
    String ref = normalize(protoFqn);
    return entries.containsKey(ref) ? ref : null;
  }

  /** Whether {@code to} is reachable from {@code from} along the reference edges (or equals it). */
  private static boolean reaches(String from, String to, Map<String, Set<String>> edges) {
    Set<String> seen = new LinkedHashSet<>();
    Deque<String> stack = new ArrayDeque<>();
    stack.push(from);
    while (!stack.isEmpty()) {
      String current = stack.pop();
      if (current.equals(to)) {
        return true;
      }
      if (!seen.add(current)) {
        continue;
      }
      for (String next : edges.getOrDefault(current, Set.of())) {
        stack.push(next);
      }
    }
    return false;
  }

  // ---- resolution ----

  private record Entry(ProtoFile file, Message message, List<String> chain) {
    String fqn() {
      return join(file.protoPackage(), chain);
    }

    String namespace() {
      return file.protoPackage();
    }
  }

  /**
   * Resolve one typed field's reference. A WKT reference contributes no definition (avro-mapped) or
   * fails loud (dynamic); a message reference is walked; an enum reference is only indexed (it maps
   * to a closed string and defines nothing — a dangling one is the record side's problem, matching
   * the loader's leniency, so it never fails the bridge).
   */
  private static void resolveReference(
      Field f,
      Entry owner,
      Map<String, Entry> entries,
      Deque<Entry> queue,
      @Nullable FileTable table,
      Map<String, ProtoFile> loadedFiles,
      Map<ProtoFile, Map<String, Message>> messageIndexes,
      Map<ProtoFile, Set<String>> enumIndexes) {
    switch (f.shape()) {
      case FieldShape.Scalar _, FieldShape.Map _ -> {}
      case FieldShape.Enum(String protoFqn) ->
          enumIndexes
              .computeIfAbsent(owner.file(), AvroRegistry::indexEnums)
              .add(normalize(protoFqn));
      case FieldShape.Message message ->
          resolveValueReference(
              message, owner, entries, queue, table, loadedFiles, messageIndexes, enumIndexes);
      case FieldShape.Wkt wkt ->
          resolveValueReference(
              wkt, owner, entries, queue, table, loadedFiles, messageIndexes, enumIndexes);
    }
  }

  /**
   * Resolve a map value's reference, or a message or well-known-type field's: the same walk, where
   * a scalar needs no definition and an enum value maps to string.
   */
  private static void resolveValueReference(
      FieldShape.ElementShape value,
      Entry owner,
      Map<String, Entry> entries,
      Deque<Entry> queue,
      @Nullable FileTable table,
      Map<String, ProtoFile> loadedFiles,
      Map<ProtoFile, Map<String, Message>> messageIndexes,
      Map<ProtoFile, Set<String>> enumIndexes) {
    String token;
    switch (value) {
      case FieldShape.Scalar _ -> {
        // A scalar map value (int32, string, ...): the Avro map carries its value directly,
        // nothing to walk.
        return;
      }
      case FieldShape.Wkt(WellKnownType wkt) -> {
        if (AvroSchemaGenerator.isAvroMapped(wkt)) {
          return; // avro-mapped WKT: inline fragment
        }
        // Defensive: a jackson-enabled file envelopes a dynamic WKT before the bridge sees it and
        // a jackson-disabled file fails loud in the loader, so reaching this means something is
        // off.
        throw new AvroUnsupportedException(
            wkt.fqn(),
            "a dynamic well-known type has no static Avro schema; jackson-enabled files envelope"
                + " it before the bridge and jackson-disabled files are rejected by the loader;"
                + " the Avro bridge fails loud");
      }
      case FieldShape.Enum(String protoFqn) -> token = protoFqn;
      case FieldShape.Message(String protoFqn) -> token = protoFqn;
    }
    String ref = normalize(token);
    if (ref.isEmpty()) {
      throw new AvroUnsupportedException(
          token, "unresolvable type reference; the Avro bridge fails loud rather than dangle");
    }
    if (enumIndexes.getOrDefault(owner.file(), Set.of()).contains(ref)) {
      return; // an enum map value maps to string — the enum is already indexed for its file
    }
    String fqn = ref;
    Message target = messageIndexes.getOrDefault(owner.file(), Map.of()).get(fqn);
    if (target != null) {
      enqueue(owner.file(), fqn, target, entries, queue);
      return;
    }
    if (table != null) {
      String fileName = table.fileNameOf(fqn);
      if (fileName != null) {
        FileDescriptorProto fdp = table.byName(fileName);
        if (fdp != null) {
          ProtoFile decl =
              loadedFiles.computeIfAbsent(
                  fileName, k -> new ModelLoader(table, table.javaPackage(fdp)).load(fdp));
          Message imported = index(decl, messageIndexes).get(fqn);
          if (imported != null) {
            enqueue(decl, fqn, imported, entries, queue);
            return;
          }
        }
      }
    }
    throw new AvroUnsupportedException(
        ref,
        "message reference resolves to nothing declared in this request; the Avro bridge cannot "
            + "emit a dangling schema reference");
  }

  private static void enqueue(
      ProtoFile file, String fqn, Message target, Map<String, Entry> entries, Deque<Entry> queue) {
    if (entries.containsKey(fqn)) {
      return;
    }
    List<String> chain = chainFromFqn(file.protoPackage(), fqn);
    queue.add(new Entry(file, target, chain));
  }

  /**
   * The proto chain for a type whose FQN is known: the FQN with the declaring file's package
   * stripped (a top-level message has a one-segment chain; a nested one keeps its nesting).
   */
  private static List<String> chainFromFqn(String protoPackage, String fqn) {
    String rest =
        protoPackage.isEmpty()
            ? fqn
            : fqn.startsWith(protoPackage + ".") ? fqn.substring(protoPackage.length() + 1) : fqn;
    String[] parts = rest.split("\\.");
    return List.of(parts);
  }

  // ---- per-file indexes ----

  private static Map<String, Message> index(
      ProtoFile file, Map<ProtoFile, Map<String, Message>> indexes) {
    return indexes.computeIfAbsent(file, AvroRegistry::messageIndex);
  }

  private static Map<String, Message> messageIndex(ProtoFile pf) {
    Map<String, Message> idx = new LinkedHashMap<>();
    for (Message m : pf.messages()) {
      indexMessage(pf.protoPackage(), m, List.of(m.name()), idx);
    }
    return idx;
  }

  private static void indexMessage(
      String protoPackage, Message m, List<String> chain, Map<String, Message> idx) {
    idx.put(join(protoPackage, chain), m);
    for (Message nested : m.nestedMessages()) {
      indexMessage(protoPackage, nested, newChained(chain, nested.name()), idx);
    }
  }

  private static Set<String> indexEnums(ProtoFile pf) {
    Set<String> idx = new LinkedHashSet<>();
    for (Enum e : pf.enums()) {
      idx.add(join(pf.protoPackage(), List.of(e.name())));
    }
    for (Message m : pf.messages()) {
      indexMessageEnums(pf.protoPackage(), m, List.of(m.name()), idx);
    }
    return idx;
  }

  private static Set<String> indexEnums(ProtoFile pf, Map<ProtoFile, Set<String>> indexes) {
    return indexes.computeIfAbsent(pf, AvroRegistry::indexEnums);
  }

  private static void indexMessageEnums(
      String protoPackage, Message m, List<String> chain, Set<String> idx) {
    for (Enum e : m.nestedEnums()) {
      idx.add(join(protoPackage, newChained(chain, e.name())));
    }
    for (Message nested : m.nestedMessages()) {
      indexMessageEnums(protoPackage, nested, newChained(chain, nested.name()), idx);
    }
  }

  private static Set<String> collectEnums(
      Map<String, Entry> entries, Map<ProtoFile, Set<String>> enumIndexes) {
    Set<String> all = new LinkedHashSet<>();
    for (Entry entry : entries.values()) {
      all.addAll(enumIndexes.get(entry.file()));
    }
    return all;
  }

  // ---- naming helpers ----

  private static String groupKey(Entry entry, boolean prefixed) {
    String name = AvroSchemaGenerator.specificRecordName(entry.message().name());
    if (prefixed) {
      name = collisionPrefix(entry, true) + name;
    }
    return namespaceKey(entry, name);
  }

  private static String collisionPrefix(Entry entry, boolean apply) {
    if (!apply) {
      return "";
    }
    if (entry.chain().size() > 1) {
      return JavaNames.cap(entry.chain().get(entry.chain().size() - 2));
    }
    return lastSegment(entry.namespace());
  }

  private static String namespaceKey(Entry entry, String name) {
    return namespaceKeyRaw(entry.namespace(), name);
  }

  private static String namespaceKeyRaw(String namespace, String name) {
    return namespace + "\u0000" + name;
  }

  private static String lastSegment(String nameOrPackage) {
    if (nameOrPackage == null || nameOrPackage.isEmpty()) {
      return "";
    }
    int dot = nameOrPackage.lastIndexOf('.');
    return dot < 0 ? nameOrPackage : nameOrPackage.substring(dot + 1);
  }

  private static String join(String protoPackage, List<String> chain) {
    String joined = String.join(".", chain);
    return protoPackage.isEmpty() ? joined : protoPackage + "." + joined;
  }

  private static <T> List<T> newChained(List<T> chain, T tail) {
    List<T> out = new ArrayList<>(chain);
    out.add(tail);
    return List.copyOf(out);
  }

  private static String normalize(@Nullable String ref) {
    if (ref == null) {
      return "";
    }
    String s = ref.trim();
    return s.startsWith(".") ? s.substring(1) : s;
  }

  // ---- accessors ----

  /** The document's namespace: the root file's Avro namespace (the bare proto package). */
  public String documentNamespace() {
    return documentNamespace;
  }

  /** The namespaces of the reachable messages, in first-seen order. */
  public Set<String> namespaces() {
    return Collections.unmodifiableSet(entryNameByNamespace.keySet());
  }

  /**
   * The name of the unknown-field entry record defined in a reachable namespace.
   *
   * @throws IllegalArgumentException when no reachable message is in {@code namespace}
   */
  public String entryRecordName(String namespace) {
    String name = entryNameByNamespace.get(namespace);
    if (name == null) {
      throw new IllegalArgumentException("no reachable message in namespace '" + namespace + "'");
    }
    return name;
  }

  /** True when the bridged file is {@code recordbuf.jackson}-enabled. */
  public boolean jacksonOn() {
    return jacksonOn;
  }

  /**
   * The wrapper record of a oneof with two cases of one message: a record of its own, defined once
   * in its owner's namespace, carrying that oneof's wrapper-riding members only.
   *
   * @param namespace the owner's namespace, where the record is defined
   * @param name the record's name: the owner's Avro name without its {@code Avro} suffix, the
   *     capitalized oneof name, {@code Value} and the {@code Avro} suffix
   * @param oneof the oneof it carries
   */
  public record DedicatedValue(String namespace, String name, Oneof oneof) {}

  /** The name of the wrapper record a oneof's wrapper-riding members ride. */
  public String oneofValueName(Oneof oneof) {
    DedicatedValue dedicated = dedicatedByOneof.get(oneof);
    return dedicated == null ? ONEOF_VALUE_ENTRY : dedicated.name();
  }

  /** The dedicated wrapper records defined in {@code namespace}, sorted by name. */
  public List<DedicatedValue> dedicatedValuesIn(String namespace) {
    return dedicatedByOneof.values().stream()
        .filter(value -> value.namespace().equals(namespace))
        .sorted(Comparator.comparing(DedicatedValue::name))
        .toList();
  }

  /** Whether a oneof rides a dedicated wrapper rather than the shared one. */
  public boolean hasDedicatedValue(Oneof oneof) {
    return dedicatedByOneof.containsKey(oneof);
  }

  /** Whether {@code namespace} defines the shared oneof-value wrapper record. */
  public boolean hasOneofValueIn(String namespace) {
    return oneofValueBranches.containsKey(namespace);
  }

  /**
   * The named branches {@code namespace}'s shared oneof-value union holds besides its primitive
   * ones, in union order.
   *
   * @throws IllegalArgumentException when {@code namespace} defines no shared oneof-value wrapper
   */
  Set<OneofValueUnions.Branch> oneofValueBranchesIn(String namespace) {
    Set<OneofValueUnions.Branch> branches = oneofValueBranches.get(namespace);
    if (branches == null) {
      throw new IllegalArgumentException("no oneof-value record in namespace '" + namespace + "'");
    }
    return Collections.unmodifiableSet(branches);
  }

  /**
   * Adds the branches this document's own oneofs need of the shared value union to {@code unions},
   * for every namespace of this document that defines the wrapper.
   */
  void contributeTo(OneofValueUnions unions) {
    for (String namespace : oneofValueBranches.keySet()) {
      unions.merge(namespace, ownOneofValueBranches);
    }
  }

  /** Whether {@code namespace} defines the dynamic-well-known-type envelope record. */
  public boolean hasEnvelopeIn(String namespace) {
    return dynamicWktNameByNamespace.containsKey(namespace);
  }

  /**
   * The name of the dynamic-well-known-type envelope record defined in {@code namespace}.
   *
   * @throws IllegalArgumentException when {@code namespace} defines no envelope
   */
  public String dynamicWktEntryName(String namespace) {
    String name = dynamicWktNameByNamespace.get(namespace);
    if (name == null) {
      throw new IllegalArgumentException("no envelope record in namespace '" + namespace + "'");
    }
    return name;
  }

  /**
   * The namespace of the message that declares a field or oneof member.
   *
   * @throws AvroUnsupportedException when the field belongs to no reachable message
   */
  public String namespaceOfField(Field f) {
    String namespace = namespaceByField.get(f);
    if (namespace == null) {
      throw new AvroUnsupportedException(
          f.name(), "field is not part of the bridged graph; the Avro bridge fails loud");
    }
    return namespace;
  }

  /**
   * The name of the envelope record a dynamic-WKT field refers to: the copy in its own namespace.
   */
  public String dynamicWktEntryName(Field f) {
    return dynamicWktEntryName(namespaceOfField(f));
  }

  /**
   * Whether a regular field maps to the shared dynamic-well-known-type envelope: a node-typed WKT
   * ({@code Struct}/{@code Value}/{@code ListValue}/{@code Any}) on a jackson-enabled file.
   */
  public boolean isEnvelopeField(Field f) {
    return isEnvelopeField(f, jacksonOn);
  }

  /** The {@link #isEnvelopeField(Field)} rule with an explicit jackson flag (the graph walk). */
  private static boolean isEnvelopeField(Field f, boolean jacksonOn) {
    return jacksonOn
        && f.shape() instanceof FieldShape.Wkt(WellKnownType wkt)
        && wkt.nodeType() != null;
  }

  /** Every reachable message's proto FQN, in first-seen (breadth-first) order. */
  public Set<String> protoFqns() {
    return new LinkedHashSet<>(nameByFqn.keySet());
  }

  /** The Avro record name for a reachable message's FQN, or null if not part of this graph. */
  public @Nullable String nameOf(String protoFqn) {
    return nameByFqn.get(protoFqn);
  }

  /** The declaring file's proto package (the record's Avro namespace) for a reachable FQN. */
  public @Nullable String namespaceOf(String protoFqn) {
    return namespaceByFqn.get(protoFqn);
  }

  /** The reachable message object for a proto FQN, or null if not part of this graph. */
  public @Nullable Message messageOf(String protoFqn) {
    return messageByFqn.get(protoFqn);
  }

  /** The proto FQN of a reachable message (the one this graph walked), or null. */
  public @Nullable String fqnOf(Message m) {
    return fqnByMessage.get(m);
  }

  /** The Avro record name for a reachable message, or null if it is not part of this graph. */
  public @Nullable String nameOf(Message m) {
    String fqn = fqnByMessage.get(m);
    return fqn == null ? null : nameByFqn.get(fqn);
  }

  /** The declaring file's proto package (the record's Avro namespace) for a reachable message. */
  public @Nullable String namespaceOfMessage(Message m) {
    String fqn = fqnByMessage.get(m);
    return fqn == null ? null : namespaceByFqn.get(fqn);
  }

  /**
   * The declaring file's proto package (the record's Avro namespace) for a message of this graph.
   *
   * @throws AvroUnsupportedException when the message is not part of this graph
   */
  public String requireNamespaceOf(Message m) {
    String namespace = namespaceOfMessage(m);
    if (namespace == null) {
      throw new AvroUnsupportedException(
          m.name(), "message is not part of the bridged graph; the Avro bridge fails loud");
    }
    return namespace;
  }

  /**
   * How a field refers to the record of a reachable message in an Avro schema: its short name
   * within its own namespace, its full name from another one (Avro resolves a short name against
   * the enclosing record's namespace).
   *
   * @param protoFqn the referenced message's proto FQN
   * @param from the referring field
   * @return the reference, or null if the message is not part of this graph
   */
  public @Nullable String referenceTo(String protoFqn, Field from) {
    return referenceFrom(protoFqn, namespaceOfField(from));
  }

  /**
   * How a record of namespace {@code fromNamespace} refers to the record of a reachable message.
   *
   * @return the short name in the same namespace, the full name otherwise, or null if the message
   *     is not part of this graph
   */
  public @Nullable String referenceFrom(String protoFqn, String fromNamespace) {
    String name = nameByFqn.get(protoFqn);
    String namespace = namespaceByFqn.get(protoFqn);
    if (name == null || namespace == null) {
      return null;
    }
    return namespace.isEmpty() || namespace.equals(fromNamespace) ? name : namespace + "." + name;
  }

  /**
   * The record's Java package (the {@code .rec} suffixed package) for a reachable FQN — the home of
   * its generated record and its converter, for the converter's cross-references.
   */
  public @Nullable String recordPackageOf(String protoFqn) {
    return recordPackageByFqn.get(protoFqn);
  }

  /**
   * The map pair-entry record name for a map field: the owning field's name capitalized with {@code
   * Entry}, plus the {@code Avro} suffix (matching the per-message {@code *Avro} classes, so every
   * Avro class of a package is named alike). A map with a string key uses Avro's built-in map and
   * defines no pair record.
   */
  public static String mapEntryRecordName(Field f) {
    return JavaNames.cap(f.name()) + "EntryAvro";
  }

  /** The name of the zero constant of an enum, or {@code null} when it is not known. */
  @Nullable String enumZeroName(String token) {
    return table == null ? null : table.enumZeroName(normalize(token));
  }

  /** Whether the token names an enum this graph indexed (enum references map to a string). */
  public boolean isEnum(String token) {
    return enumFqns.contains(normalize(token));
  }

  /**
   * Whether a singular message field closes a cycle in the reachable graph. Only these are nullable
   * in the Avro twin, so a finite recursive value can leave them absent.
   */
  public boolean isCycleClosing(Field f) {
    return cycleClosingFields.contains(f);
  }
}
