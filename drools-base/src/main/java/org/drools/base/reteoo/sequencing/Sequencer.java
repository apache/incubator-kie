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
package org.drools.base.reteoo.sequencing;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.steps.SequenceStep;
import org.drools.base.reteoo.sequencing.steps.Step;

import java.util.ArrayList;
import java.util.List;

public class Sequencer {

    private final Sequence     sequence;

    private final Sequence[] sequences;

    public Sequencer(Sequence sequence) {
        if (sequence.getOutputSlot() >= 0) {
            throw new IllegalArgumentException("The root sequence cannot have an output slot; got " + sequence.getOutputSlot());
        }
        this.sequence = sequence;
        this.sequences = populateSequences(sequence, new ArrayList<>()).stream().toArray(Sequence[]::new);
        for (int i = 0; i < sequences.length; i++) {
            for (int j = 0; j < i; j++) {
                if (sequences[j] == sequences[i]) {
                    throw new IllegalArgumentException("Sequence " + sequences[i].getSequenceIndex() + " appears more than once in the sequence tree");
                }
            }
        }
        boolean[] seen = new boolean[sequences.length];
        for (Sequence s : sequences) {
            int k = s.getSequenceIndex();
            if (k < 0 || k >= seen.length || seen[k]) {
                throw new IllegalArgumentException("Sequence indexes of a node must be 0.." + (seen.length - 1) + ", each once; got " + k);
            }
            seen[k] = true;
        }
        if (sequences[0].getSequenceIndex() != 0) {
            throw new IllegalArgumentException("The root sequence must have index 0; got " + sequences[0].getSequenceIndex());
        }
        // The slot list is shared by the node: an output slot below the filter count would overwrite a filter's fact handle.
        int filterCount = sequence.getFilters() == null ? 0 : sequence.getFilters().length;
        for (int i = 0; i < sequences.length; i++) {
            int slot = sequences[i].getOutputSlot();
            if (slot != -1) {
                if (slot < filterCount) {
                    throw new IllegalArgumentException("Sequence " + sequences[i].getSequenceIndex() + " has output slot " + slot +
                                                       ", which is not -1 and is below the node's filter count " + filterCount);
                }
                for (int j = 0; j < i; j++) {
                    if (sequences[j].getOutputSlot() == slot) {
                        throw new IllegalArgumentException("Sequences " + sequences[j].getSequenceIndex() + " and " +
                                                           sequences[i].getSequenceIndex() + " share output slot " + slot);
                    }
                }
            }
        }
    }

    public static List<Sequence> populateSequences(Sequence sequence, List<Sequence> list) {
        list.add(sequence);
        for (Step step : sequence.getSteps()) {
            if (step instanceof SequenceStep) {
                populateSequences(((SequenceStep) step).getChildSequence(), list);
            }
        }
        return list;
    }

    public Sequence[] getSequences() {
        return sequences;
    }

    public void start(SequencerMemory sequencerMemory, ValueResolver valueResolver) {
        SequenceMemory root = sequencerMemory.getOrCreateSequenceMemory(sequence, sequencerMemory.getData());
        sequencerMemory.pushSequence(root);
        sequence.start(root, valueResolver);
    }

    public void stop(SequencerMemory sequencerMemory, ValueResolver valueResolver) {
        SequenceMemory root = sequencerMemory.getSequenceMemory(sequence);
        if (root != null) {
            sequence.abort(root, valueResolver);
        }
        sequencerMemory.clearStack();
    }

    public Sequence getSequence() {
        return sequence;
    }


}
