# Workload benchmarks

Written by `python3 benchmarks/run_benchmarks.py`.

- Measured 2026-12-22 at commit `7819750e`.
- Machine: Apple M5 Max, 48 GiB, Darwin 27.2.0 (arm64).
- JDK 25.0.5 (OpenJDK 64-Bit Server VM), JMH 1.37.
- Throughput mode, 5 x 1 s warmup, 10 x 1 s measurement, 1 fork, `gc` profiler.

## Charts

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

## recordbuf against protobuf-java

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

## All scores

```
AvroConfigBenchmark.wrapperDecode small 2414581 +- 16668 ops/s
AvroConfigBenchmark.wrapperDecode large 21027 +- 85 ops/s
AvroConfigBenchmark.wrapperEncode small 3642237 +- 14676 ops/s
AvroConfigBenchmark.wrapperEncode large 23819 +- 309 ops/s
AvroConformanceBenchmark.wrapperDecode  1294480 +- 4665 ops/s
AvroConformanceBenchmark.wrapperEncode  6738073 +- 27800 ops/s
AvroConformanceBenchmark.wrapperEncodeIndexed  700370 +- 2854 ops/s
AvroEventBenchmark.wrapperDecode small 4310106 +- 13700 ops/s
AvroEventBenchmark.wrapperDecode large 195808 +- 1505 ops/s
AvroEventBenchmark.wrapperEncode small 10276314 +- 50382 ops/s
AvroEventBenchmark.wrapperEncode large 318071 +- 2135 ops/s
AvroOrderBenchmark.wrapperDecode small 2400185 +- 9725 ops/s
AvroOrderBenchmark.wrapperDecode large 166056 +- 728 ops/s
AvroOrderBenchmark.wrapperEncode small 4598986 +- 19566 ops/s
AvroOrderBenchmark.wrapperEncode large 294696 +- 1580 ops/s
AvroSmallMessageBenchmark.wrapperDecode  8411940 +- 28900 ops/s
AvroSmallMessageBenchmark.wrapperEncode  25140165 +- 147890 ops/s
AvroSmallMessageBenchmark.wrapperEncodeIndexed  12796152 +- 153376 ops/s
ConfigBenchmark.decode small 3646148 +- 113339 ops/s
ConfigBenchmark.decode large 27188 +- 173 ops/s
ConfigBenchmark.encode small 2032433 +- 163169 ops/s
ConfigBenchmark.encode large 30108 +- 133 ops/s
ConfigBenchmark.fromProto small 8809151 +- 27588 ops/s
ConfigBenchmark.fromProto large 75054 +- 354 ops/s
ConfigBenchmark.interopDecode small 1799805 +- 9262 ops/s
ConfigBenchmark.interopDecode large 14460 +- 59 ops/s
ConfigBenchmark.interopEncode small 2296768 +- 13027 ops/s
ConfigBenchmark.interopEncode large 16429 +- 56 ops/s
ConfigBenchmark.protoDecode small 2242817 +- 8307 ops/s
ConfigBenchmark.protoDecode large 18296 +- 95 ops/s
ConfigBenchmark.protoEncode small 2825362 +- 268116 ops/s
ConfigBenchmark.protoEncode large 31710 +- 783 ops/s
ConfigBenchmark.protoEncodeUncached small 3636113 +- 13440 ops/s
ConfigBenchmark.protoEncodeUncached large 19174 +- 616 ops/s
ConfigBenchmark.toProto small 6063404 +- 39629 ops/s
ConfigBenchmark.toProto large 62822 +- 249 ops/s
ConformanceBenchmark.decode  4773688 +- 29638 ops/s
ConformanceBenchmark.encode  9854041 +- 54115 ops/s
ConformanceBenchmark.fromProto  1877346 +- 6865 ops/s
ConformanceBenchmark.interopDecode  1130695 +- 4017 ops/s
ConformanceBenchmark.interopEncode  909502 +- 3846 ops/s
ConformanceBenchmark.protoDecode  2826547 +- 23113 ops/s
ConformanceBenchmark.protoEncode  4238412 +- 13413 ops/s
ConformanceBenchmark.protoEncodeUncached  2150307 +- 5588 ops/s
ConformanceBenchmark.toProto  1686458 +- 13705 ops/s
EventBenchmark.decode small 6366529 +- 31860 ops/s
EventBenchmark.decode large 297136 +- 1413 ops/s
EventBenchmark.encode small 4270330 +- 335284 ops/s
EventBenchmark.encode large 278953 +- 2036 ops/s
EventBenchmark.fromProto small 22898715 +- 168781 ops/s
EventBenchmark.fromProto large 1179381 +- 3257 ops/s
EventBenchmark.interopDecode small 4079485 +- 20542 ops/s
EventBenchmark.interopDecode large 192464 +- 1332 ops/s
EventBenchmark.interopEncode small 5278444 +- 414069 ops/s
EventBenchmark.interopEncode large 174969 +- 883 ops/s
EventBenchmark.protoDecode small 5178739 +- 36622 ops/s
EventBenchmark.protoDecode large 242278 +- 2872 ops/s
EventBenchmark.protoEncode small 5553466 +- 533878 ops/s
EventBenchmark.protoEncode large 436841 +- 2044 ops/s
EventBenchmark.protoEncodeUncached small 4289434 +- 616446 ops/s
EventBenchmark.protoEncodeUncached large 200130 +- 3324 ops/s
EventBenchmark.toProto small 21966259 +- 81858 ops/s
EventBenchmark.toProto large 1365337 +- 7122 ops/s
OrderBenchmark.decode small 3479282 +- 42433 ops/s
OrderBenchmark.decode large 226531 +- 1602 ops/s
OrderBenchmark.encode small 3184857 +- 38605 ops/s
OrderBenchmark.encode large 210110 +- 1020 ops/s
OrderBenchmark.fromProto small 14629451 +- 45703 ops/s
OrderBenchmark.fromProto large 754743 +- 3197 ops/s
OrderBenchmark.interopDecode small 2101137 +- 8032 ops/s
OrderBenchmark.interopDecode large 137554 +- 490 ops/s
OrderBenchmark.interopEncode small 2893157 +- 14394 ops/s
OrderBenchmark.interopEncode large 156133 +- 877 ops/s
OrderBenchmark.protoDecode small 2493817 +- 14315 ops/s
OrderBenchmark.protoDecode large 171573 +- 1136 ops/s
OrderBenchmark.protoEncode small 2827084 +- 129574 ops/s
OrderBenchmark.protoEncode large 310316 +- 1311 ops/s
OrderBenchmark.protoEncodeUncached small 2367020 +- 119185 ops/s
OrderBenchmark.protoEncodeUncached large 186944 +- 967 ops/s
OrderBenchmark.toProto small 12587693 +- 44033 ops/s
OrderBenchmark.toProto large 1019753 +- 5997 ops/s
SmallMessageBenchmark.decode  13603925 +- 43484 ops/s
SmallMessageBenchmark.encode  10557954 +- 1672573 ops/s
SmallMessageBenchmark.fromProto  124446823 +- 361634 ops/s
SmallMessageBenchmark.interopDecode  13125387 +- 46915 ops/s
SmallMessageBenchmark.interopEncode  6262460 +- 729717 ops/s
SmallMessageBenchmark.protoDecode  13938263 +- 286827 ops/s
SmallMessageBenchmark.protoEncode  38837727 +- 1008841 ops/s
SmallMessageBenchmark.protoEncodeUncached  9550654 +- 1059211 ops/s
SmallMessageBenchmark.toProto  43290749 +- 184568 ops/s
ViolationBenchmark.decode  2525817 +- 41227 ops/s
ViolationBenchmark.decode  687358 +- 3468 ops/s
ViolationBenchmark.decode  123351 +- 705 ops/s
ViolationBenchmark.decode  1521 +- 16 ops/s
AvroConfigBenchmark.converterDecode small 1269987 +- 7759 ops/s
AvroConfigBenchmark.converterDecode large 8451 +- 18 ops/s
AvroConfigBenchmark.converterEncode small 2416804 +- 15739 ops/s
AvroConfigBenchmark.converterEncode large 20562 +- 93 ops/s
AvroConfigBenchmark.nativeDecode small 3265206 +- 9654 ops/s
AvroConfigBenchmark.nativeDecode large 26816 +- 130 ops/s
AvroConfigBenchmark.nativeEncode small 3833246 +- 21644 ops/s
AvroConfigBenchmark.nativeEncode large 27742 +- 138 ops/s
AvroConformanceBenchmark.converterDecode  328582 +- 1624 ops/s
AvroConformanceBenchmark.converterEncode  396414 +- 2010 ops/s
AvroConformanceBenchmark.nativeDecode  743762 +- 8896 ops/s
AvroConformanceBenchmark.nativeEncode  761481 +- 3925 ops/s
AvroEventBenchmark.converterDecode small 2616847 +- 13423 ops/s
AvroEventBenchmark.converterDecode large 156767 +- 694 ops/s
AvroEventBenchmark.converterEncode small 4003698 +- 76199 ops/s
AvroEventBenchmark.converterEncode large 213216 +- 2216 ops/s
AvroEventBenchmark.nativeDecode small 6144038 +- 140016 ops/s
AvroEventBenchmark.nativeDecode large 305469 +- 1584 ops/s
AvroEventBenchmark.nativeEncode small 3974648 +- 262407 ops/s
AvroEventBenchmark.nativeEncode large 269831 +- 2951 ops/s
AvroOrderBenchmark.converterDecode small 1302893 +- 8590 ops/s
AvroOrderBenchmark.converterDecode large 111280 +- 505 ops/s
AvroOrderBenchmark.converterEncode small 1909479 +- 11912 ops/s
AvroOrderBenchmark.converterEncode large 138249 +- 831 ops/s
AvroOrderBenchmark.nativeDecode small 2440122 +- 12827 ops/s
AvroOrderBenchmark.nativeDecode large 191164 +- 986 ops/s
AvroOrderBenchmark.nativeEncode small 2246002 +- 23947 ops/s
AvroOrderBenchmark.nativeEncode large 172386 +- 1319 ops/s
AvroSmallMessageBenchmark.converterDecode  6333233 +- 33679 ops/s
AvroSmallMessageBenchmark.converterEncode  15910886 +- 151343 ops/s
AvroSmallMessageBenchmark.nativeDecode  10030716 +- 61048 ops/s
AvroSmallMessageBenchmark.nativeEncode  16138278 +- 350485 ops/s
```
