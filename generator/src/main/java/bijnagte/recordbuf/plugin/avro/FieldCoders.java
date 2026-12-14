package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.Switch;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.apache.avro.Schema;

/**
 * The {@link SlotCoder} of each slot of a wrapped record, one strategy per field shape: a singular
 * field, a repeated field, a string-keyed map, a map with another key (an array of key and value
 * records), a oneof and the unknown fields. The union branch indexes and the null branches come
 * from the parsed Avro schema of the slot, never from a second copy of the mapping rules.
 */
final class FieldCoders {

  private static final TypeRef OBJECT = TypeRef.OBJECT;
  private static final TypeRef OBJECTS = TypeRefs.OBJECTS;

  private FieldCoders() {}

  /** What a coder needs to know about the record it belongs to. */
  record Context(AvroRegistry registry, Schema record, Map<String, Schema> types) {

    Schema.Field schemaField(String name) {
      Schema.Field field = record.getField(name);
      if (field == null) {
        throw new IllegalStateException("record " + record.getFullName() + " has no field " + name);
      }
      return field;
    }

    /** {@code SCHEMA$.getFields().get(pos).schema()}: the schema of a slot, at run time. */
    RawExpr slotSchema(String name) {
      return J.raw("SCHEMA$.getFields().get(@L0).schema()", schemaField(name).pos());
    }
  }

  /** The coder of a regular field of the message. */
  static SlotCoder of(Field f, Context ctx) {
    return switch (f.shape()) {
      case FieldShape.Map map -> mapOf(f, map, ctx);
      case FieldShape.Scalar _, FieldShape.Enum _, FieldShape.Message _, FieldShape.Wkt _ ->
          f.isRepeated() ? new Repeated(f, ctx) : new Singular(f, ctx);
    };
  }

  /** The coder of a oneof of the message. */
  static SlotCoder of(Oneof oneof, int slot, Context ctx) {
    return new OneofSlot(oneof, slot, ctx);
  }

  /** The coder of the trailing unknown fields. */
  static SlotCoder unknownFields(Context ctx) {
    return new Unknown(ctx);
  }

  private static SlotCoder mapOf(Field f, FieldShape.Map map, Context ctx) {
    return map.key().proto() == ProtoScalar.STRING
        ? new StringMap(f, map, ctx)
        : new PairMap(f, map, ctx);
  }

  // ---- shared snippets ----

  private static RawExpr ref(String name) {
    return J.raw("@N0", name);
  }

  private static RawExpr accessor(String name) {
    return J.raw("r.@N0()", name);
  }

  /** Whether a slot's schema is a union with the null branch, as an optional value is. */
  private static boolean nullable(Schema schema, String what) {
    if (!schema.isUnion()) {
      return false;
    }
    List<Schema> branches = schema.getTypes();
    if (branches.size() != 2 || branches.get(0).getType() != Schema.Type.NULL) {
      throw new IllegalStateException(what + " is not a null-first union: " + schema);
    }
    return true;
  }

  /**
   * The branch {@code writeIndex(0)} and the null itself: the absent value of a null-first union.
   */
  private static List<Element> writeNullBranch() {
    return List.of(J.expr("out.writeIndex(0)"), J.expr("out.writeNull()"));
  }

  /** The encoder statements of one value that sits under a null-first union or not. */
  private static List<Element> writeValue(
      ValueCoder leaf, boolean nullable, TypeRef type, String local, RawExpr value) {
    if (!nullable) {
      return List.of(leaf.write(value));
    }
    return List.of(
        J.local(type, local, value),
        J.ifThen(leaf.present(ref(local)))
            .body(J.expr("out.writeIndex(1)"), leaf.write(ref(local)))
            .else_(writeNullBranch())
            .build());
  }

  /** The statements that read one value that sits under a null-first union or not, and use it. */
  private static List<Element> readValue(
      ValueCoder leaf, boolean nullable, Function<RawExpr, Element> use, RawExpr absent) {
    if (!nullable) {
      return List.of(use.apply(leaf.read()));
    }
    return List.of(
        J.ifThen("@T0.readNullFirstBranch(in)", AvroTypes.WRAPPER_WIRE)
            .body(use.apply(leaf.read()))
            .else_(use.apply(absent))
            .build());
  }

  // ---- a singular field ----

  private static final class Singular implements SlotCoder {
    private final Field f;
    private final ValueCoder leaf;
    private final boolean nullable;
    private final String name;
    private final String local;

    Singular(Field f, Context ctx) {
      this.f = f;
      this.leaf = ValueCoders.of(f, f.type(), ctx.registry(), true);
      this.nullable = nullable(ctx.schemaField(f.name()).schema(), "field " + f.name());
      this.name = f.javaName();
      this.local = "v" + ctx.schemaField(f.name()).pos();
    }

    /**
     * A singular enum without presence: its component may still be null, which writes the default.
     */
    private boolean enumDefault() {
      return !nullable && leaf instanceof ValueCoders.EnumName;
    }

    @Override
    public List<Element> encode() {
      if (enumDefault()) {
        ValueCoders.EnumName enumName = (ValueCoders.EnumName) leaf;
        return List.of(
            J.local(f.type(), local, accessor(name)),
            J.expr(
                "out.writeString(@E0 == null ? @E1.name() : @E0.name())",
                ref(local),
                enumName.firstConstant()));
      }
      return writeValue(leaf, nullable, f.type(), local, accessor(name));
    }

    @Override
    public List<Element> decode() {
      return readValue(leaf, nullable, value -> J.expr("b.@N0(@E1)", name, value), J.raw("null"));
    }

    @Override
    public List<Element> get() {
      if (enumDefault()) {
        ValueCoders.EnumName enumName = (ValueCoders.EnumName) leaf;
        return List.of(
            J.local(f.type(), local, accessor(name)),
            J.expr(
                "result = @E0 == null ? @E1.name() : @E0.name()",
                ref(local),
                enumName.firstConstant()));
      }
      if (!nullable) {
        return List.of(J.expr("result = @E0", leaf.toAvro(accessor(name))));
      }
      return List.of(
          J.local(f.type(), local, accessor(name)),
          J.expr("result = @E0 == null ? null : @E1", ref(local), leaf.toAvro(ref(local))));
    }

    @Override
    public List<Element> put() {
      if (!nullable) {
        return List.of(J.expr("b.@N0(@E1)", name, leaf.fromAvro(ref("value"))));
      }
      return List.of(
          J.expr("b.@N0(value == null ? null : @E1)", name, leaf.fromAvro(ref("value"))));
    }
  }

  // ---- a repeated field ----

  private static final class Repeated implements SlotCoder {
    private final Field f;
    private final ValueCoder leaf;
    private final boolean nullable;
    private final Context ctx;
    private final String name;
    private final int pos;

    Repeated(Field f, Context ctx) {
      this.f = f;
      this.ctx = ctx;
      this.leaf = ValueCoders.of(f, f.elementType(), ctx.registry(), false);
      Schema.Field schemaField = ctx.schemaField(f.name());
      Schema array = schemaField.schema();
      if (array.getType() != Schema.Type.ARRAY) {
        throw new IllegalStateException("repeated field " + f.name() + " is not an array");
      }
      this.nullable = nullable(array.getElementType(), "an element of " + f.name());
      this.name = f.javaName();
      this.pos = schemaField.pos();
    }

    @Override
    public List<Element> encode() {
      String list = "list" + pos;
      return List.of(
          J.local(f.type(), list, accessor(name)),
          J.expr("out.writeArrayStart()"),
          J.expr("out.setItemCount(@N0.size())", list),
          J.forEach(f.elementType(), "e", "@N0", list)
              .body(
                  concat(
                      List.of(J.expr("out.startItem()")),
                      writeValue(leaf, nullable, f.elementType(), "x" + pos, ref("e"))))
              .build(),
          J.expr("out.writeArrayEnd()"));
    }

    @Override
    public List<Element> decode() {
      String list = "list" + pos;
      String left = "left" + pos;
      return List.of(
          J.local(f.type(), list, "new @T0<>()", TypeRefs.ARRAY_LIST),
          J.local(TypeRef.Primitive.LONG, left, "in.readArrayStart()"),
          J.whileLoop("@N0 > 0", left)
              .body(
                  J.whileLoop("@N0 > 0", left)
                      .body(
                          concat(
                              readValue(
                                  leaf,
                                  nullable,
                                  value -> J.expr("@N0.add(@E1)", list, value),
                                  leaf.absentElement()),
                              List.of(J.expr("@N0--", left))))
                      .build(),
                  J.expr("@N0 = in.arrayNext()", left))
              .build(),
          J.expr("b.@N0(@N1)", name, list));
    }

    @Override
    public List<Element> get() {
      RawExpr schema = ctx.slotSchema(f.name());
      if (leaf.identityToAvro() && !nullable) {
        return List.of(
            J.expr(
                "result = @T0.copyList(@E1, @E2)",
                AvroTypes.WRAPPER_VALUES,
                accessor(name),
                schema));
      }
      RawExpr convert =
          nullable ? J.raw("e == null ? null : @E0", leaf.toAvro(ref("e"))) : leaf.toAvro(ref("e"));
      return List.of(
          J.expr(
              "result = @T0.copyList(@E1, @E2, @E3)",
              AvroTypes.WRAPPER_VALUES,
              accessor(name),
              schema,
              J.lambda("e", convert)));
    }

    @Override
    public List<Element> put() {
      RawExpr convert =
          nullable
              ? J.raw("e == null ? @E0 : @E1", leaf.absentElement(), leaf.fromAvro(ref("e")))
              : leaf.fromAvro(ref("e"));
      return List.of(
          J.expr(
              "b.@N0(@T1.list(value, @E2))",
              name,
              AvroTypes.WRAPPER_VALUES,
              J.lambda("e", convert)));
    }
  }

  // ---- a map with string keys: an Avro map ----

  private static final class StringMap implements SlotCoder {
    private final Field f;
    private final ValueCoder key;
    private final ValueCoder value;
    private final String name;
    private final int pos;

    StringMap(Field f, FieldShape.Map map, Context ctx) {
      this.f = f;
      this.key = ValueCoders.ofMapElement(map.key(), f.mapKeyType(), ctx.registry());
      this.value = ValueCoders.ofMapElement(map.value(), f.mapValueType(), ctx.registry());
      Schema.Field schemaField = ctx.schemaField(f.name());
      if (schemaField.schema().getType() != Schema.Type.MAP
          || nullable(schemaField.schema().getValueType(), "a value of " + f.name())) {
        throw new IllegalStateException("map field " + f.name() + " is not an Avro map of values");
      }
      this.name = f.javaName();
      this.pos = schemaField.pos();
    }

    @Override
    public List<Element> encode() {
      String map = "map" + pos;
      TypeRef entry = TypeRefs.MAP.sub("Entry").withGenerics(f.mapKeyType(), f.mapValueType());
      return List.of(
          J.local(f.type(), map, accessor(name)),
          J.expr("out.writeMapStart()"),
          J.expr("out.setItemCount(@N0.size())", map),
          J.forEach(entry, "e", "@N0.entrySet()", map)
              .body(
                  J.expr("out.startItem()"),
                  key.write(J.raw("e.getKey()")),
                  value.write(J.raw("e.getValue()")))
              .build(),
          J.expr("out.writeMapEnd()"));
    }

    @Override
    public List<Element> decode() {
      String map = "map" + pos;
      String left = "left" + pos;
      return List.of(
          J.local(f.type(), map, "new @T0<>()", TypeRefs.LINKED_HASH_MAP),
          J.local(TypeRef.Primitive.LONG, left, "in.readMapStart()"),
          J.whileLoop("@N0 > 0", left)
              .body(
                  J.whileLoop("@N0 > 0", left)
                      .body(
                          J.expr("@N0.put(@E1, @E2)", map, key.read(), value.read()),
                          J.expr("@N0--", left))
                      .build(),
                  J.expr("@N0 = in.mapNext()", left))
              .build(),
          J.expr("b.@N0(@N1)", name, map));
    }

    @Override
    public List<Element> get() {
      if (key.identityToAvro() && value.identityToAvro()) {
        return List.of(
            J.expr("result = @T0.copyMap(@E1)", AvroTypes.WRAPPER_VALUES, accessor(name)));
      }
      return List.of(
          J.expr(
              "result = @T0.copyMap(@E1, @E2, @E3)",
              AvroTypes.WRAPPER_VALUES,
              accessor(name),
              J.lambda("k", key.toAvro(ref("k"))),
              J.lambda("v", value.toAvro(ref("v")))));
    }

    @Override
    public List<Element> put() {
      return List.of(
          J.expr(
              "b.@N0(@T1.map(value, @E2, @E3))",
              name,
              AvroTypes.WRAPPER_VALUES,
              J.lambda("k", key.fromAvro(ref("k"))),
              J.lambda("v", value.fromAvro(ref("v")))));
    }
  }

  // ---- a map with another key: an array of key and value records ----

  private static final class PairMap implements SlotCoder {
    private final Field f;
    private final ValueCoders.Primitive key;
    private final ValueCoder value;
    private final Context ctx;
    private final String name;
    private final int pos;
    private final TypeRef entryCarrier;

    PairMap(Field f, FieldShape.Map map, Context ctx) {
      this.f = f;
      this.ctx = ctx;
      this.key = ValueCoders.pairKey(map.key().proto());
      this.value = ValueCoders.ofMapElement(map.value(), f.mapValueType(), ctx.registry());
      Schema.Field schemaField = ctx.schemaField(f.name());
      if (schemaField.schema().getType() != Schema.Type.ARRAY) {
        throw new IllegalStateException("map field " + f.name() + " is not an array of pairs");
      }
      Schema pair = schemaField.schema().getElementType();
      this.entryCarrier =
          TypeRef.named(pair.getNamespace() == null ? "" : pair.getNamespace(), pair.getName());
      this.name = f.javaName();
      this.pos = schemaField.pos();
    }

    @Override
    public List<Element> encode() {
      String map = "map" + pos;
      TypeRef entry = TypeRefs.MAP.sub("Entry").withGenerics(f.mapKeyType(), f.mapValueType());
      return List.of(
          J.local(f.type(), map, accessor(name)),
          J.expr("out.writeArrayStart()"),
          J.expr("out.setItemCount(@N0.size())", map),
          J.forEach(entry, "e", "@N0.entrySet()", map)
              .body(
                  J.expr("out.startItem()"),
                  key.write(J.raw("e.getKey()")),
                  value.write(J.raw("e.getValue()")))
              .build(),
          J.expr("out.writeArrayEnd()"));
    }

    @Override
    public List<Element> decode() {
      String map = "map" + pos;
      String left = "left" + pos;
      String pairKey = "key" + pos;
      String pairValue = "value" + pos;
      Element order =
          J.forEach(AvroTypes.SCHEMA_FIELD, "field", "in.readFieldOrder()")
              .body(
                  J.switchOn("field.pos()")
                      .caseArm("0", J.expr("@N0 = @E1", pairKey, key.read()))
                      .caseArm("1", J.expr("@N0 = @E1", pairValue, value.read()))
                      .defaultBody(
                          J.throwing(
                              "new @T0(@S1 + field)",
                              AvroTypes.AVRO_TYPE_EXCEPTION,
                              "unexpected pair field "))
                      .build())
              .build();
      return List.of(
          J.local(f.type(), map, "new @T0<>()", TypeRefs.LINKED_HASH_MAP),
          J.local(TypeRef.Primitive.LONG, left, "in.readArrayStart()"),
          J.whileLoop("@N0 > 0", left)
              .body(
                  J.whileLoop("@N0 > 0", left)
                      .body(
                          J.local(f.mapKeyType(), pairKey, key.zero()),
                          J.local(f.mapValueType(), pairValue, "null"),
                          order,
                          J.expr("@N0.put(@N1, @N2)", map, pairKey, pairValue),
                          J.expr("@N0--", left))
                      .build(),
                  J.expr("@N0 = in.arrayNext()", left))
              .build(),
          J.expr("b.@N0(@N1)", name, map));
    }

    @Override
    public List<Element> get() {
      return List.of(
          J.expr(
              "result = @T0.copyList(@E1.entrySet(), @E2, @E3)",
              AvroTypes.WRAPPER_VALUES,
              accessor(name),
              ctx.slotSchema(f.name()),
              J.lambda(
                  "e",
                  J.raw(
                      "new @T0(@E1, @E2)",
                      entryCarrier,
                      key.toAvro(J.raw("e.getKey()")),
                      value.toAvro(J.raw("e.getValue()"))))));
    }

    @Override
    public List<Element> put() {
      return List.of(
          J.expr(
              "b.@N0(@T1.pairs(value, @E2, @E3))",
              name,
              AvroTypes.WRAPPER_VALUES,
              J.lambda("k", key.fromAvro(ref("k"))),
              J.lambda("v", value.fromAvro(ref("v")))));
    }
  }

  // ---- the unknown fields ----

  private static final class Unknown implements SlotCoder {
    private final Context ctx;
    private final TypeRef entry;

    Unknown(Context ctx) {
      this.ctx = ctx;
      Schema items = ctx.schemaField("unknownFields").schema().getElementType();
      this.entry =
          TypeRef.named(items.getNamespace() == null ? "" : items.getNamespace(), items.getName());
    }

    @Override
    public List<Element> encode() {
      return List.of(
          J.expr("@T0.writeUnknownFields(out, r.unknownFields())", AvroTypes.WRAPPER_WIRE));
    }

    @Override
    public List<Element> decode() {
      return List.of(J.expr("b.unknownFields(@T0.readUnknownFields(in))", AvroTypes.WRAPPER_WIRE));
    }

    @Override
    public List<Element> get() {
      return List.of(
          J.expr(
              "result = @T0.copyList(r.unknownFields().fields(), @E1, @E2)",
              AvroTypes.WRAPPER_VALUES,
              ctx.slotSchema("unknownFields"),
              J.lambda(
                  "e",
                  J.raw(
                      "new @T0(e.fieldNumber(), e.wireType().name(), @T1.wrap(e.value().clone()))",
                      entry,
                      TypeRefs.BYTE_BUFFER))));
    }

    @Override
    public List<Element> put() {
      return List.of(J.expr("b.unknownFields(@T0.unknownFields(value))", AvroTypes.WRAPPER_VALUES));
    }
  }

  private static List<Element> concat(List<Element> first, List<Element> second) {
    List<Element> all = new ArrayList<>(first);
    all.addAll(second);
    return all;
  }

  // ---- a oneof ----

  /** A oneof member and how it rides its union. */
  private record Member(
      Field field, ValueCoder leaf, boolean rides, TypeRef caseType, boolean identity) {

    /** The member's value out of the pattern variable {@code w}. */
    RawExpr bound() {
      return identity ? J.raw("w") : J.raw("w.value()");
    }

    /** The record's case holding {@code value}: the value itself for an identity case. */
    RawExpr wrap(RawExpr value) {
      return identity ? value : J.raw("new @T0(@E1)", caseType, value);
    }
  }

  private static final class OneofSlot implements SlotCoder {
    private final Oneof oneof;
    private final Context ctx;
    private final String name;
    private final int slot;
    private final Schema union;
    private final List<Member> members = new ArrayList<>();
    private final boolean anyRider;
    private final String wrapperFullName;
    private final TypeRef wrapperCarrier;
    private final Schema valueUnion;

    OneofSlot(Oneof oneof, int slot, Context ctx) {
      this.oneof = oneof;
      this.ctx = ctx;
      this.slot = slot;
      this.name = oneof.componentName();
      this.union = ctx.schemaField(oneof.name()).schema();
      if (!union.isUnion() || union.getTypes().get(0).getType() != Schema.Type.NULL) {
        throw new IllegalStateException("oneof " + oneof.name() + " is not a null-first union");
      }
      boolean rider = false;
      for (Field member : oneof.members()) {
        boolean rides = AvroSchemaGenerator.ridesValueWrapper(member, oneof, ctx.registry());
        rider |= rides;
        ValueCoder leaf =
            rides
                ? ValueCoders.ofRider(member, ctx.registry())
                : ValueCoders.of(member, member.type(), ctx.registry(), false);
        TypeRef caseType =
            oneof.isIdentity(member)
                ? member.type()
                : oneof.iface().sub(Oneof.valueRecordName(member));
        members.add(new Member(member, leaf, rides, caseType, oneof.isIdentity(member)));
      }
      this.anyRider = rider;
      String namespace = ctx.registry().namespaceOfField(oneof.members().get(0));
      String wrapperName = ctx.registry().oneofValueName(oneof);
      this.wrapperFullName = ValueCoders.fullName(namespace, wrapperName);
      this.wrapperCarrier = TypeRef.named(namespace, wrapperName);
      this.valueUnion =
          anyRider
              ? Objects.requireNonNull(ctx.types().get(wrapperFullName)).getField("value").schema()
              : union;
    }

    private int branch(Schema in, String branchName) {
      Integer index = in.getIndexNamed(branchName);
      if (index == null) {
        throw new IllegalStateException(
            "oneof " + oneof.name() + " has no union branch " + branchName + " in " + in);
      }
      return index;
    }

    private String choice() {
      return "choice" + slot;
    }

    private RawExpr guard(Member m) {
      return m.leaf().usesValue()
          ? J.raw("@N0 instanceof @T1 w", choice(), m.caseType())
          : J.raw("@N0 instanceof @T1", choice(), m.caseType());
    }

    @Override
    public List<Element> encode() {
      If.Builder chain =
          J.ifThen("@N0 == null", choice()).body(writeNullBranch().toArray(Element[]::new));
      for (Member m : members) {
        List<Element> body = new ArrayList<>();
        if (!m.rides()) {
          body.add(J.expr("out.writeIndex(@L0)", branch(union, m.leaf().branch())));
          body.add(m.leaf().write(m.bound()));
        } else {
          body.add(J.expr("out.writeIndex(@L0)", branch(union, wrapperFullName)));
          body.add(J.expr("out.writeInt(@L0)", m.field().number()));
          body.addAll(writeRider(m));
        }
        chain.elseIf(guard(m), body.toArray(Element[]::new));
      }
      return List.of(J.local(oneof.iface(), choice(), accessor(name)), chain.build());
    }

    /** The value union's branch and the value of a member that rides the shared wrapper. */
    private List<Element> writeRider(Member m) {
      ValueCoder leaf = m.leaf();
      if (!leaf.mayBeAbsent()) {
        return List.of(
            J.expr("out.writeIndex(@L0)", branch(valueUnion, leaf.branch())),
            leaf.write(m.bound()));
      }
      return List.of(
          J.ifThen(leaf.present(m.bound()))
              .body(
                  J.expr("out.writeIndex(@L0)", branch(valueUnion, leaf.branch())),
                  leaf.write(m.bound()))
              .else_(
                  J.expr("out.writeIndex(@L0)", branch(valueUnion, "null")),
                  J.expr("out.writeNull()"))
              .build());
    }

    @Override
    public List<Element> decode() {
      String branchVar = "branch" + slot;
      Switch.Builder arms =
          J.switchOn("@N0", branchVar)
              .caseArm("0", J.expr("in.readNull()"), J.expr("b.@N0(null)", name));
      for (Member m : members) {
        if (!m.rides()) {
          arms.caseArm(
              Integer.toString(branch(union, m.leaf().branch())),
              J.expr("b.@N0(@E1)", name, m.wrap(m.leaf().read())));
        }
      }
      if (anyRider) {
        arms.caseArm(
            Integer.toString(branch(union, wrapperFullName)),
            J.expr("b.@N0(@N1(in))", name, "readPick" + slot));
      }
      arms.defaultBody(
          J.throwing(
              "new @T0(@S1 + @N2)",
              AvroTypes.AVRO_TYPE_EXCEPTION,
              "unexpected union branch ",
              branchVar));
      return List.of(J.local(TypeRef.Primitive.INT, branchVar, "in.readIndex()"), arms.build());
    }

    @Override
    public List<Element> get() {
      If.Builder chain = J.ifThen("@N0 == null", choice()).body(J.expr("result = null"));
      for (Member m : members) {
        Element assign =
            m.rides()
                ? J.expr(
                    "result = new @T0(@L1, @E2)",
                    wrapperCarrier,
                    m.field().number(),
                    m.leaf().toAvro(m.bound()))
                : J.expr("result = @E0", m.leaf().toAvro(m.bound()));
        chain.elseIf(guard(m), assign);
      }
      return List.of(J.local(oneof.iface(), choice(), accessor(name)), chain.build());
    }

    @Override
    public List<Element> put() {
      return List.of(J.expr("b.@N0(value == null ? null : @N1(value))", name, "choiceFrom" + slot));
    }

    @Override
    public List<Method> helpers() {
      List<Method> methods = new ArrayList<>();
      methods.add(choiceFrom());
      if (anyRider) {
        methods.add(pickOf());
        methods.add(readPick());
        methods.add(readPickBranch());
      }
      return methods;
    }

    /** {@code choiceFromN(value)}: the case a datum of the oneof's union stands for. */
    private Method choiceFrom() {
      var method =
          J.method("choiceFrom" + slot)
              .private_()
              .static_()
              .returns(oneof.iface())
              .param(OBJECT, "value")
              .body(
                  J.local(
                      TypeRef.STRING,
                      "branch",
                      "((@T0) value).getSchema().getFullName()",
                      AvroTypes.INDEXED_RECORD));
      for (Member m : members) {
        if (!m.rides()) {
          method.body(
              J.ifThen("branch.equals(@S0)", m.leaf().branch())
                  .body(J.ret(m.wrap(m.leaf().fromAvro(ref("value")))))
                  .build());
        }
      }
      if (anyRider) {
        method.body(
            J.ifThen("branch.equals(@S0)", wrapperFullName)
                .body(
                    J.local(
                        AvroTypes.INDEXED_RECORD, "pair", "(@T0) value", AvroTypes.INDEXED_RECORD),
                    J.ret("@N0(((Number) pair.get(0)).intValue(), pair.get(1))", "pickOf" + slot))
                .build());
      }
      return method
          .body(
              J.throwing(
                  "new @T0(@S1 + branch)",
                  TypeRef.named("java.lang", "IllegalArgumentException"),
                  "not a member of oneof " + oneof.name() + ": "))
          .build();
    }

    /** {@code pickOfN(tag, value)}: the case of a wrapper's tag and value. */
    private Method pickOf() {
      Switch.Builder arms = J.switchOn("tag");
      for (Member m : members) {
        if (m.rides()) {
          RawExpr datum =
              m.leaf().mayBeAbsent() ? ref("value") : J.raw("@T0.requireNonNull(value)", OBJECTS);
          arms.caseArm(
              Integer.toString(m.field().number()),
              J.expr("result = @E0", m.wrap(m.leaf().fromAvro(datum))));
        }
      }
      arms.defaultBody(
          J.throwing(
              "new @T0(@S1 + tag)",
              AvroTypes.AVRO_TYPE_EXCEPTION,
              "unknown tag of oneof " + oneof.name() + ": "));
      return J.method("pickOf" + slot)
          .private_()
          .static_()
          .returns(oneof.iface())
          .param(TypeRef.Primitive.INT, "tag")
          .param(J.param(OBJECT, "value", Annotation.NULLABLE))
          .body(J.local(oneof.iface(), "result", "null"), arms.build(), J.ret("result"))
          .build();
    }

    /** {@code readPickN(in)}: reads the wrapper record, its fields in whatever order they come. */
    private Method readPick() {
      return J.method("readPick" + slot)
          .private_()
          .static_()
          .returns(oneof.iface())
          .param(AvroTypes.RESOLVING_DECODER, "in")
          .thrown(AvroTypes.IO_EXCEPTION)
          .body(
              J.local(TypeRef.Primitive.INT, "tag", "0"),
              J.local(OBJECT, "value", "null"),
              J.forEach(AvroTypes.SCHEMA_FIELD, "field", "in.readFieldOrder()")
                  .body(
                      J.switchOn("field.pos()")
                          .caseArm("0", J.expr("tag = in.readInt()"))
                          .caseArm("1", J.expr("value = @N0(in)", "readPickBranch" + slot))
                          .defaultBody(
                              J.throwing(
                                  "new @T0(@S1 + field)",
                                  AvroTypes.AVRO_TYPE_EXCEPTION,
                                  "unexpected oneof wrapper field "))
                          .build())
                  .build(),
              J.ret("@N0(tag, value)", "pickOf" + slot))
          .build();
    }

    /** {@code readPickBranchN(in)}: the wrapper's {@code value} union, read by its branch. */
    private Method readPickBranch() {
      Switch.Builder arms = J.switchOn("branch");
      List<Schema> types = valueUnion.getTypes();
      for (int i = 0; i < types.size(); i++) {
        Schema type = types.get(i);
        Element read =
            switch (type.getType()) {
              case NULL -> J.expr("in.readNull()");
              case STRING -> J.expr("result = in.readString()");
              case INT -> J.expr("result = in.readInt()");
              case LONG -> J.expr("result = in.readLong()");
              case FLOAT -> J.expr("result = in.readFloat()");
              case DOUBLE -> J.expr("result = in.readDouble()");
              case BOOLEAN -> J.expr("result = in.readBoolean()");
              case BYTES -> J.expr("result = in.readBytes(null)");
              case RECORD ->
                  J.expr("result = @E0", ValueCoders.decodedBranch(type, ctx.registry()));
              default ->
                  throw new IllegalStateException(
                      "unexpected value union branch " + type + " of oneof " + oneof.name());
            };
        arms.caseArm(Integer.toString(i), read);
      }
      arms.defaultBody(
          J.throwing(
              "new @T0(@S1 + branch)", AvroTypes.AVRO_TYPE_EXCEPTION, "unexpected union branch "));
      return J.method("readPickBranch" + slot)
          .private_()
          .static_()
          .returns(OBJECT)
          .annotation(Annotation.NULLABLE)
          .param(AvroTypes.RESOLVING_DECODER, "in")
          .thrown(AvroTypes.IO_EXCEPTION)
          .body(
              J.local(OBJECT, "result", "null"),
              J.local(TypeRef.Primitive.INT, "branch", "in.readIndex()"),
              arms.build(),
              J.ret("result"))
          .build();
    }
  }
}
