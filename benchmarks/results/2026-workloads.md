# Workload benchmarks

Written by `python3 benchmarks/run_benchmarks.py`.

- Measured 2026-12-23 at commit `40d52148`.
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

## recordbuf against protobuf-java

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

## All scores

```
AvroConfigBenchmark.wrapperDecode small 2396998 +- 13275 ops/s
AvroConfigBenchmark.wrapperDecode large 19368 +- 122 ops/s
AvroConfigBenchmark.wrapperEncode small 3340240 +- 13595 ops/s
AvroConfigBenchmark.wrapperEncode large 22703 +- 95 ops/s
AvroConformanceBenchmark.wrapperDecode  1281534 +- 5087 ops/s
AvroConformanceBenchmark.wrapperEncode  6590086 +- 171288 ops/s
AvroConformanceBenchmark.wrapperEncodeIndexed  704749 +- 4786 ops/s
AvroEventBenchmark.wrapperDecode small 4290699 +- 21423 ops/s
AvroEventBenchmark.wrapperDecode large 185532 +- 6903 ops/s
AvroEventBenchmark.wrapperEncode small 10253102 +- 20458 ops/s
AvroEventBenchmark.wrapperEncode large 317929 +- 858 ops/s
AvroOrderBenchmark.wrapperDecode small 2399179 +- 6518 ops/s
AvroOrderBenchmark.wrapperDecode large 163648 +- 1186 ops/s
AvroOrderBenchmark.wrapperEncode small 3972279 +- 19547 ops/s
AvroOrderBenchmark.wrapperEncode large 300486 +- 988 ops/s
AvroSmallMessageBenchmark.wrapperDecode  8223539 +- 27993 ops/s
AvroSmallMessageBenchmark.wrapperEncode  25029865 +- 28617 ops/s
AvroSmallMessageBenchmark.wrapperEncodeIndexed  12843055 +- 170177 ops/s
ConfigBenchmark.decode small 3668032 +- 7763 ops/s
ConfigBenchmark.decode large 28775 +- 304 ops/s
ConfigBenchmark.encode small 2332730 +- 210978 ops/s
ConfigBenchmark.encode large 32172 +- 128 ops/s
ConfigBenchmark.fromProto small 7577300 +- 25236 ops/s
ConfigBenchmark.fromProto large 75314 +- 287 ops/s
ConfigBenchmark.interopDecode small 1796305 +- 16254 ops/s
ConfigBenchmark.interopDecode large 16017 +- 88 ops/s
ConfigBenchmark.interopEncode small 2435212 +- 3750 ops/s
ConfigBenchmark.interopEncode large 16146 +- 291 ops/s
ConfigBenchmark.protoDecode small 2465511 +- 12444 ops/s
ConfigBenchmark.protoDecode large 20067 +- 189 ops/s
ConfigBenchmark.protoEncode small 2939358 +- 179962 ops/s
ConfigBenchmark.protoEncode large 26279 +- 1022 ops/s
ConfigBenchmark.protoEncodeUncached small 2117832 +- 89167 ops/s
ConfigBenchmark.protoEncodeUncached large 19365 +- 551 ops/s
ConfigBenchmark.toProto small 6060703 +- 10040 ops/s
ConfigBenchmark.toProto large 61214 +- 354 ops/s
ConformanceBenchmark.decode  4741661 +- 32312 ops/s
ConformanceBenchmark.encode  10016758 +- 87818 ops/s
ConformanceBenchmark.fromProto  1972740 +- 5671 ops/s
ConformanceBenchmark.interopDecode  1130463 +- 3829 ops/s
ConformanceBenchmark.interopEncode  1620363 +- 5066 ops/s
ConformanceBenchmark.protoDecode  2696407 +- 50628 ops/s
ConformanceBenchmark.protoEncode  15616612 +- 1228227 ops/s
ConformanceBenchmark.protoEncodeUncached  7079505 +- 353211 ops/s
ConformanceBenchmark.toProto  1800489 +- 17063 ops/s
EventBenchmark.decode small 6989332 +- 42975 ops/s
EventBenchmark.decode large 289076 +- 4036 ops/s
EventBenchmark.encode small 3370846 +- 200984 ops/s
EventBenchmark.encode large 319056 +- 2923 ops/s
EventBenchmark.fromProto small 22563014 +- 60227 ops/s
EventBenchmark.fromProto large 1198589 +- 3794 ops/s
EventBenchmark.interopDecode small 5009409 +- 90570 ops/s
EventBenchmark.interopDecode large 204931 +- 2852 ops/s
EventBenchmark.interopEncode small 5843055 +- 523534 ops/s
EventBenchmark.interopEncode large 188001 +- 713 ops/s
EventBenchmark.protoDecode small 6888725 +- 61084 ops/s
EventBenchmark.protoDecode large 258600 +- 7121 ops/s
EventBenchmark.protoEncode small 4982443 +- 335235 ops/s
EventBenchmark.protoEncode large 523207 +- 8238 ops/s
EventBenchmark.protoEncodeUncached small 3699638 +- 215662 ops/s
EventBenchmark.protoEncodeUncached large 211255 +- 2673 ops/s
EventBenchmark.toProto small 21823477 +- 31269 ops/s
EventBenchmark.toProto large 1315660 +- 845 ops/s
OrderBenchmark.decode small 3373863 +- 10343 ops/s
OrderBenchmark.decode large 218716 +- 2458 ops/s
OrderBenchmark.encode small 3996270 +- 16087 ops/s
OrderBenchmark.encode large 226970 +- 1287 ops/s
OrderBenchmark.fromProto small 15150584 +- 18218 ops/s
OrderBenchmark.fromProto large 817577 +- 2906 ops/s
OrderBenchmark.interopDecode small 2613250 +- 28996 ops/s
OrderBenchmark.interopDecode large 149407 +- 1717 ops/s
OrderBenchmark.interopEncode small 3213357 +- 7623 ops/s
OrderBenchmark.interopEncode large 173147 +- 2609 ops/s
OrderBenchmark.protoDecode small 2778227 +- 54430 ops/s
OrderBenchmark.protoDecode large 189913 +- 4817 ops/s
OrderBenchmark.protoEncode small 3984609 +- 166549 ops/s
OrderBenchmark.protoEncode large 434701 +- 3932 ops/s
OrderBenchmark.protoEncodeUncached small 2253860 +- 71019 ops/s
OrderBenchmark.protoEncodeUncached large 217689 +- 4415 ops/s
OrderBenchmark.toProto small 12766597 +- 26555 ops/s
OrderBenchmark.toProto large 861848 +- 2990 ops/s
SmallMessageBenchmark.decode  15731705 +- 41021 ops/s
SmallMessageBenchmark.encode  39808106 +- 310280 ops/s
SmallMessageBenchmark.fromProto  129842975 +- 105146 ops/s
SmallMessageBenchmark.interopDecode  11610143 +- 86790 ops/s
SmallMessageBenchmark.interopEncode  6083069 +- 504421 ops/s
SmallMessageBenchmark.protoDecode  11821937 +- 108550 ops/s
SmallMessageBenchmark.protoEncode  46420687 +- 1067801 ops/s
SmallMessageBenchmark.protoEncodeUncached  8826345 +- 661029 ops/s
SmallMessageBenchmark.toProto  42825245 +- 69778 ops/s
ViolationBenchmark.decode  4198711 +- 19123 ops/s
ViolationBenchmark.decode  675498 +- 11156 ops/s
ViolationBenchmark.decode  124020 +- 291 ops/s
ViolationBenchmark.decode  1512 +- 4 ops/s
AvroConfigBenchmark.converterDecode small 1105152 +- 64631 ops/s
AvroConfigBenchmark.converterDecode large 8026 +- 285 ops/s
AvroConfigBenchmark.converterEncode small 2420444 +- 5056 ops/s
AvroConfigBenchmark.converterEncode large 20350 +- 74 ops/s
AvroConfigBenchmark.nativeDecode small 3267417 +- 31631 ops/s
AvroConfigBenchmark.nativeDecode large 26105 +- 293 ops/s
AvroConfigBenchmark.nativeEncode small 3906857 +- 21243 ops/s
AvroConfigBenchmark.nativeEncode large 27901 +- 84 ops/s
AvroConformanceBenchmark.converterDecode  321832 +- 615 ops/s
AvroConformanceBenchmark.converterEncode  397127 +- 1870 ops/s
AvroConformanceBenchmark.nativeDecode  733748 +- 2874 ops/s
AvroConformanceBenchmark.nativeEncode  753286 +- 6809 ops/s
AvroEventBenchmark.converterDecode small 2545590 +- 62016 ops/s
AvroEventBenchmark.converterDecode large 151862 +- 1697 ops/s
AvroEventBenchmark.converterEncode small 4037177 +- 58631 ops/s
AvroEventBenchmark.converterEncode large 220064 +- 411 ops/s
AvroEventBenchmark.nativeDecode small 6012370 +- 24658 ops/s
AvroEventBenchmark.nativeDecode large 291722 +- 4817 ops/s
AvroEventBenchmark.nativeEncode small 3716891 +- 196259 ops/s
AvroEventBenchmark.nativeEncode large 266549 +- 2238 ops/s
AvroOrderBenchmark.converterDecode small 1281718 +- 5250 ops/s
AvroOrderBenchmark.converterDecode large 108474 +- 1587 ops/s
AvroOrderBenchmark.converterEncode small 1878807 +- 5793 ops/s
AvroOrderBenchmark.converterEncode large 138126 +- 794 ops/s
AvroOrderBenchmark.nativeDecode small 2395605 +- 14999 ops/s
AvroOrderBenchmark.nativeDecode large 183634 +- 2302 ops/s
AvroOrderBenchmark.nativeEncode small 2266508 +- 8056 ops/s
AvroOrderBenchmark.nativeEncode large 170186 +- 587 ops/s
AvroSmallMessageBenchmark.converterDecode  6255823 +- 98579 ops/s
AvroSmallMessageBenchmark.converterEncode  15625916 +- 138598 ops/s
AvroSmallMessageBenchmark.nativeDecode  9709299 +- 94446 ops/s
AvroSmallMessageBenchmark.nativeEncode  15658846 +- 330125 ops/s
```
