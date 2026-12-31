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
package org.drools.base.reteoo.sequencing.steps;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.Sequence;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.SequencerMemory;

public class SequenceStep extends AbstractStep {
    private final Sequence childSequence;

    public SequenceStep(Sequence childSequence, StepFailureHandler failureHandler) {
        super(failureHandler);
        this.childSequence = childSequence;
    }

    public Sequence getChildSequence() {
        return childSequence;
    }

    public void activate(SequenceMemory parent, ValueResolver valueResolver) {
        SequencerMemory sequencerMemory = parent.getSequencerMemory();
        SequenceMemory child = sequencerMemory.getOrCreateSequenceMemory(childSequence, sequencerMemory.getData());
        // Push before start: the child's first step can complete at once, and Sequence.complete decides by stack depth.
        sequencerMemory.pushSequence(child);
        childSequence.start(child, valueResolver);
    }

    public void deactivate(SequenceMemory parent, ValueResolver valueResolver) {
        SequencerMemory sequencerMemory = parent.getSequencerMemory();
        // A child that completed was popped by Sequence.complete before the parent's next: popping again would remove the parent.
        if (sequencerMemory.getCurrentSequence() != parent) {
            // Abort before pop: the abort walks down through the child's own SequenceStep, which pops a grandchild first.
            childSequence.abort(sequencerMemory.getSequenceMemory(childSequence), valueResolver);
            sequencerMemory.popSequence();
        }
    }
}
