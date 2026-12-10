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
package org.jbpm.process.instance.impl.actions;

import java.io.Serializable;
import java.util.Collections;
import java.util.Map;
import java.util.function.Supplier;

import org.drools.core.common.InternalKnowledgeRuntime;
import org.jbpm.process.core.datatype.impl.coverter.CloneHelper;
import org.jbpm.process.instance.InternalProcessRuntime;
import org.jbpm.process.instance.impl.Action;
import org.jbpm.workflow.core.impl.NodeIoHelper;
import org.jbpm.workflow.instance.impl.NodeInstanceImpl;
import org.kie.kogito.event.impl.MessageProducer;
import org.kie.kogito.event.impl.MessageProducerWithContext;
import org.kie.kogito.internal.process.runtime.KogitoProcessContext;
import org.kie.kogito.internal.process.runtime.KogitoProcessInstance;
import org.kie.kogito.jackson.utils.ObjectMapperFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ProduceEventAction<T> implements Action, Serializable {

    private static final Logger logger = LoggerFactory.getLogger(ProduceEventAction.class);

    private static final long serialVersionUID = 1L;

    private final String varName;
    private final String triggerName;
    private final Supplier<? extends MessageProducer<T>> supplier;

    public ProduceEventAction(String triggerName, String varName, Supplier<? extends MessageProducer<T>> supplier) {
        this.triggerName = triggerName;
        this.varName = varName;
        this.supplier = supplier;
    }

    @Override
    public void execute(KogitoProcessContext context) throws Exception {
        Map<String, Object> inputs = NodeIoHelper.processInputs((NodeInstanceImpl) context.getNodeInstance(), var -> context.getVariable(var));
        Object object = inputs.get(varName);
        KogitoProcessInstance pi = context.getProcessInstance();
        InternalKnowledgeRuntime runtime = (InternalKnowledgeRuntime) context.getKieRuntime();
        InternalProcessRuntime process = (InternalProcessRuntime) runtime.getProcessRuntime();
        process.getProcessEventSupport().fireOnMessage(pi, context.getNodeInstance(), runtime, triggerName, object);
        final MessageProducer<T> producer = supplier.get();
        final T obj = getObject(copy(object), context);
        if (producer instanceof MessageProducerWithContext) {
            ((MessageProducerWithContext<T>) producer).produce(pi, obj, getContextAttrs(object, context));
        } else {
            producer.produce(pi, obj);
        }
    }

    protected Map<String, Object> getContextAttrs(Object object, KogitoProcessContext context) {
        return Collections.emptyMap();
    }

    protected T getObject(Object object, KogitoProcessContext context) {
        return (T) object;
    }

    /**
     * The message is emitted asynchronously (for example after the transaction commits), so it must not hold
     * a reference to the process variable, which might be modified by subsequent nodes. A copy is produced
     * using the registered cloners and, if the type is not cloneable, a Jackson round trip.
     */
    static Object copy(Object object) {
        if (object == null || object instanceof CharSequence || object instanceof Number || object instanceof Boolean || object instanceof Enum) {
            return object;
        }
        Object copy = CloneHelper.get().clone(object);
        if (copy != object) {
            return copy;
        }
        try {
            return ObjectMapperFactory.get().convertValue(object, object.getClass());
        } catch (IllegalArgumentException e) {
            logger.warn("Cannot copy message payload of type {}, the original instance will be used. {}", object.getClass(), e.getMessage());
            return object;
        }
    }
}
