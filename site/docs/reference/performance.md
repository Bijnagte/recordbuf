# Performance

How fast the generated records encode and decode, compared with protobuf-java for protobuf and with
Avro's own classes for Avro. These are microbenchmarks on one machine: use them to compare the
options, and measure your own messages before relying on an absolute number.

## Summary

The charts show throughput as a multiple of the alternative: protobuf-java for protobuf, and the
converter into Avro's generated classes for Avro. The line marks 1.0, so a bar past it means
recordbuf is faster. The table gives the protobuf multiples as numbers.

<!-- benchmarks-summary:start -->

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 1.09x | 0.94x |
| Conformance (all field types) | - | 4.41x | 1.70x |
| Order, small | 228 | 0.87x | 1.13x |
| Order, large | 5152 | 0.91x | 0.75x |
| Event, small | 101 | 1.04x | 1.23x |
| Event, large | 3754 | 0.92x | 0.82x |
| Config, small | 132 | 0.62x | 0.96x |
| Config, large | 19702 | 0.40x | 0.84x |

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

- Measured 2026-12-22 at commit `39eb5ec3`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 1 fork, `gc` profiler.

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 14.44M | 13.28M | 39.33M | 7.48M | 136 / 136 | Pass |
| Conformance (all field types) | 9.47M | 2.15M | 4.21M | 909.5K | 104 / 3840 | Pass |
| Order, small | 2.32M | 2.68M | 3.35M | 2.88M | 848 / 736 | **Miss:** slower, not above interop |
| Order, large | 171.0K | 188.4K | 309.6K | 157.9K | 15696 / 14984 | **Miss:** slower |
| Event, small | 5.51M | 5.28M | 7.56M | 5.52M | 424 / 408 | **Miss:** not above interop |
| Event, large | 183.8K | 199.4K | 440.3K | 176.5K | 12536 / 11568 | **Miss:** slower |
| Config, small | 2.15M | 3.46M | 3.62M | 2.23M | 800 / 944 | **Miss:** slower, not above interop |
| Config, large | 8.4K | 20.8K | 33.5K | 16.9K | 75977 / 85432 | **Miss:** slower, not above interop |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 13.19M | 13.97M | 12.94M | 560 / 448 | **Miss:** slower, allocates more |
| Conformance (all field types) | 4.71M | 2.78M | 1.12M | 1624 / 1656 | Pass |
| Order, small | 2.83M | 2.50M | 2.00M | 3160 / 2280 | **Miss:** allocates more |
| Order, large | 129.7K | 172.5K | 136.9K | 56336 / 27760 | **Miss:** slower, not above interop, allocates more |
| Event, small | 6.57M | 5.36M | 3.87M | 1336 / 1080 | **Miss:** allocates more |
| Event, large | 199.0K | 243.3K | 191.7K | 43664 / 21648 | **Miss:** slower, allocates more |
| Config, small | 2.29M | 2.37M | 1.75M | 3576 / 2888 | **Miss:** slower, allocates more |
| Config, large | 18.8K | 22.3K | 14.8K | 525960 / 275880 | **Miss:** slower, allocates more |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.18M | 15.73M | 16.08M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.79M | 392.8K | 753.7K | 352 / 12336 / 2928 | Pass |
| Order, small | 3.39M | 1.86M | 2.27M | 432 / 1720 / 784 | Pass |
| Order, large | 269.7K | 140.5K | 172.9K | 5184 / 20320 / 11144 | Pass |
| Event, small | 10.05M | 3.79M | 4.69M | 344 / 960 / 392 | Pass |
| Event, large | 318.3K | 217.7K | 269.8K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.59M | 2.42M | 3.81M | 408 / 1920 / 352 | Pass |
| Config, large | 23.6K | 20.6K | 28.2K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.26M | 6.29M | 10.05M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.27M | 325.1K | 721.9K | 4600 / 17544 / 3984 | Pass |
| Order, small | 1.95M | 1.27M | 2.42M | 2336 / 5408 / 2392 | Pass |
| Order, large | 156.6K | 112.1K | 192.1K | 32176 / 63512 / 31944 | Pass |
| Event, small | 4.32M | 2.62M | 6.23M | 1176 / 2424 / 1072 | Pass |
| Event, large | 178.7K | 161.0K | 311.9K | 29264 / 45736 / 22832 | **Miss** |
| Config, small | 2.58M | 1.27M | 3.24M | 2432 / 5856 / 1984 | Pass |
| Config, large | 21.0K | 8.1K | 27.1K | 302928 / 832905 / 224744 | Pass |

<!-- benchmarks-tables:end -->
