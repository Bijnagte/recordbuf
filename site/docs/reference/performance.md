---
icon: material/speedometer
---
#:material-speedometer: Performance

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
    y-axis "times protobuf-java (longer is faster)" 0 --> 5.1
    bar [1.12, 4.62, 1.47, 1.15, 1.00, 1.45, 0.65, 1.53]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 1.9
    bar [0.99, 1.71, 1.39, 1.31, 1.30, 1.25, 1.57, 1.48]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.4
    bar [1.00, 0.03, 1.29, 1.10, 1.04, 1.07, 0.72, 0.92]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.3
    bar [1.21, 0.97, 0.98, 1.15, 0.98, 1.11, 0.66, 0.68]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Direct or mapped

The generated codec compared with going through protobuf-java classes and converting to or from the record, as you would to use your own model with protobuf-java. The generated converter stands in for your mapping code.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 12.2
    bar [1.65, 11.12, 1.11, 1.35, 0.73, 1.59, 1.03, 1.81]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 4.7
    bar [1.03, 4.25, 1.67, 1.65, 1.70, 1.57, 2.07, 1.88]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.1
    bar [0.63, 0.01, 0.56, 0.67, 0.43, 0.70, 0.22, 0.36]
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
    y-axis "times the converter (longer is faster)" 0 --> 19.0
    bar [1.60, 17.29, 2.46, 2.05, 2.58, 1.46, 1.50, 1.18]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 4.4
    bar [1.27, 3.97, 1.85, 1.51, 1.64, 1.18, 2.27, 2.53]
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
    bar [0.47, 0.26, 0.44, 0.51, 0.49, 0.56, 0.38, 0.37]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 1.12x | 0.99x |
| Conformance (all field types) | - | 4.62x | 1.71x |
| Order, small | 228 | 1.47x | 1.39x |
| Order, large | 5152 | 1.15x | 1.31x |
| Event, small | 101 | 1.00x | 1.30x |
| Event, large | 3754 | 1.45x | 1.25x |
| Config, small | 132 | 0.65x | 1.57x |
| Config, large | 19702 | 1.53x | 1.48x |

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

- Measured 2026-12-22 at commit `2668de17`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 3 fork, `gc` profiler.

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 10.04M | 8.95M | 39.08M | 6.10M | 136 / 136 | Pass |
| Conformance (all field types) | 9.95M | 2.15M | 4.24M | 894.1K | 128 / 3840 | Pass |
| Order, small | 3.21M | 2.18M | 2.77M | 2.89M | 952 / 736 | **Miss:** allocates more |
| Order, large | 212.3K | 184.7K | 323.7K | 157.3K | 16493 / 14984 | Pass |
| Event, small | 4.03M | 4.02M | 5.76M | 5.50M | 424 / 408 | **Miss:** not above interop |
| Event, large | 278.8K | 192.5K | 435.2K | 175.9K | 12408 / 11568 | Pass |
| Config, small | 2.33M | 3.59M | 2.81M | 2.26M | 653 / 904 | **Miss:** slower |
| Config, large | 30.0K | 19.7K | 31.2K | 16.6K | 78912 / 85336 | Pass |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 13.61M | 13.72M | 13.28M | 544 / 448 | **Miss:** slower, allocates more |
| Conformance (all field types) | 4.76M | 2.78M | 1.12M | 1608 / 1656 | Pass |
| Order, small | 3.48M | 2.50M | 2.08M | 2232 / 2280 | Pass |
| Order, large | 225.7K | 172.2K | 136.4K | 31872 / 27760 | Pass |
| Event, small | 6.75M | 5.20M | 3.97M | 1056 / 1080 | Pass |
| Event, large | 300.9K | 240.6K | 191.3K | 23984 / 21648 | Pass |
| Config, small | 3.65M | 2.33M | 1.76M | 1920 / 2920 | Pass |
| Config, large | 27.2K | 18.3K | 14.5K | 199803 / 294216 | Pass |

### Direct or mapped

| Message | Encode direct | Encode mapped | Encode B/op (direct / mapped) | Decode direct | Decode mapped | Decode B/op (direct / mapped) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small (3 fields) | 10.04M | 6.10M | 136 / 216 | 13.61M | 13.28M | 544 / 504 |
| Conformance (all field types) | 9.95M | 894.1K | 128 / 11016 | 4.76M | 1.12M | 1608 / 6416 |
| Order, small | 3.21M | 2.89M | 952 / 1688 | 3.48M | 2.08M | 2232 / 3080 |
| Order, large | 212.3K | 157.3K | 16493 / 24560 | 225.7K | 136.4K | 31872 / 42288 |
| Event, small | 4.03M | 5.50M | 424 / 984 | 6.75M | 3.97M | 1056 / 1496 |
| Event, large | 278.8K | 175.9K | 12408 / 17624 | 300.9K | 191.3K | 23984 / 30280 |
| Config, small | 2.33M | 2.26M | 653 / 3005 | 3.65M | 1.76M | 1920 / 4344 |
| Config, large | 30.0K | 16.6K | 78912 / 218096 | 27.2K | 14.5K | 199803 / 419288 |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.17M | 15.76M | 16.07M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.76M | 390.8K | 765.2K | 352 / 12539 / 2928 | Pass |
| Order, small | 4.63M | 1.88M | 2.29M | 432 / 1784 / 784 | Pass |
| Order, large | 289.2K | 140.9K | 171.4K | 5205 / 20320 / 11144 | Pass |
| Event, small | 10.21M | 3.95M | 4.11M | 344 / 960 / 392 | Pass |
| Event, large | 311.4K | 213.3K | 272.1K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.63M | 2.43M | 3.82M | 408 / 1920 / 352 | Pass |
| Config, large | 24.1K | 20.4K | 27.9K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.21M | 6.49M | 9.92M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.28M | 321.7K | 737.3K | 4563 / 17544 / 3984 | Pass |
| Order, small | 2.43M | 1.31M | 2.42M | 2336 / 5285 / 2392 | Pass |
| Order, large | 166.7K | 110.6K | 190.2K | 32211 / 63512 / 31944 | Pass |
| Event, small | 4.22M | 2.57M | 5.93M | 1176 / 2424 / 1072 | Pass |
| Event, large | 187.4K | 159.0K | 292.7K | 25395 / 45736 / 22832 | **Miss** |
| Config, small | 2.52M | 1.11M | 3.25M | 2432 / 6347 / 1984 | Pass |
| Config, large | 20.5K | 8.1K | 28.3K | 302928 / 812937 / 224744 | Pass |

<!-- benchmarks-tables:end -->
