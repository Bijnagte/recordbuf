---
title: "Wire-compatibility gotchas a protoc code generator must get right to match protobuf-java byte for byte"
date: 2026-12-01
last_refreshed: 2026-12-01
category: docs/solutions/design-patterns
module: bijnagte.recordbuf.plugin
problem_type: design_pattern
component: testing_framework
severity: high
applies_when:
  - "Building or verifying a protoc codegen plugin whose output must be byte-compatible with a reference protobuf runtime"
  - "Adding a new field-type family to a protobuf code generator"
  - "Changing how a generated codec orders, frames or reads fields"
tags:
  - protobuf
  - wire-format
  - codegen
  - interop-testing
  - recordbuf
  - protobuf-java
  - proto3
  - golden
---

# Wire-compatibility gotchas a protoc code generator must get right to match protobuf-java byte for byte

## Context

`recordbuf` generates Java records with a hand-rolled `Codec` that reads and
writes protobuf's binary wire format. The bug class is **silent**: a wrong
encoding (a `fixed32` written as a varint, a field emitted out of order, a
packed group framed wrongly) does not throw. It produces bytes the reference
does not understand, or bytes that differ from what protobuf-java would write.
A test that only asserts "round-trips through my own codec" proves
self-consistency, not compatibility. The oracle has to be protobuf-java itself.

How recordbuf proves this today: each fixture family is one `.proto` under
`fixtures/src/main/proto`, from which one build generates both the
protobuf-java reference (natural package) and the recordbuf record (`<pkg>.rec`,
via `package_suffix=.rec`). The family tests are golden-matrix tests, and the
`pb.hex` golden format carries the byte comparison against protobuf-java: the
forward test encodes the case and compares with the golden, the reverse test
decodes the golden. The mechanics, the frozen-golden rule and the seeder are
described in `AGENTS.md` ("Fixtures: golden matrix") and in `CONCEPTS.md`
("Golden"); this note does not repeat them. What follows is the part those two
do not hold: the wire rules that each family test guards, and why.

## Guidance

Each rule below was checked against the current generator
(the codec sources in `core` — `CodecSourceMapping` and its per-shape codecs) and generated output. Where a fixture exists that
would fail if the rule regressed, it is named.

### Write every field with its tag, through the tagged write primitive

Non-packed fields are written with the tag-including `CodedOutputStream.write*`
call (`writeInt32`, `writeFixed32`, `writeString`, `writeByteArray`, and so on),
chosen per wire scalar in `ScalarCodec.encodeCall`. Only the packed body
uses the `*NoTag` variants (see below). Writing a raw value without its tag
corrupts the stream silently.

### Fixed-width scalars are not varints

`fixed32`, `fixed64`, `sfixed*`, `float` and `double` use the fixed-width
writers and readers (`writeFixed32`, `readFixed32`, ...), never the varint path.
`uint64` shares `writeInt64` with `int64`: the varint bytes are identical, so the
sign bit does not matter on the wire. Guarded by the `fixed` and `int` families.

### Encode in ascending field-number order

protobuf-java emits fields sorted by field number. The generator sorts its
encode slots with `slots.sort(Comparator.comparingInt(EncodeSlot::number))` in
`writeSlots`, and the size slots in `sizeSlots`, and oneof members join the
same sort. Emitting in declaration order diverges from the reference whenever a
`.proto` declares numbers non-ascending. The `order` family declares
`c = 3; a = 1; b = 2` for this reason: its `non-ascending-numbers` `pb.hex` golden
is protobuf-java's own bytes, so it matches only if the encoder sorts by number.

### Proto3 presence: `optional` is nullable, a singular scalar is not

In proto3 the compiler reports `LABEL_OPTIONAL` for every singular field, so the
label cannot tell presence apart. A field is a nullable record component only
when the raw `optional` keyword was set (`Field.proto3Optional`, read by
`Field.isNullable()`). A singular message always carries presence. Repeated
fields and maps never do. Represent absence as `@Nullable`, not
`Optional<X>`: the record components are plain boxed or primitive types.
Guarded by the `optional` family.

### Proto3 omits default-valued singulars on the wire

A singular non-`optional` scalar is skipped when it equals its default. The
generated `writeBody` guards each such write:

```java
// generated for fixture i32.Sample (a single int32 field)
private static void writeBody(CodedOutputStream out, Sample v) throws IOException {
  if (v.a() != CodecDefaults.int32()) {
    out.writeInt32(1, v.a());
  }
  if (!v.unknownFields().isEmpty()) {
    v.unknownFields().writeTo(out);
  }
}
```

The trailing unknown-field re-emit is the carrier described in
[unknown-field-capture-reemit](unknown-field-capture-reemit.md). The harness is
proto3 only: no fixture declares `syntax = "proto2"`, and the conformance
manifest lists the proto2 groups as not applicable, so proto2 explicit-presence
and default-value behaviour is unverified here.

### Packed repeated fields: frame by hand, and read both framings

`CodedOutputStream` has no `writePacked*` helpers, so the generator frames a
packed group itself: it computes the body size, writes the elements with the
`*NoTag` writer into a scratch buffer, then emits `out.writeByteArray(tag, body)`.
Decode must accept both the packed form (wire type 2) and one tagged element per
value, because a writer may choose either. `[packed = false]` on a field
(`Field.unpacked`) switches the encoder to one tagged element each. The packed
decode arm (`ScalarCodec.packedOrSingle`) generates:

```java
if (Wire.tagWireType(tag) == 2) {
  int _lim = in.pushLimit(in.readRawVarint32());
  while (in.getBytesUntilLimit() > 0) {
    a.add(in.readInt32());
  }
  in.popLimit(_lim);
} else {
  a.add(in.readInt32());
}
```

`CodedInputStream` has no `getBufferedByteCount()`; `getBytesUntilLimit()` is the
loop bound. Guarded by the `packed` and `repeated` families.

### Maps are repeated entry messages, and entries write both fields

`map<K,V>` is `repeated Entry { key = 1; value = 2 }`; each entry is framed
length-delimited like a repeated nested message. Inside an entry, key (field 1)
and value (field 2) are written unconditionally, unlike a proto3 singular, which
skips its default (`emitEntryCodec` and `entryValueEncode`). Guarded by the
`map` and `mapvalues` families.

### Declare `throws IOException` on encode and decode

`CodedInputStream` and `CodedOutputStream` throw the checked `IOException`.
Every generated `encode`, `encodeTo`, `getSerializedSize`, `decode` and
`writeBody` declares it, as in the snippet above.

### Retired: `byte[]` equality

An earlier version of this note recorded that a record holding `byte[]`
compared the array by identity. That no longer applies: `bytes` fields are the
runtime `Bytes` wrapper, which copies on the way in and implements
`equals`/`hashCode` with `Arrays.equals`/`Arrays.hashCode`, so `repeated bytes`
(`List<Bytes>`) and map values compare by content too.

## Why This Matters

Because the bug class is silent, a reference comparison is the only reliable
oracle. Each rule above was a place where a self-consistent codec could still
diverge from protobuf-java. Locking the bytes against the reference per family
means a regression in any of them fails a named test instead of corrupting data
on the wire.

## When to Apply

- Any protoc plugin whose output must be interop-compatible with a published
  protobuf runtime, not just round-trippable through its own decoder.
- Adding a field-type family to the generator: add the `.proto`, its cases and
  family test, and register the cases (see the `AGENTS.md` golden-matrix
  section), then check this list for the rules the new family exercises.
- Reordering, reframing or refactoring codec emission in `CodecSourceMapping`:
  the byte-for-byte `pb.hex` comparison is what tells you the output did not drift.

## Examples

The check each rule relies on, as an illustration (the real tests are the golden
matrix, not hand-written assertions like this one):

```java
// record: bijnagte.recordbuf.fixture.order.rec.Sample
// reference: bijnagte.recordbuf.fixture.order.Sample (protobuf-java)
byte[] expected = bijnagte.recordbuf.fixture.order.Sample.newBuilder()
    .setA(1).setB(2).setC(3).build().toByteArray();
assertArrayEquals(expected,
    Sample.SampleCodec.encode(Sample.builder().c(3).a(1).b(2).build()));
```

## Related

- [unknown-field-capture-reemit](unknown-field-capture-reemit.md): the runtime
  side of the same silent-corruption class, the carrier that re-emits fields the
  schema does not model.
- `AGENTS.md`, "Fixtures: golden matrix": how the byte comparison against
  protobuf-java is run, frozen and seeded.
- `CONCEPTS.md`, "Golden": the vocabulary for the committed per-format copies.
