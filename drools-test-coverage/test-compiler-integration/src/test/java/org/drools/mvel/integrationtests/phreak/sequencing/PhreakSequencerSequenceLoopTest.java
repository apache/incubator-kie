/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.drools.mvel.integrationtests.phreak.sequencing;

import org.drools.base.rule.Pattern;
import org.drools.core.common.InternalFactHandle;
import org.drools.base.reteoo.sequencing.signalprocessors.Gates;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicCircuit;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate.DelayFromMatchTimer;
import org.drools.base.reteoo.sequencing.signalprocessors.VetoSignalProcessor;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.LoopController;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.steps.Step;
import org.drools.base.reteoo.sequencing.signalprocessors.TerminatingSignalProcessor;
import org.drools.core.time.impl.DurationTimer;
import org.drools.core.time.impl.PseudoClockScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

public class PhreakSequencerSequenceLoopTest extends AbstractPhreakSequencerSubsequenceTest {

    @BeforeEach
    public void setup() {
        initKBaseWithEmptyRule();

        LogicGate gate1 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),0,
                                        new int[] {0}, // B
                                        new int[] {0}, //
                                        0);
        gate1.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit1 = new LogicCircuit(gate1);

        LogicGate gate2 = new LogicGate((inputMask, sourceMask) -> Gates.and(inputMask, sourceMask),1,
                                        new int[] {1}, // C
                                        new int[] {1}, //
                                        0);
        gate2.setOutput(TerminatingSignalProcessor.get());
        LogicCircuit circuit2 = new LogicCircuit(gate2);

        seq0 = new Sequence(0, Step.of(circuit1), Step.of(circuit2));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern, epattern});
    }

    @Test
    public void testSequenceLoopConstraint() {
        seq0.setController(new LoopController(m -> m.getCount() < 2));
        rule.addSequence(seq0);
        kbase.addPackage(pkg);

        createSession();

        assertThat(sequencerMemory.getSequenceMemory(seq0).getCount()).isEqualTo(0);
        InternalFactHandle fhB0 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(sequencerMemory.getSequenceMemory(seq0).getCount()).isEqualTo(0);
        InternalFactHandle fhC0 = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        assertThat(sequencerMemory.getSequenceMemory(seq0).getCount()).isEqualTo(1);

        InternalFactHandle fhB1 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(sequencerMemory.getSequenceMemory(seq0).getCount()).isEqualTo(1);
        InternalFactHandle fhC1 = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        assertThat(sequencerMemory.getSequenceMemory(seq0).getCount()).isEqualTo(2);

        InternalFactHandle fhB2 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        assertThat(sequencerMemory.getSequenceMemory(seq0).getCount()).isEqualTo(2);
        InternalFactHandle fhC2 = (InternalFactHandle) session.insert(new CEvent(0, "c"));
        assertThat(sequencerMemory.getSequenceMemory(seq0).getCount()).isEqualTo(3);

        // Sequence is ended, so this does nothing
        InternalFactHandle fhB4 = (InternalFactHandle) session.insert(new BEvent(0, "b"));
        InternalFactHandle fhC4 = (InternalFactHandle) session.insert(new CEvent(0, "c"));

        assertThat(sequencerMemory.getSequenceMemory(seq0).getCount()).isEqualTo(3);
        assertThat(getCurrentStep(sequencerMemory)).isEqualTo(-1); // terminated
    }

    // ---- Plan 3.3: the loop as specified. Two steps, B then C, unless a test says otherwise. ----

    private void installLoop(int bound) {
        seq0.setController(new LoopController(m -> m.getCount() < bound));
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
    }

    private int passBAndC() {
        session.insert(new BEvent(0, "b"));
        session.insert(new CEvent(0, "c"));
        return session.fireAllRules();
    }

    @ParameterizedTest(name = "getCount() < {0} makes {1} passes")
    @CsvSource({"2, 3", "3, 4"})
    public void rootLoopMakesOnePassMoreThanItsBoundAndFiresTheRuleOnceAfterTheLastPass(int bound, int passes) {
        installLoop(bound);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        for (int pass = 1; pass < passes; pass++) {
            assertThat(passBAndC()).as("rule fired after pass %d", pass).isZero();
            assertThat(memory.getStep()).as("back on step 0 after pass %d", pass).isZero();
            assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);
        }
        assertThat(passBAndC()).as("rule fired after the last pass").isEqualTo(1);
        assertThat(memory.getCount()).isEqualTo(passes);
        assertThat(memory.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(sequencerMemory.getStackDepth()).as("a completed root stays on the stack").isEqualTo(1);

        assertThat(passBAndC()).as("nothing more after the loop ended").isZero();
        assertThat(memory.getCount()).isEqualTo(passes);
    }

    @Test
    public void predicateSeesThePassesEndedBeforeTheOneThatHasJustEndedAndTheCountDuringPassKIsKMinusOne() {
        List<Integer> seenByPredicate = new ArrayList<>();
        seq0.setController(new LoopController(m -> {
            seenByPredicate.add(m.getCount());
            return m.getCount() < 2;
        }));
        rule.addSequence(seq0);
        kbase.addPackage(pkg);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        for (int pass = 1; pass <= 3; pass++) {
            assertThat(memory.getCount()).as("pass %d, step 0", pass).isEqualTo(pass - 1);
            session.insert(new BEvent(0, "b"));
            assertThat(memory.getStep()).isEqualTo(1);
            assertThat(memory.getCount()).as("pass %d, step 1", pass).isEqualTo(pass - 1);
            session.insert(new CEvent(0, "c"));
        }

        assertThat(seenByPredicate).containsExactly(0, 1, 2);
        assertThat(memory.getCount()).as("after the loop ended: the number of passes made").isEqualTo(3);
        assertThat(session.fireAllRules()).isEqualTo(1);
    }

    @Test
    public void loopRestartedByAnUpdateOfTheDrivingFactCountsFromZeroAndMakesItsThreePassesAgain() {
        installLoop(2);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        passBAndC();
        passBAndC();
        assertThat(passBAndC()).isEqualTo(1);
        assertThat(memory.getCount()).isEqualTo(3);

        session.update(fhA0, fhA0.getObject());
        session.fireAllRules();

        assertThat(sequencerMemory.getSequenceMemory(seq0)).isSameAs(memory);
        assertThat(memory.getCount()).as("Sequence.start resets the count").isZero();
        assertThat(memory.getStep()).isZero();
        assertThat(passBAndC()).isZero();
        assertThat(passBAndC()).isZero();
        assertThat(passBAndC()).as("three passes again, not one").isEqualTo(1);
        assertThat(memory.getCount()).isEqualTo(3);
    }

    @Test
    public void vetoDuringPassTwoOfAThreePassLoopDiscardsTheAttemptAndTheRuleFiresAfterThreeFurtherPasses() {
        // Step 1 also holds a veto gate on D (filter 2, adapter 2): a D event while step 1 waits restarts the attempt.
        LogicGate bGate = new LogicGate(Gates::and, 0, new int[]{0}, new int[]{0}, 0);
        bGate.setOutput(TerminatingSignalProcessor.get());
        LogicGate cGate = new LogicGate(Gates::and, 1, new int[]{1}, new int[]{1}, 0);
        cGate.setOutput(TerminatingSignalProcessor.get());
        LogicGate vetoGate = new LogicGate(Gates::and, 2, new int[]{2}, new int[]{2}, 0);
        vetoGate.setOutput(VetoSignalProcessor.get());
        seq0 = new Sequence(0, Step.of(new LogicCircuit(bGate)), Step.of(new LogicCircuit(cGate, vetoGate)));
        seq0.setFilters(new Pattern[]{bpattern, cpattern, dpattern});
        installLoop(2);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);

        assertThat(passBAndC()).isZero();
        session.insert(new BEvent(0, "b"));
        assertThat(memory.getCount()).as("in pass two").isEqualTo(1);
        assertThat(memory.getStep()).isEqualTo(1);
        assertThat(sequencerMemory.getData().getOrNull(0)).isNotNull();

        session.insert(new DEvent(0, "d"));

        assertThat(memory.getCount()).as("the passes of the vetoed attempt are discarded").isZero();
        assertThat(memory.getStep()).isZero();
        assertThat(sequencerMemory.getData().getOrNull(0)).as("the vetoed pass's B is cleared").isNull();
        assertThat(sequencerMemory.getStackDepth()).isEqualTo(1);

        assertThat(passBAndC()).as("first pass of the new attempt").isZero();
        assertThat(passBAndC()).as("second pass: it would have been the third of the vetoed attempt").isZero();
        assertThat(passBAndC()).as("third pass of the new attempt").isEqualTo(1);
        assertThat(memory.getCount()).isEqualTo(3);
    }

    @Test
    public void loopingStepWithADelayFromMatchTimerReleasesEachPassAtItsOwnDelay() {
        // One step: the B gate holds its match for 1000 ms before the step ends; three passes.
        LogicGate bGate = new LogicGate(Gates::and, 0, new int[]{0}, new int[]{0}, 0);
        bGate.setPropagationTimer(new DelayFromMatchTimer(new DurationTimer(1000)));
        bGate.setOutput(TerminatingSignalProcessor.get());
        seq0 = new Sequence(0, Step.of(new LogicCircuit(bGate)));
        seq0.setFilters(new Pattern[]{bpattern});
        installLoop(2);
        createSession();
        SequenceMemory memory = sequencerMemory.getSequenceMemory(seq0);
        PseudoClockScheduler pseudo = (PseudoClockScheduler) session.getTimerService();

        for (int pass = 1; pass <= 3; pass++) {
            assertThat(pseudo.getTimeToNextJob()).as("pass %d: nothing scheduled before its match", pass).isEqualTo(-1);
            pseudo.advanceTime(300, TimeUnit.MILLISECONDS);
            session.insert(new BEvent(0, "b"));
            assertThat(pseudo.getTimeToNextJob()).as("pass %d: delay from its own match", pass).isEqualTo(1000);

            pseudo.advanceTime(999, TimeUnit.MILLISECONDS);
            assertThat(session.fireAllRules()).isZero();
            assertThat(memory.getCount()).as("pass %d still held", pass).isEqualTo(pass - 1);
            assertThat(memory.getStep()).isZero();

            pseudo.advanceTime(1, TimeUnit.MILLISECONDS);
            assertThat(session.fireAllRules()).as("rule fired when pass %d was released", pass).isEqualTo(pass == 3 ? 1 : 0);
            assertThat(memory.getCount()).as("pass %d released", pass).isEqualTo(pass);
        }
        assertThat(memory.getStep()).isEqualTo(seq0.getSteps().length);
        assertThat(pseudo.getTimeToNextJob()).isEqualTo(-1);
    }
}
