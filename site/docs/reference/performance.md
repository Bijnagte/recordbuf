# Performance

How fast the generated records encode and decode, compared with protobuf-java for protobuf and with
Avro's own classes for Avro. These are microbenchmarks on one machine: use them to compare the
options, and measure your own messages before relying on an absolute number.

## recordbuf against protobuf-java

Throughput of the generated codec as a multiple of protobuf-java's, so above 1.00x means recordbuf
is faster.

<!-- benchmarks-summary:start -->

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 1.09x | 0.95x |
| Conformance (all field types) | - | 4.47x | 1.82x |
| Order, small | 228 | 0.89x | 1.15x |
| Order, large | 5152 | 0.90x | 0.73x |
| Event, small | 101 | 1.07x | 1.06x |
| Event, large | 3754 | 0.89x | 0.82x |
| Config, small | 132 | 0.42x | 0.91x |
| Config, large | 19702 | 0.10x | 0.90x |

<!-- benchmarks-summary:end -->

## What is measured

| Message | Shape |
| --- | --- |
| Small | an `int32`, a string and three repeated strings |
| Conformance | protobuf's `TestAllTypesProto3` schema with five fields set |
| Order | a wide message: nested customer and addresses, line items, a metadata map, timestamps |
| Event | a UUID id, a timestamp, an enum, a `oneof` payload and a tags map |
| Config | a recursive tree of maps and enums |

Every compared path encodes the same values, and each benchmark checks before it runs that they
produce the same bytes.

**protobuf-java and reused instances.** A protobuf-java message remembers its serialized size after
the first encode, so encoding the same instance again skips that work. A service usually encodes a
message once, so the comparison clears the remembered size before each encode. The reused-instance
column in the tables shows the number without that step: it is the case to look at if you encode one
message many times.

**Avro.** *Wrapper* is the generated `<Record>Avro` class (the default). *Converter* copies the
record into Avro's generated class and writes that (`avro_mode=native`). *Native* writes a prebuilt
Avro object, with no record involved.

## Targets

- Protobuf: at least protobuf-java's throughput, faster than converting through protobuf-java, and
  no more than 20% more memory allocated.
- Avro encode: the wrapper closes at least 80% of the gap from the converter to native.
- Avro decode: the wrapper is at least 1.25x the converter.

The tables mark where a target is missed.

## Results

The same numbers, with every raw score, are in
[`benchmarks/results`](https://github.com/Bijnagte/recordbuf/blob/main/benchmarks/results/2026-workloads.md).
To run them yourself: `python3 benchmarks/run_benchmarks.py`.

<!-- benchmarks-tables:start -->

- Measured 2026-12-21 at commit `1bc502f0`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 1 fork, `gc` profiler.

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 14.31M | 13.15M | 40.56M | 8.52M | 136 / 136 | Pass |
| Conformance (all field types) | 9.65M | 2.16M | 4.23M | 905.5K | 104 / 3840 | Pass |
| Order, small | 2.34M | 2.64M | 3.42M | 2.87M | 848 / 736 | **Miss:** slower, not above interop |
| Order, large | 171.1K | 189.1K | 340.5K | 156.3K | 15696 / 14984 | **Miss:** slower |
| Event, small | 5.55M | 5.21M | 7.52M | 5.45M | 424 / 408 | Pass |
| Event, large | 182.1K | 205.2K | 438.7K | 176.4K | 11576 / 11568 | **Miss:** slower |
| Config, small | 1.47M | 3.51M | 3.59M | 2.29M | 800 / 944 | **Miss:** slower, not above interop |
| Config, large | 2.1K | 20.9K | 33.6K | 16.5K | 136811 / 85432 | **Miss:** slower, not above interop, allocates more |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 13.37M | 14.10M | 12.97M | 560 / 448 | **Miss:** slower, allocates more |
| Conformance (all field types) | 4.94M | 2.72M | 1.12M | 1624 / 1656 | Pass |
| Order, small | 2.87M | 2.50M | 2.01M | 3160 / 2280 | **Miss:** allocates more |
| Order, large | 127.1K | 173.4K | 137.8K | 56336 / 27760 | **Miss:** slower, not above interop, allocates more |
| Event, small | 5.54M | 5.24M | 3.79M | 1336 / 1128 | Pass |
| Event, large | 199.0K | 243.6K | 192.3K | 43664 / 21648 | **Miss:** slower, allocates more |
| Config, small | 2.16M | 2.39M | 1.84M | 3784 / 2888 | **Miss:** slower, allocates more |
| Config, large | 17.1K | 19.0K | 14.9K | 525224 / 294216 | **Miss:** slower, allocates more |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.25M | 15.52M | 16.18M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.73M | 395.1K | 754.3K | 352 / 12336 / 2928 | Pass |
| Order, small | 4.58M | 1.88M | 2.29M | 432 / 1784 / 784 | Pass |
| Order, large | 293.6K | 141.2K | 171.2K | 5184 / 20320 / 11144 | Pass |
| Event, small | 10.32M | 3.86M | 5.02M | 344 / 928 / 392 | Pass |
| Event, large | 295.9K | 200.4K | 272.1K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.59M | 2.42M | 3.86M | 408 / 1920 / 352 | Pass |
| Config, large | 23.9K | 20.6K | 28.3K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.25M | 6.08M | 9.87M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.29M | 325.2K | 736.7K | 4544 / 17544 / 3984 | Pass |
| Order, small | 2.41M | 1.29M | 2.41M | 2336 / 5264 / 2392 | Pass |
| Order, large | 166.6K | 111.9K | 190.4K | 32176 / 63384 / 31944 | Pass |
| Event, small | 4.31M | 2.65M | 6.23M | 1176 / 2424 / 1072 | Pass |
| Event, large | 178.8K | 160.7K | 303.9K | 29264 / 45736 / 22832 | **Miss** |
| Config, small | 2.53M | 1.06M | 3.23M | 2432 / 6688 / 1984 | Pass |
| Config, large | 20.9K | 8.3K | 27.2K | 302928 / 832905 / 224744 | Pass |

<!-- benchmarks-tables:end -->
