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
import org.drools.base.util.AbstractLinkedListNode;
import org.kie.api.runtime.rule.FactHandle;

public class SignalAdapter extends AbstractLinkedListNode<SignalAdapter> {
    private SignalProcessor output;
    private int             signalBitIndex;
    private final long      signalBitMask;
    private int             filterIndex;
    private SequenceMemory  memory;
    // Above every stamp and every mark the node issues: an adapter that is on no filter receives no event.
    public static final long UNREGISTERED = Long.MAX_VALUE;

    // The number the node issued when this adapter was registered on its filter. Each registration has its own,
    // so the adapters of a filter are in ascending order of it.
    private long            registrationStamp = UNREGISTERED;

    public SignalAdapter(SignalProcessor output, int signalBitIndex, int filterIndex, SequenceMemory memory) {
        this.output         = output;
        this.signalBitIndex = signalBitIndex;
        this.signalBitMask  = 1L << (signalBitIndex - 1);
        this.filterIndex    = filterIndex;
        this.memory         = memory;
    }

    public BaseTuple getAnchorTuple() {
        return memory.getSequencerMemory().getLeftTuple();
    }

    public boolean isRegistered() {
        return registrationStamp != UNREGISTERED;
    }

    public long getRegistrationStamp() {
        return registrationStamp;
    }

    public void registered(long registrationStamp) {
        this.registrationStamp = registrationStamp;
    }

    public void unregistered() {
        this.registrationStamp = UNREGISTERED;
    }

    // An adapter that left its filter during a delivery is chained to the others that did, until the filter
    // unlinks them when the delivery ends.
    private boolean       retired;
    private SignalAdapter nextRetired;

    public boolean isRetired() {
        return retired;
    }

    public void retire(SignalAdapter nextRetired) {
        this.retired     = true;
        this.nextRetired = nextRetired;
    }

    public SignalAdapter clearRetired() {
        SignalAdapter next = nextRetired;
        this.retired     = false;
        this.nextRetired = null;
        return next;
    }

    public void receive(ValueResolver reteEvaluator, FactHandle factHandle) {
        memory.setData(filterIndex, factHandle);
        output.consume(signalBitMask, memory, reteEvaluator);
    }
}
