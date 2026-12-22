package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.fixture.all.rec.Combined;
import bijnagte.recordbuf.fixture.all.rec.Combined.CombinedCodec;
import bijnagte.recordbuf.fixture.all.rec.Part;
import bijnagte.recordbuf.fixture.all.rec.Selection;
import bijnagte.recordbuf.fixture.golden.format.ReferenceMessages;
import bijnagte.recordbuf.runtime.UnknownFields;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A message field that occurs more than once on the wire merges into the one already read, as in a
 * protobuf parser: the later occurrence's set fields override, its repeated fields append, and the
 * unknown fields of both are kept. {@code protobuf-java} parses the same bytes, so it is the
 * oracle.
 *
 * <p>{@code decodeInto(base, bytes)} merges bytes into a record: it parses the base's serialized
 * form followed by the new bytes, which is protobuf's own definition of a merge. {@code
 * TestAllTypesProto3} (the wide builder path) is covered by the conformance mirrors.
 */
class AllCasesMergeTest {

  private interface Writer {
    void write(CodedOutputStream out) throws IOException;
  }

  private static byte[] bytes(Writer writer) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    CodedOutputStream out = CodedOutputStream.newInstance(bytes);
    writer.write(out);
    out.flush();
    return bytes.toByteArray();
  }

  /** {@code Part{id, name}} on the wire, either part optional. */
  private static byte[] part(Integer id, String name, Integer unknownVarint) throws IOException {
    return bytes(out -> {
      if (id != null) {
        out.writeInt32(1, id);
      }
      if (name != null) {
        out.writeString(2, name);
      }
      if (unknownVarint != null) {
        out.writeInt32(99, unknownVarint);
      }
    });
  }

  @Test
  void singularMessage_mergesFieldByFieldAndKeepsBothUnknownFields() throws Exception {
    byte[] wire =
        bytes(out -> {
          out.writeByteArray(6, part(7, "seven", 1));
          out.writeByteArray(6, part(null, "eight", 2));
        });

    Combined decoded = Combined.fromBytes(wire);

    Part nested = decoded.nested();
    assertEquals(7, nested.id(), "the first occurrence's id survives");
    assertEquals("eight", nested.name(), "the second occurrence overrides the name");
    assertEquals(2, nested.unknownFields().fields().size(), "both unknown fields are kept");
    assertEquals(
        ReferenceMessages.parse("bijnagte.recordbuf.fixture.all.Combined", wire),
        ReferenceMessages.parse("bijnagte.recordbuf.fixture.all.Combined", decoded.toByteArray()),
        "protobuf-java merges the same way");
  }

  @Test
  void oneofMessageMember_mergesIntoTheMemberAlreadyHeld() throws Exception {
    byte[] wire =
        bytes(out -> {
          out.writeByteArray(3, bytes(o -> o.writeString(2, "abc")));
          out.writeByteArray(3, bytes(o -> o.writeInt32(99, 5)));
        });

    Selection decoded = Selection.fromBytes(wire);

    Part item = (Part) decoded.choice();
    assertEquals("abc", item.name(), "the second, empty occurrence keeps the name");
    assertEquals(1, item.unknownFields().fields().size());
    assertEquals(
        ReferenceMessages.parse("bijnagte.recordbuf.fixture.all.Selection", wire),
        ReferenceMessages.parse("bijnagte.recordbuf.fixture.all.Selection", decoded.toByteArray()));
  }

  @Test
  void threeOccurrences_mergeInWireOrder() throws Exception {
    byte[] wire =
        bytes(out -> {
          out.writeByteArray(6, part(7, "seven", 1));
          out.writeByteArray(6, part(null, "eight", 2));
          out.writeByteArray(6, part(9, null, 3));
        });

    Part nested = Combined.fromBytes(wire).nested();

    assertEquals(9, nested.id());
    assertEquals("eight", nested.name());
    assertEquals(3, nested.unknownFields().fields().size());
  }

  @Test
  void oneofMember_replacedByAnother_forgetsWhatItHadMerged() throws Exception {
    byte[] wire =
        bytes(out -> {
          out.writeByteArray(3, bytes(o -> o.writeString(2, "first")));
          out.writeByteArray(3, bytes(o -> o.writeInt32(1, 4)));
          out.writeInt32(2, 5);
          out.writeByteArray(3, bytes(o -> o.writeInt32(1, 8)));
        });

    Selection decoded = Selection.fromBytes(wire);

    Part item = (Part) decoded.choice();
    assertEquals(8, item.id());
    assertEquals("", item.name(), "nothing survives from before the other member");
    assertEquals(
        ReferenceMessages.parse("bijnagte.recordbuf.fixture.all.Selection", wire),
        ReferenceMessages.parse("bijnagte.recordbuf.fixture.all.Selection", decoded.toByteArray()));
  }

  @Test
  void decodeInto_startsFromTheBaseRecord() throws Exception {
    Combined base =
        Combined.builder()
            .i(1)
            .s("base")
            .packed(List.of(1, 2))
            .subs(List.of(Part.builder().id(1).build()))
            .m(Map.of("a", 1))
            .presence(5)
            .build();
    byte[] more =
        bytes(out -> {
          out.writeInt32(1, 2);
          out.writeByteArray(7, part(2, null, null));
          out.writeByteArray(8, bytes(entry -> entryOf(entry, "b", 2)));
          out.writeInt32(98, 9);
        });

    Combined merged = CombinedCodec.decodeInto(base, more);

    assertEquals(2, merged.i(), "a field set in the later bytes overrides");
    assertEquals("base", merged.s(), "a field the later bytes leave out keeps the base");
    assertEquals(5, merged.presence());
    assertEquals(2, merged.subs().size(), "repeated fields append");
    assertEquals(Map.of("a", 1, "b", 2), merged.m(), "map entries add");
    assertEquals(1, merged.unknownFields().fields().size());
    assertEquals(List.of(1, 2), base.packed(), "the base record is not changed");
    assertEquals(1, base.subs().size());
  }

  @Test
  void decodeInto_withNoBaseIsAPlainDecode() throws Exception {
    byte[] wire = bytes(out -> out.writeInt32(1, 3));

    assertEquals(Combined.fromBytes(wire), CombinedCodec.decodeInto(null, wire));
    assertEquals(UnknownFields.empty(), CombinedCodec.decodeInto(null, wire).unknownFields());
  }

  private static void entryOf(CodedOutputStream out, String key, int value) throws IOException {
    out.writeString(1, key);
    out.writeInt32(2, value);
  }
}
