package bijnagte.recordbuf.fixture.editions;

import bijnagte.recordbuf.fixture.delimited.rec.Groups;
import bijnagte.recordbuf.fixture.delimited.rec.Node;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.runtime.FieldMask;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.node.JsonNodeFactory;

/** The golden cases of family {@code delimited}: message fields in the group encoding. */
public final class DelimitedCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "delimited";

  @Override
  public List<GoldenCase> cases() {
    JsonNodeFactory json = JsonNodeFactory.instance;
    Node leaf = Node.builder().name("leaf").numbers(List.of(1, 300)).build();
    Node tree =
        Node.builder()
            .name("tree")
            .left(Node.builder().left(leaf).right(leaf).build())
            .right(Node.builder().left(leaf).right(leaf).build())
            .build();
    Groups all =
        Groups.builder()
            .one(tree)
            .many(List.of(leaf, Node.builder().build(), tree))
            .prefixed(tree)
            .manyPrefixed(List.of(tree, leaf))
            .innerdata(Groups.InnerData.builder().x(5).build())
            .byName(Map.of("k", tree))
            .choice(tree)
            .at(Instant.parse("2026-01-02T03:04:05Z"))
            .durations(List.of(Duration.ofSeconds(1), Duration.ZERO))
            .wrapped(0L)
            .mask(FieldMask.of(List.of("a", "b.c")))
            .dynamic(json.objectNode().set("k", json.arrayNode().add(1.5).add("s")))
            .values(List.of(json.stringNode("v"), json.objectNode()))
            .far(leaf)
            .build();
    return List.of(
        build(jacksonLossless(FAMILY, "all", all)),
        build(
            jacksonLossless(
                FAMILY,
                "well-known-member",
                Groups.builder()
                    .choice(new Groups.Choice.PickedAtValue(Instant.EPOCH))
                    .build())),
        build(jacksonLossless(FAMILY, "unset", Groups.builder().build())),
        build(
            jacksonLossless(
                FAMILY,
                "empty-groups",
                Groups.builder()
                    .one(Node.builder().build())
                    .many(List.of(Node.builder().build()))
                    .at(Instant.EPOCH)
                    .build())));
  }
}
