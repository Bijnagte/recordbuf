# Workload benchmarks

Written by `python3 benchmarks/run_benchmarks.py`.

- Measured 2026-12-22 at commit `1c587f0b`.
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

## recordbuf against protobuf-java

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

## All scores

```
AvroConfigBenchmark.wrapperDecode small 2537144 +- 13413 ops/s
AvroConfigBenchmark.wrapperDecode large 21035 +- 113 ops/s
AvroConfigBenchmark.wrapperEncode small 3607806 +- 15389 ops/s
AvroConfigBenchmark.wrapperEncode large 24205 +- 146 ops/s
AvroConformanceBenchmark.wrapperDecode  1266489 +- 5980 ops/s
AvroConformanceBenchmark.wrapperEncode  6736690 +- 24590 ops/s
AvroConformanceBenchmark.wrapperEncodeIndexed  713068 +- 7376 ops/s
AvroEventBenchmark.wrapperDecode small 4283685 +- 16833 ops/s
AvroEventBenchmark.wrapperDecode large 182476 +- 927 ops/s
AvroEventBenchmark.wrapperEncode small 10167366 +- 58932 ops/s
AvroEventBenchmark.wrapperEncode large 352900 +- 2043 ops/s
AvroOrderBenchmark.wrapperDecode small 2410952 +- 11474 ops/s
AvroOrderBenchmark.wrapperDecode large 168788 +- 1073 ops/s
AvroOrderBenchmark.wrapperEncode small 4646008 +- 27900 ops/s
AvroOrderBenchmark.wrapperEncode large 299416 +- 1964 ops/s
AvroSmallMessageBenchmark.wrapperDecode  8244371 +- 45151 ops/s
AvroSmallMessageBenchmark.wrapperEncode  25222112 +- 178328 ops/s
AvroSmallMessageBenchmark.wrapperEncodeIndexed  13103299 +- 153400 ops/s
ConfigBenchmark.decode small 3669514 +- 23858 ops/s
ConfigBenchmark.decode large 27306 +- 118 ops/s
ConfigBenchmark.encode small 2605042 +- 126971 ops/s
ConfigBenchmark.encode large 29924 +- 166 ops/s
ConfigBenchmark.fromProto small 8924877 +- 33459 ops/s
ConfigBenchmark.fromProto large 74464 +- 452 ops/s
ConfigBenchmark.interopDecode small 1838667 +- 10956 ops/s
ConfigBenchmark.interopDecode large 15052 +- 53 ops/s
ConfigBenchmark.interopEncode small 2250060 +- 13830 ops/s
ConfigBenchmark.interopEncode large 16787 +- 67 ops/s
ConfigBenchmark.protoDecode small 2303771 +- 13111 ops/s
ConfigBenchmark.protoDecode large 19757 +- 118 ops/s
ConfigBenchmark.protoEncode small 2991918 +- 132863 ops/s
ConfigBenchmark.protoEncode large 32047 +- 753 ops/s
ConfigBenchmark.protoEncodeUncached small 3672921 +- 19254 ops/s
ConfigBenchmark.protoEncodeUncached large 19769 +- 843 ops/s
ConfigBenchmark.toProto small 6082613 +- 29260 ops/s
ConfigBenchmark.toProto large 62695 +- 487 ops/s
ConformanceBenchmark.decode  5009108 +- 59928 ops/s
ConformanceBenchmark.encode  9729243 +- 49429 ops/s
ConformanceBenchmark.fromProto  1873023 +- 8368 ops/s
ConformanceBenchmark.interopDecode  1115664 +- 9349 ops/s
ConformanceBenchmark.interopEncode  907235 +- 7311 ops/s
ConformanceBenchmark.protoDecode  2650613 +- 116586 ops/s
ConformanceBenchmark.protoEncode  4229722 +- 41128 ops/s
ConformanceBenchmark.protoEncodeUncached  2148654 +- 12721 ops/s
ConformanceBenchmark.toProto  1659032 +- 19454 ops/s
EventBenchmark.decode small 5965064 +- 26571 ops/s
EventBenchmark.decode large 278109 +- 846 ops/s
EventBenchmark.encode small 4300668 +- 247018 ops/s
EventBenchmark.encode large 277855 +- 1451 ops/s
EventBenchmark.fromProto small 23032561 +- 180691 ops/s
EventBenchmark.fromProto large 1167749 +- 4144 ops/s
EventBenchmark.interopDecode small 3900431 +- 12149 ops/s
EventBenchmark.interopDecode large 192593 +- 1053 ops/s
EventBenchmark.interopEncode small 5472618 +- 612037 ops/s
EventBenchmark.interopEncode large 176326 +- 636 ops/s
EventBenchmark.protoDecode small 5155445 +- 20288 ops/s
EventBenchmark.protoDecode large 240192 +- 1402 ops/s
EventBenchmark.protoEncode small 5988288 +- 606291 ops/s
EventBenchmark.protoEncode large 442680 +- 3181 ops/s
EventBenchmark.protoEncodeUncached small 4228258 +- 425947 ops/s
EventBenchmark.protoEncodeUncached large 198601 +- 1837 ops/s
EventBenchmark.toProto small 21940345 +- 79237 ops/s
EventBenchmark.toProto large 1371074 +- 6690 ops/s
OrderBenchmark.decode small 3476018 +- 16252 ops/s
OrderBenchmark.decode large 225630 +- 1102 ops/s
OrderBenchmark.encode small 3208472 +- 32966 ops/s
OrderBenchmark.encode large 221030 +- 1097 ops/s
OrderBenchmark.fromProto small 14587181 +- 33046 ops/s
OrderBenchmark.fromProto large 754880 +- 9364 ops/s
OrderBenchmark.interopDecode small 2107107 +- 6659 ops/s
OrderBenchmark.interopDecode large 136018 +- 829 ops/s
OrderBenchmark.interopEncode small 2878503 +- 10423 ops/s
OrderBenchmark.interopEncode large 153660 +- 1017 ops/s
OrderBenchmark.protoDecode small 2499932 +- 12051 ops/s
OrderBenchmark.protoDecode large 170400 +- 995 ops/s
OrderBenchmark.protoEncode small 2913402 +- 161750 ops/s
OrderBenchmark.protoEncode large 331878 +- 1197 ops/s
OrderBenchmark.protoEncodeUncached small 2314085 +- 133102 ops/s
OrderBenchmark.protoEncodeUncached large 186861 +- 1100 ops/s
OrderBenchmark.toProto small 12556307 +- 58760 ops/s
OrderBenchmark.toProto large 1021538 +- 5037 ops/s
SmallMessageBenchmark.decode  13631113 +- 44782 ops/s
SmallMessageBenchmark.encode  10897061 +- 1036220 ops/s
SmallMessageBenchmark.fromProto  124119053 +- 332472 ops/s
SmallMessageBenchmark.interopDecode  13467288 +- 114631 ops/s
SmallMessageBenchmark.interopEncode  6471937 +- 658314 ops/s
SmallMessageBenchmark.protoDecode  13422643 +- 451787 ops/s
SmallMessageBenchmark.protoEncode  40683719 +- 742211 ops/s
SmallMessageBenchmark.protoEncodeUncached  9791941 +- 1332220 ops/s
SmallMessageBenchmark.toProto  43308339 +- 246070 ops/s
ViolationBenchmark.decode  2556002 +- 19320 ops/s
ViolationBenchmark.decode  681741 +- 6060 ops/s
ViolationBenchmark.decode  124308 +- 965 ops/s
ViolationBenchmark.decode  1503 +- 10 ops/s
AvroConfigBenchmark.converterDecode small 1255717 +- 3331 ops/s
AvroConfigBenchmark.converterDecode large 8029 +- 68 ops/s
AvroConfigBenchmark.converterEncode small 2427435 +- 23157 ops/s
AvroConfigBenchmark.converterEncode large 20581 +- 151 ops/s
AvroConfigBenchmark.nativeDecode small 3229811 +- 8565 ops/s
AvroConfigBenchmark.nativeDecode large 26954 +- 70 ops/s
AvroConfigBenchmark.nativeEncode small 3858315 +- 24054 ops/s
AvroConfigBenchmark.nativeEncode large 28074 +- 196 ops/s
AvroConformanceBenchmark.converterDecode  326003 +- 2687 ops/s
AvroConformanceBenchmark.converterEncode  396972 +- 3060 ops/s
AvroConformanceBenchmark.nativeDecode  734326 +- 3839 ops/s
AvroConformanceBenchmark.nativeEncode  760460 +- 3420 ops/s
AvroEventBenchmark.converterDecode small 2598994 +- 20915 ops/s
AvroEventBenchmark.converterDecode large 157738 +- 1198 ops/s
AvroEventBenchmark.converterEncode small 3919195 +- 63526 ops/s
AvroEventBenchmark.converterEncode large 219864 +- 1097 ops/s
AvroEventBenchmark.nativeDecode small 6225116 +- 22747 ops/s
AvroEventBenchmark.nativeDecode large 300448 +- 2205 ops/s
AvroEventBenchmark.nativeEncode small 4594170 +- 279302 ops/s
AvroEventBenchmark.nativeEncode large 270554 +- 2018 ops/s
AvroOrderBenchmark.converterDecode small 1282581 +- 8047 ops/s
AvroOrderBenchmark.converterDecode large 112490 +- 576 ops/s
AvroOrderBenchmark.converterEncode small 1891648 +- 16821 ops/s
AvroOrderBenchmark.converterEncode large 141411 +- 757 ops/s
AvroOrderBenchmark.nativeDecode small 2395498 +- 61850 ops/s
AvroOrderBenchmark.nativeDecode large 192405 +- 844 ops/s
AvroOrderBenchmark.nativeEncode small 2267090 +- 10786 ops/s
AvroOrderBenchmark.nativeEncode large 170086 +- 931 ops/s
AvroSmallMessageBenchmark.converterDecode  6443590 +- 16807 ops/s
AvroSmallMessageBenchmark.converterEncode  15888671 +- 59093 ops/s
AvroSmallMessageBenchmark.nativeDecode  10029060 +- 34312 ops/s
AvroSmallMessageBenchmark.nativeEncode  16198856 +- 337013 ops/s
```
