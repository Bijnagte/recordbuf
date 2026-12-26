import unittest

import run_benchmarks as bench


def score(ops, alloc=100.0):
    return (ops, 0.0, alloc)


class VerdictTest(unittest.TestCase):
    def test_proto_passes_at_parity(self):
        self.assertEqual("Pass", bench.proto_verdict(score(10, 120), score(10), score(9)))

    def test_proto_names_every_miss(self):
        verdict = bench.proto_verdict(score(8, 121), score(10), score(8))
        self.assertEqual("**Miss:** slower, not above interop, allocates more", verdict)

    def test_up_to_five_percent_behind_protobuf_java_passes(self):
        self.assertEqual("Pass", bench.proto_verdict(score(95), score(100), score(50)))
        self.assertEqual("**Miss:** slower", bench.proto_verdict(score(94), score(100), score(50)))

    def test_avro_encode_needs_most_of_the_gap_to_native(self):
        self.assertEqual("Pass", bench.avro_encode_verdict(score(18), score(10), score(20)))
        self.assertEqual("**Miss**", bench.avro_encode_verdict(score(17), score(10), score(20)))

    def test_avro_encode_must_beat_the_converter_when_native_is_slower(self):
        self.assertEqual("**Miss**", bench.avro_encode_verdict(score(10), score(10), score(9)))
        self.assertEqual("Pass", bench.avro_encode_verdict(score(11), score(10), score(9)))

    def test_avro_decode_needs_a_quarter_more_than_the_converter(self):
        self.assertEqual("Pass", bench.avro_decode_verdict(score(125), score(100)))
        self.assertEqual("**Miss**", bench.avro_decode_verdict(score(124), score(100)))


class ReportTest(unittest.TestCase):
    def test_memory_ratios_use_allocated_bytes(self):
        scores = {
            ("X" + name, method, size): score(1, alloc)
            for _, name, size in bench.ROWS
            for method, alloc in [("a", 50.0), ("b", 200.0)]
        }
        self.assertEqual(0.25, bench.ratios(scores, "X", "a", "b", 2)[0][1])

    def test_chart_has_a_bar_and_a_reference_point_per_row(self):
        chart = bench.chart("T", "u", [("a", 2.0), ("b", 0.5)], 1.0)
        self.assertIn('x-axis ["a", "b"]', chart)
        self.assertIn('y-axis "u" 0 --> 2.2', chart)
        self.assertIn("bar [2.00, 0.50]", chart)
        self.assertIn("line [1.00, 1.00]", chart)

    def test_headline_is_the_protobuf_speed_charts_only(self):
        scores = {
            (name, method, size): score(1)
            for _, name, size in bench.ROWS
            for method in ["encode", "decode", "protoEncodeUncached", "protoDecode"]
        }
        headline = bench.headline(scores)
        self.assertEqual(2, headline.count("```mermaid"))
        self.assertTrue(headline.startswith("```mermaid"))
        self.assertNotIn("memory", headline)

    def test_missing_result_is_an_error(self):
        with self.assertRaises(SystemExit):
            bench.get({}, "Order", "encode", "small")

    def test_region_is_replaced_and_the_rest_kept(self):
        page = "a\n<!-- x:start -->\nold\n<!-- x:end -->\nb\n"
        self.assertEqual(
            "a\n<!-- x:start -->\n\nnew\n\n<!-- x:end -->\nb\n",
            bench.replace_region(page, "x", "new"),
        )

    def test_missing_marker_is_an_error(self):
        with self.assertRaises(SystemExit):
            bench.replace_region("no markers", "x", "new")

    def test_sizes_are_read_from_the_source(self):
        source = "static final int ORDER_LARGE_PROTO_BYTES = 42;"
        self.assertEqual({("Order", "large"): 42}, bench.proto_sizes(source))

    def test_protobuf_version_is_read_from_the_catalog(self):
        catalog = (
            'oldest-protobuf   = "3.25.8"\nprotobuf          = "4.37.1"\n'
            'protobuf = { group = "com.google.protobuf", version.ref = "protobuf" }\n'
        )
        self.assertEqual("4.37.1", bench.protobuf_version(catalog))

    def test_missing_protobuf_version_is_an_error(self):
        with self.assertRaises(SystemExit):
            bench.protobuf_version('oldest-protobuf = "3.25.8"')


if __name__ == "__main__":
    unittest.main()
