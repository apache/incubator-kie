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

# Sequencing: lifecycle of a sequence

The state of a sequence for one left tuple is the `int step` of its `SequenceMemory`, read
against the number of steps of the sequence, `steps.length`. There are two states:

| State | Encoding | Reached by |
|---|---|---|
| ACTIVE | `0 <= step < steps.length` | start; next to a further step; a loop pass or a veto restart back to step 0 |
| FINISHED | `step == steps.length` | completion, and every abort: failure (with the default failure handler), stop, left-tuple delete or update |

`SequenceMemory.isFinished()` is the test for FINISHED. It does not tell a completed sequence
from an aborted one. A session reset discards the memories without an abort.

## Transitions

| Transition | Performed by |
|---|---|
| Start | `Sequence.start`, then `controller.start` |
| Next step | `DefaultController.next` |
| Loop pass | `LoopController.end` |
| Veto restart | `DefaultController.restart` |
| Completion | `Sequence.complete` |
| Failure | `Sequence.fail`, then the current step's failure handler, whose default calls `Sequencer.stop` |
| Abort | `Sequence.abort`, reached from `Sequencer.stop` and `SequenceStep.deactivate` |

## Where `isFinished()` is true and the sequence is still running

In two places the step reads `steps.length` although the sequence is on the stack and has
neither completed nor been aborted. Only code called from a callback can see either:

- **At the end of a pass**, while `onEnd` and a loop predicate run. `DefaultController.next` has
  advanced past the last step, and the sequence then completes or begins its next pass. The
  whole-sequence deadline, if there is one, is still armed.
- **When a sequence starts again**, while `onStart` runs. The memory is reused after a left-tuple
  update, and when a parent activates the same child again, so it still holds the
  `steps.length` of the run before. `controller.start` sets the step to 0 after `onStart`
  returns. On a first start `onStart` reads step 0, and in a veto restart it reads the step
  the veto arrived in.
