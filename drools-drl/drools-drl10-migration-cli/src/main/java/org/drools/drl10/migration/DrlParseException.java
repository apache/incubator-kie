/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.drools.drl10.migration;

/**
 * Thrown when DRL cannot be parsed with the legacy grammar, either because the input itself has syntax errors, or
 * because the migration would produce DRL with syntax errors. In both cases nothing must be written back.
 */
public class DrlParseException extends RuntimeException {

    private final boolean introducedByMigration;

    public DrlParseException(String message, boolean introducedByMigration) {
        super(message);
        this.introducedByMigration = introducedByMigration;
    }

    /**
     * @return true when the input parsed but the migrated DRL does not
     */
    public boolean isIntroducedByMigration() {
        return introducedByMigration;
    }
}
