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
package org.drools.base.reteoo;

import org.drools.base.base.ValueResolver;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.reteoo.sequencing.signalprocessors.SignalProcessor;
import org.kie.api.runtime.rule.FactHandle;

public class SignalAdapter {
    private final SignalProcessor output;
    private final long      signalBitMask;
    private final int       filterIndex;
    private final SequenceMemory memory;
    private final DynamicFilter filter;
    // The left tuple of the sequencer memory, which never changes: the beta walk reads it for every waiting tuple.
    private final BaseTuple anchorTuple;
    private boolean         active;
    private final boolean   records;

    // The number the node issued when this adapter was registered on its filter. Each registration has its own;
    // a swap-remove moves adapters, so a filter's slots are not in order of it. Kept on deactivation: a removed
    // adapter is in no slot, so no walk reads it.
    private long            registrationStamp;

    // Written by the filter it is registered on, which reads it to remove the adapter without a search.
    int                     slot;

    public SignalAdapter(SignalProcessor output, int signalBitIndex, int filterIndex, SequenceMemory memory, DynamicFilter filter) {
        this.output         = output;
        this.signalBitMask  = 1L << (signalBitIndex - 1);
        this.filterIndex    = filterIndex;
        this.memory         = memory;
        this.filter         = filter;
        this.anchorTuple    = memory.getSequencerMemory().getLeftTuple();
        this.records        = memory.getSequence().isRecordsEvents() && !output.isVetoInput();
    }

    public BaseTuple getAnchorTuple() {
        return anchorTuple;
    }

    public long getRegistrationStamp() {
        return registrationStamp;
    }

    public boolean isActive() {
        return active;
    }

    public void activate(long registrationStamp) {
        if (active) {
            throw new IllegalStateException("signal adapter is already active");
        }
        active = true;
        this.registrationStamp = registrationStamp;
        filter.addSignalAdapter(this);
    }

    public void deactivate() {
        if (!active) {
            return;
        }
        active = false;
        filter.removeSignalAdapter(this);
    }

    public void receive(ValueResolver reteEvaluator, FactHandle factHandle) {
        memory.setData(filterIndex, factHandle);
        if (records) {
            memory.record(factHandle);
        }
        output.consume(signalBitMask, memory, reteEvaluator);
    }
}
