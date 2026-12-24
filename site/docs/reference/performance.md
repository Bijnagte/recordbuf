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
    y-axis "times protobuf-java (longer is faster)" 0 --> 5.0
    bar [4.51, 1.41, 1.77, 1.04, 0.91, 1.51, 1.10, 1.66]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (longer is faster)" 0 --> 1.9
    bar [1.33, 1.76, 1.21, 1.15, 1.01, 1.12, 1.49, 1.43]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.5
    bar [1.00, 1.23, 1.29, 1.12, 1.18, 1.05, 1.34, 0.94]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times protobuf-java (shorter allocates less)" 0 --> 1.5
    bar [1.39, 0.97, 1.16, 1.13, 1.05, 1.14, 0.71, 0.67]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

### Direct or mapped

The generated codec compared with going through protobuf-java classes and converting to or from the record, as you would to use your own model with protobuf-java. The generated converter stands in for your mapping code.

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 7.2
    bar [6.54, 6.18, 1.24, 1.31, 0.58, 1.70, 0.96, 1.99]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (longer is faster)" 0 --> 4.6
    bar [1.35, 4.19, 1.29, 1.46, 1.40, 1.41, 2.04, 1.80]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.1
    bar [0.63, 0.03, 0.56, 0.67, 0.47, 0.67, 0.26, 0.35]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the mapped path (shorter allocates less)" 0 --> 1.4
    bar [1.24, 0.27, 0.84, 0.75, 0.76, 0.79, 0.46, 0.46]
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
    bar [1.60, 16.59, 2.11, 2.18, 2.54, 1.44, 1.38, 1.12]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode speed"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (longer is faster)" 0 --> 4.4
    bar [1.31, 3.98, 1.87, 1.51, 1.69, 1.22, 2.17, 2.41]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Encode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.66, 0.03, 0.26, 0.26, 0.37, 0.31, 0.27, 0.24]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

```mermaid
%%{init: {"themeVariables": {"xyChart": {"plotColorPalette": "#009688, #616161"}}}}%%
xychart-beta horizontal
    title "Decode memory allocated"
    x-axis ["Small", "Conformance", "Order, small", "Order, large", "Event, small", "Event, large", "Config, small", "Config, large"]
    y-axis "times the converter (shorter allocates less)" 0 --> 1.1
    bar [0.47, 0.26, 0.43, 0.51, 0.49, 0.56, 0.38, 0.39]
    line [1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00]
```

| Message | Protobuf bytes | Encode | Decode |
| --- | ---: | ---: | ---: |
| Small (3 fields) | - | 4.51x | 1.33x |
| Conformance (all field types) | - | 1.41x | 1.76x |
| Order, small | 228 | 1.77x | 1.21x |
| Order, large | 5152 | 1.04x | 1.15x |
| Event, small | 101 | 0.91x | 1.01x |
| Event, large | 3754 | 1.51x | 1.12x |
| Config, small | 132 | 1.10x | 1.49x |
| Config, large | 19702 | 1.66x | 1.43x |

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

- Measured 2026-12-23 at commit `40d52148`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- protobuf-java 4.37.1.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 3 fork, `gc` profiler.

### Protobuf encode

| Message | recordbuf | protobuf-java | protobuf-java, reused instance | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 39.81M | 8.83M | 46.42M | 6.08M | 136 / 136 | Pass |
| Conformance (all field types) | 10.02M | 7.08M | 15.62M | 1.62M | 128 / 104 | **Miss:** allocates more |
| Order, small | 4.00M | 2.25M | 3.98M | 3.21M | 952 / 736 | **Miss:** allocates more |
| Order, large | 227.0K | 217.7K | 434.7K | 173.1K | 16744 / 14984 | Pass |
| Event, small | 3.37M | 3.70M | 4.98M | 5.84M | 424 / 360 | **Miss:** slower, not above interop |
| Event, large | 319.1K | 211.3K | 523.2K | 188.0K | 12096 / 11568 | Pass |
| Config, small | 2.33M | 2.12M | 2.94M | 2.44M | 653 / 488 | **Miss:** not above interop, allocates more |
| Config, large | 32.2K | 19.4K | 26.3K | 16.1K | 78912 / 83944 | Pass |

### Protobuf decode

| Message | recordbuf | protobuf-java | via interop | B/op (ours / Java) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 15.73M | 11.82M | 11.61M | 544 / 392 | **Miss:** allocates more |
| Conformance (all field types) | 4.74M | 2.70M | 1.13M | 1616 / 1672 | Pass |
| Order, small | 3.37M | 2.78M | 2.61M | 2304 / 1984 | Pass |
| Order, large | 218.7K | 189.9K | 149.4K | 31944 / 28232 | Pass |
| Event, small | 6.99M | 6.89M | 5.01M | 1064 / 1016 | Pass |
| Event, large | 289.1K | 258.6K | 204.9K | 24037 / 21016 | Pass |
| Config, small | 3.67M | 2.47M | 1.80M | 2072 / 2904 | Pass |
| Config, large | 28.8K | 20.1K | 16.0K | 195768 / 292432 | Pass |

### Direct or mapped

| Message | Encode direct | Encode mapped | Encode B/op (direct / mapped) | Decode direct | Decode mapped | Decode B/op (direct / mapped) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Small (3 fields) | 39.81M | 6.08M | 136 / 216 | 15.73M | 11.61M | 544 / 440 |
| Conformance (all field types) | 10.02M | 1.62M | 128 / 4512 | 4.74M | 1.13M | 1616 / 6000 |
| Order, small | 4.00M | 3.21M | 952 / 1704 | 3.37M | 2.61M | 2304 / 2728 |
| Order, large | 227.0K | 173.1K | 16744 / 25168 | 218.7K | 149.4K | 31944 / 42760 |
| Event, small | 3.37M | 5.84M | 424 / 896 | 6.99M | 5.01M | 1064 / 1392 |
| Event, large | 319.1K | 188.0K | 12096 / 17968 | 289.1K | 204.9K | 24037 / 30619 |
| Config, small | 2.33M | 2.44M | 653 / 2520 | 3.67M | 1.80M | 2072 / 4496 |
| Config, large | 32.2K | 16.1K | 78912 / 222312 | 28.8K | 16.0K | 195768 / 422688 |

### Avro encode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 25.03M | 15.63M | 15.66M | 184 / 280 / 224 | Pass |
| Conformance (all field types) | 6.59M | 397.1K | 753.3K | 352 / 11872 / 2928 | Pass |
| Order, small | 3.97M | 1.88M | 2.27M | 464 / 1784 / 784 | Pass |
| Order, large | 300.5K | 138.1K | 170.2K | 5184 / 20320 / 11144 | Pass |
| Event, small | 10.25M | 4.04M | 3.72M | 344 / 939 / 392 | Pass |
| Event, large | 317.9K | 220.1K | 266.5K | 3600 / 11576 / 5640 | Pass |
| Config, small | 3.34M | 2.42M | 3.91M | 512 / 1920 / 352 | **Miss** |
| Config, large | 22.7K | 20.4K | 27.9K | 33840 / 138144 / 31096 | **Miss** |

### Avro decode

| Message | Wrapper | Converter | Native | B/op (W / C / N) | Bar |
| --- | ---: | ---: | ---: | ---: | --- |
| Small (3 fields) | 8.22M | 6.26M | 9.71M | 656 / 1392 / 824 | Pass |
| Conformance (all field types) | 1.28M | 321.8K | 733.7K | 4544 / 17544 / 3984 | Pass |
| Order, small | 2.40M | 1.28M | 2.40M | 2336 / 5371 / 2392 | Pass |
| Order, large | 163.6K | 108.5K | 183.6K | 32197 / 63501 / 31944 | Pass |
| Event, small | 4.29M | 2.55M | 6.01M | 1176 / 2424 / 1072 | Pass |
| Event, large | 185.5K | 151.9K | 291.7K | 25424 / 45736 / 22832 | **Miss** |
| Config, small | 2.40M | 1.11M | 3.27M | 2432 / 6411 / 1984 | Pass |
| Config, large | 19.4K | 8.0K | 26.1K | 319312 / 825652 / 224744 | Pass |

<!-- benchmarks-tables:end -->
