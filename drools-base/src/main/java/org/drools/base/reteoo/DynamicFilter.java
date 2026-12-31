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

import java.util.Arrays;

import org.drools.base.base.ValueResolver;
import org.drools.base.rule.ContextEntry;
import org.drools.base.rule.constraint.AlphaNodeFieldConstraint;
import org.drools.base.rule.constraint.BetaConstraint;
import org.kie.api.runtime.rule.FactHandle;

/** Not thread-safe: shared by every left tuple of the node, with its adapters and cached beta context; confined to the thread that evaluates the session. */
public class DynamicFilter {
    private final AlphaNodeFieldConstraint constraint;
    private final int                 adapterIndex;
    private final long[]              activeMask;
    private final long                activeBit;

    private final boolean                      hasDeclarations;
    private final BetaConstraint<ContextEntry> betaConstraint;
    private final ContextEntry                 betaContextEntry;

    // The node memory's count, per alpha adapter, of deliveries in progress, and its flag that a slot was freed
    // and is to be closed when the last of them ends. Null for a filter that is not owned by a node memory.
    private final int[]               delivering;
    private final boolean[]           pendingRemoval;

    private SignalAdapter[]           adapters = new SignalAdapter[4];
    private int                       size;
    // isEmpty() reads this and not size, which counts the slots freed during a delivery.
    private int                       registered;
    private int                       lowestFreed = -1;

    private final String              label;

    public DynamicFilter(DynamicFilterProto proto, long[] activeMask, long activeBit) {
        this(proto, null, null, activeMask, activeBit);
    }

    public DynamicFilter(DynamicFilterProto proto, int[] delivering, boolean[] pendingRemoval, long[] activeMask, long activeBit) {
        this.constraint     = proto.getConstraint();
        this.adapterIndex   = proto.getAdapterIndex();
        this.delivering     = delivering;
        this.pendingRemoval = pendingRemoval;
        this.activeMask     = activeMask;
        this.activeBit      = activeBit;
        this.label          = proto.getLabel();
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

    public long getActiveBit() {
        return activeBit;
    }

    // Appended, so that it lies beyond the end of every walk in progress.
    public void addSignalAdapter(SignalAdapter signalAdapter) {
        if (registered == 0) {
            activeMask[adapterIndex] |= activeBit;
        }
        if (size == adapters.length) {
            adapters = Arrays.copyOf(adapters, size << 1);
        }
        signalAdapter.slot = size;
        adapters[size++] = signalAdapter;
        registered++;
    }

    // While an event is being delivered to this filter's object type, a walk may hold positions: no adapter moves.
    // The slot is freed, and closed by sweepRetired() when the last delivery in progress ends.
    public void removeSignalAdapter(SignalAdapter signalAdapter) {
        registered--;
        // On registered, not size, and during a delivery too: the filter is inactive at once although its freed
        // slots are closed only when the delivery ends. Each walk of the mask drops it at its next re-read.
        if (registered == 0) {
            activeMask[adapterIndex] &= ~activeBit;
        }
        int slot = signalAdapter.slot;
        if (delivering != null && delivering[adapterIndex] > 0) {
            adapters[slot] = null;
            if (lowestFreed < 0 || slot < lowestFreed) {
                lowestFreed = slot;
            }
            pendingRemoval[adapterIndex] = true;
            return;
        }
        SignalAdapter last = adapters[--size];
        adapters[size] = null;
        if (last != signalAdapter) {
            adapters[slot] = last;
            last.slot = slot;
        }
    }

    public boolean isEmpty() {
        return registered == 0;
    }

    public void sweepRetired() {
        if (lowestFreed < 0) {
            return;
        }
        int i = lowestFreed;
        lowestFreed = -1;
        while (i < size) {
            if (adapters[i] != null) {
                i++;
                continue;
            }
            SignalAdapter last = adapters[--size];
            adapters[size] = null;
            // When the last slot was itself freed, the same slot is tried again.
            if (last != null) {
                adapters[i] = last;
                last.slot = i;
                i++;
            }
        }
    }

    public int slotsInUse() {
        return size;
    }

    public SignalAdapter adapterAt(int slot) {
        return adapters[slot];
    }

    // deliveryMark is the number the node issued when the delivery of this event began. An adapter receives the
    // event only if its stamp is below it: one registered since the delivery began, on this filter or on another,
    // has a higher stamp. Receiving the event can remove any adapter of the filter or add one (the step advances;
    // an event is inserted, or a timeout runs, from inside the delivery). While a delivery is in progress no
    // adapter changes slot: a removed one leaves a null, and an added one lies at or beyond end. Every slot is
    // visited, with no early exit, whatever the stamps of the slots before it. The array is read from the field on
    // every pass, not held in a local: a registration inside the delivery can replace it, and a later removal
    // frees the slot in the new one.
    public void assertObject(final FactHandle factHandle,
                             final ValueResolver valueResolver,
                             final long deliveryMark) {

        if (!hasDeclarations) {
            if (constraint.isAllowed(factHandle, valueResolver)) {
                int end = size;
                for (int i = 0; i < end; i++) {
                    SignalAdapter adapter = adapters[i];
                    if (adapter == null || adapter.getRegistrationStamp() >= deliveryMark) {
                        continue;
                    }
                    adapter.receive(valueResolver, factHandle);
                }
            }
        } else {
            assertObjectBeta(factHandle, deliveryMark, valueResolver);
        }
    }

    private void assertObjectBeta(final FactHandle factHandle,
                                  final long deliveryMark,
                                  final ValueResolver valueResolver) {
        int end = size;
        for (int i = 0; i < end; i++) {
            SignalAdapter adapter = adapters[i];
            if (adapter == null || adapter.getRegistrationStamp() >= deliveryMark) {
                continue;
            }
            if (betaConstraint.isAllowedLeft(betaContextEntry, adapter.getAnchorTuple(), factHandle, valueResolver)) {
                adapter.receive(valueResolver, factHandle);
            }
        }
        // The filter outlives every left tuple: a context that was filled must not keep the last one reachable.
        betaContextEntry.resetTuple();
    }

    @Override
    public String toString() {
        return "DynamicFilter{" + label + "}";
    }
}
