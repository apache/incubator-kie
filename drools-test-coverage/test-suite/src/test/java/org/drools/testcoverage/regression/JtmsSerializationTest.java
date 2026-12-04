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
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.assertj.core.api.Assertions;
import org.drools.core.common.EqualityKey;
import org.drools.core.common.ReteEvaluator;
import org.drools.core.common.TruthMaintenanceSystem;
import org.drools.core.common.TruthMaintenanceSystemFactory;
import org.drools.core.util.KeyStoreConstants;
import org.drools.testcoverage.common.util.KieBaseTestConfiguration;
import org.drools.testcoverage.common.util.KieSessionTestConfiguration;
import org.drools.testcoverage.common.util.KieUtil;
import org.drools.tms.TruthMaintenanceSystemEqualityKey;
import org.drools.tms.beliefsystem.BeliefSet;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.kie.api.KieBase;
import org.kie.api.KieServices;
import org.kie.api.marshalling.Marshaller;
import org.kie.api.runtime.KieContainer;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.KieSessionConfiguration;
import org.kie.api.runtime.conf.BeliefSystemTypeOption;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Round trips of a session that uses the JTMS belief system, with the classic build and with the executable
 * model. The reproducer of the issue builds with the executable model.
 */
public class JtmsSerializationTest {

    // "result" is justified while "trigger" is in the session, and negated while "blocker" is.
    // "marker" is inserted once "result" is not a fact of the session any more.
    private static final String RULES =
            "rule \"justify result\"\n" +
            "when\n" +
            "    String( this == \"trigger\" )\n" +
            "then\n" +
            "    insertLogical(\"result\");\n" +
            "end\n" +
            "rule \"negate result\"\n" +
            "when\n" +
            "    String( this == \"blocker\" )\n" +
            "then\n" +
            "    insertLogical(\"result\", \"neg\");\n" +
            "end\n" +
            "rule \"no result\"\n" +
            "when\n" +
            "    not String( this == \"result\" )\n" +
            "then\n" +
            "    insert(\"marker\");\n" +
            "end\n";

    // Each of "first", "second" and "third" justifies an Item. The items are equal, they differ in "seq" only.
    private static final String MULTIPLE_JUSTIFICATIONS =
            "package org.drools.testcoverage.regression\n" +
            "import org.drools.testcoverage.regression.JtmsSerializationTest.Item\n" +
            "rule \"justify with 1\"\n" +
            "when\n" +
            "    String( this == \"first\" )\n" +
            "then\n" +
            "    insertLogical( new Item( \"justified\", 1 ) );\n" +
            "end\n" +
            "rule \"justify with 2\"\n" +
            "when\n" +
            "    String( this == \"second\" )\n" +
            "then\n" +
            "    insertLogical( new Item( \"justified\", 2 ) );\n" +
            "end\n" +
            "rule \"justify with 3\"\n" +
            "when\n" +
            "    String( this == \"third\" )\n" +
            "then\n" +
            "    insertLogical( new Item( \"justified\", 3 ) );\n" +
            "end\n";

    public static Stream<Arguments> parameters() {
        return Stream.of(Arguments.of(KieBaseTestConfiguration.CLOUD_EQUALITY),
                         Arguments.of(KieBaseTestConfiguration.CLOUD_EQUALITY_MODEL_PATTERN));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("parameters")
    public void testJustifiedFactInJtms(KieBaseTestConfiguration configuration) throws Exception {
        KieBase kieBase = kieBase(configuration);
        KieSession live = session(kieBase);
        live.insert("trigger");
        live.fireAllRules();

        KieSession restored = roundTrip(kieBase, session(kieBase), s -> {
            s.insert("trigger");
            s.fireAllRules();
        });
        try {
            assertSameObjects(restored, live);
            assertThat(beliefSet(restored, "result").isNegated()).isFalse();

            // retracting the justification removes the fact, same as without the round trip
            live.delete(live.getFactHandle("trigger"));
            restored.delete(restored.getFactHandle("trigger"));
            live.fireAllRules();
            restored.fireAllRules();
            assertSameObjects(restored, live);
            Assertions.<Object>assertThat(live.getObjects()).containsExactly("marker");
        } finally {
            restored.dispose();
            live.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("parameters")
    public void testNegatedFactInJtms(KieBaseTestConfiguration configuration) throws Exception {
        KieBase kieBase = kieBase(configuration);
        KieSession live = session(kieBase);
        live.insert("blocker");
        live.fireAllRules();

        KieSession restored = roundTrip(kieBase, session(kieBase), s -> {
            s.insert("blocker");
            s.fireAllRules();
        });
        try {
            assertSameObjects(restored, live);
            Assertions.<Object>assertThat(live.getObjects()).containsExactly("blocker");
            assertThat(beliefSet(restored, "result").isNegated()).isTrue();
            assertThat(beliefSet(restored, "result").getFactHandle().isNegated()).isTrue();

            live.delete(live.getFactHandle("blocker"));
            restored.delete(restored.getFactHandle("blocker"));
            live.fireAllRules();
            restored.fireAllRules();
            assertSameObjects(restored, live);
            Assertions.<Object>assertThat(live.getObjects()).containsExactly("marker");
        } finally {
            restored.dispose();
            live.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("parameters")
    public void testOrderOfJustificationsInJtms(KieBaseTestConfiguration configuration) throws Exception {
        // the marshaller deserializes only the classes that are allowed, Item is allowed for this test
        System.setProperty(KeyStoreConstants.PROP_ALLOWED_DESER_CLASS_PATTERNS, Item.class.getName());
        try {
            KieBase kieBase = kieBase(configuration, MULTIPLE_JUSTIFICATIONS);
            // one justification after the other, so that their order is known
            String[] justifications = {"first", "second", "third"};
            KieSession live = session(kieBase);
            for (String justification : justifications) {
                live.insert(justification);
                live.fireAllRules();
            }

            KieSession restored = roundTrip(kieBase, session(kieBase), s -> {
                for (String justification : justifications) {
                    s.insert(justification);
                    s.fireAllRules();
                }
            });
            try {
                // the fact is provided by the justification that came first
                assertThat(seqOfTheFact(live)).isEqualTo(1);
                assertThat(seqOfTheFact(restored)).isEqualTo(1);

                // When the justification that provides the fact is retracted, the engine takes the one that came
                // last. The round trip must keep the order of the justifications.
                live.delete(live.getFactHandle("first"));
                restored.delete(restored.getFactHandle("first"));
                live.fireAllRules();
                restored.fireAllRules();
                assertThat(seqOfTheFact(live)).isEqualTo(3);
                assertThat(seqOfTheFact(restored)).isEqualTo(3);
            } finally {
                restored.dispose();
                live.dispose();
            }
        } finally {
            System.clearProperty(KeyStoreConstants.PROP_ALLOWED_DESER_CLASS_PATTERNS);
        }
    }

    // equal to any other Item with the same name, whatever its "seq" is
    public static class Item implements Serializable {

        private static final long serialVersionUID = 1L;

        private final String name;
        private final int seq;

        public Item(String name, int seq) {
            this.name = name;
            this.seq = seq;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Item && ((Item) o).name.equals(name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public String toString() {
            return "Item(" + name + "#" + seq + ")";
        }
    }

    private static int seqOfTheFact(KieSession session) {
        List<Object> items = new ArrayList<>(session.getObjects(o -> o instanceof Item));
        assertThat(items).hasSize(1);
        return ((Item) items.get(0)).seq;
    }

    private static KieBase kieBase(KieBaseTestConfiguration configuration) {
        return kieBase(configuration, RULES);
    }

    private static KieBase kieBase(KieBaseTestConfiguration configuration, String rules) {
        KieContainer container = KieUtil.getKieContainerFromDrls(configuration, KieSessionTestConfiguration.STATEFUL_REALTIME, rules);
        return container.getKieBase();
    }

    private static KieSession session(KieBase kieBase) {
        KieSessionConfiguration conf = KieServices.Factory.get().newKieSessionConfiguration();
        conf.setOption(BeliefSystemTypeOption.get("jtms"));
        return kieBase.newKieSession(conf, null);
    }

    private static KieSession roundTrip(KieBase kieBase, KieSession original, Consumer<KieSession> populate) throws Exception {
        populate.accept(original);
        Marshaller marshaller = KieServices.Factory.get().getMarshallers().newMarshaller(kieBase);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        marshaller.marshall(bytes, original);
        original.dispose();
        // the restored session gets the same configuration as the original one, JTMS in this case
        KieSession restored = session(kieBase);
        marshaller.unmarshall(new ByteArrayInputStream(bytes.toByteArray()), restored);
        return restored;
    }

    private static BeliefSet beliefSet(KieSession session, String object) {
        TruthMaintenanceSystem tms = TruthMaintenanceSystemFactory.get().getOrCreateTruthMaintenanceSystem((ReteEvaluator) session);
        EqualityKey key = tms.get(object);
        return key == null ? null : ((TruthMaintenanceSystemEqualityKey) key).getBeliefSet();
    }

    private static void assertSameObjects(KieSession session, KieSession other) {
        Assertions.<Object>assertThat(session.getObjects()).containsExactlyInAnyOrderElementsOf(other.getObjects());
    }
}
