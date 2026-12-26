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
    y-axis "times protobuf-java (longer is faster)" 0 --> 2.9
    bar [2.67, 0.99, 1.28, 0.99, 0.90, 1.31, 1.00, 1.50]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 1.9
    bar [1.30, 1.73, 1.12, 1.15, 0.98, 1.18, 1.49, 1.37]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 2.67x | 1.30x |
| Conformance (all field types) | - | 0.99x | 1.73x |
| Order, small | 228 | 1.28x | 1.12x |
| Order, large | 5152 | 0.99x | 1.15x |
| Event, small | 101 | 0.90x | 0.98x |
| Event, large | 3754 | 1.31x | 1.18x |
| Config, small | 132 | 1.00x | 1.49x |
| Config, large | 19702 | 1.50x | 1.37x |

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
    bar [1.00, 1.23, 1.29, 1.12, 1.10, 1.10, 1.34, 0.94]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.5
    bar [1.39, 0.97, 1.15, 1.13, 1.05, 1.18, 0.71, 0.69]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Direct or mapped

The generated codec compared with going through protobuf-java classes and converting to or from the record, as you would to use your own model with protobuf-java. The generated converter stands in for your mapping code.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 7.1
    bar [3.93, 6.42, 1.19, 1.28, 0.83, 1.54, 1.26, 1.87]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 4.7
    bar [1.34, 4.26, 1.28, 1.45, 1.32, 1.41, 2.07, 1.75]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.1
    bar [0.63, 0.03, 0.56, 0.67, 0.46, 0.71, 0.25, 0.35]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.4
    bar [1.24, 0.27, 0.84, 0.75, 0.76, 0.79, 0.46, 0.47]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Avro: wrapper against converter

The wrapper compared with copying the record into Avro's generated class first.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 18.2
    bar [1.61, 16.53, 2.41, 2.13, 2.53, 1.61, 1.48, 1.19]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 4.4
    bar [1.31, 4.01, 1.84, 1.49, 1.70, 1.15, 2.44, 2.48]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.66, 0.03, 0.26, 0.26, 0.36, 0.31, 0.21, 0.23]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.47, 0.26, 0.44, 0.51, 0.49, 0.64, 0.36, 0.39]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

<!-- benchmarks-charts:end -->

## Results

The same numbers, with every raw score, are in
[`benchmarks/results`](https://github.com/Bijnagte/recordbuf/blob/main/benchmarks/results/2026-workloads.md).
To run them yourself: `python3 benchmarks/run_benchmarks.py`.

<!-- benchmarks-tables:start -->

- Measured 2026-12-26 at commit `68d68755`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- protobuf-java 4.37.1.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 3 fork, `gc` profiler.

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 37.60M | 14.11M | 49.50M | 9.56M | 136 / 136 | Pass |
| Conformance (all field types) | 10.08M | 10.14M | 17.56M | 1.57M | 128 / 104 | **Miss:** allocates more |
| Order, small | 3.81M | 2.98M | 4.93M | 3.20M | 952 / 736 | **Miss:** allocates more |
| Order, large | 230.2K | 232.5K | 441.1K | 180.4K | 16744 / 14984 | Pass |
| Event, small | 5.10M | 5.66M | 7.97M | 6.17M | 424 / 384 | **Miss:** slower, not above interop |
| Event, large | 292.2K | 223.0K | 542.3K | 189.3K | 12720 / 11568 | Pass |
| Config, small | 3.02M | 3.03M | 4.30M | 2.39M | 653 / 488 | **Miss:** allocates more |
| Config, large | 32.7K | 21.9K | 33.8K | 17.5K | 78912 / 83944 | Pass |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 15.67M | 12.04M | 11.66M | 544 / 392 | **Miss:** allocates more |
| Conformance (all field types) | 4.79M | 2.76M | 1.13M | 1616 / 1672 | Pass |
| Order, small | 3.34M | 2.99M | 2.61M | 2304 / 2000 | Pass |
| Order, large | 227.8K | 198.7K | 157.4K | 31944 / 28232 | Pass |
| Event, small | 6.93M | 7.05M | 5.27M | 1064 / 1016 | Pass |
| Event, large | 304.5K | 259.0K | 215.3K | 24037 / 20376 | Pass |
| Config, small | 3.73M | 2.50M | 1.80M | 2056 / 2899 | Pass |
| Config, large | 27.9K | 20.4K | 15.9K | 200120 / 291504 | Pass |

### Direct or mapped

| Message | Encode direct | Encode mapped | Encode B/op (direct / mapped) | Decode direct | Decode mapped | Decode B/op (direct / mapped) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small (3 fields) | 37.60M | 9.56M | 136 / 216 | 15.67M | 11.66M | 544 / 440 |
| Conformance (all field types) | 10.08M | 1.57M | 128 / 4512 | 4.79M | 1.13M | 1616 / 6000 |
| Order, small | 3.81M | 3.20M | 952 / 1704 | 3.34M | 2.61M | 2304 / 2747 |
| Order, large | 230.2K | 180.4K | 16744 / 25168 | 227.8K | 157.4K | 31944 / 42760 |
| Event, small | 5.10M | 6.17M | 424 / 920 | 6.93M | 5.27M | 1064 / 1392 |
| Event, large | 292.2K | 189.3K | 12720 / 17941 | 304.5K | 215.3K | 24037 / 30619 |
| Config, small | 3.02M | 2.39M | 653 / 2605 | 3.73M | 1.80M | 2056 / 4480 |
| Config, large | 32.7K | 17.5K | 78912 / 222312 | 27.9K | 15.9K | 200120 / 424480 |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.05M | 15.55M | 16.17M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.54M | 395.8K | 739.7K | 352 / 11872 / 2928 | Pass |
| Order, small | 4.55M | 1.89M | 2.26M | 464 / 1784 / 784 | Pass |
| Order, large | 298.3K | 140.3K | 171.4K | 5184 / 20320 / 11144 | Pass |
| Event, small | 10.24M | 4.05M | 4.84M | 344 / 949 / 411 | Pass |
| Event, large | 352.8K | 219.3K | 271.1K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.56M | 2.40M | 3.83M | 408 / 1920 / 352 | Pass |
| Config, large | 24.6K | 20.7K | 28.2K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.22M | 6.29M | 10.08M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.29M | 320.4K | 728.1K | 4544 / 17544 / 3984 | Pass |
| Order, small | 2.37M | 1.28M | 2.44M | 2360 / 5307 / 2392 | Pass |
| Order, large | 167.2K | 112.1K | 187.9K | 32232 / 63512 / 31944 | Pass |
| Event, small | 4.26M | 2.51M | 6.21M | 1176 / 2424 / 1072 | Pass |
| Event, large | 182.4K | 159.1K | 291.5K | 29264 / 45736 / 22832 | **Miss** |
| Config, small | 2.51M | 1.03M | 3.32M | 2432 / 6816 / 1984 | Pass |
| Config, large | 19.8K | 8.0K | 28.2K | 319312 / 818398 / 224744 | Pass |

<!-- benchmarks-tables:end -->
