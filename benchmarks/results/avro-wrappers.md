# Avro wrappers: wrapper, converter and native encode/decode (U6)

Plan: `docs/plans/2026-12-14-001-feat-avro-record-wrappers-plan.md` (R15, Success Criteria).
Measured 2026-12-15 on the branch `feat/avro-record-wrappers`.

- Machine: Apple M5 Max (18 cores), 48 GiB, macOS (Darwin 27.2, arm64). Other desktop load present
  (load average 1.6 to 3.6), so runs vary by a few percent between sessions.
- JDK: Temurin 25.0.5+8 (`openjdk version "25.0.5" 2026-10-20 LTS`), JMH 1.37 via `me.champeau.jmh` 0.7.4.
- JMH: `Mode.Throughput`, 5 x 1 s warmup, 10 x 1 s measurement, 1 fork, `-prof gc`.
- Run, one after the other (`--no-parallel`):
  `./gradlew :recordbuf-benchmarks:jmh :recordbuf-benchmarks-avro-native:jmh -PjmhIncludes='Avro.*'`

## What is measured

Every path encodes and decodes the raw Avro binary datum (no single-object header) through one reused
`BinaryEncoder` / `BinaryDecoder` (`AvroDatumCodec`), with the same field values as
`SmallMessageBenchmark` and `ConformanceBenchmark`.

| Path | Module | Encode | Decode |
| --- | --- | --- | --- |
| wrapper | `:recordbuf-benchmarks` (`avroNative = false`) | `XAvro.of(record)` through `SpecificDatumWriter<XAvro>(XAvro.class)` (the wrapper's `MODEL$`, custom coders) | `SpecificDatumReader<XAvro>(XAvro.class)`, returning `.record()` |
| converter | `:recordbuf-benchmarks-avro-native` (`avroNative = true`) | `XAvroConverter.fromRecord(record)` through `SpecificDatumWriter(XAvro.class)` | read the native `XAvro`, `XAvroConverter.toRecord` |
| native | `:recordbuf-benchmarks-avro-native` | a prebuilt native `XAvro` through the same writer | returning the native `XAvro` (its `CharSequence` strings stay `Utf8`) |
| wrapper, indexed (informational) | `:recordbuf-benchmarks` | `SpecificDatumWriter(schema, SpecificData.get())` on the wrapper | not measured |

The two modules generate from the same protos (`benchmarks/src/main/proto`); they cannot be one module
because the shared `bijnagte.recordbuf.avro.wkt` carrier classes would collide between the two modes.
Each setup asserts its encoded bytes equal one hard-coded datum (`EXPECTED_HEX`, the same literal in all
four benchmark classes), the converter also equals the native bytes, and decoding round-trips. So all three
paths write byte-identical Avro, and the two modules agree with each other.

Datum bytes (checked identical in both modules):

- `BenchmarkSmall`: `540874657374060261026202630000` (15 bytes)
- `TestAllTypesProto3` (184 bytes): `54000000000000000000c3f548405839b4c876be054001087465737400000006464f4f16464f524549474e5f464f4f12414c4941535f464f4f00000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000200000200000000000200000000000000000000000000000000000000000000000000000000`

## Result

Bars (ops/s), set by the repository owner after the first measurement:

- **Encode:** wrapper >= converter + 0.8 x (native - converter), and above the converter.
- **Decode:** wrapper >= 1.25 x converter. The first decode bar was the encode formula, and `BenchmarkSmall`
  decode closed only 60% of the gap to native (49 to 77% over five runs). The analysis below shows the
  rest of the gap sits in Avro, not in the wrapper, so the decode bar compares against the converter
  path the wrapper replaces.

| Message | Direction | Converter | Native | Wrapper | Bar | Wrapper vs bar | |
| --- | --- | ---: | ---: | ---: | ---: | --- | --- |
| BenchmarkSmall | encode | 16,082,323 | 16,025,727 | 26,851,560 | 16,082,323 (converter; native is not faster) | 1.67x | PASS |
| BenchmarkSmall | decode | 6,207,404 | 9,970,551 | 8,480,453 | 7,759,255 (1.25 x converter) | 1.37x converter | PASS |
| TestAllTypesProto3 | encode | 377,634 | 723,335 | 6,733,831 | 654,195 | above native (9.3x) | PASS |
| TestAllTypesProto3 | decode | 314,405 | 680,021 | 1,259,816 | 393,006 (1.25 x converter) | 4.0x converter, 1.9x native | PASS |

All four pairs pass. `BenchmarkSmall` decode is 37% faster than the converter but closes only 60% of
the gap to native decode.

### Why small decode misses

JFR (`:recordbuf-benchmarks:profile -Pbench=AvroSmallMessageBenchmark.wrapperDecode`) puts the time in Avro's
own code, not in the generated wrapper or the runtime helpers:

- `ResolvingDecoder`'s parser (`Parser.advance`, `pushProduction`): about 20% of samples. A
  `customDecode(ResolvingDecoder)` call goes through it for every primitive and every array element
  (`BenchmarkSmall` has four strings), as it does for Avro's own custom-coder classes. Native decoding
  reads through Avro's fast reader, which has no parser.
- String materialization (`Utf8.toString`, `String.<init>`, `Arrays.copyOfRange`): about 20%. The record
  holds `String`; the native class keeps `Utf8` and never creates them.
- `BinaryDecoder` internals (`readLong`, limit checks, `ensureBounds`): shared with native.

The wrapper's own code (`read0..read3`, the builder, `BenchmarkSmall.<init>`) is under 8% of samples. Two
changes were tried and measured at about +1% (inside the noise), then reverted to keep this unit focused:
sizing the decoded list from `readArrayStart`, and returning `UnknownFields.empty()` before allocating a
list. Closing the remaining gap needs a way around the `ResolvingDecoder` parser, which Avro's custom-coder
contract does not allow from generated code.

Conformance encode (6.7M ops/s against 0.72M native) is not a measurement error: the setup asserts the
bytes are equal and the benchmark returns the encoded array. The wrapper writes the record's fields
straight to the encoder, while the native path walks Avro's generic writer over maps and arrays
(2.9 KB allocated per op against 352 B).

## `:recordbuf-benchmarks` (wrapper)

```
Benchmark                                                           Mode  Cnt         Score         Error   Units
AvroConformanceBenchmark.wrapperDecode                             thrpt   10   1259815.517 ±    2805.738   ops/s
AvroConformanceBenchmark.wrapperDecode:gc.alloc.rate               thrpt   10      5458.733 ±      12.136  MB/sec
AvroConformanceBenchmark.wrapperDecode:gc.alloc.rate.norm          thrpt   10      4544.006 ±       0.001    B/op
AvroConformanceBenchmark.wrapperDecode:gc.count                    thrpt   10        99.000                counts
AvroConformanceBenchmark.wrapperDecode:gc.time                     thrpt   10        56.000                    ms
AvroConformanceBenchmark.wrapperEncode                             thrpt   10   6733830.872 ±   14759.303   ops/s
AvroConformanceBenchmark.wrapperEncode:gc.alloc.rate               thrpt   10      2260.211 ±       4.960  MB/sec
AvroConformanceBenchmark.wrapperEncode:gc.alloc.rate.norm          thrpt   10       352.001 ±       0.001    B/op
AvroConformanceBenchmark.wrapperEncode:gc.count                    thrpt   10        51.000                counts
AvroConformanceBenchmark.wrapperEncode:gc.time                     thrpt   10        27.000                    ms
AvroConformanceBenchmark.wrapperEncodeIndexed                      thrpt   10    677598.138 ±    3858.437   ops/s
AvroConformanceBenchmark.wrapperEncodeIndexed:gc.alloc.rate        thrpt   10      3959.483 ±      22.530  MB/sec
AvroConformanceBenchmark.wrapperEncodeIndexed:gc.alloc.rate.norm   thrpt   10      6128.010 ±       0.001    B/op
AvroConformanceBenchmark.wrapperEncodeIndexed:gc.count             thrpt   10        89.000                counts
AvroConformanceBenchmark.wrapperEncodeIndexed:gc.time              thrpt   10        45.000                    ms
AvroSmallMessageBenchmark.wrapperDecode                            thrpt   10   8480452.776 ±   25866.302   ops/s
AvroSmallMessageBenchmark.wrapperDecode:gc.alloc.rate              thrpt   10      5304.761 ±      16.112  MB/sec
AvroSmallMessageBenchmark.wrapperDecode:gc.alloc.rate.norm         thrpt   10       656.001 ±       0.001    B/op
AvroSmallMessageBenchmark.wrapperDecode:gc.count                   thrpt   10        97.000                counts
AvroSmallMessageBenchmark.wrapperDecode:gc.time                    thrpt   10        50.000                    ms
AvroSmallMessageBenchmark.wrapperEncode                            thrpt   10  26851560.414 ±   87820.204   ops/s
AvroSmallMessageBenchmark.wrapperEncode:gc.alloc.rate              thrpt   10      4711.257 ±      15.368  MB/sec
AvroSmallMessageBenchmark.wrapperEncode:gc.alloc.rate.norm         thrpt   10       184.000 ±       0.001    B/op
AvroSmallMessageBenchmark.wrapperEncode:gc.count                   thrpt   10       106.000                counts
AvroSmallMessageBenchmark.wrapperEncode:gc.time                    thrpt   10        50.000                    ms
AvroSmallMessageBenchmark.wrapperEncodeIndexed                     thrpt   10  10630257.317 ± 2099445.880   ops/s
AvroSmallMessageBenchmark.wrapperEncodeIndexed:gc.alloc.rate       thrpt   10      2594.935 ±     512.493  MB/sec
AvroSmallMessageBenchmark.wrapperEncodeIndexed:gc.alloc.rate.norm  thrpt   10       256.001 ±       0.001    B/op
AvroSmallMessageBenchmark.wrapperEncodeIndexed:gc.count            thrpt   10        58.000                counts
AvroSmallMessageBenchmark.wrapperEncodeIndexed:gc.time             thrpt   10        30.000                    ms
```

## `:recordbuf-benchmarks-avro-native` (converter and native)

```
Benchmark                                                      Mode  Cnt         Score        Error   Units
AvroConformanceBenchmark.converterDecode                      thrpt   10    314404.983 ±    872.224   ops/s
AvroConformanceBenchmark.converterDecode:gc.alloc.rate        thrpt   10      5271.802 ±     14.680  MB/sec
AvroConformanceBenchmark.converterDecode:gc.alloc.rate.norm   thrpt   10     17584.022 ±      0.001    B/op
AvroConformanceBenchmark.converterDecode:gc.count             thrpt   10        96.000               counts
AvroConformanceBenchmark.converterDecode:gc.time              thrpt   10        52.000                   ms
AvroConformanceBenchmark.converterEncode                      thrpt   10    377633.818 ±   1902.262   ops/s
AvroConformanceBenchmark.converterEncode:gc.alloc.rate        thrpt   10      4456.594 ±     22.508  MB/sec
AvroConformanceBenchmark.converterEncode:gc.alloc.rate.norm   thrpt   10     12376.018 ±      0.001    B/op
AvroConformanceBenchmark.converterEncode:gc.count             thrpt   10        82.000               counts
AvroConformanceBenchmark.converterEncode:gc.time              thrpt   10        42.000                   ms
AvroConformanceBenchmark.nativeDecode                         thrpt   10    680021.209 ±   2542.596   ops/s
AvroConformanceBenchmark.nativeDecode:gc.alloc.rate           thrpt   10      2609.350 ±      9.751  MB/sec
AvroConformanceBenchmark.nativeDecode:gc.alloc.rate.norm      thrpt   10      4024.010 ±      0.001    B/op
AvroConformanceBenchmark.nativeDecode:gc.count                thrpt   10        59.000               counts
AvroConformanceBenchmark.nativeDecode:gc.time                 thrpt   10        28.000                   ms
AvroConformanceBenchmark.nativeEncode                         thrpt   10    723334.769 ±   2146.781   ops/s
AvroConformanceBenchmark.nativeEncode:gc.alloc.rate           thrpt   10      2019.490 ±      6.014  MB/sec
AvroConformanceBenchmark.nativeEncode:gc.alloc.rate.norm      thrpt   10      2928.010 ±      0.001    B/op
AvroConformanceBenchmark.nativeEncode:gc.count                thrpt   10        45.000               counts
AvroConformanceBenchmark.nativeEncode:gc.time                 thrpt   10        24.000                   ms
AvroSmallMessageBenchmark.converterDecode                     thrpt   10   6207403.795 ±  60573.328   ops/s
AvroSmallMessageBenchmark.converterDecode:gc.alloc.rate       thrpt   10      8239.476 ±     80.569  MB/sec
AvroSmallMessageBenchmark.converterDecode:gc.alloc.rate.norm  thrpt   10      1392.001 ±      0.001    B/op
AvroSmallMessageBenchmark.converterDecode:gc.count            thrpt   10       125.000               counts
AvroSmallMessageBenchmark.converterDecode:gc.time             thrpt   10        61.000                   ms
AvroSmallMessageBenchmark.converterEncode                     thrpt   10  16082322.994 ±  69851.308   ops/s
AvroSmallMessageBenchmark.converterEncode:gc.alloc.rate       thrpt   10      4293.728 ±     18.662  MB/sec
AvroSmallMessageBenchmark.converterEncode:gc.alloc.rate.norm  thrpt   10       280.000 ±      0.001    B/op
AvroSmallMessageBenchmark.converterEncode:gc.count            thrpt   10        97.000               counts
AvroSmallMessageBenchmark.converterEncode:gc.time             thrpt   10        47.000                   ms
AvroSmallMessageBenchmark.nativeDecode                        thrpt   10   9970551.310 ±  79732.124   ops/s
AvroSmallMessageBenchmark.nativeDecode:gc.alloc.rate          thrpt   10      7834.213 ±     62.640  MB/sec
AvroSmallMessageBenchmark.nativeDecode:gc.alloc.rate.norm     thrpt   10       824.001 ±      0.001    B/op
AvroSmallMessageBenchmark.nativeDecode:gc.count               thrpt   10       119.000               counts
AvroSmallMessageBenchmark.nativeDecode:gc.time                thrpt   10        60.000                   ms
AvroSmallMessageBenchmark.nativeEncode                        thrpt   10  16025726.935 ± 656787.488   ops/s
AvroSmallMessageBenchmark.nativeEncode:gc.alloc.rate          thrpt   10      3422.851 ±    140.627  MB/sec
AvroSmallMessageBenchmark.nativeEncode:gc.alloc.rate.norm     thrpt   10       224.000 ±      0.001    B/op
AvroSmallMessageBenchmark.nativeEncode:gc.count               thrpt   10        77.000               counts
AvroSmallMessageBenchmark.nativeEncode:gc.time                thrpt   10        39.000                   ms
```
