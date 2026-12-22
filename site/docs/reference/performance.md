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
    bar [1.11, 4.53, 1.39, 1.18, 1.02, 1.40, 0.71, 1.51]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 2.1
    bar [1.02, 1.89, 1.39, 1.32, 1.16, 1.16, 1.59, 1.38]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.4
    bar [1.00, 0.03, 1.29, 1.07, 1.26, 1.05, 0.66, 0.93]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.3
    bar [1.21, 0.97, 0.98, 1.15, 1.04, 1.06, 0.65, 0.73]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Direct or mapped

The generated codec compared with going through protobuf-java classes and converting to or from the record, as you would to use your own model with protobuf-java. The generated converter stands in for your mapping code.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 11.8
    bar [1.68, 10.72, 1.11, 1.44, 0.79, 1.58, 1.16, 1.78]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 4.9
    bar [1.01, 4.49, 1.65, 1.66, 1.53, 1.44, 2.00, 1.81]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.1
    bar [0.63, 0.01, 0.56, 0.65, 0.44, 0.69, 0.22, 0.37]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.2
    bar [1.08, 0.25, 0.72, 0.75, 0.75, 0.76, 0.44, 0.48]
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
    bar [1.59, 16.97, 2.46, 2.12, 2.59, 1.61, 1.49, 1.18]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 4.3
    bar [1.28, 3.88, 1.88, 1.50, 1.65, 1.16, 2.02, 2.62]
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
    bar [0.47, 0.26, 0.44, 0.51, 0.49, 0.64, 0.42, 0.37]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 1.11x | 1.02x |
| Conformance (all field types) | - | 4.53x | 1.89x |
| Order, small | 228 | 1.39x | 1.39x |
| Order, large | 5152 | 1.18x | 1.32x |
| Event, small | 101 | 1.02x | 1.16x |
| Event, large | 3754 | 1.40x | 1.16x |
| Config, small | 132 | 0.71x | 1.59x |
| Config, large | 19702 | 1.51x | 1.38x |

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

- Measured 2026-12-22 at commit `1c587f0b`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 1 fork, `gc` profiler.

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 10.90M | 9.79M | 40.68M | 6.47M | 136 / 136 | Pass |
| Conformance (all field types) | 9.73M | 2.15M | 4.23M | 907.2K | 128 / 3840 | Pass |
| Order, small | 3.21M | 2.31M | 2.91M | 2.88M | 952 / 736 | **Miss:** allocates more |
| Order, large | 221.0K | 186.9K | 331.9K | 153.7K | 15992 / 14984 | Pass |
| Event, small | 4.30M | 4.23M | 5.99M | 5.47M | 424 / 336 | **Miss:** not above interop, allocates more |
| Event, large | 277.9K | 198.6K | 442.7K | 176.3K | 12096 / 11568 | Pass |
| Config, small | 2.61M | 3.67M | 2.99M | 2.25M | 624 / 944 | **Miss:** slower |
| Config, large | 29.9K | 19.8K | 32.0K | 16.8K | 78912 / 85288 | Pass |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 13.63M | 13.42M | 13.47M | 544 / 448 | **Miss:** allocates more |
| Conformance (all field types) | 5.01M | 2.65M | 1.12M | 1608 / 1656 | Pass |
| Order, small | 3.48M | 2.50M | 2.11M | 2232 / 2280 | Pass |
| Order, large | 225.6K | 170.4K | 136.0K | 31872 / 27760 | Pass |
| Event, small | 5.97M | 5.16M | 3.90M | 1128 / 1080 | Pass |
| Event, large | 278.1K | 240.2K | 192.6K | 23040 / 21648 | Pass |
| Config, small | 3.67M | 2.30M | 1.84M | 1920 / 2936 | Pass |
| Config, large | 27.3K | 19.8K | 15.1K | 202704 / 275880 | Pass |

### Direct or mapped

| Message | Encode direct | Encode mapped | Encode B/op (direct / mapped) | Decode direct | Decode mapped | Decode B/op (direct / mapped) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small (3 fields) | 10.90M | 6.47M | 136 / 216 | 13.63M | 13.47M | 544 / 504 |
| Conformance (all field types) | 9.73M | 907.2K | 128 / 11016 | 5.01M | 1.12M | 1608 / 6416 |
| Order, small | 3.21M | 2.88M | 952 / 1688 | 3.48M | 2.11M | 2232 / 3080 |
| Order, large | 221.0K | 153.7K | 15992 / 24536 | 225.6K | 136.0K | 31872 / 42288 |
| Event, small | 4.30M | 5.47M | 424 / 960 | 5.97M | 3.90M | 1128 / 1496 |
| Event, large | 277.9K | 176.3K | 12096 / 17624 | 278.1K | 192.6K | 23040 / 30312 |
| Config, small | 2.61M | 2.25M | 624 / 2888 | 3.67M | 1.84M | 1920 / 4344 |
| Config, large | 29.9K | 16.8K | 78912 / 215728 | 27.3K | 15.1K | 202704 / 419288 |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.22M | 15.89M | 16.20M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.74M | 397.0K | 760.5K | 352 / 12336 / 2928 | Pass |
| Order, small | 4.65M | 1.89M | 2.27M | 432 / 1784 / 784 | Pass |
| Order, large | 299.4K | 141.4K | 170.1K | 5184 / 20320 / 11144 | Pass |
| Event, small | 10.17M | 3.92M | 4.59M | 344 / 960 / 392 | Pass |
| Event, large | 352.9K | 219.9K | 270.6K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.61M | 2.43M | 3.86M | 408 / 1920 / 352 | Pass |
| Config, large | 24.2K | 20.6K | 28.1K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.24M | 6.44M | 10.03M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.27M | 326.0K | 734.3K | 4600 / 17544 / 3984 | Pass |
| Order, small | 2.41M | 1.28M | 2.40M | 2336 / 5296 / 2392 | Pass |
| Order, large | 168.8K | 112.5K | 192.4K | 32176 / 63608 / 31944 | Pass |
| Event, small | 4.28M | 2.60M | 6.23M | 1176 / 2424 / 1072 | Pass |
| Event, large | 182.5K | 157.7K | 300.4K | 29264 / 45672 / 22832 | **Miss** |
| Config, small | 2.54M | 1.26M | 3.23M | 2432 / 5856 / 1984 | Pass |
| Config, large | 21.0K | 8.0K | 27.0K | 302928 / 811145 / 224744 | Pass |

<!-- benchmarks-tables:end -->
