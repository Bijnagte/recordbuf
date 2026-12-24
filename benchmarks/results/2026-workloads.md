# Workload benchmarks

Written by `python3 benchmarks/run_benchmarks.py`.

- Measured 2026-12-24 at commit `7dd79e9f`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- protobuf-java 4.37.1.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 3 fork, `gc` profiler.

## Charts

### recordbuf against protobuf-java

The generated codec compared with protobuf-java encoding and decoding its own classes.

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

## recordbuf against protobuf-java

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

## All scores

```
AvroConfigBenchmark.wrapperDecode small 2529264 +- 29065 ops/s
AvroConfigBenchmark.wrapperDecode large 19593 +- 68 ops/s
AvroConfigBenchmark.wrapperEncode small 3728013 +- 14612 ops/s
AvroConfigBenchmark.wrapperEncode large 24632 +- 161 ops/s
AvroConformanceBenchmark.wrapperDecode  1284530 +- 4654 ops/s
AvroConformanceBenchmark.wrapperEncode  6605163 +- 167029 ops/s
AvroConformanceBenchmark.wrapperEncodeIndexed  707576 +- 6967 ops/s
AvroEventBenchmark.wrapperDecode small 4304855 +- 8680 ops/s
AvroEventBenchmark.wrapperDecode large 181847 +- 6332 ops/s
AvroEventBenchmark.wrapperEncode small 10253201 +- 55786 ops/s
AvroEventBenchmark.wrapperEncode large 352496 +- 2449 ops/s
AvroOrderBenchmark.wrapperDecode small 2408761 +- 4729 ops/s
AvroOrderBenchmark.wrapperDecode large 163670 +- 896 ops/s
AvroOrderBenchmark.wrapperEncode small 4551613 +- 16099 ops/s
AvroOrderBenchmark.wrapperEncode large 296172 +- 474 ops/s
AvroSmallMessageBenchmark.wrapperDecode  8219138 +- 85272 ops/s
AvroSmallMessageBenchmark.wrapperEncode  25196424 +- 112122 ops/s
AvroSmallMessageBenchmark.wrapperEncodeIndexed  12841405 +- 206482 ops/s
ConfigBenchmark.decode small 3651275 +- 7917 ops/s
ConfigBenchmark.decode large 27354 +- 809 ops/s
ConfigBenchmark.encode small 2187495 +- 205140 ops/s
ConfigBenchmark.encode large 32251 +- 189 ops/s
ConfigBenchmark.fromProto small 7556742 +- 33294 ops/s
ConfigBenchmark.fromProto large 75171 +- 286 ops/s
ConfigBenchmark.interopDecode small 1793329 +- 21161 ops/s
ConfigBenchmark.interopDecode large 15904 +- 48 ops/s
ConfigBenchmark.interopEncode small 2427595 +- 12912 ops/s
ConfigBenchmark.interopEncode large 16469 +- 325 ops/s
ConfigBenchmark.protoDecode small 2460711 +- 26973 ops/s
ConfigBenchmark.protoDecode large 19997 +- 95 ops/s
ConfigBenchmark.protoEncode small 2898198 +- 158433 ops/s
ConfigBenchmark.protoEncode large 27669 +- 987 ops/s
ConfigBenchmark.protoEncodeUncached small 2167143 +- 103392 ops/s
ConfigBenchmark.protoEncodeUncached large 19133 +- 562 ops/s
ConfigBenchmark.toProto small 6020987 +- 13820 ops/s
ConfigBenchmark.toProto large 61476 +- 253 ops/s
ConformanceBenchmark.decode  4715374 +- 16366 ops/s
ConformanceBenchmark.encode  9996398 +- 89086 ops/s
ConformanceBenchmark.fromProto  1971366 +- 4145 ops/s
ConformanceBenchmark.interopDecode  1135328 +- 3138 ops/s
ConformanceBenchmark.interopEncode  1510463 +- 5773 ops/s
ConformanceBenchmark.protoDecode  2722721 +- 43886 ops/s
ConformanceBenchmark.protoEncode  17599196 +- 88062 ops/s
ConformanceBenchmark.protoEncodeUncached  7157976 +- 378569 ops/s
ConformanceBenchmark.toProto  1918843 +- 6543 ops/s
EventBenchmark.decode small 6909049 +- 48957 ops/s
EventBenchmark.decode large 291063 +- 3493 ops/s
EventBenchmark.encode small 3376935 +- 199239 ops/s
EventBenchmark.encode large 322444 +- 1659 ops/s
EventBenchmark.fromProto small 22384523 +- 131945 ops/s
EventBenchmark.fromProto large 1196399 +- 3580 ops/s
EventBenchmark.interopDecode small 5067523 +- 53189 ops/s
EventBenchmark.interopDecode large 205927 +- 2627 ops/s
EventBenchmark.interopEncode small 5494660 +- 407974 ops/s
EventBenchmark.interopEncode large 189261 +- 758 ops/s
EventBenchmark.protoDecode small 6795456 +- 53088 ops/s
EventBenchmark.protoDecode large 265256 +- 3911 ops/s
EventBenchmark.protoEncode small 5406174 +- 524273 ops/s
EventBenchmark.protoEncode large 532704 +- 7168 ops/s
EventBenchmark.protoEncodeUncached small 3839282 +- 251660 ops/s
EventBenchmark.protoEncodeUncached large 213808 +- 3157 ops/s
EventBenchmark.toProto small 21780499 +- 28025 ops/s
EventBenchmark.toProto large 1308955 +- 3652 ops/s
OrderBenchmark.decode small 3339215 +- 27551 ops/s
OrderBenchmark.decode large 219732 +- 2046 ops/s
OrderBenchmark.encode small 3890861 +- 32920 ops/s
OrderBenchmark.encode large 232274 +- 6014 ops/s
OrderBenchmark.fromProto small 15142833 +- 18270 ops/s
OrderBenchmark.fromProto large 829534 +- 5662 ops/s
OrderBenchmark.interopDecode small 2632742 +- 8370 ops/s
OrderBenchmark.interopDecode large 151518 +- 1777 ops/s
OrderBenchmark.interopEncode small 3200203 +- 7115 ops/s
OrderBenchmark.interopEncode large 177140 +- 1516 ops/s
OrderBenchmark.protoDecode small 2767068 +- 56698 ops/s
OrderBenchmark.protoDecode large 192076 +- 2420 ops/s
OrderBenchmark.protoEncode small 4278402 +- 191197 ops/s
OrderBenchmark.protoEncode large 422656 +- 7498 ops/s
OrderBenchmark.protoEncodeUncached small 2272526 +- 107491 ops/s
OrderBenchmark.protoEncodeUncached large 223655 +- 2277 ops/s
OrderBenchmark.toProto small 12714927 +- 35593 ops/s
OrderBenchmark.toProto large 861305 +- 6214 ops/s
SmallMessageBenchmark.decode  15689932 +- 32942 ops/s
SmallMessageBenchmark.encode  39422142 +- 507438 ops/s
SmallMessageBenchmark.fromProto  129532543 +- 96376 ops/s
SmallMessageBenchmark.interopDecode  11602005 +- 68897 ops/s
SmallMessageBenchmark.interopEncode  5970759 +- 353861 ops/s
SmallMessageBenchmark.protoDecode  11898043 +- 91042 ops/s
SmallMessageBenchmark.protoEncode  34065681 +- 12051743 ops/s
SmallMessageBenchmark.protoEncodeUncached  9143769 +- 678791 ops/s
SmallMessageBenchmark.toProto  42379845 +- 136068 ops/s
ViolationBenchmark.decode  4193213 +- 23350 ops/s
ViolationBenchmark.decode  689244 +- 2133 ops/s
ViolationBenchmark.decode  123251 +- 329 ops/s
ViolationBenchmark.decode  1499 +- 2 ops/s
AvroConfigBenchmark.converterDecode small 1105530 +- 63889 ops/s
AvroConfigBenchmark.converterDecode large 7808 +- 69 ops/s
AvroConfigBenchmark.converterEncode small 2413780 +- 5240 ops/s
AvroConfigBenchmark.converterEncode large 20438 +- 100 ops/s
AvroConfigBenchmark.nativeDecode small 3244066 +- 40678 ops/s
AvroConfigBenchmark.nativeDecode large 25456 +- 477 ops/s
AvroConfigBenchmark.nativeEncode small 3869131 +- 10627 ops/s
AvroConfigBenchmark.nativeEncode large 27686 +- 106 ops/s
AvroConformanceBenchmark.converterDecode  323643 +- 726 ops/s
AvroConformanceBenchmark.converterEncode  396073 +- 1838 ops/s
AvroConformanceBenchmark.nativeDecode  738669 +- 2628 ops/s
AvroConformanceBenchmark.nativeEncode  736823 +- 3786 ops/s
AvroEventBenchmark.converterDecode small 2539538 +- 14029 ops/s
AvroEventBenchmark.converterDecode large 150974 +- 1898 ops/s
AvroEventBenchmark.converterEncode small 4021225 +- 40678 ops/s
AvroEventBenchmark.converterEncode large 217348 +- 1565 ops/s
AvroEventBenchmark.nativeDecode small 5969443 +- 83393 ops/s
AvroEventBenchmark.nativeDecode large 284040 +- 5178 ops/s
AvroEventBenchmark.nativeEncode small 3803461 +- 151667 ops/s
AvroEventBenchmark.nativeEncode large 268413 +- 3343 ops/s
AvroOrderBenchmark.converterDecode small 1279135 +- 7809 ops/s
AvroOrderBenchmark.converterDecode large 109574 +- 651 ops/s
AvroOrderBenchmark.converterEncode small 1838852 +- 18440 ops/s
AvroOrderBenchmark.converterEncode large 139495 +- 705 ops/s
AvroOrderBenchmark.nativeDecode small 2410066 +- 17856 ops/s
AvroOrderBenchmark.nativeDecode large 182575 +- 2393 ops/s
AvroOrderBenchmark.nativeEncode small 2284720 +- 5092 ops/s
AvroOrderBenchmark.nativeEncode large 170412 +- 828 ops/s
AvroSmallMessageBenchmark.converterDecode  6275982 +- 210763 ops/s
AvroSmallMessageBenchmark.converterEncode  15845861 +- 81699 ops/s
AvroSmallMessageBenchmark.nativeDecode  9601589 +- 112582 ops/s
AvroSmallMessageBenchmark.nativeEncode  15746074 +- 289057 ops/s
```
