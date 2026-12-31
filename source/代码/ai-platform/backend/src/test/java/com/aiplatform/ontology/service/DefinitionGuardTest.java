package com.aiplatform.ontology.service;

import com.aiplatform.common.BizException;
import com.aiplatform.ontology.entity.*;
import com.aiplatform.ontology.mapper.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DefinitionGuardTest {
    private final OntInstanceMapper instances = mock(OntInstanceMapper.class);
    private final OntEdgeMapper edges = mock(OntEdgeMapper.class);
    private final OntMappingMapper mappings = mock(OntMappingMapper.class);
    private final ReviewRuleMapper rules = mock(ReviewRuleMapper.class);
    private final DefinitionGuard guard = new DefinitionGuard(instances, edges, mappings, rules, new ObjectMapper());

    static PropertyDefinition property(String code, String dataType, boolean required) {
        return new PropertyDefinition(code, "属性 " + code, "说明", dataType, "", required, "NATIVE", false);
    }

    @Test void uniqueCodesIgnoreCaseAndWhitespace() {
        assertThrows(BizException.class, () -> DefinitionGuard.normalize(List.of(
                property(" amount ", "DECIMAL", true), property("AMOUNT", "TEXT", false))));
        assertThrows(BizException.class, () -> DefinitionGuard.code("a/b"));
        assertThrows(BizException.class, () -> DefinitionGuard.normalize(List.of(property("x", "INVALID", false))));
    }

    @Test void identityIsRequiredAndUnique() {
        var a = new PropertyDefinition("a", "标识", null, "TEXT", null, false, "NATIVE", true);
        var b = new PropertyDefinition("b", "其他", null, "TEXT", null, false, "NATIVE", true);
        assertTrue(DefinitionGuard.normalize(List.of(a)).get(0).required());
        assertThrows(BizException.class, () -> DefinitionGuard.normalize(List.of(a, b)));
    }

    @Test void derivedCannotBeEnteredByHand() {
        var p = new PropertyDefinition("balance", "余额", "", "DECIMAL", "元", false, "DERIVED", false);
        assertDoesNotThrow(() -> DefinitionGuard.validateValues(List.of(p), Map.of(), null));
        assertThrows(BizException.class, () -> DefinitionGuard.validateValues(List.of(p), Map.of("balance", 0), null));
    }

    @Test void manualValuesDistinguishMissingAndZero() {
        var items = List.of(property("amount", "DECIMAL", true), property("date", "DATE", false));
        assertThrows(BizException.class, () -> DefinitionGuard.validateValues(items, Map.of(), null));
        assertThrows(BizException.class, () -> DefinitionGuard.validateValues(items, Map.of("amount", "一万"), null));
        assertThrows(BizException.class, () -> DefinitionGuard.validateValues(items, Map.of("amount", 0, "date", "2026-02-29"), null));
        assertDoesNotThrow(() -> DefinitionGuard.validateValues(items, Map.of("amount", 0, "date", "2024-02-29"), null));
    }

    @Test void legacyFieldsRemainEditable() {
        var items = List.of(property("amount", "DECIMAL", true));
        assertDoesNotThrow(() -> DefinitionGuard.validateValues(items, Map.of("old", 3), Map.of("old", 2)));
        assertThrows(BizException.class, () -> DefinitionGuard.validateValues(items, Map.of(), Map.of("amount", 10)));
    }

    @Test void cannotUseFrozenOrForeignTypes() {
        assertThrows(BizException.class, () -> DefinitionGuard.sameDomain(5L, 6L));
        assertThrows(BizException.class, () -> DefinitionGuard.draft(2L));
        assertDoesNotThrow(() -> DefinitionGuard.draft(0L));
    }

    @Test void propertiesReferencedByRulesOrMappingsCannotBeRemoved() {
        var t = new ObjectType();
        t.setId(20L);
        t.setDomainId(1L);
        var p = property("amount", "DECIMAL", false);
        var r = new ReviewRule();
        r.setObjectTypeId(20L);
        r.setCompareField("amount");
        when(rules.listByDomain(1L)).thenReturn(List.of(r));
        assertThrows(BizException.class, () -> guard.checkPropertyChange(t, p, null));
        when(rules.listByDomain(1L)).thenReturn(List.of());
        var mapping = new OntMapping();
        mapping.setTargetTypeId(20L);
        mapping.setKind("INSTANCE");
        mapping.setPropsCols("{\"amount\":\"actual_amount\"}");
        when(mappings.listByDomain(1L)).thenReturn(List.of(mapping));
        assertThrows(BizException.class, () -> guard.checkPropertyChange(t, p, null));
    }

    @Test void referencesProtectEndpointsAndValues() {
        var r = new RelationType();
        r.setId(3L);
        when(edges.countByRelationType(3L)).thenReturn(1);
        assertThrows(BizException.class, () -> guard.checkRelationChange(r));
        var t = new ObjectType();
        t.setId(7L);
        when(instances.hasProperty(7L, "x")).thenReturn(true);
        assertThrows(BizException.class, () -> guard.checkPropertyChange(t, property("x", "TEXT", false), null));
    }
}
