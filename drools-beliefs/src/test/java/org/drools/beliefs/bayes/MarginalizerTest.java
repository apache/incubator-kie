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
package org.drools.beliefs.bayes;

import java.util.Arrays;

import org.drools.beliefs.graph.Graph;
import org.drools.beliefs.graph.GraphNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.drools.beliefs.bayes.GraphTest.addNode;
import static org.drools.beliefs.bayes.JunctionTreeTest.scaleDouble;

public class MarginalizerTest {

    @Test
    public void test1() {
        BayesVariable a = new BayesVariable<String>( "A", 0, new String[] {"A1", "A2", "A3"}, null);
        BayesVariable b = new BayesVariable<String>( "B", 1, new String[] {"B1", "B2", "B3"}, null);
        BayesVariable c = new BayesVariable<String>( "C", 2, new String[] {"C1", "C2", "C3"}, null);

        Graph<BayesVariable> graph = new BayesNetwork();
        GraphNode x0 = addNode(graph);
        GraphNode x1 = addNode(graph);
        GraphNode x2 = addNode(graph);

        x0.setContent( a );
        x1.setContent( b );
        x2.setContent( c );


        BayesVariable[] srcVars = new BayesVariable[] { a, b, c, };

        int varNumberOfStates = PotentialMultiplier.createNumberOfStates(srcVars);

        double[] srcDistribution = new double[varNumberOfStates];
        double x = 0.05;
        for ( int i = 0; i < varNumberOfStates; i++ ) {
            srcDistribution[i] = x;
            x = x + 0.05;
        }
        srcDistribution = scaleDouble(3, srcDistribution);

//        public void Marginalizer(BayesVariable[]  srcVars, double[] srcPotentials, BayesVariable var,
//        double[] varDistribution,  BayesVariable[]  trgVars) {
        double[] trgDistribution = new double[ b.getOutcomes().length ];

        new Marginalizer(srcVars, srcDistribution, b, trgDistribution);

        // source potentials are 0.05, 0.10, ... 1.35; summing out A and C leaves 4.95, 6.30 and 7.65 for B1, B2 and B3,
        // which the marginalizer then normalizes (total 18.9)
        assertThat(trgDistribution).containsExactly(new double[] {11.0 / 42, 14.0 / 42, 17.0 / 42}, within(1e-9));
        assertThat(Arrays.stream(trgDistribution).sum()).isCloseTo(1.0, within(1e-9));
    }
}
