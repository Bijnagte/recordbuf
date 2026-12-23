---
icon: material/scale-balance
---
#:material-scale-balance: Decode limits

A binary decode is bounded. A generated `decode(byte[])` and `fromBytes` reject a payload that nests more than 100 message levels below the top-level message (protobuf-java's default depth) or hands more than 64 MiB of cumulative nested-message bytes to nested decodes; the top-level input is not charged. A rejection throws `InvalidProtocolBufferException`, an `IOException`, and never `StackOverflowError` at the default depth or at any depth the thread stack can hold. To change the limits for one decode, bind `DecodeLimits.CURRENT`:

```java
// depth 200 and 16 MiB of nested bytes; in a method that throws IOException (Sub is a generated record)
Sub back = ScopedValue.where(DecodeLimits.CURRENT, new DecodeLimits(200, 16L * 1024 * 1024))
    .call(() -> Sub.fromBytes(wire));
```

`ScopedValue.Carrier.call` rethrows the body's checked exception: `fromBytes` throws `IOException`, so the enclosing method must declare or handle it. With no binding, `DecodeLimits.defaults()` applies.

## Malformed input

Whatever the bytes, a decode returns a record or throws one of two exceptions: an `IOException` when the message is malformed or passes a limit, or a `RecordViolationException` when it breaks a constraint of the schema. Every change is tested on mutated messages against protobuf-java, which accepts the same messages except for these:

- A `Timestamp` or `Duration` outside the range of `java.time.Instant` or `java.time.Duration` is rejected.
- A tag that does not fit 32 bits is rejected, where protobuf-java cuts it off.
- Malformed bytes inside a oneof member that a later member replaced are not noticed.

An unknown group (a proto2 `group`, or an editions `DELIMITED` message) is kept and written back like any unknown field. Its nesting counts toward the depth limit.
