/*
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
package org.drools.core.reteoo.sequencing;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.DynamicFilter;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequencer;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.core.common.ReteEvaluator;
import org.drools.core.common.TupleSetsImpl;
import org.drools.core.reteoo.LeftTupleSink;
import org.drools.core.reteoo.PathMemory;
import org.drools.core.reteoo.SegmentMemory;
import org.drools.core.reteoo.SequenceNode.SequenceNodeMemory;
import org.drools.base.reteoo.SignalAdapter;
import org.drools.core.reteoo.TupleFactory;
import org.drools.core.reteoo.TupleImpl;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.ConditionalSignalCounter;
import org.drools.base.reteoo.sequencing.signalprocessors.LogicGate;
import org.drools.base.util.CircularArrayList;

import java.util.Arrays;


/** Not thread-safe: one per left tuple, confined to the thread that evaluates the session. */
public class SequencerMemoryImpl implements SequencerMemory {

    private final TupleImpl lt;

    private final CircularArrayList<Object> events;

    private final SequenceMemory[] sequenceMemories;

    private final LeftTupleSink sink;

    private final Sequencer sequencer;

    private final SequenceNodeMemory nodeMemory;

    private final SequenceMemory[] stack;

    private int depth;

    private final int nodeMemoryGeneration;

    public SequencerMemoryImpl(Sequencer sequencer, TupleImpl lt, LeftTupleSink sink, SequenceNodeMemory nodeMemory) {
        this.sequencer        = sequencer;
        this.lt               = lt;
        // CircularArrayList indexes with a mask: an output slot at or beyond its capacity would alias a filter's slot.
        int slots = Math.max(sequencer.getSequence().getFilters().length, 4);
        for (Sequence sequence : sequencer.getSequences()) {
            slots = Math.max(slots, sequence.getOutputSlot() + 1);
        }
        this.events           = new CircularArrayList<>(Object.class, slots);
        this.sink             = sink;
        this.sequenceMemories = new SequenceMemory[sequencer.getSequences().length];
        this.stack            = new SequenceMemory[sequencer.getSequences().length];
        this.nodeMemory = nodeMemory;
        this.nodeMemoryGeneration = nodeMemory.getGeneration();
    }

    @Override
    public boolean isValid() {
        return nodeMemoryGeneration == nodeMemory.getGeneration();
    }

    @Override
    public TupleImpl getLeftTuple() {
        return lt;
    }

    @Override
    public CircularArrayList<Object> getData() {
        return events;
    }

    @Override
    public Sequencer getSequencer() {
        return sequencer;
    }

    @Override
    public void pushSequence(SequenceMemory sequenceMemory) {
        stack[depth++] = sequenceMemory;
    }

    @Override
    public SequenceMemory popSequence() {
        SequenceMemory sequenceMemory = stack[--depth];
        stack[depth] = null;
        return sequenceMemory;
    }

    @Override
    public SequenceMemory getCurrentSequence() {
        return depth == 0 ? null : stack[depth - 1];
    }

    @Override
    public int getStackDepth() {
        return depth;
    }

    @Override
    public void clearStack() {
        Arrays.fill(stack, 0, depth, null);
        depth = 0;
    }

    @Override
    public SequenceMemory getParentSequence(SequenceMemory child) {
        for (int i = depth - 1; i > 0; i--) {
            if (stack[i] == child) {
                return stack[i - 1];
            }
        }
        return null;
    }

    public SequenceMemory getOrCreateSequenceMemory(Sequence sequence, CircularArrayList<Object> newData) {
        SequenceMemory sequenceMemory = sequenceMemories[sequence.getSequenceIndex()];
        if (sequenceMemory == null) {

            int signalAdapters = 0;
            int counters = 0;

            for (LogicGate gate : sequence.getGates()) {
                signalAdapters = signalAdapters + gate.getSignalAdapterIndexes().length;
                for (ConditionalSignalCounter counter : gate.getInputCounters()) {
                    if (counter != null) {
                        counters++;
                    }
                }
                if (gate.getOutput() instanceof ConditionalSignalCounter) {
                    counters++;
                }
            }

            long[] gateMemory    = new long[sequence.getGates().length];

            sequenceMemory  = new SequenceMemory(this, sequence, newData,
                                                  new SignalAdapter[signalAdapters], gateMemory,
                                                  counters == 0 ? null : new long[counters]);

            sequenceMemories[sequence.getSequenceIndex()] = sequenceMemory;
        }

        return sequenceMemory;
    }

    @Override
    public SequenceMemory getSequenceMemory(Sequence sequence) {
        SequenceMemory sequenceMemory = sequenceMemories[sequence.getSequenceIndex()];
        return sequenceMemory;
    }


    @Override
    public void match(ValueResolver valueResolver) {
        boolean wasEmpty = nodeMemory.getStagedChildTuples().isEmpty();
        TupleImpl child = TupleFactory.createLeftTuple(lt, sink, lt.getPropagationContext(), true);
        nodeMemory.getStagedChildTuples().addInsert(child);

        long          nodePosMaskBit = nodeMemory.getNodePosMaskBit();
        SegmentMemory smem           = nodeMemory.getSegmentMemory();

        if (wasEmpty) {
            smem.notifyRuleLinkSegment(nodePosMaskBit);
        } else {
            smem.linkSegmentWithoutRuleNotify(nodePosMaskBit);
        }

        ReteEvaluator reteEvaluator = (ReteEvaluator) valueResolver;
        PathMemory pmem = smem.getPathMemories().get(0);
        reteEvaluator.getRuleNetworkEvaluator().forceFlushLeftTuple(pmem, smem, new TupleSetsImpl());
        reteEvaluator.getRuleNetworkEvaluator().forceFlushWhenSubnetwork(pmem);
    }

    @Override
    public DynamicFilter getActiveDynamicFilter(int filterIndex) {
        return nodeMemory.getActiveDynamicFilter(filterIndex);
    }

    @Override
    public long getRegistrationStamp() {
        return nodeMemory.nextRegistrationStamp();
    }
}
