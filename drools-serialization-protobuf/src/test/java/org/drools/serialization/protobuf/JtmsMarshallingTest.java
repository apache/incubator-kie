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
package org.drools.serialization.protobuf;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import org.drools.core.common.EqualityKey;
import org.drools.core.common.ReteEvaluator;
import org.drools.core.common.TruthMaintenanceSystem;
import org.drools.core.common.TruthMaintenanceSystemFactory;
import org.drools.tms.TruthMaintenanceSystemEqualityKey;
import org.drools.tms.beliefsystem.BeliefSet;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;
import org.kie.api.KieServices;
import org.kie.api.conf.EqualityBehaviorOption;
import org.kie.api.io.ResourceType;
import org.kie.api.marshalling.Marshaller;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.KieSessionConfiguration;
import org.kie.api.runtime.conf.BeliefSystemTypeOption;
import org.kie.internal.utils.KieHelper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Marshalling of sessions that use the JTMS belief system. A session can be marshalled when every justified
 * fact has a decided belief set and shares its key with no stated fact. The other cases fail with a message
 * that says why.
 */
public class JtmsMarshallingTest {

    // "result" is justified while "trigger" is in the session, and negated while "blocker" is.
    // "marker" is inserted as long as "result" is not a positive fact.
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

    @Test
    public void testJustifiedFactInJtms() throws Exception {
        KieBase kieBase = kieBase( EqualityBehaviorOption.EQUALITY );
        KieSession live = session( kieBase, "jtms" );
        live.insert( "trigger" );
        live.fireAllRules();

        KieSession restored = SerializationHelper.getSerialisedStatefulKnowledgeSession( justifiedResult( kieBase ), true );
        try {
            assertSameObjects( restored, live );
            assertThat( beliefSet( restored, "result" ).size() ).isEqualTo( 1 );
            assertThat( beliefSet( restored, "result" ).isNegated() ).isFalse();

            // retracting the justification removes the fact, same as without the round trip
            live.delete( live.getFactHandle( "trigger" ) );
            restored.delete( restored.getFactHandle( "trigger" ) );
            live.fireAllRules();
            restored.fireAllRules();
            assertSameObjects( restored, live );
            assertThat( objects( live ) ).containsExactly( "marker" );
            assertThat( beliefSet( restored, "result" ) ).isNull();

            // the session can be marshalled again
            KieSession again = SerializationHelper.getSerialisedStatefulKnowledgeSession( restored, false );
            try {
                assertSameObjects( again, live );
            } finally {
                again.dispose();
            }
        } finally {
            restored.dispose();
            live.dispose();
        }
    }

    @Test
    public void testNegatedFactInJtms() throws Exception {
        KieBase kieBase = kieBase( EqualityBehaviorOption.EQUALITY );
        KieSession live = negatedResult( kieBase );

        KieSession restored = SerializationHelper.getSerialisedStatefulKnowledgeSession( negatedResult( kieBase ), true );
        try {
            assertSameObjects( restored, live );
            // a negated fact is not among the objects, and the "no result" rule does not fire for it
            assertThat( objects( live ) ).containsExactly( "blocker" );

            // the belief set and its handle are negated again, and the store knows the handle
            BeliefSet beliefSet = beliefSet( restored, "result" );
            assertThat( beliefSet.size() ).isEqualTo( 1 );
            assertThat( beliefSet.isNegated() ).isTrue();
            assertThat( beliefSet.isDecided() ).isTrue();
            assertThat( beliefSet.getFactHandle().isNegated() ).isTrue();

            // a positive justification conflicts with the negative one until that is retracted
            live.insert( "trigger" );
            restored.insert( "trigger" );
            live.fireAllRules();
            restored.fireAllRules();
            assertSameObjects( restored, live );
            // while the justifications conflict the fact is not asserted, so "no result" fires
            assertThat( objects( live ) ).containsExactlyInAnyOrder( "trigger", "blocker", "marker" );
            assertThat( beliefSet( restored, "result" ).isConflicting() ).isTrue();

            live.delete( live.getFactHandle( "blocker" ) );
            restored.delete( restored.getFactHandle( "blocker" ) );
            live.fireAllRules();
            restored.fireAllRules();
            assertSameObjects( restored, live );
            assertThat( objects( live ) ).containsExactlyInAnyOrder( "result", "trigger", "marker" );
            assertThat( beliefSet( restored, "result" ).isNegated() ).isFalse();
            assertThat( beliefSet( restored, "result" ).getFactHandle().isNegated() ).isFalse();

            // the session can be marshalled again
            KieSession again = SerializationHelper.getSerialisedStatefulKnowledgeSession( restored, false );
            try {
                assertSameObjects( again, live );
                assertThat( beliefSet( again, "result" ).size() ).isEqualTo( 1 );
            } finally {
                again.dispose();
            }
        } finally {
            restored.dispose();
            live.dispose();
        }
    }

    @Test
    public void testNegatedFactInJtmsInIdentityMode() throws Exception {
        KieBase kieBase = kieBase();
        KieSession live = negatedResult( kieBase );

        // the objects of the restored session are new instances, so they are compared and not looked up
        KieSession restored = SerializationHelper.getSerialisedStatefulKnowledgeSession( negatedResult( kieBase ), true );
        try {
            assertSameObjects( restored, live );
            assertThat( beliefSet( restored, "result" ).isNegated() ).isTrue();
            assertThat( beliefSet( restored, "result" ).getFactHandle().isNegated() ).isTrue();
        } finally {
            restored.dispose();
            live.dispose();
        }
    }

    @Test
    public void testConflictingJustificationsInJtmsCannotBeMarshalled() throws Exception {
        KieBase kieBase = kieBase( EqualityBehaviorOption.EQUALITY );
        KieSession session = session( kieBase, "jtms" );
        try {
            session.insert( "trigger" );
            session.insert( "blocker" );
            session.fireAllRules();

            assertThatThrownBy( () -> marshall( kieBase, session ) )
                    .isInstanceOf( UnsupportedOperationException.class )
                    .hasMessageContaining( "conflicting justifications" );
        } finally {
            session.dispose();
        }
    }

    @Test
    public void testStatedAndJustifiedFactInJtmsCannotBeMarshalled() throws Exception {
        KieBase kieBase = kieBase( EqualityBehaviorOption.EQUALITY );

        // stated first, then justified
        KieSession statedFirst = session( kieBase, "jtms" );
        try {
            statedFirst.insert( "result" );
            statedFirst.insert( "trigger" );
            statedFirst.fireAllRules();
            assertThatThrownBy( () -> marshall( kieBase, statedFirst ) )
                    .isInstanceOf( UnsupportedOperationException.class )
                    .hasMessageContaining( "stated and justified" );
        } finally {
            statedFirst.dispose();
        }

        // justified first, then stated
        KieSession justifiedFirst = session( kieBase, "jtms" );
        try {
            justifiedFirst.insert( "trigger" );
            justifiedFirst.fireAllRules();
            justifiedFirst.insert( "result" );
            assertThatThrownBy( () -> marshall( kieBase, justifiedFirst ) )
                    .isInstanceOf( UnsupportedOperationException.class )
                    .hasMessageContaining( "stated and justified" );
        } finally {
            justifiedFirst.dispose();
        }
    }

    @Test
    public void testDefeasibleSessionCannotBeMarshalled() throws Exception {
        KieBase kieBase = kieBase( EqualityBehaviorOption.EQUALITY );
        KieSession session = session( kieBase, "defeasible" );
        try {
            session.insert( "trigger" );
            session.fireAllRules();

            assertThatThrownBy( () -> marshall( kieBase, session ) )
                    .isInstanceOf( UnsupportedOperationException.class )
                    .hasMessageContaining( "DefeasibleBeliefSystem" );
        } finally {
            session.dispose();
        }
    }

    private static KieBase kieBase( EqualityBehaviorOption... options ) {
        return new KieHelper().addContent( RULES, ResourceType.DRL ).build( options );
    }

    private static KieSession session( KieBase kieBase,
                                       String beliefSystem ) {
        KieSessionConfiguration conf = KieServices.Factory.get().newKieSessionConfiguration();
        conf.setOption( BeliefSystemTypeOption.get( beliefSystem ) );
        return kieBase.newKieSession( conf, null );
    }

    private static KieSession justifiedResult( KieBase kieBase ) {
        KieSession session = session( kieBase, "jtms" );
        session.insert( "trigger" );
        session.fireAllRules();
        return session;
    }

    private static KieSession negatedResult( KieBase kieBase ) {
        KieSession session = session( kieBase, "jtms" );
        session.insert( "blocker" );
        session.fireAllRules();
        return session;
    }

    private static void marshall( KieBase kieBase,
                                  KieSession session ) throws Exception {
        Marshaller marshaller = KieServices.Factory.get().getMarshallers().newMarshaller( kieBase );
        marshaller.marshall( new ByteArrayOutputStream(), session );
    }

    private static BeliefSet beliefSet( KieSession session,
                                        String object ) {
        TruthMaintenanceSystem tms = TruthMaintenanceSystemFactory.get().getOrCreateTruthMaintenanceSystem((ReteEvaluator) session);
        EqualityKey key = tms.get( object );
        return key == null ? null : ((TruthMaintenanceSystemEqualityKey) key).getBeliefSet();
    }

    private static void assertSameObjects( KieSession session,
                                           KieSession other ) {
        assertThat( objects( session ) ).containsExactlyInAnyOrderElementsOf( objects( other ) );
    }

    private static List<Object> objects( KieSession session ) {
        return new ArrayList<>( session.getObjects() );
    }
}
