# Workload benchmarks

Written by `python3 benchmarks/run_benchmarks.py`.

- Measured 2026-12-26 at commit `e3082c43`.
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

## recordbuf against protobuf-java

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

## All scores

```
AvroConfigBenchmark.wrapperDecode small 2522377 +- 19026 ops/s
AvroConfigBenchmark.wrapperDecode large 19831 +- 75 ops/s
AvroConfigBenchmark.wrapperEncode small 3773694 +- 4726 ops/s
AvroConfigBenchmark.wrapperEncode large 24753 +- 99 ops/s
AvroConformanceBenchmark.wrapperDecode  1288613 +- 3105 ops/s
AvroConformanceBenchmark.wrapperEncode  6700974 +- 17182 ops/s
AvroConformanceBenchmark.wrapperEncodeIndexed  703693 +- 4851 ops/s
AvroEventBenchmark.wrapperDecode small 4299379 +- 19086 ops/s
AvroEventBenchmark.wrapperDecode large 193629 +- 5162 ops/s
AvroEventBenchmark.wrapperEncode small 10262865 +- 44376 ops/s
AvroEventBenchmark.wrapperEncode large 356208 +- 756 ops/s
AvroOrderBenchmark.wrapperDecode small 2413802 +- 6487 ops/s
AvroOrderBenchmark.wrapperDecode large 167634 +- 400 ops/s
AvroOrderBenchmark.wrapperEncode small 4559180 +- 10377 ops/s
AvroOrderBenchmark.wrapperEncode large 299363 +- 851 ops/s
AvroSmallMessageBenchmark.wrapperDecode  8119083 +- 30286 ops/s
AvroSmallMessageBenchmark.wrapperEncode  25083733 +- 78471 ops/s
AvroSmallMessageBenchmark.wrapperEncodeIndexed  13588878 +- 85560 ops/s
ConfigBenchmark.decode small 3728143 +- 88202 ops/s
ConfigBenchmark.decode large 28073 +- 722 ops/s
ConfigBenchmark.encode small 2553723 +- 222134 ops/s
ConfigBenchmark.encode large 32850 +- 139 ops/s
ConfigBenchmark.fromProto small 7588181 +- 44804 ops/s
ConfigBenchmark.fromProto large 75736 +- 58 ops/s
ConfigBenchmark.interopDecode small 1797164 +- 20100 ops/s
ConfigBenchmark.interopDecode large 16012 +- 35 ops/s
ConfigBenchmark.interopEncode small 2407293 +- 8832 ops/s
ConfigBenchmark.interopEncode large 17794 +- 125 ops/s
ConfigBenchmark.protoDecode small 2501546 +- 8430 ops/s
ConfigBenchmark.protoDecode large 20395 +- 47 ops/s
ConfigBenchmark.protoEncode small 3769078 +- 72516 ops/s
ConfigBenchmark.protoEncode large 31603 +- 375 ops/s
ConfigBenchmark.protoEncodeUncached small 2653359 +- 59948 ops/s
ConfigBenchmark.protoEncodeUncached large 21129 +- 177 ops/s
ConfigBenchmark.toProto small 6007215 +- 12868 ops/s
ConfigBenchmark.toProto large 62210 +- 99 ops/s
ConformanceBenchmark.decode  4754082 +- 24038 ops/s
ConformanceBenchmark.encode  9994636 +- 42366 ops/s
ConformanceBenchmark.fromProto  1969696 +- 3441 ops/s
ConformanceBenchmark.interopDecode  1126329 +- 4989 ops/s
ConformanceBenchmark.interopEncode  1611380 +- 2864 ops/s
ConformanceBenchmark.protoDecode  2694489 +- 68659 ops/s
ConformanceBenchmark.protoEncode  14543889 +- 320737 ops/s
ConformanceBenchmark.protoEncodeUncached  8826055 +- 294786 ops/s
ConformanceBenchmark.toProto  1901159 +- 7615 ops/s
EventBenchmark.decode small 6955892 +- 59684 ops/s
EventBenchmark.decode large 304462 +- 470 ops/s
EventBenchmark.encode small 4566384 +- 99708 ops/s
EventBenchmark.encode large 320180 +- 2368 ops/s
EventBenchmark.fromProto small 21998442 +- 235534 ops/s
EventBenchmark.fromProto large 1199114 +- 3698 ops/s
EventBenchmark.interopDecode small 5111928 +- 143185 ops/s
EventBenchmark.interopDecode large 214594 +- 336 ops/s
EventBenchmark.interopEncode small 5898395 +- 297434 ops/s
EventBenchmark.interopEncode large 191353 +- 1025 ops/s
EventBenchmark.protoDecode small 6978584 +- 54783 ops/s
EventBenchmark.protoDecode large 270720 +- 5350 ops/s
EventBenchmark.protoEncode small 7145064 +- 171962 ops/s
EventBenchmark.protoEncode large 545306 +- 2839 ops/s
EventBenchmark.protoEncodeUncached small 5052207 +- 101424 ops/s
EventBenchmark.protoEncodeUncached large 220988 +- 1669 ops/s
EventBenchmark.toProto small 21784056 +- 14090 ops/s
EventBenchmark.toProto large 1314834 +- 1343 ops/s
OrderBenchmark.decode small 3312971 +- 22660 ops/s
OrderBenchmark.decode large 226881 +- 459 ops/s
OrderBenchmark.encode small 3864190 +- 12090 ops/s
OrderBenchmark.encode large 231750 +- 151 ops/s
OrderBenchmark.fromProto small 15144434 +- 11021 ops/s
OrderBenchmark.fromProto large 832572 +- 6330 ops/s
OrderBenchmark.interopDecode small 2564144 +- 8576 ops/s
OrderBenchmark.interopDecode large 158545 +- 1195 ops/s
OrderBenchmark.interopEncode small 3230977 +- 22299 ops/s
OrderBenchmark.interopEncode large 180523 +- 1052 ops/s
OrderBenchmark.protoDecode small 2927065 +- 14262 ops/s
OrderBenchmark.protoDecode large 202284 +- 1623 ops/s
OrderBenchmark.protoEncode small 5049026 +- 21600 ops/s
OrderBenchmark.protoEncode large 438642 +- 3033 ops/s
OrderBenchmark.protoEncodeUncached small 2730999 +- 40066 ops/s
OrderBenchmark.protoEncodeUncached large 230662 +- 892 ops/s
OrderBenchmark.toProto small 12730416 +- 28408 ops/s
OrderBenchmark.toProto large 861945 +- 1609 ops/s
SmallMessageBenchmark.decode  15750720 +- 35279 ops/s
SmallMessageBenchmark.encode  38847822 +- 547250 ops/s
SmallMessageBenchmark.fromProto  129648731 +- 95123 ops/s
SmallMessageBenchmark.interopDecode  11698538 +- 64665 ops/s
SmallMessageBenchmark.interopEncode  8521393 +- 195727 ops/s
SmallMessageBenchmark.protoDecode  12077256 +- 53989 ops/s
SmallMessageBenchmark.protoEncode  38031054 +- 11723505 ops/s
SmallMessageBenchmark.protoEncodeUncached  13473806 +- 762992 ops/s
SmallMessageBenchmark.toProto  42628669 +- 174745 ops/s
ViolationBenchmark.decode  4271950 +- 11680 ops/s
ViolationBenchmark.decode  689036 +- 1790 ops/s
ViolationBenchmark.decode  124158 +- 275 ops/s
ViolationBenchmark.decode  1503 +- 5 ops/s
AvroConfigBenchmark.converterDecode small 1855474 +- 5901 ops/s
AvroConfigBenchmark.converterDecode large 14260 +- 128 ops/s
AvroConfigBenchmark.converterEncode small 2413269 +- 4810 ops/s
AvroConfigBenchmark.converterEncode large 20064 +- 78 ops/s
AvroConfigBenchmark.nativeDecode small 3313327 +- 29592 ops/s
AvroConfigBenchmark.nativeDecode large 30630 +- 56 ops/s
AvroConfigBenchmark.nativeEncode small 3815284 +- 26262 ops/s
AvroConfigBenchmark.nativeEncode large 27738 +- 77 ops/s
AvroConformanceBenchmark.converterDecode  495341 +- 3725 ops/s
AvroConformanceBenchmark.converterEncode  381818 +- 654 ops/s
AvroConformanceBenchmark.nativeDecode  731531 +- 1995 ops/s
AvroConformanceBenchmark.nativeEncode  746156 +- 9425 ops/s
AvroEventBenchmark.converterDecode small 4160447 +- 13014 ops/s
AvroEventBenchmark.converterDecode large 162708 +- 672 ops/s
AvroEventBenchmark.converterEncode small 4046505 +- 9292 ops/s
AvroEventBenchmark.converterEncode large 220007 +- 196 ops/s
AvroEventBenchmark.nativeDecode small 6193841 +- 21771 ops/s
AvroEventBenchmark.nativeDecode large 297718 +- 5553 ops/s
AvroEventBenchmark.nativeEncode small 4750021 +- 135115 ops/s
AvroEventBenchmark.nativeEncode large 272530 +- 546 ops/s
AvroOrderBenchmark.converterDecode small 1649504 +- 4954 ops/s
AvroOrderBenchmark.converterDecode large 114757 +- 1791 ops/s
AvroOrderBenchmark.converterEncode small 1867812 +- 14989 ops/s
AvroOrderBenchmark.converterEncode large 139788 +- 551 ops/s
AvroOrderBenchmark.nativeDecode small 2449933 +- 8906 ops/s
AvroOrderBenchmark.nativeDecode large 188990 +- 2277 ops/s
AvroOrderBenchmark.nativeEncode small 2257768 +- 18379 ops/s
AvroOrderBenchmark.nativeEncode large 171791 +- 344 ops/s
AvroSmallMessageBenchmark.converterDecode  7077062 +- 31802 ops/s
AvroSmallMessageBenchmark.converterEncode  11880518 +- 70647 ops/s
AvroSmallMessageBenchmark.nativeDecode  10045949 +- 29514 ops/s
AvroSmallMessageBenchmark.nativeEncode  15923454 +- 181829 ops/s
```
