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
    y-axis "times protobuf-java (longer is faster)" 0 --> 4.7
    bar [4.31, 1.40, 1.71, 1.04, 0.88, 1.51, 1.01, 1.69]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 1.9
    bar [1.32, 1.73, 1.21, 1.14, 1.02, 1.10, 1.48, 1.37]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 4.31x | 1.32x |
| Conformance (all field types) | - | 1.40x | 1.73x |
| Order, small | 228 | 1.71x | 1.21x |
| Order, large | 5152 | 1.04x | 1.14x |
| Event, small | 101 | 0.88x | 1.02x |
| Event, large | 3754 | 1.51x | 1.10x |
| Config, small | 132 | 1.01x | 1.48x |
| Config, large | 19702 | 1.69x | 1.37x |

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
    bar [1.00, 1.23, 1.29, 1.10, 1.10, 1.05, 1.40, 0.94]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.5
    bar [1.39, 0.97, 1.16, 1.13, 1.05, 1.13, 0.71, 0.68]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Direct or mapped

The generated codec compared with going through protobuf-java classes and converting to or from the record, as you would to use your own model with protobuf-java. The generated converter stands in for your mapping code.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 7.3
    bar [6.60, 6.62, 1.22, 1.31, 0.61, 1.70, 0.90, 1.96]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 4.6
    bar [1.35, 4.15, 1.27, 1.45, 1.36, 1.41, 2.04, 1.72]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.1
    bar [0.63, 0.03, 0.56, 0.66, 0.47, 0.68, 0.26, 0.35]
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
    y-axis "times the converter (longer is faster)" 0 --> 18.3
    bar [1.59, 16.68, 2.48, 2.12, 2.55, 1.62, 1.54, 1.21]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 4.4
    bar [1.31, 3.97, 1.88, 1.49, 1.70, 1.20, 2.29, 2.51]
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
    bar [0.47, 0.26, 0.44, 0.51, 0.49, 0.60, 0.38, 0.39]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

<!-- benchmarks-charts:end -->

## Results

The same numbers, with every raw score, are in
[`benchmarks/results`](https://github.com/Bijnagte/recordbuf/blob/main/benchmarks/results/2026-workloads.md).
To run them yourself: `python3 benchmarks/run_benchmarks.py`.

<!-- benchmarks-tables:start -->

- Measured 2026-12-24 at commit `7dd79e9f`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- protobuf-java 4.37.1.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 3 fork, `gc` profiler.

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 39.42M | 9.14M | 34.07M | 5.97M | 136 / 136 | Pass |
| Conformance (all field types) | 10.00M | 7.16M | 17.60M | 1.51M | 128 / 104 | **Miss:** allocates more |
| Order, small | 3.89M | 2.27M | 4.28M | 3.20M | 952 / 736 | **Miss:** allocates more |
| Order, large | 232.3K | 223.7K | 422.7K | 177.1K | 16493 / 14984 | Pass |
| Event, small | 3.38M | 3.84M | 5.41M | 5.49M | 424 / 384 | **Miss:** slower, not above interop |
| Event, large | 322.4K | 213.8K | 532.7K | 189.3K | 12096 / 11568 | Pass |
| Config, small | 2.19M | 2.17M | 2.90M | 2.43M | 683 / 488 | **Miss:** not above interop, allocates more |
| Config, large | 32.3K | 19.1K | 27.7K | 16.5K | 78912 / 83944 | Pass |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 15.69M | 11.90M | 11.60M | 544 / 392 | **Miss:** allocates more |
| Conformance (all field types) | 4.72M | 2.72M | 1.14M | 1616 / 1672 | Pass |
| Order, small | 3.34M | 2.77M | 2.63M | 2304 / 1984 | Pass |
| Order, large | 219.7K | 192.1K | 151.5K | 31944 / 28213 | Pass |
| Event, small | 6.91M | 6.80M | 5.07M | 1064 / 1016 | Pass |
| Event, large | 291.1K | 265.3K | 205.9K | 24040 / 21336 | Pass |
| Config, small | 3.65M | 2.46M | 1.79M | 2072 / 2904 | Pass |
| Config, large | 27.4K | 20.0K | 15.9K | 200120 / 293339 | Pass |

### Direct or mapped

| Message | Encode direct | Encode mapped | Encode B/op (direct / mapped) | Decode direct | Decode mapped | Decode B/op (direct / mapped) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small (3 fields) | 39.42M | 5.97M | 136 / 216 | 15.69M | 11.60M | 544 / 440 |
| Conformance (all field types) | 10.00M | 1.51M | 128 / 4512 | 4.72M | 1.14M | 1616 / 6000 |
| Order, small | 3.89M | 3.20M | 952 / 1704 | 3.34M | 2.63M | 2304 / 2728 |
| Order, large | 232.3K | 177.1K | 16493 / 25168 | 219.7K | 151.5K | 31944 / 42760 |
| Event, small | 3.38M | 5.49M | 424 / 896 | 6.91M | 5.07M | 1064 / 1392 |
| Event, large | 322.4K | 189.3K | 12096 / 17915 | 291.1K | 205.9K | 24040 / 30619 |
| Config, small | 2.19M | 2.43M | 683 / 2584 | 3.65M | 1.79M | 2072 / 4496 |
| Config, large | 32.3K | 16.5K | 78912 / 222312 | 27.4K | 15.9K | 200120 / 423584 |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.20M | 15.85M | 15.75M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.61M | 396.1K | 736.8K | 352 / 11872 / 2928 | Pass |
| Order, small | 4.55M | 1.84M | 2.28M | 464 / 1784 / 784 | Pass |
| Order, large | 296.2K | 139.5K | 170.4K | 5195 / 20320 / 11144 | Pass |
| Event, small | 10.25M | 4.02M | 3.80M | 344 / 949 / 392 | Pass |
| Event, large | 352.5K | 217.3K | 268.4K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.73M | 2.41M | 3.87M | 408 / 1920 / 352 | Pass |
| Config, large | 24.6K | 20.4K | 27.7K | 31664 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.22M | 6.28M | 9.60M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.28M | 323.6K | 738.7K | 4563 / 17544 / 3984 | Pass |
| Order, small | 2.41M | 1.28M | 2.41M | 2336 / 5285 / 2392 | Pass |
| Order, large | 163.7K | 109.6K | 182.6K | 32267 / 63544 / 31944 | Pass |
| Event, small | 4.30M | 2.54M | 5.97M | 1176 / 2424 / 1072 | Pass |
| Event, large | 181.8K | 151.0K | 284.0K | 27344 / 45736 / 22832 | **Miss** |
| Config, small | 2.53M | 1.11M | 3.24M | 2432 / 6453 / 1984 | Pass |
| Config, large | 19.6K | 7.8K | 25.5K | 319312 / 818398 / 224744 | Pass |

<!-- benchmarks-tables:end -->
