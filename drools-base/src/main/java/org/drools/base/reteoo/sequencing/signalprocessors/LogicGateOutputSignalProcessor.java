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

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;

public class LogicGateOutputSignalProcessor extends SignalProcessor {
    private final int           count;
    private final LogicGate     gate1;
    private final int           index1;
    private final long          mask1;
    private final LogicGate     gate2;
    private final int           index2;
    private final long          mask2;
    private final LogicGate     gate3;
    private final int           index3;
    private final long          mask3;
    private final LogicGate     gate4;
    private final int           index4;
    private final long          mask4;
    private final SignalIndex[] signalIndexes;

    public LogicGateOutputSignalProcessor(SignalIndex... signalIndexes) {
        this.signalIndexes = signalIndexes;
        this.count         = signalIndexes.length;
        this.gate1  = count > 0 ? signalIndexes[0].getGate()     : null;
        this.index1 = count > 0 ? signalIndexes[0].getBitIndex() : 0;
        this.mask1  = count > 0 ? 1L << (index1 - 1) : 0L;
        this.gate2  = count > 1 ? signalIndexes[1].getGate()     : null;
        this.index2 = count > 1 ? signalIndexes[1].getBitIndex() : 0;
        this.mask2  = count > 1 ? 1L << (index2 - 1) : 0L;
        this.gate3  = count > 2 ? signalIndexes[2].getGate()     : null;
        this.index3 = count > 2 ? signalIndexes[2].getBitIndex() : 0;
        this.mask3  = count > 2 ? 1L << (index3 - 1) : 0L;
        this.gate4  = count > 3 ? signalIndexes[3].getGate()     : null;
        this.index4 = count > 3 ? signalIndexes[3].getBitIndex() : 0;
        this.mask4  = count > 3 ? 1L << (index4 - 1) : 0L;
    }

    @Override
    public void consume(SequenceMemory memory, ValueResolver valueResolver) {
        // last target first for every count: a parent can match and propagate before the next is reached
        switch (count) {
            case 4:
                gate4.consume(mask4, memory, valueResolver);
            case 3:
                gate3.consume(mask3, memory, valueResolver);
            case 2:
                gate2.consume(mask2, memory, valueResolver);
            case 1:
                gate1.consume(mask1, memory, valueResolver);
                break;
            default:
                for (int i = signalIndexes.length - 1; i >= 0; i--) {
                    signalIndexes[i].getGate().consume(1L << (signalIndexes[i].getBitIndex() - 1), memory, valueResolver);
                }
        }
    }

    @Override
    public void consume(long signalBitMask, SequenceMemory memory, ValueResolver valueResolver) {
        throw new UnsupportedOperationException();
    }

    @Override
    protected void reset(SequenceMemory memory, ValueResolver valueResolver) {
        // stateless: each downstream gate resets itself
    }

    @Override
    public void clearParentBit(SequenceMemory memory, ValueResolver valueResolver) {
        switch (count) {
            case 4:
                gate4.clearInputBit(index4, memory, valueResolver);
            case 3:
                gate3.clearInputBit(index3, memory, valueResolver);
            case 2:
                gate2.clearInputBit(index2, memory, valueResolver);
            case 1:
                gate1.clearInputBit(index1, memory, valueResolver);
                break;
            default:
                for (int i = signalIndexes.length - 1; i >= 0; i--) {
                    signalIndexes[i].getGate().clearInputBit(signalIndexes[i].getBitIndex(), memory, valueResolver);
                }
        }
    }
}
