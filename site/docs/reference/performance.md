---
icon: material/speedometer
---
#:material-speedometer: Performance

How fast the generated records encode and decode, compared with protobuf-java for protobuf and with
Avro's own classes for Avro. These are microbenchmarks on one machine: use them to compare the
options, and measure your own messages before relying on an absolute number.

## Summary

How many times protobuf-java's speed the generated codec reaches, with a line at 1.0 where the two are equal. A
longer bar is better, and the table has the same multiples as numbers. [More charts](#more-charts) compare the
memory use, the path through protobuf-java classes, and Avro.

<!-- benchmarks-summary:start -->

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 3.2
    bar [2.88, 1.13, 1.41, 1.00, 0.90, 1.45, 0.96, 1.55]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 1.9
    bar [1.30, 1.76, 1.13, 1.12, 1.00, 1.12, 1.49, 1.38]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 2.88x | 1.30x |
| Conformance (all field types) | - | 1.13x | 1.76x |
| Order, small | 228 | 1.41x | 1.13x |
| Order, large | 5152 | 1.00x | 1.12x |
| Event, small | 101 | 0.90x | 1.00x |
| Event, large | 3754 | 1.45x | 1.12x |
| Config, small | 132 | 0.96x | 1.49x |
| Config, large | 19702 | 1.55x | 1.38x |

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

## Goals

What the project aims for. These are goals, not promises:

- Protobuf: at least 95% of protobuf-java's throughput, faster than converting through protobuf-java, and
  no more than 20% more memory allocated.
- Avro encode: the wrapper closes at least 80% of the gap from the converter to native.
- Avro decode: the wrapper is at least 1.25x the converter.

The tables mark where a goal is missed.

## Slower cases

The messages above do not cover these, where recordbuf is behind protobuf-java. The figures are from
short exploratory runs, so read them as rough.

- **`google.protobuf.Any` with a payload of your own message type**, at about 0.4x for encode and
  decode. The record holds the payload as base64 text in a Jackson node, so that it prints as JSON
  and compares equal however it was read. protobuf-java keeps the raw bytes. An `Any` holding a
  `Struct`, `Value` or `ListValue` is kept as a node tree and does not pay this.
- **Long lists of numbers, enums or booleans**, at about 0.4x to 0.7x for decode. A record holds a
  `List<Integer>` and the like, so each value is boxed, where protobuf-java keeps primitive arrays.

## More charts

Each chart shows one path as a multiple of the alternative. For speed a longer bar is better. For memory
allocated a shorter bar is better.

<!-- benchmarks-charts:start -->

### recordbuf against protobuf-java

The generated codec compared with protobuf-java encoding and decoding its own classes.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.5
    bar [1.00, 1.23, 1.29, 1.12, 1.26, 1.07, 1.40, 0.94]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.5
    bar [1.39, 0.97, 1.16, 1.13, 1.05, 1.14, 0.71, 0.68]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Direct or mapped

The generated codec compared with going through protobuf-java classes and converting to or from the record, as you would to use your own model with protobuf-java. The generated converter stands in for your mapping code.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 6.8
    bar [4.56, 6.20, 1.20, 1.28, 0.77, 1.67, 1.06, 1.85]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 4.6
    bar [1.35, 4.22, 1.29, 1.43, 1.36, 1.42, 2.07, 1.75]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.1
    bar [0.63, 0.03, 0.56, 0.67, 0.47, 0.69, 0.26, 0.35]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.4
    bar [1.24, 0.27, 0.84, 0.75, 0.77, 0.79, 0.46, 0.47]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Avro: wrapper against converter

The wrapper compared with copying the record into Avro's generated class first.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 19.3
    bar [2.11, 17.55, 2.44, 2.14, 2.54, 1.62, 1.56, 1.23]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 2.9
    bar [1.15, 2.60, 1.46, 1.46, 1.03, 1.19, 1.36, 1.39]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.35, 0.03, 0.24, 0.25, 0.33, 0.31, 0.21, 0.21]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.56, 0.53, 0.56, 0.51, 0.67, 0.56, 0.56, 0.61]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

<!-- benchmarks-charts:end -->

## Results

The same numbers, with every raw score, are in
[`benchmarks/results`](https://github.com/Bijnagte/recordbuf/blob/main/benchmarks/results/2026-workloads.md).
To run them yourself: `python3 benchmarks/run_benchmarks.py`.

<!-- benchmarks-tables:start -->

- Measured 2026-12-26 at commit `e3082c43`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- protobuf-java 4.37.1.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 3 fork, `gc` profiler.

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 38.85M | 13.47M | 38.03M | 8.52M | 136 / 136 | Pass |
| Conformance (all field types) | 9.99M | 8.83M | 14.54M | 1.61M | 128 / 104 | **Miss:** allocates more |
| Order, small | 3.86M | 2.73M | 5.05M | 3.23M | 952 / 736 | **Miss:** allocates more |
| Order, large | 231.8K | 230.7K | 438.6K | 180.5K | 16744 / 14984 | Pass |
| Event, small | 4.57M | 5.05M | 7.15M | 5.90M | 424 / 336 | **Miss:** slower, not above interop, allocates more |
| Event, large | 320.2K | 221.0K | 545.3K | 191.4K | 12419 / 11568 | Pass |
| Config, small | 2.55M | 2.65M | 3.77M | 2.41M | 683 / 488 | **Miss:** allocates more |
| Config, large | 32.9K | 21.1K | 31.6K | 17.8K | 78912 / 83944 | Pass |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 15.75M | 12.08M | 11.70M | 544 / 392 | **Miss:** allocates more |
| Conformance (all field types) | 4.75M | 2.69M | 1.13M | 1616 / 1672 | Pass |
| Order, small | 3.31M | 2.93M | 2.56M | 2304 / 1984 | Pass |
| Order, large | 226.9K | 202.3K | 158.5K | 31944 / 28232 | Pass |
| Event, small | 6.96M | 6.98M | 5.11M | 1064 / 1016 | Pass |
| Event, large | 304.5K | 270.7K | 214.6K | 24040 / 21016 | Pass |
| Config, small | 3.73M | 2.50M | 1.80M | 2056 / 2899 | Pass |
| Config, large | 28.1K | 20.4K | 16.0K | 200120 / 293339 | Pass |

### Direct or mapped

| Message | Encode direct | Encode mapped | Encode B/op (direct / mapped) | Decode direct | Decode mapped | Decode B/op (direct / mapped) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small (3 fields) | 38.85M | 8.52M | 136 / 216 | 15.75M | 11.70M | 544 / 440 |
| Conformance (all field types) | 9.99M | 1.61M | 128 / 4512 | 4.75M | 1.13M | 1616 / 6000 |
| Order, small | 3.86M | 3.23M | 952 / 1704 | 3.31M | 2.56M | 2304 / 2747 |
| Order, large | 231.8K | 180.5K | 16744 / 25179 | 226.9K | 158.5K | 31944 / 42760 |
| Event, small | 4.57M | 5.90M | 424 / 896 | 6.96M | 5.11M | 1064 / 1376 |
| Event, large | 320.2K | 191.4K | 12419 / 17915 | 304.5K | 214.6K | 24040 / 30597 |
| Config, small | 2.55M | 2.41M | 683 / 2579 | 3.73M | 1.80M | 2056 / 4501 |
| Config, large | 32.9K | 17.8K | 78912 / 222312 | 28.1K | 16.0K | 200120 / 423584 |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.08M | 11.88M | 15.92M | 184 / 528 / 224 | Pass |
| Conformance (all field types) | 6.70M | 381.8K | 746.2K | 352 / 12512 / 2928 | Pass |
| Order, small | 4.56M | 1.87M | 2.26M | 464 / 1928 / 784 | Pass |
| Order, large | 299.4K | 139.8K | 171.8K | 5184 / 20456 / 11144 | Pass |
| Event, small | 10.26M | 4.05M | 4.75M | 344 / 1029 / 448 | Pass |
| Event, large | 356.2K | 220.0K | 272.5K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.77M | 2.41M | 3.82M | 408 / 1920 / 352 | Pass |
| Config, large | 24.8K | 20.1K | 27.7K | 31664 / 148640 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.12M | 7.08M | 10.05M | 656 / 1168 / 824 | **Miss** |
| Conformance (all field types) | 1.29M | 495.3K | 731.5K | 4563 / 8608 / 3984 | Pass |
| Order, small | 2.41M | 1.65M | 2.45M | 2336 / 4176 / 2392 | Pass |
| Order, large | 167.6K | 114.8K | 189.0K | 32176 / 62640 / 31944 | Pass |
| Event, small | 4.30M | 4.16M | 6.19M | 1187 / 1784 / 1072 | **Miss** |
| Event, large | 193.6K | 162.7K | 297.7K | 25395 / 45200 / 22832 | **Miss** |
| Config, small | 2.52M | 1.86M | 3.31M | 2432 / 4360 / 1984 | Pass |
| Config, large | 19.8K | 14.3K | 30.6K | 319312 / 522136 / 224744 | Pass |

<!-- benchmarks-tables:end -->
