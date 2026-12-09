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
package org.kie.dmn.backend.marshalling.v1x;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.kie.dmn.api.marshalling.DMNMarshaller;
import org.kie.dmn.model.api.Definitions;
import org.kie.dmn.model.api.dmndi.AlignmentKind;
import org.kie.dmn.model.api.dmndi.DMNShape;
import org.kie.dmn.model.api.dmndi.DMNStyle;

import static org.assertj.core.api.Assertions.assertThat;

class XStreamMarshallerTest {

    public static Map<XStreamMarshaller.DMN_VERSION, Map<XStreamMarshaller.URI_NAMESPACE, String>> mappedNamespaces;

    static {
        mappedNamespaces = new HashMap<>();
        Map<XStreamMarshaller.URI_NAMESPACE, String> dmn11nameSpaces = new EnumMap<>(XStreamMarshaller.URI_NAMESPACE.class);
        dmn11nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMN, org.kie.dmn.model.v1_1.KieDMNModelInstrumentedBase.URI_DMN);
        dmn11nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_FEEL, org.kie.dmn.model.v1_1.KieDMNModelInstrumentedBase.URI_FEEL);
        dmn11nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMNDI, null);
        dmn11nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DI, null);
        dmn11nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DC, null);
        mappedNamespaces.put(XStreamMarshaller.DMN_VERSION.DMN_v1_1, dmn11nameSpaces);

        Map<XStreamMarshaller.URI_NAMESPACE, String> dmn12nameSpaces = new EnumMap<>(XStreamMarshaller.URI_NAMESPACE.class);
        dmn12nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMN, org.kie.dmn.model.v1_2.KieDMNModelInstrumentedBase.URI_DMN);
        dmn12nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_FEEL, org.kie.dmn.model.v1_2.KieDMNModelInstrumentedBase.URI_FEEL);
        dmn12nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMNDI, org.kie.dmn.model.v1_2.KieDMNModelInstrumentedBase.URI_DMNDI);
        dmn12nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DI, org.kie.dmn.model.v1_2.KieDMNModelInstrumentedBase.URI_DI);
        dmn12nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DC, org.kie.dmn.model.v1_2.KieDMNModelInstrumentedBase.URI_DC);
        mappedNamespaces.put(XStreamMarshaller.DMN_VERSION.DMN_v1_2, dmn12nameSpaces);

        Map<XStreamMarshaller.URI_NAMESPACE, String> dmn13nameSpaces = new EnumMap<>(XStreamMarshaller.URI_NAMESPACE.class);
        dmn13nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMN, org.kie.dmn.model.v1_3.KieDMNModelInstrumentedBase.URI_DMN);
        dmn13nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_FEEL, org.kie.dmn.model.v1_3.KieDMNModelInstrumentedBase.URI_FEEL);
        dmn13nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMNDI, org.kie.dmn.model.v1_3.KieDMNModelInstrumentedBase.URI_DMNDI);
        dmn13nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DI, org.kie.dmn.model.v1_3.KieDMNModelInstrumentedBase.URI_DI);
        dmn13nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DC, org.kie.dmn.model.v1_3.KieDMNModelInstrumentedBase.URI_DC);
        mappedNamespaces.put(XStreamMarshaller.DMN_VERSION.DMN_v1_3, dmn13nameSpaces);

        Map<XStreamMarshaller.URI_NAMESPACE, String> dmn14nameSpaces = new EnumMap<>(XStreamMarshaller.URI_NAMESPACE.class);
        dmn14nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMN, org.kie.dmn.model.v1_4.KieDMNModelInstrumentedBase.URI_DMN);
        dmn14nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_FEEL, org.kie.dmn.model.v1_4.KieDMNModelInstrumentedBase.URI_FEEL);
        dmn14nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMNDI, org.kie.dmn.model.v1_4.KieDMNModelInstrumentedBase.URI_DMNDI);
        dmn14nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DI, org.kie.dmn.model.v1_4.KieDMNModelInstrumentedBase.URI_DI);
        dmn14nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DC, org.kie.dmn.model.v1_4.KieDMNModelInstrumentedBase.URI_DC);
        mappedNamespaces.put(XStreamMarshaller.DMN_VERSION.DMN_v1_4, dmn14nameSpaces);

        Map<XStreamMarshaller.URI_NAMESPACE, String> dmn15nameSpaces = new EnumMap<>(XStreamMarshaller.URI_NAMESPACE.class);
        dmn15nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMN, org.kie.dmn.model.v1_5.KieDMNModelInstrumentedBase.URI_DMN);
        dmn15nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_FEEL, org.kie.dmn.model.v1_5.KieDMNModelInstrumentedBase.URI_FEEL);
        dmn15nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMNDI, org.kie.dmn.model.v1_5.KieDMNModelInstrumentedBase.URI_DMNDI);
        dmn15nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DI, org.kie.dmn.model.v1_5.KieDMNModelInstrumentedBase.URI_DI);
        dmn15nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DC, org.kie.dmn.model.v1_5.KieDMNModelInstrumentedBase.URI_DC);
        mappedNamespaces.put(XStreamMarshaller.DMN_VERSION.DMN_v1_5, dmn15nameSpaces);

        Map<XStreamMarshaller.URI_NAMESPACE, String> dmn16nameSpaces = new EnumMap<>(XStreamMarshaller.URI_NAMESPACE.class);
        dmn16nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMN, org.kie.dmn.model.v1_6.KieDMNModelInstrumentedBase.URI_DMN);
        dmn16nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_FEEL, org.kie.dmn.model.v1_6.KieDMNModelInstrumentedBase.URI_FEEL);
        dmn16nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DMNDI, org.kie.dmn.model.v1_6.KieDMNModelInstrumentedBase.URI_DMNDI);
        dmn16nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DI, org.kie.dmn.model.v1_6.KieDMNModelInstrumentedBase.URI_DI);
        dmn16nameSpaces.put(org.kie.dmn.backend.marshalling.v1x.XStreamMarshaller.URI_NAMESPACE.URI_DC, org.kie.dmn.model.v1_6.KieDMNModelInstrumentedBase.URI_DC);
        mappedNamespaces.put(XStreamMarshaller.DMN_VERSION.DMN_v1_6, dmn16nameSpaces);
    }

    @Test
    void getNamespaceValueReflectively() {
        Arrays.stream(XStreamMarshaller.DMN_VERSION.values()).forEach(version -> {
            if (version != XStreamMarshaller.DMN_VERSION.UNKNOWN) {
                Arrays.stream(XStreamMarshaller.URI_NAMESPACE.values()).forEach(uri -> {
                    String retrieved = XStreamMarshaller.getNamespaceValueReflectively(version,
                                                                                       uri);
                    assertThat(retrieved).isEqualTo(mappedNamespaces.get(version).get(uri));
                });
            }
        });
    }

    /**
     * The OMG DMN specification defines only the lowercase format ("start", "center", "end") in DC.xsd.
     * However, since previous versions serialized models using uppercase enum values, we intentionally
     * use a case-insensitive approach during unmarshalling for backward compatibility, while always
     * emitting strictly schema-valid lowercase values during marshalling.
     *
     * @param alignmentValue the alignment value to test (both schema-valid lowercase and legacy uppercase/mixed-case)
     */
    @ParameterizedTest
    @ValueSource(strings = {"start", "center", "end", "START", "CENTER", "END", "Center"})
    void dmnStyleAlignmentKindRoundTrip(String alignmentValue) {
        String xml = String.format("""
                <definitions xmlns="https://www.omg.org/spec/DMN/20230324/MODEL/"
                             xmlns:dmndi="https://www.omg.org/spec/DMN/20230324/DMNDI/"
                             xmlns:dc="http://www.omg.org/spec/DMN/20180521/DC/"
                             id="_test_alignment"
                             name="test_alignment"
                             namespace="https://kie.org/dmn/_test_alignment">
                  <dmndi:DMNDI>
                    <dmndi:DMNDiagram id="_diagram1">
                      <dmndi:DMNShape id="_shape1" dmnElementRef="_decision1">
                        <dc:Bounds x="100" y="100" width="100" height="80"/>
                        <dmndi:DMNLabel id="_label1">
                          <dmndi:DMNStyle id="_style1" labelHorizontalAlignement="%s" labelVerticalAlignment="%s"/>
                        </dmndi:DMNLabel>
                      </dmndi:DMNShape>
                    </dmndi:DMNDiagram>
                  </dmndi:DMNDI>
                </definitions>
                """, alignmentValue, alignmentValue);
        DMNMarshaller marshaller = DMNMarshallerFactory.newDefaultMarshaller();
        Definitions definitions = marshaller.unmarshal(xml);
        assertThat(definitions).isNotNull();
        DMNShape shape = (DMNShape) definitions.getDMNDI().getDMNDiagram().get(0).getDMNDiagramElement().get(0);
        DMNStyle style = (DMNStyle) shape.getDMNLabel().getStyle();
        assertThat(style.getLabelHorizontalAlignement()).isEqualTo(AlignmentKind.fromValue(alignmentValue));
        assertThat(style.getLabelVerticalAlignment()).isEqualTo(AlignmentKind.fromValue(alignmentValue));

        String marshalledXml = marshaller.marshal(definitions);
        String expectedValue = alignmentValue.toLowerCase();
        assertThat(marshalledXml).contains(String.format("labelHorizontalAlignement=\"%s\"", expectedValue));
        assertThat(marshalledXml).contains(String.format("labelVerticalAlignment=\"%s\"", expectedValue));
    }
}