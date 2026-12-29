<!--
  Licensed to the Apache Software Foundation (ASF) under one
  or more contributor license agreements.  See the NOTICE file
  distributed with this work for additional information
  regarding copyright ownership.  The ASF licenses this file
  to you under the Apache License, Version 2.0 (the
  "License"); you may not use this file except in compliance
  with the License.  You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

  Unless required by applicable law or agreed to in writing,
  software distributed under the License is distributed on an
  "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
  KIND, either express or implied.  See the License for the
  specific language governing permissions and limitations
  under the License.
  -->

# Sequencing: call sites and inlining record

HotSpot profiles a call by its bytecode position, not by the object that owns the field it
calls through. A call that every gate, adapter, counter or sequence executes is one site,
and it sees the receiver classes of all of them. With `TypeProfileWidth` 2, a site that has
seen three or more classes is compiled as a virtual or interface call and is not inlined.
A hot callee over 325 bytecodes (`FreqInlineSize`) is not inlined either, and
`MaxInlineLevel` is 15.

Adding a `SignalProcessor` subtype, a `Step`, a controller, a `PropagationTimer`, a
constraint class or a gate function is a change to the table below.

## Inlining record

Recorded on JDK 21.0.12 (HotSpot, Apple M2), with:

```
bash sequencing-review-bench/run.sh signalThroughput -f 1 -jvmArgsAppend "-XX:+UnlockDiagnosticVMOptions -XX:+PrintInlining"
```

`signalThroughput` is three steps of one pattern each, built with the DSL: every gate is an
`AND` leaf whose output is `TerminatingSignalProcessor`, the controller is
`DefaultController`, and each event ends a step. It has no counter and no composite step,
so `ConditionalSignalCounter.consume` and `LogicGateOutputSignalProcessor.consume` do not
occur in the output at all.

The global `-XX:+PrintInlining` log interleaves the output of the compiler threads, so a
line can sit under a tree it does not belong to. The figures below come from one tree
whose lines are contiguous: the C2 compilation whose root is
`SequenceNode$AlphaAdapter::assertObject` (its call of `DynamicFilter::assertObject` is at
bytecode 103 of that method, as the first line shows). Depth is the level below that root
as `PrintInlining` indents it. Plan 6.10's hand count numbers `AlphaAdapter.assertObject` 1,
so its depth is one more, except at `LogicGate.consume` and `onMatched`, where it is two
more: the Plan counts the optional counter as a level of its own (`LogicGate.consume` is its
5, here 3), and merges `onMatched → propagate` into one level (its 6; here `onMatched` 4 and
`propagate` 5).

| Method (Plan 6.15 list) | Inlined | Depth | Line of the output |
|---|---|---|---|
| `AlphaAdapter.assertObject` | root of its own compilation; inlined at depth 3 of a compilation rooted above `ObjectTypeNode::propagateAssert`; not inlined in another | 0 | none: a root has no line of its own. The two `@ 7` lines are the other compilations, the depth-3 inlining and the refusal: `@ 7   org.drools.core.reteoo.SequenceNode$AlphaAdapter::assertObject (168 bytes)   inline (hot)` and `@ 7   org.drools.core.reteoo.SequenceNode$AlphaAdapter::assertObject (168 bytes)   already compiled into a big method` |
| `DynamicFilter.assertObject` | yes | 1 | `@ 103   org.drools.base.reteoo.DynamicFilter::assertObject (88 bytes)   inline (hot)` |
| `SignalAdapter.receive` | yes | 2 | `@ 68   org.drools.base.reteoo.SignalAdapter::receive (44 bytes)   inline (hot)` |
| `ConditionalSignalCounter.consume` | not on this benchmark's path | — | no line |
| `LogicGate.consume` | yes | 3 | `@ 40   org.drools.base.reteoo.sequencing.signalprocessors.LogicGate::consume (58 bytes)   inline (hot)` |
| `LogicGateOutputSignalProcessor.consume` | not on this benchmark's path | — | no line |
| `TerminatingSignalProcessor.consume` | yes | 6 | `@ 12   org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor::consume (10 bytes)   inline (hot)` |
| `Sequence.next` | yes | 7 | `@ 6   org.drools.base.reteoo.sequencing.Sequence::next (12 bytes)   inline (hot)` |
| `DefaultController.next` | yes | 8 | `@ 6   org.drools.base.reteoo.sequencing.Sequence$DefaultController::next (107 bytes)   inline (hot)` |

The levels between and below, in the same tree: `LogicGate::matches` 4 and
`LogicGate::onMatched` 4 (both under `consume`), `LogicGate::propagate` 5,
`LogicGate::resetPrior` 6, `LogicCircuitStep::deactivate` and `::activate` 9,
`LogicGate::deactivate` and `::activate` 10, `SignalAdapter::deactivate` and `::activate`
12, `DynamicFilter::removeSignalAdapter` and `::addSignalAdapter` 13. Apart from the
`AlphaAdapter::assertObject` line above, C2 refused no method of the path anywhere in the output. The gate function is not a call: the only line
naming it is `@ 150  org/drools/base/reteoo/sequencing/signalprocessors/LogicCircuit$LongBiPredicate::test (not loaded)   not inlineable`,
the `CUSTOM` branch of `LogicGate::matches` (bytecode 150), whose interface is never loaded
because the DSL builds only op gates; there is no `LongBiPredicate::test … virtual call`.

Depth does bind, on the completion path below the sequencing code: under
`SequencerMemoryImpl::match` (depth 11), the rule-firing calls of `drools-core` reach the
limit, for example `@ 6   org.drools.core.reteoo.RuleTerminalNodeLeftTuple::setSink (78 bytes)   inlining too deep`.

The receiver profiles of the shared sites in this run, each from the same tree, have one
class each: `LambdaConstraint` at the constraint, `LogicGate` at the adapter's output,
`TerminatingSignalProcessor` at the gate's output, `DefaultController` at
`controller.next`, `LogicCircuitStep` at the step calls.

## Call-site table

"Receiver classes" are every production class that can reach the site through the API,
and the classes that exist only in tests or benchmarks, named as such; "DSL builds" is what
`KiePackagesBuilder` builds. "Today" means a rule base built with the DSL.

| Call site | Receiver classes | DSL builds | JIT behaviour | Action |
|---|---|---|---|---|
| `constraint.isAllowed` in `DynamicFilter.assertObject`; `betaConstraint.isAllowedLeft` in `assertObjectBeta` | one per constraint class in the rule base (`LambdaConstraint`, `CombinedConstraint`, …) | `LambdaConstraint`; `TrueConstraint` for a pattern with no `expr`; `CombinedConstraint` for a pattern of several (`PhreakNodeFactory`) | megamorphic as soon as three constraint classes are used | accept: the constraint varies (an index is future work, Plan 6.13 Tier 2) |
| `output.consume(long, …)` in `SignalAdapter.receive` | `LogicGate`, `ConditionalSignalCounter`; tests: `CountingGate` (two classes) | `LogicGate` (counters from 4.6c) | monomorphic or bimorphic: inlined | none |
| gate function in `LogicGate.matches` | a `switch` on the final `op` (Plan 6.20); `predicate.test` for a `CUSTOM` gate only: one class per `LongBiPredicate` (the method references `Gates::and` … `::nand` in tests and benchmarks) | op gates only, no `CUSTOM` | the switch is not a call; `predicate.test` megamorphic with three or more classes, `CUSTOM` gates only | none (6.20 done) |
| `output.consume(memory, …)` in `LogicGate.propagate` | `LogicGateOutputSignalProcessor`, `TerminatingSignalProcessor`, `VetoSignalProcessor`, `ConditionalSignalCounter`; tests: `TaskOutput` (two classes), `RecordingOutput`, one anonymous class; benchmarks: `CountingSink`, `PlanSwitchOutput`, `FastPathOutput` | the first three | megamorphic in a rule base with composites and absence | accept: runs only when a gate matches |
| `controller.next` in `Sequence.next` | `SequenceController` has two direct implementors, `DefaultController` and `CompositeController`; the receiver classes are `DefaultController`, `LoopController`, `TimeoutController` (both inherit the final `DefaultController.next`) and `CompositeController` | `DefaultController`, `TimeoutController` | monomorphic or bimorphic today; megamorphic with three controller classes, and `DefaultController.next` is then inlined for no sequence | accept: per step transition; `CompositeController extends DefaultController` if a benchmark with mixed controllers shows the cost (Plan 6.10, "Controllers") |
| `steps[i].deactivate` / `activate` in `DefaultController.next` (`start` and `restart` have their own sites, with the same receivers) | `LogicCircuitStep`, `SequenceStep`, `ActionStep`, `AggregatorStep` | `LogicCircuitStep` (the others from 4.6a, 4.6d, 4.6e) | monomorphic today; megamorphic with three step classes | accept: per step transition |
| `constraint.test` in `ConditionalSignalCounter.count` | one per `LongPredicate` class of the counters in the rule base | none (counters from 4.6c) | megamorphic with three predicate classes | accept: counters only |
| `output.consume(long, …)` in `ConditionalSignalCounter.consume(long, …)` (input counter) | `LogicGate` | none | monomorphic | none: counters only, and only when the counter becomes matched |
| `output.consume(memory, …)` in `ConditionalSignalCounter.consume(memory, …)` (output counter) | as `LogicGate.propagate`'s output | none | as `LogicGate.propagate`'s output | accept: counters only |
| `propagationTimer.matched` and `holdsMatch` in `LogicGate.onMatched`; `activated` in `activate`; `failed` in `deactivate` | `TimeoutTimer`, `DelayFromActivatedTimer`, `DelayFromMatchTimer` | `TimeoutTimer` | monomorphic today; megamorphic with all three timers | accept: timed gates only |
