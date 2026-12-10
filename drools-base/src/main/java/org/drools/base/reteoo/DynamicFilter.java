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
import org.drools.base.rule.ContextEntry;
import org.drools.base.rule.constraint.AlphaNodeFieldConstraint;
import org.drools.base.rule.constraint.BetaConstraint;
import org.drools.base.util.LinkedList;
import org.kie.api.runtime.rule.FactHandle;

public class DynamicFilter {
    private AlphaNodeFieldConstraint  constraint;
    private LinkedList<SignalAdapter> signalAdapters;
    private int                       adapterIndex;
    private final long                activeBit;

    private final boolean                      hasDeclarations;
    private final BetaConstraint<ContextEntry> betaConstraint;
    private final ContextEntry                 betaContextEntry;

    // The node memory's count, per alpha adapter, of deliveries in progress, and its flag that something is to be
    // unlinked when the last of them ends. Null for a filter that is not owned by a node memory.
    private final int[]               delivering;
    private final boolean[]           pendingRemoval;

    // The adapters registered; the list also holds those retired below.
    private int                       registered;
    private SignalAdapter             retired;

    public DynamicFilter(DynamicFilterProto proto, long activeBit) {
        this(proto, null, null, activeBit);
    }

    public DynamicFilter(DynamicFilterProto proto, int[] delivering, boolean[] pendingRemoval, long activeBit) {
        this.constraint     = proto.getConstraint();
        this.adapterIndex   = proto.getAdapterIndex();
        this.signalAdapters = new LinkedList<>();
        this.delivering     = delivering;
        this.pendingRemoval = pendingRemoval;
        this.activeBit      = activeBit;
        this.hasDeclarations = constraint.getRequiredDeclarations().length > 0;
        if (!hasDeclarations) {
            this.betaConstraint   = null;
            this.betaContextEntry = null;
        } else if (constraint instanceof BetaConstraint) {
            this.betaConstraint   = (BetaConstraint<ContextEntry>) constraint;
            this.betaContextEntry = betaConstraint.createContext();
        } else {
            throw new IllegalStateException("A constraint with required declarations is not a BetaConstraint: " + constraint.getClass());
        }
    }

    public int getAdapterIndex() {
        return adapterIndex;
    }

    public long getActiveBit() {
        return activeBit;
    }

    public void addSignalAdapter(SignalAdapter signalAdapter, long registrationStamp) {
        // An adapter retired during this delivery is still linked, and stays where it is.
        boolean linked = signalAdapter.getPrevious() != null || signalAdapter.getNext() != null
                         || signalAdapters.getFirst() == signalAdapter;
        signalAdapter.registered(registrationStamp);
        registered++;
        if (!linked) {
            signalAdapters.add(signalAdapter);
        }
    }

    // While an event is being delivered to this filter's object type, a walk may hold this adapter or one beside
    // it. The adapter is then retired: it stays linked, receives nothing, and is unlinked by sweepRetired().
    public void removeSignalAdapter(SignalAdapter signalAdapter) {
        signalAdapter.unregistered();
        registered--;
        if (delivering != null && delivering[adapterIndex] > 0) {
            if (!signalAdapter.isRetired()) {
                signalAdapter.retire(retired);
                retired = signalAdapter;
            }
            pendingRemoval[adapterIndex] = true;
        } else {
            signalAdapters.remove(signalAdapter);
        }
    }

    public boolean isEmpty() {
        return registered == 0;
    }

    public void sweepRetired() {
        // Only the adapters retired are visited, not the whole list. One registered again since stays linked.
        for (SignalAdapter current = retired; current != null; ) {
            SignalAdapter next = current.clearRetired();
            if (!current.isRegistered()) {
                signalAdapters.remove(current);
            }
            current = next;
        }
        retired = null;
    }

    public LinkedList<SignalAdapter> getSignalAdapters() {
        return signalAdapters;
    }

    // deliveryMark is the number the node issued when the delivery of this event began. An adapter receives the
    // event only if its stamp is below it: one registered since the delivery began, on this filter or on another,
    // has a higher stamp, and one that has left the filter is stamped above every mark. Receiving the event can
    // unregister any adapter of the filter (the step advances; an event is inserted, or a timeout runs, from
    // inside the delivery). None is unlinked while a delivery is in progress, so the walk never loses its place.
    public void assertObject(final FactHandle factHandle,
                             final ValueResolver valueResolver,
                             final long deliveryMark) {

        if (!hasDeclarations) {
            if (constraint.isAllowed(factHandle, valueResolver)) {
                for (SignalAdapter current = signalAdapters.getFirst(); current != null; ) {
                    SignalAdapter next = current.getNext();
                    if (current.getRegistrationStamp() < deliveryMark) {
                        current.receive(valueResolver, factHandle);
                    }
                    current = next;
                }
            }
        } else {
            for (SignalAdapter current = signalAdapters.getFirst(); current != null; ) {
                SignalAdapter next = current.getNext();
                if (current.getRegistrationStamp() < deliveryMark) {
                    // One context serves every adapter, nested deliveries included: it is refilled immediately before each test.
                    betaContextEntry.updateFromTuple(valueResolver, current.getAnchorTuple());
                    if (betaConstraint.isAllowedCachedLeft(betaContextEntry, factHandle)) {
                        current.receive(valueResolver, factHandle);
                    }
                }
                current = next;
            }
        }
    }
}
