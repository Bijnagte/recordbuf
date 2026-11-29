# Jakarta validation: decode cost of field violations (2026-11-28)

Branch `feat/jakarta-validation` against `main` (8917783), same machine, JMH `-wi 3 -w 2s -i 5 -r 2-3s -f 1 -prof gc`.

## Valid input: unchanged

Field violations are collected lazily: a valid decode creates no collector. The wide message's builder carrier gains one field (+8 B/op).

```
main
ConformanceBenchmark.decode                           thrpt    5   4526731.996 ±  41937.750   ops/s
ConformanceBenchmark.decode:gc.alloc.rate.norm        thrpt    5      1616.001 ±      0.001    B/op
ConformanceBenchmark.protoDecode                      thrpt    5   2515967.595 ± 208823.698   ops/s
ConformanceBenchmark.protoDecode:gc.alloc.rate.norm   thrpt    5      1656.001 ±      0.001    B/op
SmallMessageBenchmark.decode                          thrpt    5  14620145.610 ±  66617.609   ops/s
SmallMessageBenchmark.decode:gc.alloc.rate.norm       thrpt    5       560.000 ±      0.001    B/op
SmallMessageBenchmark.protoDecode                     thrpt    5  14587629.913 ± 293038.140   ops/s
SmallMessageBenchmark.protoDecode:gc.alloc.rate.norm  thrpt    5       384.000 ±      0.001    B/op

feat/jakarta-validation
ConformanceBenchmark.decode                           thrpt    5   4675723.948 ± 117493.972   ops/s
ConformanceBenchmark.decode:gc.alloc.rate.norm        thrpt    5      1624.000 ±      0.001    B/op
ConformanceBenchmark.protoDecode                      thrpt    5   2605956.835 ±  63364.119   ops/s
ConformanceBenchmark.protoDecode:gc.alloc.rate.norm   thrpt    5      1656.001 ±      0.001    B/op
SmallMessageBenchmark.decode                          thrpt    5  14624039.677 ±  41180.409   ops/s
SmallMessageBenchmark.decode:gc.alloc.rate.norm       thrpt    5       560.000 ±      0.001    B/op
SmallMessageBenchmark.protoDecode                     thrpt    5  14062034.801 ± 173743.762   ops/s
SmallMessageBenchmark.protoDecode:gc.alloc.rate.norm  thrpt    5       384.000 ±      0.001    B/op
```

## Violating input: linear in the bad input, report bounded

`ViolationBenchmark`: a repeated UUID field with ten good elements and `bad` unparseable ones (~14 bytes of input each), plus a required timestamp. The exception reports at most 100 violations; past that, violations are only counted and nothing is built for them.

First cut (every carrier exception captured a stack trace and built its message eagerly):

```
ViolationBenchmark.decode                         0  thrpt    5  1336308.634 ± 15185.125   ops/s
ViolationBenchmark.decode:gc.alloc.rate.norm      0  thrpt    5     1600.003 ±     0.001    B/op
ViolationBenchmark.decode                         1  thrpt    5   405414.766 ±  7454.968   ops/s
ViolationBenchmark.decode:gc.alloc.rate.norm      1  thrpt    5     6840.009 ±     0.001    B/op
ViolationBenchmark.decode                        10  thrpt    5    71660.522 ±   261.981   ops/s
ViolationBenchmark.decode:gc.alloc.rate.norm     10  thrpt    5    40528.049 ±     0.001    B/op
ViolationBenchmark.decode                      1000  thrpt    5      834.508 ±    16.644   ops/s
ViolationBenchmark.decode:gc.alloc.rate.norm   1000  thrpt    5  3163590.073 ±    15.955    B/op
```

After `RecordViolationException` dropped its stack trace, built its message on demand, and the collector stopped building violations past the cap:

```
ViolationBenchmark.decode                         0  thrpt    5  1396584.032 ± 19813.358   ops/s
ViolationBenchmark.decode:gc.alloc.rate.norm      0  thrpt    5     1600.003 ±     0.001    B/op
ViolationBenchmark.decode                         1  thrpt    5   690125.902 ±  7029.581   ops/s
ViolationBenchmark.decode:gc.alloc.rate.norm      1  thrpt    5     4416.005 ±     0.001    B/op
ViolationBenchmark.decode                        10  thrpt    5   122847.808 ±   693.952   ops/s
ViolationBenchmark.decode:gc.alloc.rate.norm     10  thrpt    5    21976.029 ±     0.001    B/op
ViolationBenchmark.decode                      1000  thrpt    5     1495.694 ±    23.010   ops/s
ViolationBenchmark.decode:gc.alloc.rate.norm   1000  thrpt    5  1760250.354 ±     0.039    B/op
```

About 0.67 µs and 1.7 KB per bad element. Most of what remains is the format's own parse failure: `UUID.fromString` throws an `IllegalArgumentException` with a full stack trace, which recordbuf cannot avoid for an arbitrary `Format`.

## Decision: wire field paths ship unconditionally

The plan left wire-decode field paths optional, to be cut if they cost the valid path. They do not:
a path is built only when a violation is recorded (the field name is a constant in the generated
arm, the list index is the list size at the failure), so there is no opt-in switch. The collector's
cap, `ViolationCollector.MAX_VIOLATIONS = 100`, stays at the plan's starting value: past it a bad
element costs only its parse failure.
