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

package org.optaplanner.benchmark.impl.statistic.common;

import java.util.Arrays;
import java.util.Objects;

/**
 * A named, growable list of (x, y) points, collected before it is added to a chart
 * with {@link GraphSupport#addXYSeries(org.knowm.xchart.XYChart, XYDataSeries)}.
 */
public final class XYDataSeries {

    private static final int INITIAL_CAPACITY = 16;

    private final String name;
    private double[] xValues = new double[INITIAL_CAPACITY];
    private double[] yValues = new double[INITIAL_CAPACITY];
    private int size = 0;

    public XYDataSeries(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public void add(double x, double y) {
        if (size == xValues.length) {
            int newCapacity = xValues.length + (xValues.length >> 1);
            xValues = Arrays.copyOf(xValues, newCapacity);
            yValues = Arrays.copyOf(yValues, newCapacity);
        }
        xValues[size] = x;
        yValues[size] = y;
        size++;
    }

    public int getItemCount() {
        return size;
    }

    public double getX(int index) {
        Objects.checkIndex(index, size);
        return xValues[index];
    }

    public double getY(int index) {
        Objects.checkIndex(index, size);
        return yValues[index];
    }

}
