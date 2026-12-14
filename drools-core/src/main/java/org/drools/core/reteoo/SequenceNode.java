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
package org.drools.core.reteoo;

import org.drools.base.base.ObjectType;
import org.drools.base.common.RuleBasePartitionId;
import org.drools.base.reteoo.DynamicFilter;
import org.drools.base.reteoo.DynamicFilterProto;
import org.drools.base.reteoo.NodeTypeEnums;
import org.drools.base.reteoo.sequencing.Sequence.SequenceMemory;
import org.drools.base.rule.Pattern;
import org.drools.core.RuleBaseConfiguration;
import org.drools.core.common.InternalFactHandle;
import org.drools.core.common.InternalWorkingMemory;
import org.drools.core.common.Memory;
import org.drools.core.common.MemoryFactory;
import org.drools.core.common.PropagationContext;
import org.drools.core.common.ReteEvaluator;
import org.drools.core.common.TupleSets;
import org.drools.core.common.TupleSetsImpl;
import org.drools.core.common.UpdateContext;
import org.drools.core.reteoo.SequenceNode.SequenceNodeMemory;
import org.drools.core.reteoo.builder.BuildContext;
import org.drools.base.reteoo.sequencing.Sequencer;
import org.drools.core.reteoo.sequencing.SequencerMemoryImpl;
import org.drools.base.reteoo.sequencing.SequencerMemory;
import org.drools.base.util.AbstractLinkedListNode;
import org.drools.core.util.index.TupleList;
import org.drools.util.bitmask.BitMask;

import java.io.Externalizable;
import java.io.IOException;
import java.io.ObjectInput;
import java.io.ObjectOutput;
import java.util.List;

public class SequenceNode extends LeftTupleSource
    implements
    LeftTupleNode,
    LeftTupleSinkNode,
    MemoryFactory<SequenceNodeMemory> {

    private static final long      serialVersionUID = 510l;

    protected boolean              tupleMemoryEnabled;

    private Sequencer sequencer;

    private AlphaAdapter[] alphaAdapters;

    private DynamicFilterProto[] dynamicFilters;

    private int[][] adapterFilterIndexes;

    private int[] filterPosition;

    private LeftTupleSinkNode      previousTupleSinkNode;

    private LeftTupleSinkNode      nextTupleSinkNode;

    public SequenceNode() {

    }

    public SequenceNode(final int id,
                        final LeftTupleSource tupleSource,
                        final BuildContext context) {
        super(id, context);
        setLeftTupleSource(tupleSource);
        this.setObjectCount(leftInput.getObjectCount()); // 'sequence' nodes do not increase the object count
        this.tupleMemoryEnabled = context.isTupleMemoryEnabled();

        initMasks(context);

        hashcode = calculateHashCode();
        setStreamMode(true);
    }

    public void setAlphaAdapters(AlphaAdapter[] adapters) {
        this.alphaAdapters = adapters;
    }

    public DynamicFilterProto[] getDynamicFilters() {
        return dynamicFilters;
    }

    public void setDynamicFilters(DynamicFilterProto[] dynamicFilters) {
        this.dynamicFilters = dynamicFilters;
        int adapterCount = 0;
        for (int i = 0; i < dynamicFilters.length; i++) {
            adapterCount = Math.max(adapterCount, dynamicFilters[i].getAdapterIndex() + 1);
        }
        int[] rowLength = new int[adapterCount];
        int[] position = new int[dynamicFilters.length];
        for (int i = 0; i < dynamicFilters.length; i++) {
            position[i] = rowLength[dynamicFilters[i].getAdapterIndex()]++;
        }
        int[][] rows = new int[adapterCount][];
        for (int a = 0; a < adapterCount; a++) {
            rows[a] = new int[rowLength[a]];
        }
        for (int i = 0; i < dynamicFilters.length; i++) {
            rows[dynamicFilters[i].getAdapterIndex()][position[i]] = i;
        }
        this.adapterFilterIndexes = rows;
        this.filterPosition = position;
    }

    public void doAttach(BuildContext context) {
        super.doAttach(context);
        this.leftInput.addTupleSink( this, context );
    }

    public void networkUpdated(UpdateContext updateContext) {
        this.leftInput.networkUpdated(updateContext);
    }

    public String toString() {
        return "[SequenceNode(" + this.id + ")]]";
    }

    private int calculateHashCode() {
        int result = this.leftInput.hashCode();
        if (this.sequencer != null) {
            result = 31 * result + System.identityHashCode(this.sequencer.getSequence());
        }
        return result;
    }

    @Override
    public boolean equals(final Object object) {
        if (this == object) {
            return true;
        }

        if ( object == null || !(object instanceof SequenceNode) || this.hashCode() != object.hashCode() ) {
            return false;
        }

        SequenceNode other = (SequenceNode) object;
        return this.leftInput.getId() == other.leftInput.getId()
            && this.sequencer.getSequence() == other.sequencer.getSequence();
    }

    public SequenceNodeMemory createMemory(final RuleBaseConfiguration config, ReteEvaluator reteEvaluator) {
        SequenceNodeMemory memory = new SequenceNodeMemory(this, new DynamicFilter[dynamicFilters.length]);
        return memory;
    }

    public SequencerMemory createSequencerMemory(TupleImpl lt, LeftTupleSink sink, SequenceNodeMemory nodeMemory) {
        SequencerMemory sequencerMemory = new SequencerMemoryImpl(sequencer, lt, sink, nodeMemory);

        return sequencerMemory;
    }

    public Sequencer getSequencer() {
        return sequencer;
    }

    public void setSequencer(Sequencer sequencer) {
        this.sequencer = sequencer;
        this.hashcode = calculateHashCode();
    }

    public boolean isLeftTupleMemoryEnabled() {
        return tupleMemoryEnabled;
    }

    public LeftTupleSinkNode getNextLeftTupleSinkNode() {
        return this.nextTupleSinkNode;
    }

    public void setNextLeftTupleSinkNode(final LeftTupleSinkNode next) {
        this.nextTupleSinkNode = next;
    }

    public LeftTupleSinkNode getPreviousLeftTupleSinkNode() {
        return this.previousTupleSinkNode;
    }

    public void setPreviousLeftTupleSinkNode(final LeftTupleSinkNode previous) {
        this.previousTupleSinkNode = previous;
    }

    public int getType() {
        return NodeTypeEnums.SequenceNode;
    }

    public static class SequenceNodeMemory extends AbstractLinkedListNode<Memory>
        implements
        Externalizable,
        Memory {

        private static final long serialVersionUID = 510l;

        private TupleMemory       leftTupleMemory;

        private TupleSets         stagedChildTuples;

        private SegmentMemory     memory;

        // Per alpha adapter: bit p is set while the filter at position p of that adapter's row is active.
        private final long[] activeFilterMask;

        private final int[][] adapterFilterIndexes;

        private final int[] filterPosition;

        // Per alpha adapter: the number of deliveries in progress to that adapter's active filters. It is more than
        // one when code running inside a delivery inserts an event that is delivered at once.
        private final int[] delivering;

        // Per alpha adapter: an adapter that left its filter during a delivery left a freed slot, which is closed when
        // the last delivery in progress to that alpha adapter ends. The filters share this array and the one above,
        // and set the flag themselves.
        private final boolean[] pendingRemoval;

        private static final long NO_DELIVERY = -1L;

        // One sequence of numbers for the node: each event it begins to deliver takes the next as its mark, and
        // each adapter registration takes the next as its stamp. No stamp equals a mark or another stamp.
        private long deliveryCount;

        // The propagation number of the insert being delivered; the session never issues -1. It is per insert and
        // not per alpha adapter: an event of two of the node's object types is delivered once through each adapter
        // with the same number, and the same handle inserted again gets a new one.
        private long deliveryEpoch = NO_DELIVERY;

        // The number issued when the delivery of that event began: the event does not reach an adapter whose
        // stamp is above it.
        private long deliveryMark;

        // The event whose delivery ended last, and its mark: a second delivery of it, through another adapter,
        // continues under the same mark.
        private long lastEpoch = NO_DELIVERY;
        private long lastMark;

        // Incremented by reset(). Sequencer memories created before a reset report themselves invalid.
        private int generation;

        private DynamicFilter[] filters;

        private SequenceNode node;

        private long          nodePosMaskBit;

        public SequenceNodeMemory(SequenceNode node, DynamicFilter[] filters) {
            this.node = node;
            this.stagedChildTuples = new TupleSetsImpl();
            this.leftTupleMemory = new TupleList();
            this.adapterFilterIndexes = node.adapterFilterIndexes;
            this.filterPosition = node.filterPosition;
            this.activeFilterMask = new long[adapterFilterIndexes.length];
            this.filters = filters;
            this.delivering = new int[adapterFilterIndexes.length];
            this.pendingRemoval = new boolean[adapterFilterIndexes.length];
        }

        // At once, during a delivery too: each walk keeps what it has still to visit in a local and drops this
        // filter at its next re-read of the mask.
        public void removeActiveFilter(DynamicFilter filter) {
            activeFilterMask[filter.getAdapterIndex()] &= ~filter.getActiveBit();
        }

        // Returns the mark of the event. A delivery can begin while another is in progress: the caller reads the
        // epoch and the mark of that outer delivery first and hands them back to endDelivery().
        long beginDelivery(int adapterIdx, long epoch) {
            delivering[adapterIdx]++;
            if (epoch != deliveryEpoch) {
                deliveryMark  = epoch == lastEpoch ? lastMark : ++deliveryCount;
                deliveryEpoch = epoch;
            }
            return deliveryMark;
        }

        long getDeliveryEpoch() {
            return deliveryEpoch;
        }

        long getDeliveryMark() {
            return deliveryMark;
        }

        // A stamp for an adapter registered now. It comes from the sequence that issues the marks, so it is above
        // the mark of every event whose delivery has begun and below the mark of every event to come.
        public long nextRegistrationStamp() {
            return ++deliveryCount;
        }

        void endDelivery(int adapterIdx, long outerEpoch, long outerMark) {
            lastEpoch     = deliveryEpoch;
            lastMark      = deliveryMark;
            deliveryEpoch = outerEpoch;
            deliveryMark  = outerMark;
            // Not above zero when the memory was reset from inside the delivery.
            if (delivering[adapterIdx] > 0 && --delivering[adapterIdx] == 0 && pendingRemoval[adapterIdx]) {
                pendingRemoval[adapterIdx] = false;
                int[] filterIndexes = adapterFilterIndexes[adapterIdx];
                for (int i = 0; i < filterIndexes.length; i++) {
                    DynamicFilter filter = filters[filterIndexes[i]];
                    if (filter != null) {
                        filter.sweepRetired();
                    }
                }
            }
        }

        public int getGeneration() {
            return generation;
        }

        public long[] getActiveFilterMask() {
            return activeFilterMask;
        }

        public DynamicFilter[] getFilters() {
            return filters;
        }

        public void setFilters(DynamicFilter[] filters) {
            this.filters = filters;
        }

        public TupleMemory getLeftTupleMemory() {
            return leftTupleMemory;
        }

        public TupleSets getStagedChildTuples() {
            return stagedChildTuples;
        }

        public void readExternal(ObjectInput in) throws IOException,
                                                ClassNotFoundException {
            throw new UnsupportedOperationException("SequenceNodeMemory does not support serialization");
        }

        public void writeExternal(ObjectOutput out) throws IOException {
            throw new UnsupportedOperationException("SequenceNodeMemory does not support serialization");
        }

        public int getNodeType() {
            return NodeTypeEnums.SequenceNode;
        }

        public void setSegmentMemory(SegmentMemory smem) {
            this.memory = smem;
        }

        public SegmentMemory getSegmentMemory() {
            return this.memory;
        }

        public void reset() {
            generation++;
            leftTupleMemory.clear();
            stagedChildTuples.resetAll();
            for (int i = 0; i < activeFilterMask.length; i++) {
                activeFilterMask[i] = 0L;
                delivering[i] = 0;
                pendingRemoval[i] = false;
            }
            deliveryEpoch = NO_DELIVERY;
            lastEpoch = NO_DELIVERY;
            java.util.Arrays.fill(filters, null);
        }

        public DynamicFilter getActiveDynamicFilter(int filterIndex) {
            DynamicFilter filter = filters[filterIndex];

            if (filter == null) {
                DynamicFilterProto proto = node.getDynamicFilters()[filterIndex];
                filter = new DynamicFilter(proto, delivering, pendingRemoval, 1L << filterPosition[filterIndex]);
                filters[filterIndex] = filter;
            }
            activeFilterMask[filter.getAdapterIndex()] |= filter.getActiveBit();

            return filter;
        }

        public void setNodePosMaskBit(long nodePosMaskBit) {
            this.nodePosMaskBit = nodePosMaskBit;
        }

        public long getNodePosMaskBit() {
            return nodePosMaskBit;
        }
    }

    @Override
    public ObjectTypeNode getObjectTypeNode() {
        return leftInput.getObjectTypeNode();
    }

    protected boolean doRemove(final RuleRemovalContext context,
                               final ReteooBuilder builder) {
        if (!this.isInUse()) {
            getLeftTupleSource().removeTupleSink(this);

            if (alphaAdapters != null) {
                for (AlphaAdapter adapter : alphaAdapters) {
                    ((ObjectSource) adapter.getParent()).removeObjectSink(adapter);
                }
            }
            return true;
        }
        return false;
    }


    public static class AlphaAdapter extends ObjectSource
            implements
            ObjectSinkNode,
            RightTupleSink {
        private int          adapterIndex;

        private SequenceNode node;


        public AlphaAdapter(int id, ObjectSource source, RuleBasePartitionId partitionId, SequenceNode node, int adapterIndex) {
            super(id, source, partitionId);
            this.adapterIndex = adapterIndex;
            this.node = node;
        }

        public void assertObject(final InternalFactHandle factHandle,
                                 final PropagationContext pctx,
                                 final ReteEvaluator reteEvaluator) {
            SequenceNodeMemory memory = reteEvaluator.getNodeMemory(node);

            long active = memory.activeFilterMask[adapterIndex];
            if (active == 0L) {
                return;
            }
            int[] filterIndexes = memory.adapterFilterIndexes[adapterIndex];
            long outerEpoch = memory.getDeliveryEpoch();
            long outerMark = memory.getDeliveryMark();
            long mark = memory.beginDelivery(adapterIndex, pctx.getPropagationNumber());
            try {
                while (active != 0L) {
                    memory.filters[filterIndexes[Long.numberOfTrailingZeros(active)]].assertObject(factHandle, reteEvaluator, mark);
                    active &= active - 1;
                    // A delivery can empty filters still to be visited (a step transition, an event inserted or a
                    // timeout run inside it): they are dropped here. A filter it activates was not in the snapshot.
                    active &= memory.activeFilterMask[adapterIndex];
                }
            } finally {
                memory.endDelivery(adapterIndex, outerEpoch, outerMark);
            }
        }

        public void propagate() {

        }

        public void modifyObject(InternalFactHandle factHandle,
                                 ModifyPreviousTuples modifyPreviousTuples,
                                 PropagationContext context,
                                 ReteEvaluator reteEvaluator) {

        }

        @Override
        public void retractRightTuple(TupleImpl rightTuple, PropagationContext context, ReteEvaluator reteEvaluator) {
            // for now assuming we don't have any deletes, but we could add this later.
        }

        @Override
        public void modifyRightTuple(TupleImpl rightTuple, PropagationContext context, ReteEvaluator reteEvaluator) {
            // for now assuming we don't have any modifies, but we could add this later.
            // typically just gets treated as another add, as the processor is not that stateful (for this use case) - to keep it fast.
        }

        public int getId() {
            return super.getId();
        }

        public void byPassModifyToBetaNode(InternalFactHandle factHandle,
                                           ModifyPreviousTuples modifyPreviousTuples,
                                           PropagationContext context,
                                           ReteEvaluator reteEvaluator) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ObjectSinkNode getNextObjectSinkNode() {
            return null;
        }

        @Override
        public void setNextObjectSinkNode(ObjectSinkNode next) {
            // not used — AlphaAdapter is not part of the sink propagation chain
        }

        @Override
        public ObjectSinkNode getPreviousObjectSinkNode() {
            return null;
        }

        @Override
        public void setPreviousObjectSinkNode(ObjectSinkNode previous) {
            // not used — AlphaAdapter is not part of the sink propagation chain
        }

        @Override
        public BitMask calculateDeclaredMask(Pattern pattern, ObjectType modifiedType, List<String> settableProperties) {
            return null;
        }

        @Override
        public void updateSink(ObjectSink sink, PropagationContext context, InternalWorkingMemory workingMemory) {

        }

        public int getType() {
            return NodeTypeEnums.SequenceNode;
        }

        public void doAttach(BuildContext context) {
            super.doAttach(context);
            this.source.addObjectSink(this);
        }
    }

    public static class PhreakSequenceNode {
        private final ReteEvaluator reteEvaluator;

        public PhreakSequenceNode(ReteEvaluator reteEvaluator) {
            this.reteEvaluator = reteEvaluator;
        }

        public void doNode(SequenceNode node,
                           SequenceNodeMemory memory,
                           LeftTupleSink sink,
                           TupleSets srcLeftTuples,
                           TupleSets trgLeftTuples,
                           TupleSets stagedLeftTuples) {
            if (srcLeftTuples.getDeleteFirst() != null) {
                doLeftDeletes(node, srcLeftTuples, trgLeftTuples);
            }

            if (srcLeftTuples.getUpdateFirst() != null) {
                doLeftUpdates(node, srcLeftTuples, trgLeftTuples);
            }

            if (srcLeftTuples.getInsertFirst() != null) {
                doLeftInserts(node, memory, sink, srcLeftTuples);
            }

            srcLeftTuples.resetAll();

            if (memory.getStagedChildTuples().getInsertFirst() != null) {
                for (TupleImpl tuple = memory.getStagedChildTuples().getInsertFirst(); tuple != null; ) {
                    TupleImpl next = tuple.getStagedNext();
                    trgLeftTuples.addInsert(tuple);
                    tuple.clearStaged();
                    tuple = next;
                }
                
                memory.getStagedChildTuples().resetAll();
            }

            memory.getSegmentMemory().updateCleanNodeMask(memory.getNodePosMaskBit());
        }

        private void doLeftUpdates(SequenceNode node,
                                   TupleSets srcLeftTuples,
                                   TupleSets trgLeftTuples) {
            for (TupleImpl leftTuple = srcLeftTuples.getUpdateFirst(); leftTuple != null; ) {
                TupleImpl next = leftTuple.getStagedNext();

                SequencerMemory sequencerMemory = (SequencerMemory) leftTuple.getContextObject();
                SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(sequencerMemory.getSequencer().getSequence());
                node.getSequencer().stop(sequenceMemory, reteEvaluator);
                SequenceNodeMemory nodeMemoryForUpdate = reteEvaluator.getNodeMemory(node);
                deleteChildren(nodeMemoryForUpdate.getStagedChildTuples(), trgLeftTuples, leftTuple);

                node.getSequencer().start(sequencerMemory, reteEvaluator);
                leftTuple.getMemory().removeAdd(leftTuple);

                leftTuple.clearStaged();
                leftTuple = next;
            }
        }

        private void doLeftDeletes(SequenceNode node,
                                   TupleSets srcLeftTuples,
                                   TupleSets trgLeftTuples) {
            for (TupleImpl leftTuple = srcLeftTuples.getDeleteFirst(); leftTuple != null; ) {
                TupleImpl next = leftTuple.getStagedNext();

                SequencerMemory sequencerMemory = (SequencerMemory) leftTuple.getContextObject();
                SequenceNodeMemory nodeMemory = reteEvaluator.getNodeMemory(node);

                SequenceMemory sequenceMemory = sequencerMemory.getSequenceMemory(sequencerMemory.getSequencer().getSequence());
                node.getSequencer().stop(sequenceMemory, reteEvaluator);
                leftTuple.getMemory().remove(leftTuple);
                leftTuple.setContextObject(null);

                deleteChildren(nodeMemory.getStagedChildTuples(), trgLeftTuples, leftTuple);

                leftTuple.clearStaged();
                leftTuple = next;
            }
        }

        private static void deleteChildren(TupleSets stagedChildTuples, TupleSets trgLeftTuples, TupleImpl leftTuple) {
            if (leftTuple.getFirstChild() != null) {
                TupleImpl childLeftTuple = leftTuple.getFirstChild();
                while (childLeftTuple != null) {
                    TupleImpl nextChild = childLeftTuple.getHandleNext();
                    childLeftTuple.unlinkFromLeftParent();
                    if (childLeftTuple.getStagedType() == Tuple.INSERT) {
                        stagedChildTuples.removeInsert(childLeftTuple);
                    } else {
                        trgLeftTuples.addDelete(childLeftTuple);
                    }
                    childLeftTuple = nextChild;
                }
            }
        }

        private void doLeftInserts(SequenceNode node,
                                   SequenceNodeMemory memory,
                                   LeftTupleSink sink,
                                   TupleSets srcLeftTuples) {
            for (TupleImpl leftTuple = srcLeftTuples.getInsertFirst(); leftTuple != null; ) {
                TupleImpl next = leftTuple.getStagedNext();

                memory.getLeftTupleMemory().add(leftTuple);

                SequencerMemory sequencerMemory = memory.node.createSequencerMemory(leftTuple, sink, memory);
                leftTuple.setContextObject(sequencerMemory);
                node.getSequencer().start(sequencerMemory, reteEvaluator);

                leftTuple.clearStaged();
                leftTuple = next;
            }
        }

    }
}
