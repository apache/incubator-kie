/*
 * Copyright (C) 2007-2010 Júlio Vilmar Gesser.
 * Copyright (C) 2011, 2013-2016 The JavaParser Team.
 * Copyright 2019 Red Hat, Inc. and/or its affiliates.
 *
 * Adapted from JavaParser by Red Hat, Inc. for Drools.
 * JavaParser is dual licensed under the LGPL and Apache License, Version 2.0.
 * This distribution uses the Apache License, Version 2.0 (see LICENSE).
 */
package org.drools.mvel.parser;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;

import com.github.javaparser.TokenRange;
import com.github.javaparser.JavaToken;


/**
 * Helper class for {@link GeneratedJavaParser}
 */
class RangedList<T extends Node> {
    /* A ranged list MUST be set to a begin and end,
       or these temporary values will leak out */
    TokenRange range = new TokenRange(JavaToken.INVALID, JavaToken.INVALID);
    NodeList<T> list;

    RangedList(NodeList<T> list) {
        this.list = list;
    }

    void beginAt(JavaToken begin) {
        range = range.withBegin(begin);
    }

    void endAt(JavaToken end) {
        range = range.withEnd(end);
    }

    void add(T t) {
        if (list == null) {
            list = new NodeList<>();
        }
        list.add(t);
    }
}
