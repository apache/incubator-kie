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
package org.drools.testcoverage.regression;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.drools.core.common.EqualityKey;
import org.drools.core.common.ReteEvaluator;
import org.drools.core.common.TruthMaintenanceSystem;
import org.drools.core.common.TruthMaintenanceSystemFactory;
import org.drools.testcoverage.common.util.KieBaseTestConfiguration;
import org.drools.testcoverage.common.util.KieSessionTestConfiguration;
import org.drools.testcoverage.common.util.KieUtil;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.kie.api.KieBase;
import org.kie.api.KieServices;
import org.kie.api.marshalling.Marshaller;
import org.kie.api.runtime.KieContainer;
import org.kie.api.runtime.KieSession;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Round trips of a fact that is stated and justified at the same time, with the classic build and with the
 * executable model. The reproducer of the issue builds with the executable model. These tests live here and
 * not in drools-serialization-protobuf, because that module does not have the executable model compiler on
 * its classpath.
 */
public class StatedAndJustifiedFactSerializationTest {

    private static final String JUSTIFY_RESULT =
            "rule \"justify result\"\n" +
            "when\n" +
            "    String( this == \"trigger\" )\n" +
            "then\n" +
            "    insertLogical(\"result\");\n" +
            "end\n";

    public static Stream<Arguments> parameters() {
        return Stream.of(Arguments.of(KieBaseTestConfiguration.CLOUD_EQUALITY),
                         Arguments.of(KieBaseTestConfiguration.CLOUD_EQUALITY_MODEL_PATTERN));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("parameters")
    public void testStatedThenJustified(KieBaseTestConfiguration configuration) throws Exception {
        KieBase kieBase = kieBase(configuration);
        KieSession live = statedThenJustified(kieBase);
        KieSession session = roundTrip(kieBase, statedThenJustified(kieBase));
        try {
            assertStatedAndJustified(session);
            assertSameObjects(session, live);

            // retracting the stated fact takes the justified one with it, same as without the round trip
            session.delete(session.getFactHandle("result"));
            live.delete(live.getFactHandle("result"));
            assertSameObjects(session, live);
            assertThat(objects(live)).containsExactlyInAnyOrder("trigger");

            // the session can be marshalled again
            KieSession again = roundTrip(kieBase, session);
            try {
                assertSameObjects(again, live);
            } finally {
                again.dispose();
            }
        } finally {
            session.dispose();
            live.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("parameters")
    public void testJustifiedThenStated(KieBaseTestConfiguration configuration) throws Exception {
        KieBase kieBase = kieBase(configuration);
        KieSession live = justifiedThenStated(kieBase);
        KieSession session = roundTrip(kieBase, justifiedThenStated(kieBase));
        try {
            assertStatedAndJustified(session);
            assertSameObjects(session, live);

            session.delete(session.getFactHandle("result"));
            live.delete(live.getFactHandle("result"));
            assertSameObjects(session, live);
            assertThat(objects(live)).containsExactlyInAnyOrder("trigger");

            session.delete(session.getFactHandle("trigger"));
            live.delete(live.getFactHandle("trigger"));
            session.fireAllRules();
            live.fireAllRules();
            assertSameObjects(session, live);
            assertThat(objects(live)).isEmpty();
        } finally {
            session.dispose();
            live.dispose();
        }
    }

    private static KieBase kieBase(KieBaseTestConfiguration configuration) {
        KieContainer container = KieUtil.getKieContainerFromDrls(configuration, KieSessionTestConfiguration.STATEFUL_REALTIME, JUSTIFY_RESULT);
        return container.getKieBase();
    }

    // Equality mode, where "result" was stated before the rule justified it. This is the order the
    // reproducer of the issue uses.
    private static KieSession statedThenJustified(KieBase kieBase) {
        KieSession session = kieBase.newKieSession();
        session.insert("result");
        session.insert("trigger");
        session.fireAllRules();
        return session;
    }

    // Equality mode, where "result" was stated after the rule justified it.
    private static KieSession justifiedThenStated(KieBase kieBase) {
        KieSession session = kieBase.newKieSession();
        session.insert("trigger");
        session.fireAllRules();
        session.insert("result");
        return session;
    }

    private static KieSession roundTrip(KieBase kieBase, KieSession session) throws Exception {
        Marshaller marshaller = KieServices.Factory.get().getMarshallers().newMarshaller(kieBase);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        marshaller.marshall(bytes, session);
        KieSession copy = kieBase.newKieSession();
        marshaller.unmarshall(new ByteArrayInputStream(bytes.toByteArray()), copy);
        return copy;
    }

    private static void assertStatedAndJustified(KieSession session) {
        TruthMaintenanceSystem tms = TruthMaintenanceSystemFactory.get().getOrCreateTruthMaintenanceSystem((ReteEvaluator) session);
        EqualityKey key = tms.get("result");
        assertThat(key).isNotNull();
        assertThat(key.getStatus()).isEqualTo(EqualityKey.STATED);
        assertThat(key.size()).isEqualTo(2);
        assertThat(key.getLogicalFactHandle()).isNotNull();
    }

    private static void assertSameObjects(KieSession session, KieSession other) {
        assertThat(objects(session)).containsExactlyInAnyOrderElementsOf(objects(other));
    }

    private static List<Object> objects(KieSession session) {
        return new ArrayList<>(session.getObjects());
    }
}
