/*
 * Copyright (C) 2007-2010 Júlio Vilmar Gesser.
 * Copyright (C) 2011, 2013-2021 The JavaParser Team.
 * Copyright 2019 Red Hat, Inc. and/or its affiliates.
 *
 * Adapted from JavaParser by Red Hat, Inc. for Drools.
 * JavaParser is dual licensed under the LGPL and Apache License, Version 2.0.
 * This distribution uses the Apache License, Version 2.0 (see LICENSE).
 */
package org.drools.mvel.parser;

import static com.github.javaparser.GeneratedJavaParserConstants.GT;
import com.github.javaparser.JavaToken;


/**
 * Base class for the generated {@link Token}
 */
abstract class TokenBase extends com.github.javaparser.Token {
    /**
     * For tracking the >> >>> ambiguity.
     */
    int realKind = GT;

    /**
     * This is the link to the token that JavaParser presents to the user
     */
    JavaToken javaToken = null;
}