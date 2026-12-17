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
package org.drools.base.reteoo.sequencing.signalprocessors;

import java.util.function.LongPredicate;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.Sequence.FailureCause;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;

public class ConditionalSignalCounter extends SignalProcessor {
    public static final LongPredicate ANY = c -> true;

    private final int counterIndex;

    private final long matchedBit;

    private final LongPredicate constraint;

    // not final: an input counter's output is its gate, and the gate holds the counter (Plan 6.11)
    private SignalProcessor output;

    public ConditionalSignalCounter(int counterIndex, long matchedBit, LongPredicate constraint) {
        this.counterIndex = counterIndex;
        this.matchedBit   = matchedBit;
        this.constraint   = constraint;
    }

    public static LongPredicate atLeast(long n) {
        return c -> c >= n;
    }

    public static LongPredicate exactly(long n) {
        return c -> c == n;
    }

    public final int getCounterIndex() {
        return counterIndex;
    }

    public final long getMatchedBit() {
        return matchedBit;
    }

    public SignalProcessor getOutput() {
        return output;
    }

    public void setOutput(SignalProcessor output) {
        this.output = output;
    }

    @Override
    public boolean isVetoInput() {
        return output.isVetoInput();
    }

    @Override
    public void consume(long signalBitMask, SequenceMemory memory, ValueResolver valueResolver) {
        int r = count(memory);
        if (r == 1) {
            output.consume(signalBitMask, memory, valueResolver);
        } else if (r == 2) {
            memory.getSequence().fail(memory, FailureCause.COUNTER, this, valueResolver);
        }
    }

    @Override
    public void consume(SequenceMemory memory, ValueResolver valueResolver) {
        int r = count(memory);
        if (r == 1) {
            output.consume(memory, valueResolver);
        } else if (r == 2) {
            memory.getSequence().fail(memory, FailureCause.COUNTER, this, valueResolver);
        }
    }

    private int count(SequenceMemory memory) {
        long newCount = ++memory.getCounterMemories()[counterIndex];
        boolean matched = constraint.test(newCount);
        boolean wasMatched = memory.isCounterMatched(this);
        if (matched == wasMatched) {
            return 0;
        }
        memory.setCounterMatched(this, matched);
        return matched ? 1 : 2;
    }

    @Override
    protected void reset(SequenceMemory memory, ValueResolver valueResolver) {
        memory.resetCounterMemory(this);
    }
}
