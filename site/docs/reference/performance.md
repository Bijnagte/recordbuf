# Performance

How fast the generated records encode and decode, compared with protobuf-java for protobuf and with
Avro's own classes for Avro. These are microbenchmarks on one machine: use them to compare the
options, and measure your own messages before relying on an absolute number.

## Summary

Each chart shows one path as a multiple of the alternative, with a line at 1.0 where the two are
equal. For speed a longer bar is better. For memory allocated a shorter bar is better. The table at
the end gives the protobuf speed multiples as numbers.

<!-- benchmarks-summary:start -->

### recordbuf against protobuf-java

The generated codec compared with protobuf-java encoding and decoding its own classes.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 5.0
    bar [1.11, 4.58, 1.35, 1.12, 1.00, 1.39, 0.56, 1.57]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 1.9
    bar [0.98, 1.69, 1.40, 1.32, 1.23, 1.23, 1.63, 1.49]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.4
    bar [1.00, 0.03, 1.29, 1.12, 1.04, 1.05, 0.75, 0.93]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.3
    bar [1.21, 0.97, 0.98, 1.15, 0.98, 1.11, 0.66, 0.69]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Direct or mapped

The generated codec compared with going through protobuf-java classes and converting to or from the record, as you would to use your own model with protobuf-java. The generated converter stands in for your mapping code.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 11.9
    bar [1.69, 10.83, 1.10, 1.35, 0.81, 1.59, 0.88, 1.83]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 4.6
    bar [1.04, 4.22, 1.66, 1.65, 1.56, 1.54, 2.03, 1.88]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.1
    bar [0.63, 0.01, 0.56, 0.68, 0.44, 0.69, 0.24, 0.35]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.2
    bar [1.08, 0.25, 0.72, 0.75, 0.71, 0.79, 0.44, 0.48]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Avro: wrapper against converter

The wrapper compared with copying the record into Avro's generated class first.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 18.7
    bar [1.58, 17.00, 2.41, 2.13, 2.57, 1.49, 1.51, 1.16]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 4.3
    bar [1.33, 3.94, 1.84, 1.49, 1.65, 1.25, 1.90, 2.49]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.66, 0.03, 0.24, 0.26, 0.36, 0.31, 0.21, 0.23]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.47, 0.26, 0.44, 0.51, 0.49, 0.51, 0.45, 0.37]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 1.11x | 0.98x |
| Conformance (all field types) | - | 4.58x | 1.69x |
| Order, small | 228 | 1.35x | 1.40x |
| Order, large | 5152 | 1.12x | 1.32x |
| Event, small | 101 | 1.00x | 1.23x |
| Event, large | 3754 | 1.39x | 1.23x |
| Config, small | 132 | 0.56x | 1.63x |
| Config, large | 19702 | 1.57x | 1.49x |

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

## Slower cases

The messages above do not cover these, where recordbuf is behind protobuf-java. The figures are from
short exploratory runs, so read them as rough.

- **`google.protobuf.Any` with a payload of your own message type**, at about 0.4x for encode and
  decode. The record holds the payload as base64 text in a Jackson node, so that it prints as JSON
  and compares equal however it was read. protobuf-java keeps the raw bytes. An `Any` holding a
  `Struct`, `Value` or `ListValue` is kept as a node tree and does not pay this.
- **Long lists of numbers, enums or booleans**, at about 0.4x to 0.7x for decode. A record holds a
  `List<Integer>` and the like, so each value is boxed, where protobuf-java keeps primitive arrays.

## Results

The same numbers, with every raw score, are in
[`benchmarks/results`](https://github.com/Bijnagte/recordbuf/blob/main/benchmarks/results/2026-workloads.md).
To run them yourself: `python3 benchmarks/run_benchmarks.py`.

<!-- benchmarks-tables:start -->

- Measured 2026-12-22 at commit `7819750e`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 1 fork, `gc` profiler.

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 10.56M | 9.55M | 38.84M | 6.26M | 136 / 136 | Pass |
| Conformance (all field types) | 9.85M | 2.15M | 4.24M | 909.5K | 128 / 3840 | Pass |
| Order, small | 3.18M | 2.37M | 2.83M | 2.89M | 952 / 736 | **Miss:** allocates more |
| Order, large | 210.1K | 186.9K | 310.3K | 156.1K | 16744 / 14984 | Pass |
| Event, small | 4.27M | 4.29M | 5.55M | 5.28M | 424 / 408 | **Miss:** slower, not above interop |
| Event, large | 279.0K | 200.1K | 436.8K | 175.0K | 12096 / 11568 | Pass |
| Config, small | 2.03M | 3.64M | 2.83M | 2.30M | 712 / 944 | **Miss:** slower, not above interop |
| Config, large | 30.1K | 19.2K | 31.7K | 16.4K | 78912 / 85288 | Pass |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 13.60M | 13.94M | 13.13M | 544 / 448 | **Miss:** slower, allocates more |
| Conformance (all field types) | 4.77M | 2.83M | 1.13M | 1608 / 1656 | Pass |
| Order, small | 3.48M | 2.49M | 2.10M | 2232 / 2280 | Pass |
| Order, large | 226.5K | 171.6K | 137.6K | 31872 / 27760 | Pass |
| Event, small | 6.37M | 5.18M | 4.08M | 1056 / 1080 | Pass |
| Event, large | 297.1K | 242.3K | 192.5K | 23984 / 21648 | Pass |
| Config, small | 3.65M | 2.24M | 1.80M | 1920 / 2888 | Pass |
| Config, large | 27.2K | 18.3K | 14.5K | 202704 / 294216 | Pass |

### Direct or mapped

| Message | Encode direct | Encode mapped | Encode B/op (direct / mapped) | Decode direct | Decode mapped | Decode B/op (direct / mapped) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small (3 fields) | 10.56M | 6.26M | 136 / 216 | 13.60M | 13.13M | 544 / 504 |
| Conformance (all field types) | 9.85M | 909.5K | 128 / 11016 | 4.77M | 1.13M | 1608 / 6416 |
| Order, small | 3.18M | 2.89M | 952 / 1688 | 3.48M | 2.10M | 2232 / 3080 |
| Order, large | 210.1K | 156.1K | 16744 / 24560 | 226.5K | 137.6K | 31872 / 42288 |
| Event, small | 4.27M | 5.28M | 424 / 960 | 6.37M | 4.08M | 1056 / 1496 |
| Event, large | 279.0K | 175.0K | 12096 / 17624 | 297.1K | 192.5K | 23984 / 30312 |
| Config, small | 2.03M | 2.30M | 712 / 2952 | 3.65M | 1.80M | 1920 / 4344 |
| Config, large | 30.1K | 16.4K | 78912 / 223120 | 27.2K | 14.5K | 202704 / 419288 |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.14M | 15.91M | 16.14M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.74M | 396.4K | 761.5K | 352 / 12336 / 2928 | Pass |
| Order, small | 4.60M | 1.91M | 2.25M | 432 / 1784 / 784 | Pass |
| Order, large | 294.7K | 138.2K | 172.4K | 5184 / 20320 / 11144 | Pass |
| Event, small | 10.28M | 4.00M | 3.97M | 344 / 960 / 392 | Pass |
| Event, large | 318.1K | 213.2K | 269.8K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.64M | 2.42M | 3.83M | 408 / 1920 / 352 | Pass |
| Config, large | 23.8K | 20.6K | 27.7K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.41M | 6.33M | 10.03M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.29M | 328.6K | 743.8K | 4544 / 17544 / 3984 | Pass |
| Order, small | 2.40M | 1.30M | 2.44M | 2336 / 5264 / 2392 | Pass |
| Order, large | 166.1K | 111.3K | 191.2K | 32176 / 63480 / 31944 | Pass |
| Event, small | 4.31M | 2.62M | 6.14M | 1176 / 2424 / 1072 | Pass |
| Event, large | 195.8K | 156.8K | 305.5K | 23504 / 45736 / 22832 | **Miss** |
| Config, small | 2.41M | 1.27M | 3.27M | 2624 / 5856 / 1984 | Pass |
| Config, large | 21.0K | 8.5K | 26.8K | 302928 / 811145 / 224744 | Pass |

<!-- benchmarks-tables:end -->
